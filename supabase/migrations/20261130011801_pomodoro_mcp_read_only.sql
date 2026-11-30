-- OAuth clients never receive the raw workspace, music, or workspace write privileges.
create policy "Block OAuth access to raw workspaces"
on public.workspaces as restrictive for all to authenticated
using ((select auth.jwt()->>'client_id') is null)
with check ((select auth.jwt()->>'client_id') is null);

do $$
begin
  if to_regclass('public.music_tracks') is not null then
    create policy "Block OAuth access to music catalog"
    on public.music_tracks as restrictive for select to authenticated
    using ((select auth.jwt()->>'client_id') is null);
  end if;
  if to_regclass('private.music_audio') is not null then
    create policy "Block OAuth access to music audio"
    on private.music_audio as restrictive for select to authenticated
    using ((select auth.jwt()->>'client_id') is null);
  end if;
end;
$$;

create schema if not exists private;

-- Pin each approved OAuth client to this MCP resource. No browser role can edit this mapping.
create table private.pomodoro_mcp_clients (
  client_id uuid primary key references auth.oauth_clients(id) on delete cascade,
  resource_url text not null check (resource_url ~ '^https://[^/?#]+/functions/v1/pomodoro-mcp$')
);
alter table private.pomodoro_mcp_clients enable row level security;
revoke all on private.pomodoro_mcp_clients from public, anon, authenticated;
grant usage on schema private to supabase_auth_admin;
grant select on private.pomodoro_mcp_clients to supabase_auth_admin;
create policy "Auth hook reads MCP client bindings"
on private.pomodoro_mcp_clients for select to supabase_auth_admin using (true);

create function private.pomodoro_mcp_token_hook(event jsonb)
returns jsonb
language plpgsql stable security invoker set search_path = ''
as $$
declare
  resource text;
  event_client_id text := coalesce(event->>'client_id', event->'claims'->>'client_id');
begin
  if event_client_id is null then return event; end if;
  select binding.resource_url into resource
  from private.pomodoro_mcp_clients as binding
  where binding.client_id = event_client_id::uuid;
  if resource is null then return event; end if;
  return jsonb_set(event, '{claims,aud}', to_jsonb(resource));
end;
$$;

revoke all on function private.pomodoro_mcp_token_hook(jsonb) from public, anon, authenticated;
grant execute on function private.pomodoro_mcp_token_hook(jsonb) to supabase_auth_admin;

-- Raw reads are restricted above. This narrow projection runs outside the
-- exposed schemas, binds the user to a live OAuth grant, and returns no raw state.
create function private.pomodoro_mcp_history(from_ms bigint, to_ms bigint)
returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
  owner_id uuid := auth.uid();
  claims jsonb := auth.jwt();
  caller_client_id uuid := nullif(claims->>'client_id', '')::uuid;
  caller_session_id uuid := nullif(claims->>'session_id', '')::uuid;
begin
  if owner_id is null or caller_client_id is null or not exists (
    select 1
    from auth.sessions as session
    join auth.oauth_consents as consent
      on consent.user_id = session.user_id and consent.client_id = session.oauth_client_id
    join auth.oauth_clients as client on client.id = session.oauth_client_id
    join private.pomodoro_mcp_clients as binding on binding.client_id = client.id
    where session.id = caller_session_id and session.user_id = owner_id
      and session.oauth_client_id = caller_client_id
      and binding.resource_url = claims->>'aud'
      and (session.not_after is null or session.not_after > now())
      and consent.revoked_at is null and client.deleted_at is null
  ) then
    raise insufficient_privilege using message = 'Active OAuth consent required';
  end if;

  if from_ms is null or to_ms is null or from_ms < 0 or to_ms > 253402300799999
     or to_ms <= from_ms or to_ms - from_ms > 31622400000 then
    raise invalid_parameter_value using message = 'Invalid focus history range';
  end if;

  return (
    select coalesce(jsonb_agg(jsonb_build_object(
      'start', focus.start_ms,
      'end', focus.end_ms,
      'seconds', focus.seconds,
      'mode', focus.item->>'mode',
      'segments', coalesce((
        select jsonb_agg(jsonb_build_object('start', segment->'start', 'end', segment->'end'))
        from jsonb_array_elements(
          case when jsonb_typeof(focus.item->'segments') = 'array'
               then focus.item->'segments' else '[]'::jsonb end
        ) as segments(segment)
        where jsonb_typeof(segment->'start') = 'number'
          and jsonb_typeof(segment->'end') = 'number'
      ), '[]'::jsonb)
    ) order by focus.start_ms desc, focus.item->>'id'), '[]'::jsonb)
    from public.workspaces as workspace
    cross join lateral jsonb_array_elements(
      case when jsonb_typeof(workspace.payload->'records') = 'array'
           then workspace.payload->'records' else '[]'::jsonb end
    ) as records(item)
    cross join lateral (select
      records.item,
      case when jsonb_typeof(records.item->'start') = 'number'
           then (records.item->>'start')::numeric end as start_ms,
      case when jsonb_typeof(records.item->'end') = 'number'
           then (records.item->>'end')::numeric end as end_ms,
      case when jsonb_typeof(records.item->'seconds') = 'number'
           then (records.item->>'seconds')::numeric end as seconds
    ) as focus
    where workspace.user_id = owner_id
      and focus.item->>'deleted' is distinct from 'true'
      and focus.item->>'mode' in ('countdown', 'stopwatch')
      and focus.start_ms >= 0 and focus.start_ms < to_ms
      and focus.end_ms <= 253402300799999 and focus.end_ms > from_ms
      and focus.end_ms >= focus.start_ms and focus.seconds >= 0
  );
end;
$$;

revoke all on function private.pomodoro_mcp_history(bigint, bigint) from public, anon, authenticated;
grant usage on schema private to authenticated;
grant execute on function private.pomodoro_mcp_history(bigint, bigint) to authenticated;

create function public.pomodoro_mcp_history(from_ms bigint, to_ms bigint)
returns jsonb
language sql stable security invoker set search_path = ''
as $$
  select private.pomodoro_mcp_history(from_ms, to_ms);
$$;

revoke all on function public.pomodoro_mcp_history(bigint, bigint) from public, anon, authenticated;
grant execute on function public.pomodoro_mcp_history(bigint, bigint) to authenticated;
