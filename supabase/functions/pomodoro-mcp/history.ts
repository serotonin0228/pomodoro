export type Interval = { start: number; end: number }
export type Session = Interval & {
  seconds: number
  mode: 'countdown' | 'stopwatch'
  segments: Interval[]
}

export function validateRange(start: string, end: string): Interval | null {
  const from = Date.parse(start)
  const to = Date.parse(end)
  if (!Number.isSafeInteger(from) || !Number.isSafeInteger(to) ||
      from < 0 || to <= from || to - from > 366 * 86_400_000) return null
  return { start: from, end: to }
}

export function summarize(sessions: Session[], range: Interval) {
  const spans = sessions.flatMap(({ segments }) => segments.map(({ start, end }) => ({
    start: Math.max(range.start, start), end: Math.min(range.end, end),
  }))).filter(({ start, end }) => end > start)
  spans.sort((a, b) => a.start - b.start || a.end - b.end)
  let milliseconds = 0
  let frontier = range.start
  for (const { start, end } of spans) {
    if (end > frontier) {
      milliseconds += end - Math.max(frontier, start)
      frontier = end
    }
  }
  const countdownSessions = sessions.filter(({ mode }) => mode === 'countdown').length
  return {
    focusSeconds: Math.floor(milliseconds / 1_000),
    completedSessions: sessions.length,
    countdownSessions,
    stopwatchSessions: sessions.length - countdownSessions,
  }
}
