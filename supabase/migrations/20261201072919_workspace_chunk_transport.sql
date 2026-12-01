-- Preserve the existing workspace and revision contract for old clients.
create or replace function public.save_workspace(expected_revision bigint, new_payload jsonb, device_id text)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare current_row public.workspaces; result_row public.workspaces;
begin
  if auth.uid() is null then raise exception 'Authentication required' using errcode = '42501'; end if;
  if expected_revision is null or expected_revision < 0 then raise exception 'Invalid revision'; end if;
  if device_id is null or char_length(device_id) not between 1 and 128 then raise exception 'Invalid device'; end if;
  if new_payload is null or jsonb_typeof(new_payload) <> 'object'
    or jsonb_typeof(new_payload->'timer') is distinct from 'object'
    or jsonb_typeof(new_payload->'settings') is distinct from 'object'
    or jsonb_typeof(new_payload->'records') is distinct from 'array'
    or jsonb_typeof(new_payload->'segments') is distinct from 'array'
    then raise exception 'Invalid workspace payload'; end if;
  perform pg_advisory_xact_lock(hashtextextended(auth.uid()::text, 0));
  select * into current_row from public.workspaces where user_id = auth.uid() for update;
  if found then
    if current_row.revision <> expected_revision then raise exception 'SYNC_CONFLICT'; end if;
    update public.workspaces set payload = new_payload, revision = revision + 1, writer = device_id, updated_at = clock_timestamp()
    where user_id = auth.uid() returning * into result_row;
  else
    if expected_revision <> 0 then raise exception 'SYNC_CONFLICT'; end if;
    insert into public.workspaces(user_id, payload, writer) values(auth.uid(), new_payload, device_id) returning * into result_row;
  end if;
  return to_jsonb(result_row);
end $$;

-- The transport stages bounded requests, then writes one revision atomically.
create schema if not exists private;
create table private.workspace_upload_chunks (
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  upload_id uuid not null,
  part integer not null check (part between 0 and 32767),
  content text not null check (char_length(content) between 1 and 180000),
  created_at timestamptz not null default now(),
  primary key (user_id, upload_id, part)
);
alter table private.workspace_upload_chunks enable row level security;
revoke all on private.workspace_upload_chunks from public, anon, authenticated;
grant usage on schema private to authenticated;
grant select, insert, update, delete on private.workspace_upload_chunks to authenticated;
create policy "Own Android workspace uploads" on private.workspace_upload_chunks
  for all to authenticated
  using (user_id = (select auth.uid()) and (select auth.jwt()->>'client_id') is null)
  with check (user_id = (select auth.uid()) and (select auth.jwt()->>'client_id') is null);

create function public.workspace_put_chunk(upload uuid, part_index integer, chunk text)
returns void language plpgsql security invoker set search_path = '' as $$
begin
  if auth.uid() is null or auth.jwt()->>'client_id' is not null then
    raise insufficient_privilege;
  end if;
  delete from private.workspace_upload_chunks
    where user_id = auth.uid() and created_at < now() - interval '1 hour';
  insert into private.workspace_upload_chunks (upload_id, part, content)
    values (upload, part_index, chunk)
    on conflict (user_id, upload_id, part) do update set content = excluded.content;
end;
$$;

create function public.workspace_save_chunks(upload uuid, chunk_count integer, expected_revision bigint, device_id text)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare
  encoded text;
  saved jsonb;
  found_count bigint;
  first_part integer;
  last_part integer;
begin
  if auth.uid() is null or auth.jwt()->>'client_id' is not null then
    raise insufficient_privilege;
  end if;
  if chunk_count is null or chunk_count not between 1 and 32768 then raise invalid_parameter_value; end if;
  select string_agg(content, '' order by part), count(*), min(part), max(part)
    into encoded, found_count, first_part, last_part
    from private.workspace_upload_chunks
    where user_id = auth.uid() and upload_id = upload;
  if found_count <> chunk_count or first_part <> 0 or last_part <> chunk_count - 1 then
    raise invalid_parameter_value using message = 'Upload incomplete';
  end if;
  saved := public.save_workspace(expected_revision, convert_from(decode(encoded, 'base64'), 'UTF8')::jsonb, device_id);
  delete from private.workspace_upload_chunks where user_id = auth.uid() and upload_id = upload;
  return saved - 'payload';
end;
$$;

create function public.workspace_info(after_revision bigint default null)
returns jsonb language sql stable security invoker set search_path = '' as $$
  select jsonb_build_object('revision', revision, 'writer', writer, 'length', char_length(payload::text))
  from public.workspaces
  where user_id = auth.uid() and auth.jwt()->>'client_id' is null
    and (after_revision is null or revision > after_revision);
$$;

create function public.workspace_read_chunk(expected_revision bigint, start_at integer)
returns text language sql stable security invoker set search_path = '' as $$
  select substring(payload::text, start_at + 1, 60000)
  from public.workspaces
  where user_id = auth.uid() and auth.jwt()->>'client_id' is null
    and revision = expected_revision and start_at between 0 and 1073741822;
$$;

create function private.preserve_legacy_mode_drafts()
returns trigger language plpgsql set search_path = '' as $$
begin
  new.payload := jsonb_set(new.payload, '{modeDrafts}', old.payload->'modeDrafts');
  return new;
end;
$$;
revoke all on function private.preserve_legacy_mode_drafts() from public, anon, authenticated;
create trigger preserve_legacy_mode_drafts
before update of payload on public.workspaces
for each row when (old.payload ? 'modeDrafts' and not (new.payload ? 'modeDrafts'))
execute function private.preserve_legacy_mode_drafts();

revoke all on function public.workspace_put_chunk(uuid, integer, text) from public, anon, authenticated;
revoke all on function public.workspace_save_chunks(uuid, integer, bigint, text) from public, anon, authenticated;
revoke all on function public.workspace_info(bigint) from public, anon, authenticated;
revoke all on function public.workspace_read_chunk(bigint, integer) from public, anon, authenticated;
grant execute on function public.workspace_put_chunk(uuid, integer, text) to authenticated;
grant execute on function public.workspace_save_chunks(uuid, integer, bigint, text) to authenticated;
grant execute on function public.workspace_info(bigint) to authenticated;
grant execute on function public.workspace_read_chunk(bigint, integer) to authenticated;
