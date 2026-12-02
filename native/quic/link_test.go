package main

import (
	"testing"

	"gvisor.dev/gvisor/pkg/buffer"
	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/header"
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
}

func (c *countingLink) WritePackets(pkts stack.PacketBufferList) (int, tcpip.Error) {
	c.writes++
	return pkts.Len(), nil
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
