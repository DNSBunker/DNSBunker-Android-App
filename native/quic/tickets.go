package main

import (
	"crypto/tls"
	"sync"
)

const maxTickets = 4

type tickets struct {
	mu    sync.Mutex
	saved []*tls.ClientSessionState
}

func (t *tickets) Get(string) (*tls.ClientSessionState, bool) {
	t.mu.Lock()
	defer t.mu.Unlock()
	last := len(t.saved) - 1
	if last < 0 {
		return nil, false
	}
	session := t.saved[last]
	t.saved[last] = nil
	t.saved = t.saved[:last]
	return session, true
}

func (t *tickets) Put(_ string, session *tls.ClientSessionState) {
	t.mu.Lock()
	defer t.mu.Unlock()
	if session == nil {
		t.saved = nil
		return
	}
	if len(t.saved) == maxTickets {
		copy(t.saved, t.saved[1:])
		t.saved = t.saved[:maxTickets-1]
	}
	t.saved = append(t.saved, session)
}

func resumable(config *tls.Config, protocol string) *tls.Config {
	config = config.Clone()
	config.NextProtos = []string{protocol}
	config.ClientSessionCache = &tickets{}
	return config
}
