package main

import (
	"errors"
	"io"
	"net"
	"syscall"

	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/waiter"
)

type source interface {
	next() (*[]byte, int, error)
}

type socketSource struct {
	raw    syscall.RawConn
	stream bool
	try    func(uintptr) bool
	buffer *[]byte
	n      int
	err    error
}

func newSocketSource(conn net.Conn) (*socketSource, error) {
	socket, ok := conn.(syscall.Conn)
	if !ok {
		return nil, errors.New("not a socket")
	}
	raw, err := socket.SyscallConn()
	if err != nil {
		return nil, err
	}
	_, stream := conn.(*net.TCPConn)
	s := &socketSource{raw: raw, stream: stream}
	s.try = s.read
	return s, nil
}

func (s *socketSource) read(fd uintptr) bool {
	s.buffer = buffers.Get().(*[]byte)
	for {
		s.n, s.err = syscall.Read(int(fd), *s.buffer)
		if s.err != syscall.EINTR {
			break
		}
	}
	if s.err == nil && s.n == 0 && s.stream {
		s.err = io.EOF
	}
	if s.err == nil {
		return true
	}
	buffers.Put(s.buffer)
	s.buffer = nil
	return s.err != syscall.EAGAIN
}

func (s *socketSource) next() (*[]byte, int, error) {
	if err := s.raw.Read(s.try); err != nil {
		return nil, 0, err
	}
	return s.buffer, s.n, s.err
}

type stackSource struct {
	endpoint tcpip.Endpoint
	queue    *waiter.Queue
	entry    waiter.Entry
	ready    chan struct{}
	writer   tcpip.SliceWriter
}

func newStackSource(endpoint tcpip.Endpoint, queue *waiter.Queue) *stackSource {
	s := &stackSource{endpoint: endpoint, queue: queue}
	s.entry, s.ready = waiter.NewChannelEntry(waiter.ReadableEvents | waiter.EventHUp | waiter.EventErr | waiter.EventRdHUp)
	queue.EventRegister(&s.entry)
	return s
}

func (s *stackSource) close() { s.queue.EventUnregister(&s.entry) }

func (s *stackSource) next() (*[]byte, int, error) {
	for {
		buffer := buffers.Get().(*[]byte)
		s.writer = *buffer
		result, err := s.endpoint.Read(&s.writer, tcpip.ReadOptions{})
		s.writer = nil
		if err == nil {
			s.endpoint.ModerateRecvBuf(result.Count)
			return buffer, result.Count, nil
		}
		buffers.Put(buffer)
		switch err.(type) {
		case *tcpip.ErrWouldBlock:
			<-s.ready
		case *tcpip.ErrClosedForReceive:
			return nil, 0, io.EOF
		default:
			return nil, 0, errors.New(err.String())
		}
	}
}
