import { z } from 'npm:zod@4.6.7'

const latestTimestamp = 253_402_300_799_999
const timestamp = z.int().min(0).max(latestTimestamp)
const intervalSchema = z.object({ start: timestamp, end: timestamp })
  .refine(({ start, end }) => end > start)
const sessionSchema = z.object({
  start: timestamp,
  end: timestamp,
  seconds: z.int().nonnegative(),
  mode: z.enum(['countdown', 'stopwatch']),
  segments: z.array(z.unknown()),
  focusTag: z.string().nullish(),
}).refine(({ start, end }) => end > start)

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
      from < 0 || to > latestTimestamp || to <= from || to - from > 366 * 86_400_000) return null
  return { start: from, end: to }
}

export function decodeSessions(data: unknown): Session[] {
  return z.array(z.unknown()).parse(data).flatMap((item) => {
    const record = sessionSchema.safeParse(item)
    if (!record.success) return []
    const segments = record.data.segments.flatMap((item) => {
      const interval = intervalSchema.safeParse(item)
      return interval.success ? [interval.data] : []
    })
    return [{ ...record.data, segments }]
  })
}

export function sessionsInRange(sessions: Session[], range: Interval) {
  return sessions.flatMap((session) => {
    const clipped = session.segments.map(({ start, end }) => ({
      start: Math.max(range.start, session.start, start),
      end: Math.min(range.end, session.end, end),
    })).filter(({ start, end }) => end > start).sort((a, b) => a.start - b.start)
    const segments: Interval[] = []
    for (const segment of clipped) {
      const last = segments.at(-1)
      if (last && segment.start <= last.end) last.end = Math.max(last.end, segment.end)
      else segments.push(segment)
    }
    const first = segments[0]
    const last = segments.at(-1)
    if (!first || !last) return []
    return [{
      ...session,
      sessionStart: session.start,
      sessionEnd: session.end,
      start: first.start,
      end: last.end,
      seconds: segments.reduce((total, { start, end }) => total + end - start, 0) / 1_000,
      segments,
    }]
  })
}

export function summarize(sessions: Session[], range: Interval) {
  const visible = sessionsInRange(sessions, range)
  const spans = visible.flatMap(({ segments, focusTag }) =>
    segments.map(({ start, end }) => ({ start, end, tag: focusTag ?? null })))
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
  const countdownSessions = visible.filter(({ mode }) => mode === 'countdown').length
  return {
    focusSeconds: milliseconds / 1_000,
    completedSessions: visible.length,
    countdownSessions,
    stopwatchSessions: visible.length - countdownSessions,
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
