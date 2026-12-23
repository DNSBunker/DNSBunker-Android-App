package main

import (
	"sync"
	"testing"
	"testing/synctest"
	"time"
)

type closer struct{ closed bool }

func (c *closer) Close() error { c.closed = true; return nil }

func openFlow(t *testing.T, s *slots) (*flow, *closer) {
	t.Helper()
	f, c := &flow{activity: newActivity()}, &closer{}
	if !s.acquire(f) {
		t.Fatal("no slot for a flow")
	}
	s.attach(f, c)
	return f, c
}

func TestQuietFlowMakesRoom(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		s := newSlots(4, 3)
		old, oldConn := openFlow(t, s)
		time.Sleep(quietUnanswered / 2)
		_, middleConn := openFlow(t, s)
		answered, answeredConn := openFlow(t, s)
		answered.answered.Store(true)
		if s.acquire(&flow{activity: newActivity()}) {
			t.Fatal("a flow in use had to make room")
		}
		time.Sleep(quietUnanswered / 2)
		openFlow(t, s)
		if !oldConn.closed || middleConn.closed || answeredConn.closed {
			t.Fatal("the longest quiet flow should go first")
		}
		s.release(old)
		if s.used != 3 || len(s.flows) != 3 {
			t.Fatalf("a flow gave its slot back twice: %d used, %d flows", s.used, len(s.flows))
		}
	})
}

func TestAnsweredFlowIsTheLastToGo(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		s := newSlots(3, 3)
		first, firstConn := openFlow(t, s)
		first.answered.Store(true)
		time.Sleep(quietAnswered)
		busy, busyConn := openFlow(t, s)
		busy.answered.Store(true)
		_, blockedConn := openFlow(t, s)
		time.Sleep(quietUnanswered)
		if !s.acquire(nil) || !blockedConn.closed || firstConn.closed {
			t.Fatal("a flow without an answer should go first")
		}
		if !s.acquire(nil) || !firstConn.closed || busyConn.closed {
			t.Fatal("an answered flow should go once it has been quiet for long")
		}
		time.Sleep(quietAnswered - quietUnanswered - time.Millisecond)
		if s.acquire(nil) {
			t.Fatal("a flow in use had to make room for a connection")
		}
		busy.touch()
		time.Sleep(quietAnswered - time.Millisecond)
		if s.acquire(nil) {
			t.Fatal("new data should count")
		}
		time.Sleep(time.Millisecond)
		if !s.acquire(nil) || !busyConn.closed {
			t.Fatal("the last quiet flow should make room")
		}
		for range 3 {
			s.release(nil)
		}
		if s.used != 0 {
			t.Fatalf("%d slots are lost", s.used)
		}
	})
}

func TestFlowsLeaveRoomForConnections(t *testing.T) {
	s := newSlots(maxConnections, maxFlows)
	for range maxFlows {
		openFlow(t, s)
	}
	if s.acquire(&flow{activity: newActivity()}) {
		t.Fatal("too many flows")
	}
	for range maxConnections - maxFlows {
		if !s.acquire(nil) {
			t.Fatal("no slot is left for a connection")
		}
	}
	if s.acquire(nil) {
		t.Fatal("too many connections")
	}
}

func TestFlowWithoutConnectionKeepsItsSlot(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		s := newSlots(1, 1)
		if !s.acquire(&flow{activity: newActivity()}) {
			t.Fatal("no slot")
		}
		time.Sleep(time.Hour)
		if s.acquire(nil) {
			t.Fatal("a flow that is still being set up had to make room")
		}
	})
}

func TestSlotsStayCorrectWhenUsedAtOnce(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		s := newSlots(16, 12)
		var wg sync.WaitGroup
		for worker := range 40 {
			wg.Go(func() {
				for round := range 200 {
					var f *flow
					if (worker+round)%3 > 0 {
						f = &flow{activity: newActivity()}
						f.answered.Store(round%2 == 0)
					}
					if s.acquire(f) {
						if f != nil {
							s.attach(f, &closer{})
						}
						time.Sleep(time.Duration(round%7) * time.Second)
						s.release(f)
					}
				}
			})
		}
		wg.Wait()
		if s.used != 0 || len(s.flows) != 0 {
			t.Fatalf("%d slots and %d flows are left", s.used, len(s.flows))
		}
	})
}
