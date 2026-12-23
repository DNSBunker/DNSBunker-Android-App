package main

import (
	"context"
	"crypto/tls"
	"errors"
	"net"
	"sync"
	"sync/atomic"
	"time"

	"dnsbunker.local/quicbridge/wire"
	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/qlog"
	"github.com/quic-go/quic-go/qlogwriter"
)

const maxRepeats = 3

type loneEnds struct {
	mu      sync.Mutex
	watched map[quic.StreamID]func()
}

func (e *loneEnds) AddProducer() qlogwriter.Recorder { return e }
func (e *loneEnds) SupportsSchemas(string) bool      { return false }
func (e *loneEnds) Close() error                     { return nil }

func (e *loneEnds) RecordEvent(event qlogwriter.Event) {
	packet, ok := event.(qlog.PacketSent)
	if !ok {
		return
	}
	for _, frame := range packet.Frames {
		if end, ok := frame.Frame.(*qlog.StreamFrame); ok && end.Fin && end.Length == 0 {
			e.mu.Lock()
			found := e.watched[end.StreamID]
			e.mu.Unlock()
			if found != nil {
				go found()
			}
		}
	}
}

func (e *loneEnds) watch(id quic.StreamID, found func()) {
	e.mu.Lock()
	defer e.mu.Unlock()
	e.watched[id] = found
}

func (e *loneEnds) forget(id quic.StreamID) {
	e.mu.Lock()
	defer e.mu.Unlock()
	delete(e.watched, id)
}

type doqConn struct {
	*quic.Conn
	ends *loneEnds
}

func dialDoq(ctx context.Context, transport *quic.Transport, address net.Addr, tlsConfig *tls.Config) (*doqConn, error) {
	ends := &loneEnds{watched: make(map[quic.StreamID]func())}
	settings := config()
	settings.Tracer = func(context.Context, bool, quic.ConnectionID) qlogwriter.Trace { return ends }
	conn, err := transport.Dial(ctx, address, tlsConfig, settings)
	if err != nil {
		return nil, err
	}
	return &doqConn{Conn: conn, ends: ends}, nil
}

func (c *doqConn) exchange(ctx context.Context, query []byte) ([]byte, error) {
	if len(query) < 12 || len(query) > 65535 {
		return nil, errors.New("size")
	}
	for range maxRepeats {
		answer, repeat, err := c.ask(ctx, query, true)
		if !repeat {
			return answer, err
		}
	}
	answer, _, err := c.ask(ctx, query, false)
	return answer, err
}

func (c *doqConn) ask(ctx context.Context, query []byte, repeatable bool) ([]byte, bool, error) {
	stream, err := c.OpenStreamSync(ctx)
	if err != nil {
		return nil, false, err
	}
	defer stream.CancelRead(0x3)
	deadline, _ := ctx.Deadline()
	stream.SetDeadline(deadline)
	var endedAlone atomic.Bool
	if repeatable {
		c.ends.watch(stream.StreamID(), func() {
			endedAlone.Store(true)
			stream.SetReadDeadline(time.Now())
		})
		defer c.ends.forget(stream.StreamID())
	}
	answer, err := wire.Exchange(stream, query)
	return answer, err != nil && endedAlone.Load(), err
}
