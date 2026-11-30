-- Add labels to the existing account-scoped, read-only projection.
create or replace function private.pomodoro_mcp_history(from_ms bigint, to_ms bigint)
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
      'focusTag', case when jsonb_typeof(focus.item->'focusTag') = 'string'
                       and char_length(btrim(focus.item->>'focusTag')) between 1 and 40
                       and (focus.item->>'focusTag') !~ '[[:cntrl:]]'
                       then btrim(focus.item->>'focusTag') end,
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

-- Earlier Android versions omit all tag fields on save. Carry them forward by session ID.
create function private.preserve_legacy_focus_tags()
returns trigger language plpgsql set search_path = '' as $$
declare
  previous_timer jsonb := old.payload->'timer';
  saved_tags jsonb;
begin
  new.payload := jsonb_set(new.payload, '{focusTags}', old.payload->'focusTags');

  select coalesce(jsonb_object_agg(item->>'id', item->'focusTag'), '{}'::jsonb) into saved_tags
  from jsonb_array_elements(
    case when jsonb_typeof(old.payload->'records') = 'array'
         then old.payload->'records' else '[]'::jsonb end
  ) as records(item)
  where jsonb_typeof(item->'id') = 'string' and jsonb_typeof(item->'focusTag') = 'string';

  if jsonb_typeof(previous_timer->'id') = 'string'
     and jsonb_typeof(previous_timer->'focusTag') = 'string' then
    saved_tags := saved_tags || jsonb_build_object(previous_timer->>'id', previous_timer->'focusTag');
    if new.payload #>> '{timer,id}' = previous_timer->>'id' then
      new.payload := jsonb_set(new.payload, '{timer,focusTag}', previous_timer->'focusTag');
    end if;
  end if;

  if saved_tags <> '{}'::jsonb and jsonb_typeof(new.payload->'records') = 'array' then
    new.payload := jsonb_set(new.payload, '{records}', (
      select coalesce(jsonb_agg(
        case when saved_tags ? (item->>'id')
             then jsonb_set(item, '{focusTag}', saved_tags->(item->>'id'))
             else item end order by ordinal
      ), '[]'::jsonb)
      from jsonb_array_elements(new.payload->'records') with ordinality as records(item, ordinal)
    ));
  end if;
  return new;
end;
$$;

revoke all on function private.preserve_legacy_focus_tags() from public, anon, authenticated;

create trigger preserve_legacy_focus_tags
before update of payload on public.workspaces
for each row when (old.payload ? 'focusTags' and not (new.payload ? 'focusTags'))
execute function private.preserve_legacy_focus_tags();
