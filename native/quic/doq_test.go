package main

import (
	"context"
	"crypto/tls"
	"io"
	"net"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/qlog"
)

func startPickyServer(t *testing.T, certificate tls.Certificate) (int, *atomic.Int64) {
	var ignored atomic.Int64
	udp, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { udp.Close() })
	listener, err := quic.Listen(udp, &tls.Config{Certificates: []tls.Certificate{certificate}, NextProtos: []string{"doq"}}, &quic.Config{MaxIncomingStreams: 1000})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	answer := func(stream *quic.Stream) {
		question := make([]byte, 2048)
		n, err := stream.Read(question)
		if err != io.EOF {
			ignored.Add(1)
			return
		}
		stream.Write(question[:n])
		stream.Close()
	}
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
					go answer(stream)
				}
			}()
		}
	}()
	return udp.LocalAddr().(*net.UDPAddr).Port, &ignored
}

func TestQuestionsAreRepeatedWhenTheirEndTravelsAlone(t *testing.T) {
	certificate := localCertificate(t)
	port, ignored := startPickyServer(t, certificate)
	c := localClient(t, port, certificate, verifyService)
	questions := 0
	for end := time.Now().Add(10 * time.Second); ignored.Load() < 10 && time.Now().Before(end) && !t.Failed(); questions += 40 {
		var wg sync.WaitGroup
		for range 40 {
			wg.Go(func() {
				if err := ask(c, 0); err != nil {
					t.Error(err)
				}
			})
		}
		wg.Wait()
	}
	t.Logf("%d questions, %d ends travelled alone", questions, ignored.Load())
	c.doq.ends.mu.Lock()
	defer c.doq.ends.mu.Unlock()
	if left := len(c.doq.ends.watched); left != 0 {
		t.Errorf("%d streams are still watched", left)
	}
}

func TestOnlyAnEndWithoutDataCounts(t *testing.T) {
	ends := &loneEnds{watched: make(map[quic.StreamID]func())}
	found := make(chan quic.StreamID, 8)
	for _, id := range []quic.StreamID{0, 4, 8} {
		ends.watch(id, func() { found <- id })
	}
	ends.forget(8)
	packet := func(frames ...*qlog.StreamFrame) {
		event := qlog.PacketSent{Frames: []qlog.Frame{{Frame: &qlog.PingFrame{}}}}
		for _, frame := range frames {
			event.Frames = append(event.Frames, qlog.Frame{Frame: frame})
		}
		ends.RecordEvent(event)
	}
	packet(&qlog.StreamFrame{StreamID: 0, Length: 30, Fin: true}, &qlog.StreamFrame{StreamID: 4, Length: 30})
	ends.RecordEvent(qlog.PacketReceived{Frames: []qlog.Frame{{Frame: &qlog.StreamFrame{StreamID: 0, Fin: true}}}})
	packet(&qlog.StreamFrame{StreamID: 8, Offset: 30, Fin: true}, &qlog.StreamFrame{StreamID: 12, Offset: 30, Fin: true})
	time.Sleep(20 * time.Millisecond)
	if len(found) != 0 {
		t.Fatalf("stream %d was given up without need", <-found)
	}
	packet(&qlog.StreamFrame{StreamID: 4, Offset: 30, Fin: true})
	select {
	case id := <-found:
		if id != 4 {
			t.Fatalf("stream %d was given up instead of 4", id)
		}
	case <-time.After(3 * time.Second):
		t.Fatal("an end without data was not noticed")
	}
}
