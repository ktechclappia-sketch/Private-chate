-- Account-level Online/Offline presence for accepted private chats.
-- Heartbeats are refreshed by the existing authenticated privacy_chat_action RPC.
begin;

alter table privacy_chat.active_sessions
  add column if not exists last_seen_at timestamptz not null default now();

create or replace function privacy_chat.handle(op text, args jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
  -- Keep the existing admin-only operations and device-session guard.
  if op is null or op not in ('payments','approve','reject','set_free_testing','set_user_enabled') then
    update privacy_chat.active_sessions a
       set last_seen_at = now()
     where a.user_id = (select auth.uid())
       and a.session_id = (select (auth.jwt()->>'session_id')::uuid)
       and exists (
         select 1 from auth.sessions s
          where s.id = a.session_id and s.user_id = a.user_id
            and (s.not_after is null or s.not_after > now())
       );
    if not found then
      raise exception 'This device session is inactive. Sign in again.' using errcode='PT409';
    end if;
  end if;

  return privacy_chat.handle_authorized(op,args);
end;
$$;
revoke all on function privacy_chat.handle(text,jsonb) from public, anon, authenticated;
grant execute on function privacy_chat.handle(text,jsonb) to authenticated;

create or replace function privacy_chat.presence(p_room_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := (select auth.uid());
  access_info jsonb;
  room_kind text;
  peer_id uuid;
  peer_accepted boolean;
  peer_online boolean;
begin
  if me is null then
    raise exception 'Authentication required' using errcode='42501';
  end if;

  -- Also refresh this user's heartbeat and enforce the same access/session gates.
  access_info := privacy_chat.handle('access','{}'::jsonb);
  if not coalesce((access_info->>'enabled')::boolean,true) then
    raise exception 'Account deactivated' using errcode='42501';
  end if;
  if not coalesce((access_info->>'active')::boolean,false) then
    raise exception 'Subscription required' using errcode='42501';
  end if;

  select r.kind into room_kind
    from privacy_chat.rooms r
    join privacy_chat.members own on own.room_id=r.id
   where r.id=p_room_id and own.person=me and own.accepted;
  if not found then
    raise exception 'Chat access denied' using errcode='42501';
  end if;

  if room_kind='group' then
    return jsonb_build_object('state','group');
  end if;

  select m.person,m.accepted into peer_id,peer_accepted
    from privacy_chat.members m
   where m.room_id=p_room_id and m.person<>me
   limit 1;
  if peer_id is null or peer_accepted is distinct from true then
    return jsonb_build_object('state','pending');
  end if;

  select exists (
    select 1
      from privacy_chat.active_sessions a
      join auth.sessions s on s.id=a.session_id and s.user_id=a.user_id
     where a.user_id=peer_id
       and a.last_seen_at > now() - interval '90 seconds'
       and (s.not_after is null or s.not_after > now())
  ) into peer_online;

  return jsonb_build_object('state',case when peer_online then 'online' else 'offline' end);
end;
$$;
revoke all on function privacy_chat.presence(uuid) from public, anon, authenticated;

create or replace function public.privacy_chat_presence(p_room_id uuid)
returns jsonb
language sql
security definer
set search_path = ''
as $$ select privacy_chat.presence(p_room_id) $$;
revoke all on function public.privacy_chat_presence(uuid) from public, anon;
grant execute on function public.privacy_chat_presence(uuid) to authenticated;

notify pgrst, 'reload schema';
commit;
