package main

import (
	"bytes"
	"crypto/rand"
	"errors"
	"io"
	"net"
	"syscall"
	"testing"
	"time"

	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
	"gvisor.dev/gvisor/pkg/tcpip/header"
	"gvisor.dev/gvisor/pkg/tcpip/link/loopback"
	ip4 "gvisor.dev/gvisor/pkg/tcpip/network/ipv4"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
	"gvisor.dev/gvisor/pkg/tcpip/transport/tcp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/udp"
	"gvisor.dev/gvisor/pkg/waiter"
)

func must(t *testing.T, err error) {
	t.Helper()
	if err != nil {
		t.Fatal(err)
	}
}

func done(t *testing.T, err tcpip.Error) {
	t.Helper()
	if err != nil {
		t.Fatal(err)
	}
}

func socketPair(t *testing.T) (*net.TCPConn, *net.TCPConn) {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	must(t, err)
	defer l.Close()
	near, err := net.Dial("tcp", l.Addr().String())
	must(t, err)
	far, err := l.Accept()
	must(t, err)
	t.Cleanup(func() { near.Close(); far.Close() })
	return near.(*net.TCPConn), far.(*net.TCPConn)
}

func localStack(t *testing.T) *stack.Stack {
	s := stack.New(stack.Options{NetworkProtocols: []stack.NetworkProtocolFactory{ip4.NewProtocol},
		TransportProtocols: []stack.TransportProtocolFactory{tcp.NewProtocol, udp.NewProtocol}})
	done(t, s.CreateNIC(1, loopback.New()))
	done(t, s.AddProtocolAddress(1, tcpip.ProtocolAddress{Protocol: ip4.ProtocolNumber, AddressWithPrefix: at(0).Addr.WithPrefix()}, stack.AddressProperties{}))
	s.SetRouteTable([]tcpip.Route{{Destination: header.IPv4EmptySubnet, NIC: 1}})
	t.Cleanup(s.Close)
	return s
}

func at(port uint16) tcpip.FullAddress {
	return tcpip.FullAddress{NIC: 1, Addr: tcpip.AddrFrom4([4]byte{198, 18, 0, 2}), Port: port}
}

func appConnection(t *testing.T) (*gonet.TCPConn, tcpip.Endpoint, *waiter.Queue) {
	s := localStack(t)
	var listening waiter.Queue
	entry, ready := waiter.NewChannelEntry(waiter.ReadableEvents)
	listening.EventRegister(&entry)
	l, err := s.NewEndpoint(tcp.ProtocolNumber, ip4.ProtocolNumber, &listening)
	done(t, err)
	done(t, l.Bind(at(80)))
	done(t, l.Listen(1))
	app, dialError := gonet.DialTCP(s, at(80), ip4.ProtocolNumber)
	must(t, dialError)
	t.Cleanup(func() { app.Close() })
	<-ready
	endpoint, queue, err := l.Accept(nil)
	done(t, err)
	return app, endpoint, queue
}

func TestSocketSourceDeliversDataThenTheEnd(t *testing.T) {
	near, far := socketPair(t)
	src, err := newSocketSource(near)
	must(t, err)
	go func() {
		time.Sleep(20 * time.Millisecond)
		far.Write([]byte("payload"))
		time.Sleep(20 * time.Millisecond)
		far.Close()
	}()
	buffer, n, err := src.next()
	if err != nil || string((*buffer)[:n]) != "payload" {
		t.Fatalf("got %d bytes, %v", n, err)
	}
	buffers.Put(buffer)
	if buffer, _, err := src.next(); buffer != nil || err != io.EOF {
		t.Fatalf("the end was reported as %v", err)
	}
}

func TestSocketSourceEndsWhenItIsClosed(t *testing.T) {
	near, _ := socketPair(t)
	src, err := newSocketSource(near)
	must(t, err)
	time.AfterFunc(20*time.Millisecond, func() { near.Close() })
	if _, _, err := src.next(); err == nil || errors.Is(err, io.EOF) {
		t.Fatalf("closing was reported as %v", err)
	}
	if _, err := newSocketSource(&net.TCPConn{}); err == nil {
		t.Fatal("a closed connection was accepted")
	}
}

type windowEndpoint struct {
	tcpip.Endpoint
	copied int
}

func (e *windowEndpoint) ModerateRecvBuf(copied int) {
	e.copied += copied
	e.Endpoint.ModerateRecvBuf(copied)
}

func TestReadingLetsTheReceiveWindowGrow(t *testing.T) {
	app, endpoint, queue := appConnection(t)
	defer endpoint.Close()
	watched := &windowEndpoint{Endpoint: endpoint}
	src := newStackSource(watched, queue)
	defer src.close()
	size := 1 << 20
	go func() {
		app.Write(make([]byte, size))
		app.CloseWrite()
	}()
	total := 0
	for {
		buffer, n, err := src.next()
		if err == io.EOF {
			break
		}
		must(t, err)
		buffers.Put(buffer)
		total += n
	}
	if total != size || watched.copied != size {
		t.Fatalf("read %d of %d bytes, %d counted for the window", total, size, watched.copied)
	}
}

func relayed4(t *testing.T) (*gonet.TCPConn, *net.TCPConn, chan struct{}) {
	app, endpoint, queue := appConnection(t)
	near, server := socketPair(t)
	ended := make(chan struct{})
	go func() {
		defer close(ended)
		local := gonet.NewTCPConn(queue, endpoint)
		defer local.Close()
		defer near.Close()
		relayTCP(local, endpoint, queue, near)
	}()
	return app, server, ended
}

func finished(t *testing.T, ended chan struct{}) {
	t.Helper()
	select {
	case <-ended:
	case <-time.After(5 * time.Second):
		t.Fatal("the connection was not given back")
	}
}

func TestConnectionsMayEndOneDirectionFirst(t *testing.T) {
	app, server, ended := relayed4(t)
	question, answer := make([]byte, 3<<20), make([]byte, 5<<20)
	rand.Read(question)
	rand.Read(answer)
	go func() {
		app.Write(question)
		app.CloseWrite()
	}()
	got, err := io.ReadAll(server)
	if err != nil || !bytes.Equal(got, question) {
		t.Fatalf("the server got %d bytes, %v", len(got), err)
	}
	go func() {
		server.Write(answer)
		server.Close()
	}()
	got, err = io.ReadAll(app)
	if err != nil || !bytes.Equal(got, answer) {
		t.Fatalf("the app got %d bytes, %v", len(got), err)
	}
	finished(t, ended)
}

func TestAppNoticesWhenTheServerBreaksOff(t *testing.T) {
	app, server, ended := relayed4(t)
	server.Write([]byte("half"))
	b := make([]byte, 4)
	_, err := io.ReadFull(app, b)
	must(t, err)
	server.SetLinger(0)
	server.Close()
	app.SetReadDeadline(time.Now().Add(5 * time.Second))
	if _, err := app.Read(b); err == nil || errors.Is(err, io.EOF) {
		t.Fatalf("a broken connection looked like %v", err)
	}
	finished(t, ended)
}

func TestServerNoticesWhenTheAppBreaksOff(t *testing.T) {
	app, server, ended := relayed4(t)
	server.Write(make([]byte, 1000))
	app.Write([]byte("half"))
	b := make([]byte, 4)
	_, err := io.ReadFull(server, b)
	must(t, err)
	time.Sleep(50 * time.Millisecond)
	app.Close()
	server.SetReadDeadline(time.Now().Add(5 * time.Second))
	if _, err := server.Read(b); !errors.Is(err, syscall.ECONNRESET) {
		t.Fatalf("a broken connection looked like %v", err)
	}
	finished(t, ended)
}

func TestDatagramsKeepTheirLimitsAndAnswersAreNoticed(t *testing.T) {
	s := localStack(t)
	here, there := at(1000), at(53)
	app, err := gonet.DialUDP(s, &here, &there, ip4.ProtocolNumber)
	must(t, err)
	defer app.Close()
	var queue waiter.Queue
	endpoint, stackError := s.NewEndpoint(udp.ProtocolNumber, ip4.ProtocolNumber, &queue)
	done(t, stackError)
	done(t, endpoint.Bind(there))
	done(t, endpoint.Connect(here))
	server, err := net.ListenPacket("udp", "127.0.0.1:0")
	must(t, err)
	defer server.Close()
	remote, err := net.Dial("udp", server.LocalAddr().String())
	must(t, err)
	f := &flow{activity: newActivity()}
	ended := make(chan struct{})
	local := gonet.NewUDPConn(&queue, endpoint)
	go func() {
		defer close(ended)
		relayUDP(local, newStackSource(endpoint, &queue), remote, f)
	}()
	b := make([]byte, 65536)
	var from net.Addr
	for _, size := range []int{1, 1200, 0, 1400, 30000} {
		data := make([]byte, size)
		rand.Read(data)
		_, err = app.Write(data)
		must(t, err)
		server.SetReadDeadline(time.Now().Add(5 * time.Second))
		n, sender, err := server.ReadFrom(b)
		if err != nil || !bytes.Equal(b[:n], data) {
			t.Fatalf("%d bytes arrived as %d, %v", size, n, err)
		}
		from = sender
	}
	if f.answered.Load() {
		t.Fatal("answered too early")
	}
	for _, size := range []int{1200, 0, 1, 30000} {
		data := make([]byte, size)
		rand.Read(data)
		_, err = server.WriteTo(data, from)
		must(t, err)
		app.SetReadDeadline(time.Now().Add(5 * time.Second))
		n, err := app.Read(b)
		if err != nil || !bytes.Equal(b[:n], data) {
			t.Fatalf("%d bytes came back as %d, %v", size, n, err)
		}
	}
	if !f.answered.Load() {
		t.Fatal("the answer was missed")
	}
	local.Close()
	finished(t, ended)
}
