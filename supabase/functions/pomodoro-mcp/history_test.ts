import assert from 'node:assert/strict'
import { type Session, decodeSessions, sessionsInRange, summarize, validateRange } from './history.ts'

Deno.test('summary clips spans and counts overlapping focus time once', () => {
  const sessions: Session[] = [
    { mode: 'countdown', start: 0, end: 2000, seconds: 2, focusTag: '英语', segments: [{ start: 0, end: 2000 }] },
    { mode: 'stopwatch', start: 1500, end: 4000, seconds: 2, focusTag: '哲学', segments: [{ start: 1500, end: 4000 }] },
    { mode: 'countdown', start: 5000, end: 8000, seconds: 3, segments: [{ start: 5000, end: 8000 }] },
  ]
  assert.deepEqual(summarize(sessions, { start: 1000, end: 6000 }), {
    focusSeconds: 4,
    completedSessions: 3,
    countdownSessions: 2,
    stopwatchSessions: 1,
    focusByTag: [
      { tag: '哲学', focusSeconds: 2 },
      { tag: '英语', focusSeconds: 1 },
      { tag: null, focusSeconds: 1 },
    ],
  })
})

Deno.test('range accepts explicit offsets and rejects backward or oversized windows', () => {
  assert.deepEqual(validateRange('2026-11-29T00:00:00+08:00', '2026-11-30T00:00:00+08:00'), {
    start: Date.parse('2026-11-28T16:00:00Z'),
    end: Date.parse('2026-11-29T16:00:00Z'),
  })
  assert.equal(validateRange('2026-11-30T00:00:00Z', '2026-11-29T00:00:00Z'), null)
  assert.equal(validateRange('2024-01-01T00:00:00Z', '2026-01-01T00:00:00Z'), null)
})

Deno.test('pause-only intersections are excluded and visible stretches are clipped', () => {
  const sessions: Session[] = [{
    start: 1000, end: 9000, seconds: 4, mode: 'stopwatch',
    segments: [{ start: 1000, end: 3000 }, { start: 7000, end: 9000 }],
  }]
  assert.equal(summarize(sessions, { start: 3000, end: 7000 }).completedSessions, 0)
  assert.deepEqual(sessionsInRange(sessions, { start: 2000, end: 8000 }), [{
    start: 2000, end: 8000, sessionStart: 1000, sessionEnd: 9000, seconds: 2, mode: 'stopwatch',
    segments: [{ start: 2000, end: 3000 }, { start: 7000, end: 8000 }],
  }])
})

Deno.test('detail deduplicates overlapping segments, preserves original dates, and matches summary precision', () => {
  const sessions: Session[] = [{
    start: 100, end: 2200, seconds: 2, mode: 'stopwatch', focusTag: '英语',
    segments: [{ start: 800, end: 2000 }, { start: 100, end: 1200 }, { start: 100, end: 1200 }],
  }]
  const range = { start: 400, end: 1950 }
  const [detail] = sessionsInRange(sessions, range)
  assert.deepEqual(detail.segments, [{ start: 400, end: 1950 }])
  assert.equal(detail.seconds, 1.55)
  assert.equal(detail.sessionStart, 100)
  assert.equal(detail.sessionEnd, 2200)
  const summary = summarize(sessions, range)
  assert.equal(summary.focusSeconds, detail.seconds)
  assert.equal(summary.focusByTag[0].focusSeconds, detail.seconds)
})

Deno.test('malformed records and segments do not prevent valid history from loading', () => {
  const valid = {
    start: 1000, end: 8000, seconds: 3, mode: 'countdown', focusTag: null,
    segments: [{ start: 2000, end: 5000 }],
  }
  const decoded = decodeSessions([
    { ...valid, start: 1000.5 },
    { ...valid, segments: [null, { start: 2000, end: 1500 }, ...valid.segments] },
  ])
  assert.deepEqual(decoded, [valid])
  assert.throws(() => decodeSessions({}))
})

Deno.test('year boundaries match the allowed Postgres range', () => {
  assert.equal(validateRange('9999-12-31T00:00:00-01:00', '9999-12-31T23:59:59-01:00'), null)
})
