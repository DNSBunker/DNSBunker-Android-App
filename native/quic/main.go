package main

/*
#include "bridge.h"
*/
import "C"

import (
	"bytes"
	"context"
	"crypto/tls"
	"crypto/x509"
	"encoding/binary"
	"errors"
	"io"
	"mime"
	"net"
	"net/http"
	"os"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
	"unsafe"

	"dnsbunker.local/quicbridge/wire"
	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
)

type client struct {
	transport         *quic.Transport
	udp               net.PacketConn
	address           net.IP
	tls               *tls.Config
	doqMu             sync.Mutex
	doq               *quic.Conn
	h3                *http3.Transport
	ctx               context.Context
	cancel            context.CancelFunc
	handshakeEnd      [2]atomic.Int64
	handshakeDuration [2]atomic.Int64
	port              int
	path              string
}

var registry sync.Map
var next atomic.Int64

func main() {}

const serviceHost = "dnsbunker.org"

func verifyService(state tls.ConnectionState) error {
	if len(state.PeerCertificates) == 0 {
		return errors.New("certificate missing")
	}
	return state.PeerCertificates[0].VerifyHostname(serviceHost)
}

func publicAddress(ip net.IP) bool {
	if ip == nil || !ip.IsGlobalUnicast() || ip.IsPrivate() {
		return false
	}
	for _, block := range []string{"100.64.0.0/10", "198.18.0.0/15", "192.0.0.0/24", "192.0.2.0/24", "2001:db8::/32", "64:ff9b::/96"} {
		_, network, _ := net.ParseCIDR(block)
		if network.Contains(ip) {
			return false
		}
	}
	return true
}

func config() *quic.Config {
	return &quic.Config{HandshakeIdleTimeout: 2 * time.Second, MaxIdleTimeout: 45 * time.Second, MaxIncomingStreams: -1, MaxIncomingUniStreams: 16, InitialPacketSize: 1200, DisablePathMTUDiscovery: true, InitialStreamReceiveWindow: 65536, MaxStreamReceiveWindow: 131072, InitialConnectionReceiveWindow: 524288, MaxConnectionReceiveWindow: 2097152}
}

//export dnsbunker_create
func dnsbunker_create(fd C.int, ipText *C.char, peerText *C.char, rootsText *C.char) C.longlong {
	return create(fd, C.GoString(ipText), C.GoString(peerText), C.GoString(rootsText), 0, "/dns-query", true)
}

//export dnsbunker_create_custom
func dnsbunker_create_custom(fd C.int, ipText *C.char, peerText *C.char, rootsText *C.char, port C.int, pathText *C.char) C.longlong {
	return create(fd, C.GoString(ipText), C.GoString(peerText), C.GoString(rootsText), int(port), C.GoString(pathText), false)
}

func validHost(host string) bool {
	if len(host) == 0 || len(host) > 253 {
		return false
	}
	for _, label := range strings.Split(host, ".") {
		if len(label) == 0 || len(label) > 63 || label[0] == '-' || label[len(label)-1] == '-' {
			return false
		}
		for _, r := range label {
			if !(r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9' || r == '-') {
				return false
			}
		}
	}
	return true
}

func validPath(path string) bool {
	if len(path) == 0 || len(path) > 256 || path[0] != '/' {
		return false
	}
	for _, r := range path {
		if r <= ' ' || r == 0x7f || r == '#' || r == '?' {
			return false
		}
	}
	return true
}

func usableCustomAddress(ip net.IP) bool {
	return ip != nil && !ip.IsLoopback() && !ip.IsUnspecified() && !ip.IsMulticast() && !ip.IsLinkLocalMulticast() && !ip.IsInterfaceLocalMulticast()
}

func create(fd C.int, ipValue string, peer string, rootsValue string, port int, path string, service bool) C.longlong {
	file := os.NewFile(uintptr(fd), "protected-dns-udp")
	if file == nil {
		return 0
	}
	defer file.Close()
	ip := net.ParseIP(ipValue)
	if literal := net.ParseIP(peer); literal != nil {
		if !literal.Equal(ip) {
			return 0
		}
		peer = ip.String()
	}
	if service {
		if !publicAddress(ip) || (peer != serviceHost && peer != ip.String()) {
			return 0
		}
	} else if !usableCustomAddress(ip) || (peer != ip.String() && !validHost(peer)) {
		return 0
	}
	if port < 0 || port > 65535 || !validPath(path) {
		return 0
	}
	roots := x509.NewCertPool()
	if !roots.AppendCertsFromPEM([]byte(rootsValue)) {
		return 0
	}
	udp, err := net.FilePacketConn(file)
	if err != nil {
		return 0
	}
	ctx, cancel := context.WithCancel(context.Background())
	tlsConfig := &tls.Config{RootCAs: roots, ServerName: peer, MinVersion: tls.VersionTLS13}
	if service {
		tlsConfig.VerifyConnection = verifyService
	}
	c := &client{udp: udp, address: ip, ctx: ctx, cancel: cancel, tls: tlsConfig, port: port, path: path}
	c.transport = &quic.Transport{Conn: udp}
	c.h3 = &http3.Transport{TLSClientConfig: c.tls.Clone(), QUICConfig: config(), DisableCompression: true, MaxResponseHeaderBytes: 16384,
		Dial: func(ctx context.Context, _ string, t *tls.Config, q *quic.Config) (*quic.Conn, error) {
			start := time.Now()
			conn, err := c.transport.Dial(ctx, &net.UDPAddr{IP: c.address, Port: c.portFor(1)}, t, q)
			if err == nil {
				c.handshakeDuration[1].Store(time.Since(start).Milliseconds())
				c.handshakeEnd[1].Store(time.Now().UnixNano())
			}
			return conn, err
		}}
	id := next.Add(1)
	registry.Store(id, c)
	return C.longlong(id)
}

func (c *client) portFor(kind int) int {
	if c.port > 0 {
		return c.port
	}
	if kind == 1 {
		return 443
	}
	return 853
}

func (c *client) connection(ctx context.Context) (*quic.Conn, error) {
	c.doqMu.Lock()
	defer c.doqMu.Unlock()
	if c.doq != nil && c.doq.Context().Err() == nil {
		return c.doq, nil
	}
	t := c.tls.Clone()
	t.NextProtos = []string{"doq"}
	start := time.Now()
	conn, err := c.transport.Dial(ctx, &net.UDPAddr{IP: c.address, Port: c.portFor(0)}, t, config())
	if err != nil {
		return nil, err
	}
	c.handshakeDuration[0].Store(time.Since(start).Milliseconds())
	c.handshakeEnd[0].Store(time.Now().UnixNano())
	c.doq = conn
	return conn, nil
}
func exchangeDoq(ctx context.Context, conn *quic.Conn, query []byte) ([]byte, error) {
	if len(query) < 12 || len(query) > 65535 {
		return nil, errors.New("size")
	}
	stream, err := conn.OpenStreamSync(ctx)
	if err != nil {
		return nil, err
	}
	defer stream.CancelRead(0x3)
	deadline, _ := ctx.Deadline()
	stream.SetDeadline(deadline)
	return wire.Exchange(stream, query)
}
func (c *client) query(ctx context.Context, kind int, q []byte) ([]byte, error) {
	if kind == 0 {
		conn, err := c.connection(ctx)
		if err != nil {
			return nil, err
		}
		return exchangeDoq(ctx, conn, q)
	}
	if kind != 1 {
		return nil, errors.New("protocol")
	}
	host := c.tls.ServerName
	if net.ParseIP(host) != nil && c.address.To4() == nil {
		host = "[" + host + "]"
	}
	if port := c.portFor(1); port != 443 {
		host = host + ":" + strconv.Itoa(port)
	}
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, "https://"+host+c.path, bytes.NewReader(q))
	if err != nil {
		return nil, err
	}
	request.Header.Set("Content-Type", "application/dns-message")
	request.Header.Set("Accept", "application/dns-message")
	request.Header.Set("User-Agent", "DNSBunker")
	response, err := c.h3.RoundTrip(request)
	if err != nil {
		return nil, err
	}
	defer response.Body.Close()
	typ, _, err := mime.ParseMediaType(response.Header.Get("Content-Type"))
	if err != nil || typ != "application/dns-message" || response.StatusCode != 200 || response.ProtoMajor != 3 {
		return nil, errors.New("HTTP3 response")
	}
	b, err := io.ReadAll(io.LimitReader(response.Body, 65536))
	if err != nil {
		return nil, err
	}
	if len(b) < 12 || len(b) > 65535 {
		return nil, errors.New("DNS body limit")
	}
	return b, nil
}

//export dnsbunker_query
func dnsbunker_query(id C.longlong, kind C.int, data unsafe.Pointer, length C.int, output unsafe.Pointer, timeout C.int) C.int {
	value, ok := registry.Load(int64(id))
	if !ok || length < 12 || length > 65535 {
		return -1
	}
	if kind < 0 || kind > 1 {
		return -1
	}
	start := time.Now()
	c := value.(*client)
	duration := time.Duration(timeout) * time.Millisecond
	if duration < 100*time.Millisecond || duration > 8*time.Second {
		return -1
	}
	ctx, cancel := context.WithTimeout(c.ctx, duration)
	defer cancel()
	q := C.GoBytes(data, length)
	answer, err := c.query(ctx, int(kind), q)
	if err != nil {
		var invalid x509.CertificateInvalidError
		if errors.As(err, &invalid) && invalid.Reason == x509.Expired {
			return -5
		}
		var cert *tls.CertificateVerificationError
		if errors.As(err, &cert) || strings.Contains(err.Error(), "certificate") {
			return -3
		}
		if errors.Is(err, context.DeadlineExceeded) {
			return -2
		}
		return -4
	}
	if len(answer) > 65535 {
		return -1
	}
	out := unsafe.Slice((*byte)(output), 65552)
	out[0] = 0
	setup := int64(0)
	if c.handshakeEnd[int(kind)].Load() >= start.UnixNano() {
		out[0] = 1
		setup = c.handshakeDuration[int(kind)].Load()
	}
	binary.BigEndian.PutUint64(out[1:9], uint64(setup))
	binary.BigEndian.PutUint64(out[9:17], uint64(time.Since(start).Milliseconds()))
	copy(out[17:], answer)
	return C.int(len(answer) + 17)
}

//export dnsbunker_close
func dnsbunker_close(id C.longlong) {
	value, ok := registry.LoadAndDelete(int64(id))
	if !ok {
		return
	}
	c := value.(*client)
	c.cancel()
	c.h3.Close()
	c.doqMu.Lock()
	if c.doq != nil {
		c.doq.CloseWithError(0, "")
	}
	c.doqMu.Unlock()
	c.transport.Close()
	c.udp.Close()
}
