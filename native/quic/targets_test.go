package main

import (
	"net"
	"testing"
)

func TestClassify(t *testing.T) {
	for _, c := range []struct {
		ip             string
		port           uint16
		normal, strict target
	}{
		{"198.18.0.1", 53, answered, answered},
		{"fd77:db4b::1", 53, answered, answered},
		{"198.18.0.1", 853, refused, refused},
		{"198.18.0.1", 443, refused, refused},
		{"fd77:db4b::1", 853, refused, refused},
		{"9.9.9.9", 53, relayed, answered},
		{"2620:fe::fe", 53, relayed, answered},
		{"100.64.0.1", 53, relayed, answered},
		{"192.168.1.1", 53, relayed, relayed},
		{"10.0.0.1", 53, relayed, relayed},
		{"fd00::1", 53, relayed, relayed},
		{"169.254.1.1", 53, relayed, refused},
		{"fe80::1", 53, relayed, refused},
		{"127.0.0.1", 53, refused, refused},
		{"127.0.0.1", 9050, refused, refused},
		{"::1", 80, refused, refused},
		{"0.0.0.0", 80, refused, refused},
		{"::", 80, refused, refused},
		{"9.9.9.9", 853, relayed, relayed},
		{"192.168.1.1", 443, relayed, relayed},
		{"2001:db8::1", 443, relayed, relayed},
	} {
		ip := net.ParseIP(c.ip)
		if v4 := ip.To4(); v4 != nil {
			ip = v4
		}
		if got := classify(ip, c.port, false); got != c.normal {
			t.Errorf("%s:%d normal: %d, want %d", c.ip, c.port, got, c.normal)
		}
		if got := classify(ip, c.port, true); got != c.strict {
			t.Errorf("%s:%d strict: %d, want %d", c.ip, c.port, got, c.strict)
		}
	}
}
