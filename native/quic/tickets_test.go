package main

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"errors"
	"io"
	"math/big"
	"net"
	"net/http"
	"strings"
	"testing"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
)

func localCertificate(t *testing.T) tls.Certificate {
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	template := &x509.Certificate{SerialNumber: big.NewInt(1), DNSNames: []string{serviceHost}, IPAddresses: []net.IP{net.IPv4(127, 0, 0, 1)},
		NotBefore: time.Now().Add(-time.Hour), NotAfter: time.Now().Add(time.Hour)}
	der, err := x509.CreateCertificate(rand.Reader, template, template, &key.PublicKey, key)
	if err != nil {
		t.Fatal(err)
	}
	leaf, err := x509.ParseCertificate(der)
	if err != nil {
		t.Fatal(err)
	}
	return tls.Certificate{Certificate: [][]byte{der}, PrivateKey: key, Leaf: leaf}
}

func startServer(t *testing.T, kind int, certificate tls.Certificate) (int, <-chan bool) {
	resumed := make(chan bool, 16)
	config := &tls.Config{Certificates: []tls.Certificate{certificate}, NextProtos: []string{"doq"},
		VerifyConnection: func(state tls.ConnectionState) error {
			resumed <- state.DidResume
			return nil
		}}
	var ticketKey [32]byte
	rand.Read(ticketKey[:])
	config.SetSessionTicketKeys([][32]byte{ticketKey})
	udp, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { udp.Close() })
	port := udp.LocalAddr().(*net.UDPAddr).Port
	if kind == 1 {
		server := &http3.Server{TLSConfig: http3.ConfigureTLSConfig(config), Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			w.Header().Set("Content-Type", "application/dns-message")
			io.Copy(w, r.Body)
		})}
		go server.Serve(udp)
		t.Cleanup(func() { server.Close() })
		return port, resumed
	}
	listener, err := quic.Listen(udp, config, nil)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	go func() {
		for {
			conn, err := listener.Accept(context.Background())
			if err != nil {
				return
			}
			go func() {
				for {
					stream, err := conn.AcceptStream(context.Background())
					if err != nil {
						return
					}
					io.Copy(stream, stream)
					stream.Close()
				}
			}()
		}
	}()
	return port, resumed
}

func localClient(t *testing.T, port int, certificate tls.Certificate, verify func(tls.ConnectionState) error) *client {
	udp, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatal(err)
	}
	roots := x509.NewCertPool()
	roots.AddCert(certificate.Leaf)
	c := newClient(udp, net.IPv4(127, 0, 0, 1), &tls.Config{RootCAs: roots, ServerName: "127.0.0.1", MinVersion: tls.VersionTLS13, VerifyConnection: verify}, port, "/dns-query")
	t.Cleanup(c.close)
	return c
}

func ask(c *client, kind int) error {
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	query := append([]byte{0x12, 0x34}, make([]byte, 15)...)
	answer, err := c.query(ctx, kind, query)
	if err == nil && !bytes.Equal(answer, query) {
		return errors.New("unexpected answer")
	}
	return err
}

func disconnect(t *testing.T, c *client, kind int) {
	store := c.tls.ClientSessionCache.(*tickets)
	if kind == 1 {
		store = c.h3.TLSClientConfig.ClientSessionCache.(*tickets)
	}
	for deadline := time.Now().Add(3 * time.Second); ; time.Sleep(5 * time.Millisecond) {
		store.mu.Lock()
		ready := len(store.saved) > 0
		store.mu.Unlock()
		if ready {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("no session ticket received")
		}
	}
	if kind == 1 {
		c.h3.CloseIdleConnections()
	} else {
		c.doq.CloseWithError(0, "")
	}
}

func TestReconnectsResumeTheSession(t *testing.T) {
	for kind, name := range []string{"DoQ", "DoH3"} {
		t.Run(name, func(t *testing.T) {
			certificate := localCertificate(t)
			port, resumed := startServer(t, kind, certificate)
			c := localClient(t, port, certificate, verifyService)
			for round, want := range []bool{false, true, true} {
				if err := ask(c, kind); err != nil {
					t.Fatal(err)
				}
				if got := <-resumed; got != want {
					t.Fatalf("connection %d: resumed=%v, want %v", round+1, got, want)
				}
				disconnect(t, c, kind)
			}
			if len(resumed) != 0 {
				t.Fatal("more connections than expected")
			}
		})
	}
}

func TestResumedConnectionsAreStillVerified(t *testing.T) {
	for kind, name := range []string{"DoQ", "DoH3"} {
		t.Run(name, func(t *testing.T) {
			certificate := localCertificate(t)
			port, _ := startServer(t, kind, certificate)
			c := localClient(t, port, certificate, func(state tls.ConnectionState) error {
				if state.DidResume {
					return errors.New("certificate refused")
				}
				return verifyService(state)
			})
			if err := ask(c, kind); err != nil {
				t.Fatal(err)
			}
			disconnect(t, c, kind)
			if err := ask(c, kind); err == nil || !strings.Contains(err.Error(), "certificate refused") {
				t.Fatalf("resumed connection was not checked: %v", err)
			}
			if err := ask(c, kind); err != nil {
				t.Fatalf("no full handshake after a refused ticket: %v", err)
			}
		})
	}
}

func TestUnknownTicketFallsBackToFullHandshake(t *testing.T) {
	certificate := localCertificate(t)
	port, _ := startServer(t, 0, certificate)
	c := localClient(t, port, certificate, verifyService)
	if err := ask(c, 0); err != nil {
		t.Fatal(err)
	}
	disconnect(t, c, 0)
	restarted, resumed := startServer(t, 0, certificate)
	c.port = restarted
	if err := ask(c, 0); err != nil {
		t.Fatal(err)
	}
	if <-resumed {
		t.Fatal("server accepted a ticket it cannot know")
	}
}

func TestTicketsAreUsedOnceAndBounded(t *testing.T) {
	store := &tickets{}
	issued := make([]*tls.ClientSessionState, maxTickets+2)
	for i := range issued {
		issued[i] = &tls.ClientSessionState{}
		store.Put("", issued[i])
	}
	for i := len(issued) - 1; i >= 2; i-- {
		if got, ok := store.Get(""); !ok || got != issued[i] {
			t.Fatalf("ticket %d is not the newest unused one", i)
		}
	}
	if _, ok := store.Get(""); ok {
		t.Fatal("ticket handed out twice or kept beyond the limit")
	}
	store.Put("", issued[0])
	store.Put("", nil)
	if _, ok := store.Get(""); ok {
		t.Fatal("rejected tickets are still offered")
	}
}

func TestProtocolsKeepSeparateTickets(t *testing.T) {
	c := localClient(t, 1, localCertificate(t), nil)
	if c.tls.ClientSessionCache == c.h3.TLSClientConfig.ClientSessionCache {
		t.Fatal("DoQ and DoH/3 share session tickets")
	}
}
