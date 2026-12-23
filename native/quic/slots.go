package main

import (
	"io"
	"sync"
	"sync/atomic"
	"time"
)

const maxConnections = 512
const maxFlows = 384

const quietUnanswered = 500 * time.Millisecond
const quietAnswered = 5 * time.Second

type flow struct {
	*activity
	answered atomic.Bool
	conn     io.Closer
}

type slots struct {
	mu        sync.Mutex
	limit     int
	flowLimit int
	used      int
	flows     map[*flow]struct{}
}

func newSlots(limit, flowLimit int) *slots {
	return &slots{limit: limit, flowLimit: flowLimit, flows: make(map[*flow]struct{})}
}

func (s *slots) acquire(f *flow) bool {
	s.mu.Lock()
	var quiet *flow
	if s.used == s.limit || f != nil && len(s.flows) == s.flowLimit {
		if quiet = s.quietest(); quiet == nil {
			s.mu.Unlock()
			return false
		}
		delete(s.flows, quiet)
		s.used--
	}
	s.used++
	if f != nil {
		s.flows[f] = struct{}{}
	}
	s.mu.Unlock()
	if quiet != nil {
		quiet.conn.Close()
	}
	return true
}

func (s *slots) attach(f *flow, conn io.Closer) {
	s.mu.Lock()
	defer s.mu.Unlock()
	f.conn = conn
}

func (s *slots) release(f *flow) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if f != nil {
		if _, held := s.flows[f]; !held {
			return
		}
		delete(s.flows, f)
	}
	s.used--
}

func (s *slots) quietest() *flow {
	var found *flow
	var longest time.Duration
	for f := range s.flows {
		answered := f.answered.Load()
		limit := quietUnanswered
		if answered {
			limit = quietAnswered
		}
		quiet := f.quiet()
		if f.conn == nil || quiet < limit || found != nil && answered && !found.answered.Load() {
			continue
		}
		if found == nil || quiet > longest || !answered && found.answered.Load() {
			found, longest = f, quiet
		}
	}
	return found
}
