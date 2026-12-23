package main

import (
	"errors"
	"io"
	"net"
	"sync"
	"sync/atomic"
	"time"

	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
	"gvisor.dev/gvisor/pkg/waiter"
)

const tcpIdle = 2*time.Hour + 4*time.Minute
const halfClosedIdle = 5 * time.Minute
const udpIdle = 2 * time.Minute
const blockedIdle = 10 * time.Second
const dnsIdle = 100 * time.Millisecond

var buffers = sync.Pool{New: func() any { b := make([]byte, 65536); return &b }}

type activity struct {
	start time.Time
	last  atomic.Int64
}

func newActivity() *activity { return &activity{start: time.Now()} }

func (a *activity) touch() {
	elapsed := int64(time.Since(a.start))
	for {
		prev := a.last.Load()
		if elapsed <= prev || a.last.CompareAndSwap(prev, elapsed) {
			return
		}
	}
}

func (a *activity) quiet() time.Duration { return time.Since(a.start) - time.Duration(a.last.Load()) }

type watch struct {
	*activity
	mu    sync.Mutex
	limit time.Duration
	end   func()
	timer *time.Timer
	done  bool
}

func newWatch(a *activity, limit time.Duration, end func()) *watch {
	w := &watch{activity: a, limit: limit, end: end}
	w.mu.Lock()
	defer w.mu.Unlock()
	w.timer = time.AfterFunc(limit, w.check)
	return w
}

func (w *watch) check() {
	w.mu.Lock()
	defer w.mu.Unlock()
	if w.done {
		return
	}
	if left := w.limit - w.quiet(); left > 0 {
		w.timer.Reset(left)
		return
	}
	w.done = true
	w.end()
}

func (w *watch) shorten(limit time.Duration) {
	w.mu.Lock()
	defer w.mu.Unlock()
	if !w.done && limit < w.limit {
		w.limit = limit
		w.timer.Reset(limit - min(limit, w.quiet()))
	}
}

func (w *watch) stop() {
	w.mu.Lock()
	defer w.mu.Unlock()
	w.done = true
	w.timer.Stop()
}

type pending struct {
	mu    sync.Mutex
	open  int
	timer *time.Timer
}

func newPending(end func()) *pending { return &pending{timer: time.AfterFunc(dnsIdle, end)} }

func (p *pending) begin(limit int) bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.open == limit {
		return false
	}
	p.open++
	p.timer.Stop()
	return true
}

func (p *pending) end() {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.open--
	if p.open == 0 {
		p.timer.Reset(dnsIdle)
	}
}

func drain(src net.Conn, limit time.Duration) {
	buffer := make([]byte, 1)
	for {
		src.SetReadDeadline(time.Now().Add(limit))
		if _, err := src.Read(buffer); err != nil {
			return
		}
	}
}

func pump(dst io.Writer, src source, moved func()) error {
	for {
		buffer, n, err := src.next()
		if err != nil {
			return err
		}
		moved()
		_, err = dst.Write((*buffer)[:n])
		buffers.Put(buffer)
		if err != nil {
			return err
		}
	}
}

type halfCloser interface {
	io.Writer
	CloseWrite() error
}

func relayTCP(local *gonet.TCPConn, endpoint tcpip.Endpoint, queue *waiter.Queue, remote *net.TCPConn) {
	received, err := newSocketSource(remote)
	if err != nil {
		return
	}
	sent := newStackSource(endpoint, queue)
	defer sent.close()
	idle := newWatch(newActivity(), tcpIdle, func() { local.Close(); remote.Close() })
	defer idle.stop()
	half := func(dst halfCloser, src source) {
		if err := pump(dst, src, idle.touch); errors.Is(err, io.EOF) {
			dst.CloseWrite()
			idle.shorten(halfClosedIdle)
			return
		}
		remote.SetLinger(0)
		remote.Close()
		endpoint.Abort()
	}
	done := make(chan struct{})
	go func() {
		defer close(done)
		half(remote, sent)
	}()
	half(local, received)
	<-done
}

func relayUDP(local net.Conn, sent source, remote net.Conn, f *flow) {
	received, err := newSocketSource(remote)
	if err != nil {
		return
	}
	end := func() { local.Close(); remote.Close() }
	idle := newWatch(f.activity, udpIdle, end)
	defer idle.stop()
	done := make(chan struct{})
	go func() {
		defer close(done)
		defer end()
		pump(remote, sent, f.touch)
	}()
	pump(local, received, func() { f.answered.Store(true); f.touch() })
	end()
	<-done
}
