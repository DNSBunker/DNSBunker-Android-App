//go:build android

package main

/*
#include "bridge.h"
*/
import "C"
import (
	"context"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"strconv"
	"sync"
	"syscall"
	"time"
	"unsafe"

	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
	"gvisor.dev/gvisor/pkg/tcpip/header"
	"gvisor.dev/gvisor/pkg/tcpip/link/fdbased"
	"gvisor.dev/gvisor/pkg/tcpip/network/ipv4"
	"gvisor.dev/gvisor/pkg/tcpip/network/ipv6"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
	"gvisor.dev/gvisor/pkg/tcpip/transport/icmp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/tcp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/udp"
	"gvisor.dev/gvisor/pkg/waiter"
)

const maxMTU = 9000
const maxPending = 16

type fullEngine struct {
	token       int64
	ctx         context.Context
	cancel      context.CancelFunc
	stack       *stack.Stack
	link        *tunLink
	slots       *slots
	dnsSlots    chan struct{}
	queries     chan struct{}
	mu          sync.Mutex
	connections map[net.Conn]struct{}
	closed      bool
	guarded     bool
	intercept   bool
}

var engines sync.Map

func (e *fullEngine) acquire(dns bool, f *flow) bool {
	if !dns {
		return e.slots.acquire(f)
	}
	select {
	case e.dnsSlots <- struct{}{}:
		return true
	default:
		return false
	}
}
func (e *fullEngine) release(dns bool, f *flow) {
	if dns {
		<-e.dnsSlots
	} else {
		e.slots.release(f)
	}
}
func (e *fullEngine) track(c net.Conn) bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.closed {
		c.Close()
		return false
	}
	e.connections[c] = struct{}{}
	return true
}
func (e *fullEngine) untrack(c net.Conn) {
	c.Close()
	e.mu.Lock()
	delete(e.connections, c)
	e.mu.Unlock()
}
func (e *fullEngine) dial(network, address string) (net.Conn, error) {
	d := net.Dialer{Timeout: 6 * time.Second, KeepAlive: -1, Control: func(_, _ string, raw syscall.RawConn) error {
		var result error
		err := raw.Control(func(fd uintptr) {
			if C.bridge_protect(C.longlong(e.token), C.int(fd)) != 1 {
				result = errors.New("no protected underlay")
			}
		})
		if err != nil {
			return err
		}
		return result
	}}
	return d.DialContext(e.ctx, network, address)
}
func flag(on bool) C.int {
	if on {
		return 1
	}
	return 0
}

func (e *fullEngine) dns(q []byte, id stack.TransportEndpointID, udp bool, out []byte) ([]byte, error) {
	if len(q) < 12 || len(q) > 65535 || len(out) < 65535 {
		return nil, errors.New("DNS size")
	}
	app, server := id.RemoteAddress.AsSlice(), id.LocalAddress.AsSlice()
	n := int(C.bridge_dns(C.longlong(e.token), unsafe.Pointer(&q[0]), C.int(len(q)), flag(udp), unsafe.Pointer(&app[0]), C.int(id.RemotePort),
		unsafe.Pointer(&server[0]), C.int(id.LocalPort), C.int(len(app)), unsafe.Pointer(&out[0])))
	if n < 12 || n > 65535 {
		return nil, errors.New("DNS unavailable")
	}
	return out[:n], nil
}

func (e *fullEngine) check(id stack.TransportEndpointID, udp bool) C.int {
	if !e.guarded {
		return C.BRIDGE_ALLOWED
	}
	app, server := id.RemoteAddress.AsSlice(), id.LocalAddress.AsSlice()
	return C.bridge_check(C.longlong(e.token), flag(udp), unsafe.Pointer(&app[0]), C.int(id.RemotePort),
		unsafe.Pointer(&server[0]), C.int(id.LocalPort), C.int(len(app)))
}
func (e *fullEngine) target(id stack.TransportEndpointID) target {
	return classify(net.IP(id.LocalAddress.AsSlice()), id.LocalPort, e.intercept)
}
func destination(id stack.TransportEndpointID) string {
	return net.JoinHostPort(net.IP(id.LocalAddress.AsSlice()).String(), strconv.Itoa(int(id.LocalPort)))
}

func (e *fullEngine) serveTCPDNS(local net.Conn, id stack.TransportEndpointID) {
	prefix := make([]byte, 2)
	for {
		local.SetReadDeadline(time.Now().Add(30 * time.Second))
		if _, err := io.ReadFull(local, prefix); err != nil {
			return
		}
		n := int(binary.BigEndian.Uint16(prefix))
		if n < 12 {
			return
		}
		q := make([]byte, n)
		if _, err := io.ReadFull(local, q); err != nil {
			return
		}
		select {
		case e.queries <- struct{}{}:
		case <-e.ctx.Done():
			return
		}
		out := buffers.Get().(*[]byte)
		answer, err := e.dns(q, id, false, *out)
		<-e.queries
		frame := append(binary.BigEndian.AppendUint16(nil, uint16(len(answer))), answer...)
		buffers.Put(out)
		if err != nil {
			return
		}
		local.SetWriteDeadline(time.Now().Add(8 * time.Second))
		if _, err := local.Write(frame); err != nil {
			return
		}
	}
}

func (e *fullEngine) serveUDPDNS(local net.Conn, src source, id stack.TransportEndpointID) {
	var answering sync.WaitGroup
	defer answering.Wait()
	asked := newPending(func() { local.Close() })
	for {
		buffer, n, err := src.next()
		if err != nil {
			return
		}
		q := append([]byte(nil), (*buffer)[:n]...)
		buffers.Put(buffer)
		if !asked.begin(maxPending) {
			continue
		}
		select {
		case e.queries <- struct{}{}:
		default:
			asked.end()
			continue
		}
		answering.Go(func() {
			defer asked.end()
			out := buffers.Get().(*[]byte)
			defer buffers.Put(out)
			answer, err := e.dns(q, id, true, *out)
			<-e.queries
			if err == nil {
				local.Write(answer)
			}
		})
	}
}

func (e *fullEngine) tcp(r *tcp.ForwarderRequest) {
	id := r.ID()
	target := e.target(id)
	dns := target == answered
	if target == refused || !e.acquire(dns, nil) {
		r.Complete(true)
		return
	}
	go func() {
		defer e.release(dns, nil)
		var remote *net.TCPConn
		if !dns {
			if verdict := e.check(id, false); verdict != C.BRIDGE_ALLOWED {
				r.Complete(verdict == C.BRIDGE_BLOCKED)
				return
			}
			conn, err := e.dial("tcp", destination(id))
			if err != nil {
				r.Complete(true)
				return
			}
			if !e.track(conn) {
				r.Complete(true)
				return
			}
			defer e.untrack(conn)
			remote = conn.(*net.TCPConn)
		}
		var queue waiter.Queue
		endpoint, endpointError := r.CreateEndpoint(&queue)
		if endpointError != nil {
			r.Complete(true)
			return
		}
		r.Complete(false)
		local := gonet.NewTCPConn(&queue, endpoint)
		if !e.track(local) {
			return
		}
		defer e.untrack(local)
		if dns {
			e.serveTCPDNS(local, id)
			return
		}
		relayTCP(local, endpoint, &queue, remote)
	}()
}
func (e *fullEngine) udp(r *udp.ForwarderRequest) bool {
	id := r.ID()
	target := e.target(id)
	dns := target == answered
	f := &flow{activity: newActivity()}
	if target == refused || !e.acquire(dns, f) {
		return false
	}
	var queue waiter.Queue
	endpoint, endpointError := r.CreateEndpoint(&queue)
	if endpointError != nil {
		e.release(dns, f)
		return true
	}
	local := gonet.NewUDPConn(&queue, endpoint)
	e.slots.attach(f, local)
	go func() {
		defer e.release(dns, f)
		if !e.track(local) {
			return
		}
		defer e.untrack(local)
		sent := newStackSource(endpoint, &queue)
		defer sent.close()
		if dns {
			e.serveUDPDNS(local, sent, id)
			return
		}
		if verdict := e.check(id, true); verdict != C.BRIDGE_ALLOWED {
			if verdict == C.BRIDGE_BLOCKED {
				drain(local, blockedIdle)
			}
			return
		}
		remote, err := e.dial("udp", destination(id))
		if err != nil {
			return
		}
		if !e.track(remote) {
			return
		}
		defer e.untrack(remote)
		relayUDP(local, sent, remote, f)
	}()
	return true
}

//export dnsbunker_full_start
func dnsbunker_full_start(token C.longlong, mtu C.int, fd C.int, guarded C.int, intercept C.int) C.int {
	tun := int(fd)
	if tun < 0 {
		return 0
	}
	if _, exists := engines.Load(int64(token)); exists || mtu < 1280 || mtu > maxMTU {
		syscall.Close(tun)
		return 0
	}
	ctx, cancel := context.WithCancel(context.Background())
	e := &fullEngine{token: int64(token), ctx: ctx, cancel: cancel, slots: newSlots(maxConnections, maxFlows), dnsSlots: make(chan struct{}, 256), queries: make(chan struct{}, 256), connections: make(map[net.Conn]struct{}), guarded: guarded != 0, intercept: intercept != 0}
	child, err := fdbased.New(&fdbased.Options{FDs: []int{tun}, MTU: uint32(mtu), RXChecksumOffload: true, ProcessorsPerChannel: 1, ClosedFunc: func(tcpip.Error) {
		if ctx.Err() == nil {
			C.bridge_closed(token)
		}
	}})
	if err != nil {
		cancel()
		syscall.Close(tun)
		return 0
	}
	e.link = newTunLink(child, tun)
	e.stack = stack.New(stack.Options{NetworkProtocols: []stack.NetworkProtocolFactory{ipv4.NewProtocol, ipv6.NewProtocol}, TransportProtocols: []stack.TransportProtocolFactory{tcp.NewProtocol, udp.NewProtocol, icmp.NewProtocol4, icmp.NewProtocol6}})
	sack := tcpip.TCPSACKEnabled(true)
	e.stack.SetTransportProtocolOption(tcp.ProtocolNumber, &sack)
	timeWait := tcpip.TCPTimeWaitTimeoutOption(0)
	e.stack.SetTransportProtocolOption(tcp.ProtocolNumber, &timeWait)
	receive := tcpip.TCPReceiveBufferSizeRangeOption{Min: 4096, Default: 65536, Max: 524288}
	send := tcpip.TCPSendBufferSizeRangeOption{Min: 4096, Default: 65536, Max: 524288}
	e.stack.SetTransportProtocolOption(tcp.ProtocolNumber, &receive)
	e.stack.SetTransportProtocolOption(tcp.ProtocolNumber, &send)
	e.stack.SetTransportProtocolHandler(tcp.ProtocolNumber, tcp.NewForwarder(e.stack, 65536, 512, e.tcp).HandlePacket)
	e.stack.SetTransportProtocolHandler(udp.ProtocolNumber, udp.NewForwarder(e.stack, e.udp).HandlePacket)
	if err := e.stack.CreateNIC(1, e.link); err != nil {
		cancel()
		e.link.Close()
		e.link.closeFD()
		e.stack.Destroy()
		return 0
	}
	e.stack.SetPromiscuousMode(1, true)
	e.stack.SetSpoofing(1, true)
	e.stack.SetRouteTable([]tcpip.Route{{Destination: header.IPv4EmptySubnet, NIC: 1}, {Destination: header.IPv6EmptySubnet, NIC: 1}})
	engines.Store(int64(token), e)
	return 1
}

//export dnsbunker_full_stop
func dnsbunker_full_stop(token C.longlong) {
	value, ok := engines.LoadAndDelete(int64(token))
	if !ok {
		return
	}
	e := value.(*fullEngine)
	e.cancel()
	e.mu.Lock()
	e.closed = true
	for c := range e.connections {
		c.Close()
	}
	e.connections = make(map[net.Conn]struct{})
	e.mu.Unlock()
	e.link.detach()
	e.stack.RemoveNIC(1)
	e.link.closeFD()
	e.stack.Close()
	go e.stack.Wait()
	time.AfterFunc(time.Second, func() {
		for _, endpoint := range e.stack.RegisteredEndpoints() {
			endpoint.Abort()
		}
	})
}
