import { createMcpHandler, McpServer } from 'npm:@modelcontextprotocol/server@2.4.0'
import { pipeline } from 'npm:@supabase/middleware@1.0.0'
import { withOAuthProtectedResource, withSupabase } from 'npm:@supabase/server@1.9.2'
import { z } from 'npm:zod@4.6.7'

import { sessionsInRange, summarize, validateRange } from './history.ts'

const interval = z.object({ start: z.int(), end: z.int() })
const sessionsSchema = z.array(interval.extend({
  seconds: z.int().nonnegative(),
  mode: z.enum(['countdown', 'stopwatch']),
  segments: z.array(interval),
  focusTag: z.string().nullish(),
}))
const timeInput = {
  start: z.iso.datetime({ offset: true }).describe('Inclusive start as ISO 8601 with a timezone offset.'),
  end: z.iso.datetime({ offset: true }).describe('Exclusive end as ISO 8601 with a timezone offset.'),
}
const readOnly = {
  annotations: { readOnlyHint: true, destructiveHint: false, idempotentHint: true, openWorldHint: false },
  _meta: { securitySchemes: [{ type: 'oauth2', scopes: ['openid'] }] },
}

function result(value: Record<string, unknown>) {
  return {
    structuredContent: value,
    content: [{ type: 'text' as const, text: JSON.stringify(value) }],
  }
}

const projectUrl = Deno.env.get('SUPABASE_URL')!
const resource = `${projectUrl}/functions/v1/pomodoro-mcp`
const handler = pipeline([
  withOAuthProtectedResource({
    resourceServer: resource,
    authorizationServer: `${projectUrl}/auth/v1`,
  }),
  withSupabase({ auth: 'user', issuer: `${projectUrl}/auth/v1`, audience: resource }),
], async (request, { supabase }) => {
  const serverHandler = createMcpHandler(() => {
    const server = new McpServer({ name: 'pomodoro-focus', version: '1.0.0' }, {
      instructions: 'Read saved focus sessions only. Ask the user for their time zone if needed before choosing date boundaries.',
    })

    async function load(start: string, end: string) {
      const range = validateRange(start, end)
      if (!range) throw new Error('Choose an increasing date range of at most 366 days.')
      const { data, error } = await supabase.rpc('pomodoro_mcp_history', {
        from_ms: range.start,
        to_ms: range.end,
      })
      if (error) throw new Error('Focus history is unavailable. Reconnect Pomodoro with your authorized account.')
      return { range, sessions: sessionsSchema.parse(data) }
    }

    server.registerTool('summarize_focus', {
      ...readOnly,
      title: 'Focus summary',
      description: 'Summarize saved focus time, completed session counts, and time grouped by user-defined focus tag in a date range. A null tag means untagged focus. Overlapping time is counted once. Sessions still in progress are excluded.',
      inputSchema: z.object(timeInput),
    }, async ({ start, end }) => {
      const { range, sessions } = await load(start, end)
      return result({ start, end, ...summarize(sessions, range) })
    })

    server.registerTool('list_focus_sessions', {
      ...readOnly,
      title: 'Saved focus sessions',
      description: 'List the signed-in Pomodoro account’s saved focus sessions, newest first, including their optional focus tags.',
      inputSchema: z.object({
        ...timeInput,
        limit: z.int().min(1).max(100).default(25),
        offset: z.int().nonnegative().max(20_000).default(0),
      }),
    }, async ({ start, end, limit, offset }) => {
      const { range, sessions: allSessions } = await load(start, end)
      const sessions = sessionsInRange(allSessions, range).sort((a, b) => b.start - a.start)
      const page = sessions.slice(offset, offset + limit)
      return result({
        start, end,
        sessions: page.map((session) => ({
          startedAt: new Date(session.start).toISOString(),
          endedAt: new Date(session.end).toISOString(),
          focusSeconds: session.seconds,
          mode: session.mode,
          focusTag: session.focusTag ?? null,
        })),
        nextOffset: offset + page.length < sessions.length ? offset + page.length : null,
      })
    })

    return server
  })
  return serverHandler.fetch(request)
})

Deno.serve(async (request) => {
  const response = await handler(request)
  const headers = new Headers(response.headers)
  headers.set('Cache-Control', 'no-store')
  return new Response(response.body, { status: response.status, headers })
})
