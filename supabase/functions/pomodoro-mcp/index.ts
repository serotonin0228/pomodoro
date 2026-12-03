import { createMcpHandler, McpServer } from 'npm:@modelcontextprotocol/server@2.4.0'
import { pipeline } from 'npm:@supabase/middleware@1.0.0'
import { withOAuthProtectedResource, withSupabase } from 'npm:@supabase/server@1.9.2'
import { z } from 'npm:zod@4.6.7'

import { decodeSessions, sessionsInRange, summarize, validateRange } from './history.ts'

const timeInput = {
  start: z.iso.datetime({ offset: true }).describe('Inclusive start as ISO 8601 with a timezone offset.'),
  end: z.iso.datetime({ offset: true }).describe('Exclusive end as ISO 8601 with a timezone offset. Maximum range: 366 days.'),
  task: z.string().trim().min(1).max(240).nullable().optional()
    .describe('Optional exact focus task, case-sensitive. Pass null for sessions without a task, or omit for all sessions.'),
  focusTag: z.string().trim().min(1).max(240).nullable().optional()
    .describe('Compatibility alias for task. Use task for new queries.'),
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
    const server = new McpServer({ name: 'pomodoro-focus', version: '1.1.0' }, {
      instructions: 'Read saved, cloud-synced focus sessions only. Use the user’s known time zone for local dates; ask if it is unknown. Use the summary for totals and the session list for details. Result timestamps are UTC.',
    })

    async function load(start: string, end: string, focusTag: string | null | undefined) {
      const range = validateRange(start, end)
      if (!range) throw new Error('Choose an increasing date range of at most 366 days.')
      const { data, error } = await supabase.rpc('pomodoro_mcp_history', {
        from_ms: range.start,
        to_ms: range.end,
      })
      if (error?.code === '42501' || error?.code === 'PGRST301' || error?.code === 'PGRST303') {
        throw new Error('Pomodoro access expired or was revoked. Reconnect the authorized account in ChatGPT settings.')
      }
      if (error) throw new Error('Pomodoro could not load focus history. Try again later.')
      const sessions = decodeSessions(data)
      return { range, sessions: focusTag === undefined ? sessions : sessions.filter((session) => (session.focusTag ?? null) === focusTag) }
    }

    server.registerTool('summarize_focus', {
      ...readOnly,
      title: 'Focus summary',
      description: 'Summarize saved focus time, saved session counts, and time grouped by focus task within a date range. A session ended early counts if saved. Overlapping time is counted once among matching sessions. A null task means the user left it blank.',
      inputSchema: z.object(timeInput),
    }, async ({ start, end, task, focusTag }) => {
      const { range, sessions } = await load(start, end, task === undefined ? focusTag : task)
      const summary = summarize(sessions, range)
      return result({
        start, end, ...summary,
        focusByTask: summary.focusByTag.map(({ tag, focusSeconds }) => ({ task: tag, focusSeconds })),
      })
    })

    server.registerTool('list_focus_sessions', {
      ...readOnly,
      title: 'Saved focus sessions',
      description: 'List the signed-in Pomodoro account’s saved focus sessions, newest first, with optional editable focus tasks, UTC timestamps, and time inside the date range. Pass the returned nextOffset as offset to continue with the same range and task filter.',
      inputSchema: z.object({
        ...timeInput,
        limit: z.int().min(1).max(100).default(25),
        offset: z.int().nonnegative().default(0),
      }),
    }, async ({ start, end, task, focusTag, limit, offset }) => {
      const { range, sessions: allSessions } = await load(start, end, task === undefined ? focusTag : task)
      const sessions = sessionsInRange(allSessions, range).sort((a, b) => b.sessionStart - a.sessionStart)
      const page = sessions.slice(offset, offset + limit)
      return result({
        start, end,
        totalSessions: sessions.length,
        sessions: page.map((session) => ({
          startedAt: new Date(session.start).toISOString(),
          endedAt: new Date(session.end).toISOString(),
          sessionStartedAt: new Date(session.sessionStart).toISOString(),
          sessionEndedAt: new Date(session.sessionEnd).toISOString(),
          focusSeconds: session.seconds,
          mode: session.mode,
          task: session.focusTag ?? null,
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
