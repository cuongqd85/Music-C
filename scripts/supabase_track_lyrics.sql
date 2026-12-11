-- Music-C v1.8.0: Cross-device Lyrics (.lrc + timing offset) Cloud Sync table
-- Run once in Supabase Dashboard -> SQL Editor (idempotent, safe to re-run)

create table if not exists public.track_lyrics (
  id uuid primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  track_fingerprint text not null,
  track_id text,
  provider text not null default '',
  remote_file_id text not null default '',
  synced_lrc text,
  plain_lyrics text,
  source text not null default 'manual',
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  constraint track_lyrics_user_fingerprint_unique unique (user_id, track_fingerprint)
);

create index if not exists idx_track_lyrics_user_updated
  on public.track_lyrics (user_id, updated_at desc);

alter table public.track_lyrics enable row level security;

drop policy if exists "Users can manage own track lyrics" on public.track_lyrics;
create policy "Users can manage own track lyrics"
  on public.track_lyrics
  for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);
