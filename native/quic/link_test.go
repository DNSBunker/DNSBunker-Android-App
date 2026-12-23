package main

import (
	"sync"
	"sync/atomic"
	"syscall"
	"testing"
	"time"

	"gvisor.dev/gvisor/pkg/buffer"
	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/header"
	"gvisor.dev/gvisor/pkg/tcpip/link/fdbased"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
)

func packet(b []byte) *stack.PacketBuffer {
	return stack.NewPacketBuffer(stack.PacketBufferOptions{Payload: buffer.MakeWithData(b)})
}

func ipv4(protocol byte, size int) []byte {
	b := make([]byte, size)
	b[0] = 0x45
	b[9] = protocol
	return b
}

func ipv6(next byte, first byte, size int) []byte {
	b := make([]byte, size)
	b[0] = 0x60
	b[6] = next
	if size > 40 {
		b[40] = first
	}
	return b
}

func TestDropInboundKeepsPingLocalAnswersAway(t *testing.T) {
	cases := []struct {
		name     string
		protocol tcpip.NetworkProtocolNumber
		data     []byte
		drop     bool
	}{
		{"ipv4 icmp", header.IPv4ProtocolNumber, ipv4(1, 28), true},
		{"ipv4 tcp", header.IPv4ProtocolNumber, ipv4(6, 40), false},
		{"ipv4 udp", header.IPv4ProtocolNumber, ipv4(17, 28), false},
		{"ipv4 short", header.IPv4ProtocolNumber, ipv4(6, 19), true},
		{"ipv6 echo", header.IPv6ProtocolNumber, ipv6(58, 128, 48), true},
		{"ipv6 icmp error", header.IPv6ProtocolNumber, ipv6(58, 1, 48), false},
		{"ipv6 tcp", header.IPv6ProtocolNumber, ipv6(6, 0, 60), false},
		{"ipv6 header only", header.IPv6ProtocolNumber, ipv6(59, 0, 40), false},
		{"ipv6 short", header.IPv6ProtocolNumber, ipv6(6, 0, 39), true},
		{"other", tcpip.NetworkProtocolNumber(0x0806), ipv4(6, 40), true},
	}
	for _, c := range cases {
		pkt := packet(c.data)
		if got := dropInbound(c.protocol, pkt); got != c.drop {
			t.Errorf("%s: drop=%v, want %v", c.name, got, c.drop)
		}
		pkt.DecRef()
	}
}

type countingLink struct {
	stack.LinkEndpoint
	writes int
	full   bool
}

func (c *countingLink) WritePackets(pkts stack.PacketBufferList) (int, tcpip.Error) {
	c.writes++
	if c.full {
		return 0, &tcpip.ErrWouldBlock{}
	}
	return pkts.Len(), nil
}

func TestFullQueueDropsPacketsInsteadOfWaiting(t *testing.T) {
	child := &countingLink{full: true}
	l := newTunLink(child, -1)
	var list stack.PacketBufferList
	list.PushBack(packet(ipv4(17, 40)))
	defer list.DecRef()
	_, err := l.WritePackets(list)
	if _, dropped := err.(*tcpip.ErrNoBufferSpace); !dropped {
		t.Fatalf("a full queue was reported as %v", err)
	}
	child.full = false
	if n, err := l.WritePackets(list); n != 1 || err != nil {
		t.Fatalf("the next packet was not sent: %d, %v", n, err)
	}
}

func TestTunLinkRefusesWritesAfterClose(t *testing.T) {
	child := &countingLink{}
	l := newTunLink(child, -1)
	var list stack.PacketBufferList
	pkt := packet(ipv4(6, 40))
	list.PushBack(pkt)
	if n, err := l.WritePackets(list); err != nil || n != 1 || child.writes != 1 {
		t.Fatalf("open link: n=%d err=%v writes=%d", n, err, child.writes)
	}
	l.closeFD()
	if _, err := l.WritePackets(list); err == nil || child.writes != 1 {
		t.Fatalf("closed link wrote: err=%v writes=%d", err, child.writes)
	}
	l.closeFD()
	list.DecRef()
}

type packetCounter struct{ seen atomic.Int64 }

func (c *packetCounter) DeliverNetworkPacket(tcpip.NetworkProtocolNumber, *stack.PacketBuffer) {
	c.seen.Add(1)
}

func (c *packetCounter) DeliverLinkPacket(tcpip.NetworkProtocolNumber, *stack.PacketBuffer) {}

func TestDetachEndsReadingDuringAFlood(t *testing.T) {
	pair, err := syscall.Socketpair(syscall.AF_UNIX, syscall.SOCK_DGRAM|syscall.SOCK_CLOEXEC, 0)
	must(t, err)
	defer syscall.Close(pair[1])
	child, err := fdbased.New(&fdbased.Options{FDs: []int{pair[0]}, MTU: 1500, ProcessorsPerChannel: 1})
	must(t, err)
	l := newTunLink(child, pair[0])
	received := &packetCounter{}
	l.Attach(received)
	var over atomic.Bool
	var flood sync.WaitGroup
	for range 4 {
		flood.Go(func() {
			for !over.Load() {
				syscall.Write(pair[1], ipv4(6, 40))
			}
		})
	}
	for received.seen.Load() < 1000 {
		time.Sleep(time.Millisecond)
	}
	ended := make(chan struct{})
	go func() {
		l.detach()
		close(ended)
	}()
	finished(t, ended)
	if _, err := syscall.Write(pair[1], ipv4(6, 40)); err == nil {
		t.Error("the tunnel is still open")
	}
	over.Store(true)
	flood.Wait()
	l.closeFD()
	l.detach()
}
