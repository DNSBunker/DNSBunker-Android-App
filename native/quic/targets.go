package main

import "net"

type target int

const (
	relayed target = iota
	answered
	refused
)

var virtualDNS4 = net.ParseIP("198.18.0.1")
var virtualDNS6 = net.ParseIP("fd77:db4b::1")

func classify(ip net.IP, port uint16, intercept bool) target {
	if ip.Equal(virtualDNS4) || ip.Equal(virtualDNS6) {
		if port == 53 {
			return answered
		}
		return refused
	}
	if ip.IsLoopback() || ip.IsUnspecified() {
		return refused
	}
	if intercept && port == 53 && !ip.IsPrivate() {
		if ip.IsLinkLocalUnicast() {
			return refused
		}
		return answered
	}
	return relayed
}
