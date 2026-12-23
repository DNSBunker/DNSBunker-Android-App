package main

import (
	"sync"
	"syscall"

	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/header"
	"gvisor.dev/gvisor/pkg/tcpip/link/nested"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
)

type tunLink struct {
	nested.Endpoint
	mu     sync.RWMutex
	fd     int
	closed bool
}

func newTunLink(child stack.LinkEndpoint, fd int) *tunLink {
	l := &tunLink{fd: fd}
	l.Endpoint.Init(child, l)
	return l
}

func (l *tunLink) DeliverNetworkPacket(protocol tcpip.NetworkProtocolNumber, pkt *stack.PacketBuffer) {
	if dropInbound(protocol, pkt) {
		return
	}
	l.Endpoint.DeliverNetworkPacket(protocol, pkt)
}

func (l *tunLink) WritePackets(pkts stack.PacketBufferList) (int, tcpip.Error) {
	l.mu.RLock()
	defer l.mu.RUnlock()
	if l.closed {
		return 0, &tcpip.ErrClosedForSend{}
	}
	n, err := l.Endpoint.WritePackets(pkts)
	if _, full := err.(*tcpip.ErrWouldBlock); full {
		return n, &tcpip.ErrNoBufferSpace{}
	}
	return n, err
}

func (l *tunLink) detach() {
	l.mu.Lock()
	if !l.closed {
		if null, err := syscall.Open("/dev/null", syscall.O_RDWR|syscall.O_CLOEXEC, 0); err == nil {
			syscall.Dup3(null, l.fd, syscall.O_CLOEXEC)
			syscall.Close(null)
		}
	}
	l.mu.Unlock()
	l.Attach(nil)
}

func (l *tunLink) closeFD() {
	l.mu.Lock()
	defer l.mu.Unlock()
	if !l.closed {
		l.closed = true
		syscall.Close(l.fd)
	}
}

func dropInbound(protocol tcpip.NetworkProtocolNumber, pkt *stack.PacketBuffer) bool {
	size := pkt.Data().Size()
	switch protocol {
	case header.IPv4ProtocolNumber:
		if size < header.IPv4MinimumSize {
			return true
		}
		b, ok := pkt.Data().PullUp(10)
		return !ok || b[9] == 1
	case header.IPv6ProtocolNumber:
		if size < header.IPv6MinimumSize {
			return true
		}
		n := min(size, header.IPv6MinimumSize+1)
		b, ok := pkt.Data().PullUp(n)
		return !ok || (b[6] == 58 && n > header.IPv6MinimumSize && b[header.IPv6MinimumSize] >= 128)
	}
	return true
}
