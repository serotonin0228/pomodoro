export type Interval = { start: number; end: number }
export type Session = Interval & {
  seconds: number
  mode: 'countdown' | 'stopwatch'
  segments: Interval[]
  focusTag?: string | null
}

export function validateRange(start: string, end: string): Interval | null {
  const from = Date.parse(start)
  const to = Date.parse(end)
  if (!Number.isSafeInteger(from) || !Number.isSafeInteger(to) ||
      from < 0 || to <= from || to - from > 366 * 86_400_000) return null
  return { start: from, end: to }
}

export function sessionsInRange(sessions: Session[], range: Interval): Session[] {
  return sessions.flatMap((session) => {
    const segments = session.segments.map(({ start, end }) => ({
      start: Math.max(range.start, start), end: Math.min(range.end, end),
    })).filter(({ start, end }) => end > start)
    if (!segments.length) return []
    return [{
      ...session,
      start: Math.min(...segments.map(({ start }) => start)),
      end: Math.max(...segments.map(({ end }) => end)),
      seconds: Math.floor(segments.reduce((total, { start, end }) => total + end - start, 0) / 1000),
      segments,
    }]
  })
}

export function summarize(sessions: Session[], range: Interval) {
  sessions = sessionsInRange(sessions, range)
  const spans = sessions.flatMap(({ segments, focusTag }) => segments.map(({ start, end }) => ({
    start: Math.max(range.start, start), end: Math.min(range.end, end), tag: focusTag ?? null,
  }))).filter(({ start, end }) => end > start)
  spans.sort((a, b) => a.start - b.start || compareTags(a.tag, b.tag) || a.end - b.end)
  const tags = new Map<string | null, number>()
  let milliseconds = 0
  let frontier = range.start
  for (const { start, end, tag } of spans) {
    if (end > frontier) {
      const contribution = end - Math.max(frontier, start)
      milliseconds += contribution
      tags.set(tag, (tags.get(tag) ?? 0) + contribution)
      frontier = end
    }
  }
  const countdownSessions = sessions.filter(({ mode }) => mode === 'countdown').length
  return {
    focusSeconds: Math.floor(milliseconds / 1_000),
    completedSessions: sessions.length,
    countdownSessions,
    stopwatchSessions: sessions.length - countdownSessions,
    focusByTag: [...tags].sort(([a, x], [b, y]) => y - x || compareTags(a, b))
      .map(([tag, milliseconds]) => ({ tag, focusSeconds: milliseconds / 1_000 })),
  }
}

function compareTags(a: string | null, b: string | null): number {
  if (a === b) return 0
  if (a === null) return 1
  if (b === null) return -1
  return a < b ? -1 : 1
}
