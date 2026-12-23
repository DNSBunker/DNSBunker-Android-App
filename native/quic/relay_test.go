package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"math/big"
	"net"
	"testing"
	"testing/synctest"
	"time"
)

func TestFlowsEndOnceBothDirectionsAreQuiet(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		const limit = time.Minute
		start := time.Now()
		ended := make(chan time.Duration, 1)
		a := newActivity()
		w := newWatch(a, limit, func() { ended <- time.Since(start) })
		for range 10 {
			time.Sleep(limit * 9 / 10)
			a.touch()
		}
		if got, want := <-ended, 10*limit*9/10+limit; got != want {
			t.Fatalf("ended after %v instead of %v", got, want)
		}
		w.stop()
	})
}

func TestHalfClosedConnectionsEndSooner(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		start := time.Now()
		ended := make(chan time.Duration, 1)
		w := newWatch(newActivity(), tcpIdle, func() { ended <- time.Since(start) })
		time.Sleep(time.Minute)
		w.shorten(halfClosedIdle)
		w.shorten(tcpIdle)
		time.Sleep(time.Minute)
		w.touch()
		if got, want := <-ended, 2*time.Minute+halfClosedIdle; got != want {
			t.Fatalf("ended after %v instead of %v", got, want)
		}
		start = time.Now()
		w = newWatch(newActivity(), tcpIdle, func() { ended <- time.Since(start) })
		time.Sleep(time.Hour)
		w.shorten(halfClosedIdle)
		if got := <-ended; got != time.Hour {
			t.Fatalf("a quiet connection ended after %v", got)
		}
	})
}

func TestStoppedWatchStaysQuiet(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		w := newWatch(newActivity(), udpIdle, func() { t.Error("ended although it was stopped") })
		time.Sleep(udpIdle / 2)
		w.stop()
		w.shorten(time.Second)
		time.Sleep(2 * udpIdle)
	})
}

func TestQuestionsKeepTheirFlowUntilTheLastAnswer(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		start := time.Now()
		ended := make(chan time.Duration, 1)
		p := newPending(func() { ended <- time.Since(start) })
		if !p.begin(2) || !p.begin(2) || p.begin(2) {
			t.Fatal("the limit does not hold")
		}
		time.Sleep(10 * time.Second)
		p.end()
		time.Sleep(10 * time.Second)
		p.end()
		time.Sleep(dnsIdle / 2)
		if !p.begin(2) {
			t.Fatal("a later question was refused")
		}
		time.Sleep(time.Second)
		p.end()
		if got, want := <-ended, 21*time.Second+dnsIdle/2+dnsIdle; got != want {
			t.Fatalf("ended after %v instead of %v", got, want)
		}
		start = time.Now()
		newPending(func() { ended <- time.Since(start) })
		if got := <-ended; got != dnsIdle {
			t.Fatalf("a flow without a question ended after %v", got)
		}
	})
}

func TestDrainSwallowsAFlowUntilItIsQuiet(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		const limit = time.Second
		src, app := net.Pipe()
		defer src.Close()
		defer app.Close()
		start := time.Now()
		done := make(chan time.Duration, 1)
		go func() { drain(src, limit); done <- time.Since(start) }()
		for range 5 {
			time.Sleep(limit * 9 / 10)
			if _, err := app.Write([]byte("packet")); err != nil {
				t.Fatal(err)
			}
		}
		if got, want := <-done, 5*limit*9/10+limit; got != want {
			t.Fatalf("flow ended after %v instead of %v", got, want)
		}
	})
}

func TestPublicAddress(t *testing.T) {
	for _, ok := range []string{"185.250.250.61", "2a0a:51c1:a:ea::"} {
		if !publicAddress(net.ParseIP(ok)) {
			t.Fatalf("%s should be accepted", ok)
		}
	}
	for _, bad := range []string{"10.0.0.1", "192.168.1.1", "127.0.0.1", "100.64.0.1", "198.18.0.1", "fd77:db4b::1", "fe80::1", "64:ff9b::b9fa:fa3d", "2001:db8::1"} {
		if publicAddress(net.ParseIP(bad)) {
			t.Fatalf("%s should be rejected", bad)
		}
	}
	if publicAddress(nil) {
		t.Fatal("nil accepted")
	}
}

func testCertificate(t *testing.T, names []string, ips []net.IP) *x509.Certificate {
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	template := &x509.Certificate{SerialNumber: big.NewInt(1), DNSNames: names, IPAddresses: ips,
		NotBefore: time.Now().Add(-time.Hour), NotAfter: time.Now().Add(time.Hour)}
	der, err := x509.CreateCertificate(rand.Reader, template, template, &key.PublicKey, key)
	if err != nil {
		t.Fatal(err)
	}
	cert, err := x509.ParseCertificate(der)
	if err != nil {
		t.Fatal(err)
	}
	return cert
}

func TestVerifyServiceRequiresServiceName(t *testing.T) {
	attacker := testCertificate(t, nil, []net.IP{net.ParseIP("203.0.113.7")})
	if verifyService(tls.ConnectionState{PeerCertificates: []*x509.Certificate{attacker}}) == nil {
		t.Fatal("IP-only certificate accepted")
	}
	genuine := testCertificate(t, []string{"dnsbunker.org"}, []net.IP{net.ParseIP("185.250.250.61")})
	if err := verifyService(tls.ConnectionState{PeerCertificates: []*x509.Certificate{genuine}}); err != nil {
		t.Fatal(err)
	}
	if verifyService(tls.ConnectionState{}) == nil {
		t.Fatal("missing certificate accepted")
	}
}

func TestCustomServerValidation(t *testing.T) {
	for _, host := range []string{"dns.example", "a-b.example.org", "x"} {
		if !validHost(host) {
			t.Fatalf("%s rejected", host)
		}
	}
	for _, host := range []string{"", "-bad.example", "bad-.example", "a..b", "spa ce.example", "under_score.example"} {
		if validHost(host) {
			t.Fatalf("%q accepted", host)
		}
	}
	for _, path := range []string{"/dns-query", "/resolve/abc"} {
		if !validPath(path) {
			t.Fatalf("%s rejected", path)
		}
	}
	for _, path := range []string{"", "dns-query", "/a b", "/x?y", "/x\r\n"} {
		if validPath(path) {
			t.Fatalf("%q accepted", path)
		}
	}
	if !usableCustomAddress(net.ParseIP("192.168.1.2")) || usableCustomAddress(net.ParseIP("127.0.0.1")) || usableCustomAddress(net.ParseIP("::")) {
		t.Fatal("custom address rules")
	}
	c := &client{}
	if c.portFor(0) != 853 || c.portFor(1) != 443 {
		t.Fatal("default ports")
	}
	c.port = 8853
	if c.portFor(0) != 8853 || c.portFor(1) != 8853 {
		t.Fatal("custom port")
	}
}
