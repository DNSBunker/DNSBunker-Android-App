package main

import (
	"errors"
	"net"
	"sync/atomic"
	"time"
)

const tcpIdle = 30 * time.Minute
const udpIdle = 2 * time.Minute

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

func (a *activity) deadline(limit time.Duration) time.Time {
	return a.start.Add(time.Duration(a.last.Load()) + limit)
}

func pump(dst, src net.Conn, a *activity, limit time.Duration, buffer []byte, writeTimeout time.Duration) error {
	var readSet, writeSet time.Time
	for {
		if now := time.Now(); now.Sub(readSet) > limit/8 {
			src.SetReadDeadline(now.Add(limit))
			readSet = now
		}
		n, err := src.Read(buffer)
		if n > 0 {
			a.touch()
			if now := time.Now(); now.Sub(writeSet) > writeTimeout/2 {
				dst.SetWriteDeadline(now.Add(writeTimeout))
				writeSet = now
			}
			if _, werr := dst.Write(buffer[:n]); werr != nil {
				return werr
			}
		}
		if err != nil {
			var timeout net.Error
			if errors.As(err, &timeout) && timeout.Timeout() {
				deadline := a.deadline(limit)
				if !time.Now().Before(deadline) {
					return err
				}
				src.SetReadDeadline(deadline)
				readSet = time.Now()
				continue
			}
			return err
		}
	}
}
