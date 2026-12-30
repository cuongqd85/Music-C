'use strict';

// ===================== SHARED CONFIG =====================
const SUPABASE_URL = 'https://ukyqmabaqqlbumqevofg.supabase.co';
const SUPABASE_KEY = 'sb_publishable_GcDqKvFcCMr4Czhemmpfnw_gYroRMkU';
const STORAGE_SESSION_KEY = 'music_c_companion_session_v1';
const SESSION_PASS_KEY = 'music_c_e2e_passphrase_tab_v1';
const STORAGE_GDRIVE_CLIENT_ID = 'music_c_web_gdrive_client_id_v1';
const STORAGE_GDRIVE_LINKED_FLAG = 'music_c_web_gdrive_linked_v1';
const SESSION_GDRIVE_TOKEN_KEY = 'music_c_web_gdrive_token_v1';
const STORAGE_STUDIO_PEQ_KEY = 'music_c_studio_peq_v1';
const DEFAULT_GOOGLE_WEB_CLIENT_ID = '907521549005-8868j3fgltj8q81uqu8kgsdu0o2fhdfk.apps.googleusercontent.com';

const GDRIVE_SCOPE = 'https://www.googleapis.com/auth/drive';
const AUDIO_EXT_RE = /\.(mp3|flac|wav|m4a|ogg|opus|aac|wma|aiff|alac|ape)$/i;
const CUE_EXT_RE = /\.cue$/i;
const LYRICS_SOURCE_SEP = '\u001F';
const TV_CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const DEFAULT_FSHARE_APP_KEY = 'dMnqMMMeMpNctkG342970096';

const VAULT_MIN_ITER = 10000;
const VAULT_MAX_ITER = 600000;
const VAULT_DEFAULT_ITER = 120000;
const TV_PAIR_V1_ITER = 100000;
const TV_PAIR_V2_ITER = 210000;

const PROVIDER_DEFAULTS = {
  GEMINI: { model: 'auto', baseUrl: 'https://generativelanguage.googleapis.com/v1beta', label: 'Google Gemini' },
  GROQ: { model: 'auto', baseUrl: 'https://api.groq.com/openai/v1', label: 'Groq' },
  OPENROUTER: { model: 'google/gemini-2.5-flash', baseUrl: 'https://openrouter.ai/api/v1', label: 'OpenRouter' },
  OPENAI: { model: 'gpt-4o-mini', baseUrl: 'https://api.openai.com/v1', label: 'OpenAI' },
  OPENAI_COMPATIBLE: { model: 'gpt-4o-mini', baseUrl: '', label: 'OpenAI-Compatible' }
};

const SVG_PLAY = '<polygon points="6 4 20 12 6 20 6 4" fill="currentColor" stroke="none"/>';
const SVG_PAUSE = '<rect x="6" y="4" width="4" height="16" rx="1" fill="currentColor" stroke="none"/><rect x="14" y="4" width="4" height="16" rx="1" fill="currentColor" stroke="none"/>';

// ===================== PURE HELPERS (100% parity with Android + testable in Node) =====================
function normalizeKeyPart(raw) {
  return String(raw || '').trim().toLowerCase().replace(/\s+/g, ' ');
}

function buildTrackFingerprint(provider, remoteFileId, title = '', artist = '', cueTrackNumber = 0) {
  const cleanProvider = String(provider || '').trim().toLowerCase();
  const cleanRemoteId = String(remoteFileId || '').trim();
  const cueNum = Number(cueTrackNumber) || 0;
  if (cleanProvider && cleanProvider !== 'local' && cleanRemoteId) {
    return cueNum > 0 ? `${cleanProvider}:${cleanRemoteId}#cue:${cueNum}` : `${cleanProvider}:${cleanRemoteId}`;
  }
  const normTitle = normalizeKeyPart(title);
  const normArtist = normalizeKeyPart(artist);
  return `local:${normTitle}|${normArtist}`;
}

function parseLyricsSourceMeta(rawSource) {
  const raw = String(rawSource || '').trim();
  if (!raw) {
    return { origin: '', matchedTitle: null, matchedArtist: null, isStudioLocked: false };
  }
  const parts = raw.split(LYRICS_SOURCE_SEP);
  const origin = String(parts[0] || '').trim();
  const matchedTitle = parts[1] && parts[1].trim() ? parts[1].trim() : null;
  const matchedArtist = parts[2] && parts[2].trim() ? parts[2].trim() : null;
  return {
    origin,
    matchedTitle,
    matchedArtist,
    isStudioLocked: origin.toLowerCase() === 'studio_locked'
  };
}

function formatLrcTimestamp(sec) {
  const safe = Math.max(0, Number(sec) || 0);
  const totalCs = Math.round(safe * 100);
  const mins = Math.floor(totalCs / 6000);
  const secs = Math.floor((totalCs % 6000) / 100);
  const cs = totalCs % 100;
  return `[${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}.${String(cs).padStart(2, '0')}]`;
}

function parseLrcLines(rawText) {
  const lines = String(rawText || '').split(/\r?\n/);
  const parsed = [];
  const tsRe = /\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]/g;
  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    tsRe.lastIndex = 0;
    const matches = [];
    let m;
    while ((m = tsRe.exec(trimmed)) !== null) {
      const min = Number(m[1]);
      const sec = Number(m[2]);
      const fracStr = m[3] || '0';
      const frac = fracStr.length === 3 ? Number(fracStr) / 1000 : Number(fracStr) / Math.pow(10, fracStr.length);
      matches.push(min * 60 + sec + frac);
    }
    const text = trimmed.replace(tsRe, '').trim();
    if (matches.length > 0) {
      for (const timeSec of matches) {
        parsed.push({ timeSec, text });
      }
    } else if (!/^\[(ar|ti|al|by|offset|length):/i.test(trimmed)) {
      parsed.push({ timeSec: null, text: trimmed });
    }
  }
  const hasTimed = parsed.some((p) => p.timeSec !== null);
  if (hasTimed) {
    parsed.sort((a, b) => (a.timeSec ?? 999999) - (b.timeSec ?? 999999));
  }
  return parsed;
}

function stripLrcTimestamps(rawText) {
  return String(rawText || '')
    .split(/\r?\n/)
    .map((line) => line.replace(/\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]/g, '').trim())
    .filter((line) => line && !/^\[(ar|ti|al|by|offset|length):/i.test(line))
    .join('\n');
}

function shiftLrcOffset(rawText, deltaMs) {
  const deltaSec = (Number(deltaMs) || 0) / 1000;
  return String(rawText || '').replace(/\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]/g, (_, mStr, sStr, fStr) => {
    const min = Number(mStr);
    const sec = Number(sStr);
    const frac = fStr ? Number(fStr) / Math.pow(10, fStr.length) : 0;
    const shifted = Math.max(0, min * 60 + sec + frac + deltaSec);
    return formatLrcTimestamp(shifted);
  });
}

function resolveUniqueFileName(originalName, existingLowerSet) {
  if (!existingLowerSet.has(originalName.toLowerCase())) {
    existingLowerSet.add(originalName.toLowerCase());
    return { finalName: originalName, renamed: false };
  }
  const dotIdx = originalName.lastIndexOf('.');
  const base = dotIdx > 0 ? originalName.slice(0, dotIdx) : originalName;
  const ext = dotIdx > 0 ? originalName.slice(dotIdx) : '';
  let n = 2;
  while (true) {
    const candidate = `${base} (${n})${ext}`;
    if (!existingLowerSet.has(candidate.toLowerCase())) {
      existingLowerSet.add(candidate.toLowerCase());
      return { finalName: candidate, renamed: true };
    }
    n++;
  }
}

function debounce(fn, delayMs = 180) {
  let timer = null;
  return function debounced(...args) {
    clearTimeout(timer);
    timer = setTimeout(() => fn.apply(this, args), delayMs);
  };
}

function appendOrderTieBreaker(basePath) {
  const raw = String(basePath || '');
  const qIdx = raw.indexOf('?');
  if (qIdx < 0) return `${raw}?order=id.asc`;
  const pathPart = raw.slice(0, qIdx);
  const queryPart = raw.slice(qIdx + 1);
  const pairs = queryPart ? queryPart.split('&') : [];
  let hasOrder = false;
  const nextPairs = pairs.map((p) => {
    if (!p.startsWith('order=')) return p;
    hasOrder = true;
    const val = p.slice('order='.length);
    const clauses = val.split(',').map((s) => s.trim()).filter(Boolean);
    const hasIdOrder = clauses.some((c) => /^id\.(asc|desc)(\.nulls(first|last))?$/i.test(c));
    if (!hasIdOrder) clauses.push('id.asc');
    return 'order=' + clauses.join(',');
  });
  if (!hasOrder) nextPairs.push('order=id.asc');
  return `${pathPart}?${nextPairs.join('&')}`;
}

function classifyLink(rawUrl) {
  const u = String(rawUrl || '').trim();
  const low = u.toLowerCase();
  if (
    low.includes('youtube.com') ||
    low.includes('youtu.be') ||
    low.includes('youtube-nocookie.com')
  ) {
    const hasVideoId = /[?&]v=[a-zA-Z0-9_-]{11}/.test(u) ||
      /youtu\.be\/[a-zA-Z0-9_-]{11}/.test(u) ||
      /\/(?:shorts|live|embed|v)\/[a-zA-Z0-9_-]{11}/.test(u);
    const isPlaylist = low.includes('/playlist') || (!hasVideoId && /[?&]list=/.test(u));
    return { host: 'YouTube', isFolder: isPlaylist, sourceType: isPlaylist ? 'playlist_url' : 'direct_url' };
  }
  if (low.includes('drive.google.com')) {
    const isFolder = low.includes('/folders/') || low.includes('folderview');
    return { host: 'Google Drive', isFolder, sourceType: isFolder ? 'folder' : 'direct_url' };
  }
  if (low.includes('1drv.ms') || low.includes('onedrive.live.com') || low.includes('sharepoint.com')) {
    const isFolder = low.includes('/f/') || low.includes('/:f:/');
    return { host: 'OneDrive', isFolder, sourceType: isFolder ? 'folder' : 'direct_url' };
  }
  if (low.includes('mega.nz') || low.includes('mega.co.nz')) {
    const isFolder = low.includes('/folder/') || low.includes('#f!');
    return { host: 'MEGA', isFolder, sourceType: isFolder ? 'folder' : 'direct_url' };
  }
  if (low.includes('mediafire.com')) {
    const isFolder = low.includes('/folder/');
    return { host: 'MediaFire', isFolder, sourceType: isFolder ? 'folder' : 'direct_url' };
  }
  if (low.includes('fshare.vn')) {
    const isFolder = low.includes('/folder/');
    return { host: 'Fshare', isFolder, sourceType: isFolder ? 'folder' : 'direct_url' };
  }
  if (low.includes('dropbox.com') || low.includes('dropboxusercontent.com')) {
    return { host: 'Dropbox', isFolder: false, sourceType: 'direct_url' };
  }
  return { host: 'HTTPS', isFolder: false, sourceType: 'direct_url' };
}

function resolveRootOriginLabel(src) {
  const path = String((src && src.remote_path) || '').trim();
  if (!path) return null;
  const segs = path.split('/').map((s) => s.trim()).filter(Boolean);
  if (segs.length >= 3) return `${segs[0]} / ${segs[1]}`;
  if (segs.length === 2) return segs[0];
  return null;
}

const GENERIC_ALBUM_NAME_SET = new Set([
  'album', 'music', 'nhac', 'nhạc', 'nhac vang', 'nhạc vàng', 'nhac tre', 'nhạc trẻ',
  'nhac tru tinh', 'nhạc trữ tình', 'bolero', 'lossless', 'flac', 'wav', 'mp3', 'hi-res', 'hires',
  'tuyen tap', 'tuyển tập', 'best of', 'greatest hits', 'collection', 'various', 'various artists',
  'unknown', 'unknown album', 'new folder', 'downloads', 'audio', 'songs', 'tracks', 'favorites'
]);

function normalizeSimpleText(str) {
  return String(str || '')
    .trim()
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function isGenericAlbumName(name) {
  const rawLower = String(name || '').trim().toLowerCase().replace(/\s+/g, ' ');
  const norm = normalizeSimpleText(name);
  if (!norm || norm.length < 4) return true;
  if (GENERIC_ALBUM_NAME_SET.has(rawLower) || GENERIC_ALBUM_NAME_SET.has(norm)) return true;
  if (/^(cd|disc|disk|vol|volume|part|tap|album|folder|track|phan)\s*0*\d{1,3}$/i.test(norm)) return true;
  if (/^\d{1,4}$/.test(norm)) return true;
  return false;
}

function extractSharedDriveFolderIdPure(alb) {
  if (!alb) return null;
  const rid = String(alb.remoteId || (alb.source && alb.source.remote_id) || '').trim();
  if (rid && !rid.includes(':') && !rid.includes('/')) return rid;
  const url = String(alb.streamUrl || (alb.source && alb.source.stream_url) || '').trim();
  const m = url.match(/\/folders\/([a-zA-Z0-9_-]{10,})/) || url.match(/[?&]id=([a-zA-Z0-9_-]{10,})/);
  return m ? m[1] : null;
}

function isSafeDuplicateReadOnlySource(readOnlyAlb, personalAlbums, scannedReadOnlyTitles = null) {
  if (!readOnlyAlb || !Array.isArray(personalAlbums) || personalAlbums.length === 0) return false;
  const roFolderId = extractSharedDriveFolderIdPure(readOnlyAlb);

  // 1. Exact Drive folder ID match -> definitely the exact same Drive folder
  if (roFolderId) {
    for (const p of personalAlbums) {
      if (p && p.isPersonalDrive && p.remoteId && p.remoteId === roFolderId) {
        return true;
      }
    }
  }

  // 2. Never delete solely on generic/common album names (e.g. "CD1", "Nhạc Vàng", "Vol 1", "FLAC")
  if (isGenericAlbumName(readOnlyAlb.name)) return false;

  const roNormName = normalizeSimpleText(readOnlyAlb.name);
  const candidates = personalAlbums.filter(
    (p) => p && p.isPersonalDrive && p.trackCount > 0 && normalizeSimpleText(p.name) === roNormName
  );
  if (candidates.length === 0) return false;

  // 3. Require verifiable track overlap (>= 60%) so two distinct albums with same title are never deleted
  const roTitles = Array.isArray(scannedReadOnlyTitles) && scannedReadOnlyTitles.length > 0
    ? scannedReadOnlyTitles.map((t) => normalizeSimpleText(String(t || '').replace(AUDIO_EXT_RE, ''))).filter(Boolean)
    : (readOnlyAlb.tracks || []).map((t) => normalizeSimpleText(t.title)).filter(Boolean);

  if (roTitles.length === 0) return false;

  for (const p of candidates) {
    const pTitleSet = new Set((p.tracks || []).map((t) => normalizeSimpleText(t.title)).filter(Boolean));
    if (pTitleSet.size === 0) continue;
    let matches = 0;
    for (const rt of roTitles) {
      if (pTitleSet.has(rt)) matches++;
    }
    const overlapRatio = matches / roTitles.length;
    if (overlapRatio >= 0.6) return true;
  }
  return false;
}

// ===================== WEB CRYPTO HELPERS (NODE + BROWSER COMPATIBLE) =====================
function getCryptoSubtle() {
  const c = typeof globalThis !== 'undefined' ? globalThis.crypto : null;
  if (!c || !c.subtle) {
    throw new Error('Trình duyệt khóa Web Crypto API (hãy mở qua HTTPS hoặc localhost:8765).');
  }
  return { cryptoObj: c, subtle: c.subtle };
}

function bytesToB64(bytes) {
  let bin = '';
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

function b64ToBytes(b64) {
  if (typeof b64 !== 'string' || !b64.trim()) {
    throw new Error('Chuỗi Base64 không hợp lệ.');
  }
  const bin = atob(b64.trim());
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function deriveAesGcmKey(passphrase, saltBytes, iterations) {
  const { subtle } = getCryptoSubtle();
  const enc = new TextEncoder();
  const baseKey = await subtle.importKey('raw', enc.encode(passphrase), 'PBKDF2', false, ['deriveKey']);
  return subtle.deriveKey(
    { name: 'PBKDF2', salt: saltBytes, iterations, hash: 'SHA-256' },
    baseKey,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt', 'decrypt']
  );
}

function validateVaultEnvelope(env, allowedVersions = [1]) {
  if (!env || typeof env !== 'object' || Array.isArray(env)) {
    throw new Error('Gói mã hóa E2E không đúng định dạng JSON.');
  }
  const v = Number(env.v);
  if (!Number.isInteger(v) || !allowedVersions.includes(v)) {
    throw new Error(`Phiên bản gói mã hóa v${String(env.v)} không được hỗ trợ.`);
  }
  if (env.kdf && env.kdf !== 'PBKDF2-SHA256') {
    throw new Error(`Thuật toán KDF "${env.kdf}" không được hỗ trợ.`);
  }
  const iter = Number(env.iter);
  if (!Number.isInteger(iter) || iter < VAULT_MIN_ITER || iter > VAULT_MAX_ITER) {
    throw new Error(`Số vòng PBKDF2 (${String(env.iter)}) nằm ngoài ngưỡng an toàn [${VAULT_MIN_ITER}..${VAULT_MAX_ITER}].`);
  }
  if (typeof env.salt !== 'string' || typeof env.iv !== 'string' || typeof env.ct !== 'string') {
    throw new Error('Thiếu dữ liệu mã hóa (salt/iv/ct).');
  }
  const salt = b64ToBytes(env.salt);
  const iv = b64ToBytes(env.iv);
  const ct = b64ToBytes(env.ct);
  if (salt.length < 8 || iv.length !== 12 || ct.length < 16) {
    throw new Error('Kích thước tham số AES-GCM không hợp lệ.');
  }
  return { v, iter, salt, iv, ct };
}

async function encryptVaultJs(bundle, passphrase) {
  const cleanPass = String(passphrase || '').trim();
  if (cleanPass.length < 4) throw new Error('Mật khẩu đồng bộ cần ít nhất 4 ký tự.');
  const { cryptoObj, subtle } = getCryptoSubtle();
  const salt = cryptoObj.getRandomValues(new Uint8Array(16));
  const iv = cryptoObj.getRandomValues(new Uint8Array(12));
  const iterations = VAULT_DEFAULT_ITER;
  const key = await deriveAesGcmKey(cleanPass, salt, iterations);
  const plainBytes = new TextEncoder().encode(JSON.stringify(bundle));
  const ctBuf = await subtle.encrypt({ name: 'AES-GCM', iv, tagLength: 128 }, key, plainBytes);
  return JSON.stringify({
    v: 1,
    kdf: 'PBKDF2-SHA256',
    iter: iterations,
    salt: bytesToB64(salt),
    iv: bytesToB64(iv),
    ct: bytesToB64(new Uint8Array(ctBuf))
  });
}

async function decryptVaultJs(envelopeStr, passphrase) {
  const cleanPass = String(passphrase || '').trim();
  if (!cleanPass) throw new Error('Vui lòng nhập Mật khẩu đồng bộ khóa.');
  const env = JSON.parse(String(envelopeStr || ''));
  const { iter, salt, iv, ct } = validateVaultEnvelope(env, [1]);
  const { subtle } = getCryptoSubtle();
  const key = await deriveAesGcmKey(cleanPass, salt, iter);
  const plainBuf = await subtle.decrypt({ name: 'AES-GCM', iv, tagLength: 128 }, key, ct);
  return JSON.parse(new TextDecoder().decode(plainBuf));
}

function createEmptyVault() {
  return {
    aiKeys: [],
    fingerprintConfig: { auddApiToken: '', acrHost: '', acrAccessKey: '', acrAccessSecret: '' },
    fshareVip: null,
    updatedAtEpochMs: 0
  };
}

function mergeSecretsBundlesJs(localBundle, remoteBundle, deletedAiKeySet = new Set()) {
  const local = localBundle || createEmptyVault();
  const remote = remoteBundle || createEmptyVault();
  const remoteIsNewer = Number(remote.updatedAtEpochMs || 0) >= Number(local.updatedAtEpochMs || 0);
  const primary = remoteIsNewer ? remote : local;
  const secondary = remoteIsNewer ? local : remote;

  const mergedMap = new Map();
  for (const entry of (Array.isArray(secondary.aiKeys) ? secondary.aiKeys : [])) {
    const keyVal = String(entry && entry.apiKey || '').trim();
    const prov = String(entry && entry.provider || '').trim();
    if (!keyVal || !prov) continue;
    const dedupKey = `${prov}:${keyVal}`;
    if (deletedAiKeySet.has(dedupKey)) continue;
    mergedMap.set(dedupKey, entry);
  }
  for (const entry of (Array.isArray(primary.aiKeys) ? primary.aiKeys : [])) {
    const keyVal = String(entry && entry.apiKey || '').trim();
    const prov = String(entry && entry.provider || '').trim();
    if (!keyVal || !prov) continue;
    const dedupKey = `${prov}:${keyVal}`;
    if (deletedAiKeySet.has(dedupKey)) continue;
    mergedMap.set(dedupKey, entry);
  }

  const pFp = primary.fingerprintConfig || {};
  const sFp = secondary.fingerprintConfig || {};
  const pickNonBlank = (a, b) => (String(a || '').trim() ? String(a).trim() : String(b || '').trim());

  const mergedFp = {
    auddApiToken: pickNonBlank(pFp.auddApiToken, sFp.auddApiToken),
    acrHost: pickNonBlank(pFp.acrHost, sFp.acrHost),
    acrAccessKey: pickNonBlank(pFp.acrAccessKey, sFp.acrAccessKey),
    acrAccessSecret: pickNonBlank(pFp.acrAccessSecret, sFp.acrAccessSecret)
  };

  const hasValidFshare = (f) => Boolean(f && String(f.email || '').trim() && String(f.password || '').length > 0);
  const mergedFshare = hasValidFshare(primary.fshareVip)
    ? primary.fshareVip
    : (hasValidFshare(secondary.fshareVip) ? secondary.fshareVip : null);

  return {
    aiKeys: Array.from(mergedMap.values()),
    fingerprintConfig: mergedFp,
    fshareVip: mergedFshare,
    updatedAtEpochMs: Math.max(
      Number(local.updatedAtEpochMs || 0),
      Number(remote.updatedAtEpochMs || 0),
      Date.now()
    )
  };
}

function mergeUserSettingsPayload(latestRemoteRow, userId, patch, nowIso) {
  const base = latestRemoteRow && typeof latestRemoteRow === 'object' ? { ...latestRemoteRow } : {};
  return {
    ...base,
    user_id: userId,
    theme_mode: patch.theme_mode !== undefined ? patch.theme_mode : (base.theme_mode || 'system'),
    dynamic_color: patch.dynamic_color !== undefined ? patch.dynamic_color : (base.dynamic_color !== false),
    crossfade_ms: patch.crossfade_ms !== undefined ? patch.crossfade_ms : (base.crossfade_ms || 0),
    skip_silence_enabled: patch.skip_silence_enabled !== undefined ? patch.skip_silence_enabled : Boolean(base.skip_silence_enabled),
    playback_speed: patch.playback_speed !== undefined ? patch.playback_speed : (base.playback_speed || 1.0),
    sync_tracks_metadata: patch.sync_tracks_metadata !== undefined ? patch.sync_tracks_metadata : Boolean(base.sync_tracks_metadata),
    eq_settings: base.eq_settings !== undefined ? base.eq_settings : {},
    last_handoff: base.last_handoff !== undefined ? base.last_handoff : null,
    encrypted_secrets_vault: patch.encrypted_secrets_vault !== undefined
      ? patch.encrypted_secrets_vault
      : (base.encrypted_secrets_vault || null),
    secrets_updated_at: patch.secrets_updated_at !== undefined
      ? patch.secrets_updated_at
      : (base.secrets_updated_at || null),
    updated_at: nowIso
  };
}

// ===================== ANDROID TV PAIRING CRYPTO (v1 + v2 BACKWARDS-COMPATIBLE) =====================
function normalizeTvCode(raw) {
  return String(raw || '')
    .trim()
    .toUpperCase()
    .split('')
    .filter((ch) => TV_CODE_ALPHABET.includes(ch))
    .join('');
}

function formatTvCode(raw) {
  const clean = normalizeTvCode(raw);
  if (clean.length === 12) return `${clean.slice(0, 4)}-${clean.slice(4, 8)}-${clean.slice(8, 12)}`;
  if (clean.length === 8) return `${clean.slice(0, 4)}-${clean.slice(4, 8)}`;
  return clean;
}

function parseTvPairingInput(rawInput) {
  const trimmed = String(rawInput || '').trim();
  if (!trimmed) return null;
  let candidate = trimmed;
  if (/tvpair=/i.test(trimmed)) {
    try {
      const qStart = trimmed.indexOf('?');
      const params = new URLSearchParams(qStart >= 0 ? trimmed.slice(qStart + 1).split('#')[0] : trimmed);
      candidate = params.get('tvPair') || params.get('tvpair') || trimmed;
    } catch (_) {}
  }
  const cleanCode = normalizeTvCode(candidate);
  if (cleanCode.length !== 8 && cleanCode.length !== 12) return null;
  const version = cleanCode.length === 12 ? 2 : 1;
  return {
    version,
    cleanCode,
    displayCode: formatTvCode(cleanCode),
    sessionId: cleanCode.slice(0, 6)
  };
}

async function encryptTvPairingPayloadJs(payloadObj, rawCodeOrParsed) {
  const parsed = typeof rawCodeOrParsed === 'string'
    ? parseTvPairingInput(rawCodeOrParsed)
    : rawCodeOrParsed;
  if (!parsed || (parsed.version !== 1 && parsed.version !== 2)) {
    throw new Error('Mã ghép đôi TV phải gồm 8 ký tự (XXXX-YYYY) hoặc 12 ký tự (XXXX-YYYY-ZZZZ).');
  }
  const { cryptoObj, subtle } = getCryptoSubtle();
  const salt = cryptoObj.getRandomValues(new Uint8Array(16));
  const iv = cryptoObj.getRandomValues(new Uint8Array(12));
  const iterations = parsed.version === 2 ? TV_PAIR_V2_ITER : TV_PAIR_V1_ITER;
  const domainSuffix = parsed.version === 2 ? ':music-c-tv-pair-v2' : ':music-c-tv-pair-v1';
  const secretInput = parsed.cleanCode + domainSuffix;
  const key = await deriveAesGcmKey(secretInput, salt, iterations);
  const plainBytes = new TextEncoder().encode(JSON.stringify(payloadObj));
  const ctBuf = await subtle.encrypt({ name: 'AES-GCM', iv, tagLength: 128 }, key, plainBytes);
  return JSON.stringify({
    v: parsed.version,
    kdf: 'PBKDF2-SHA256',
    iter: iterations,
    salt: bytesToB64(salt),
    iv: bytesToB64(iv),
    ct: bytesToB64(new Uint8Array(ctBuf))
  });
}

async function decryptTvPairingPayloadJs(envelopeStr, rawCode) {
  const parsed = parseTvPairingInput(rawCode);
  if (!parsed) throw new Error('Mã ghép đôi TV không hợp lệ.');
  const env = JSON.parse(String(envelopeStr || ''));
  const { v, iter, salt, iv, ct } = validateVaultEnvelope(env, [1, 2]);
  if (v === 2 && parsed.cleanCode.length !== 12) {
    throw new Error('Gói ghép đôi v2 yêu cầu mã TV 12 ký tự.');
  }
  const domainSuffix = v === 2 ? ':music-c-tv-pair-v2' : ':music-c-tv-pair-v1';
  const { subtle } = getCryptoSubtle();
  const key = await deriveAesGcmKey(parsed.cleanCode + domainSuffix, salt, iter);
  const plainBuf = await subtle.decrypt({ name: 'AES-GCM', iv, tagLength: 128 }, key, ct);
  return JSON.parse(new TextDecoder().decode(plainBuf));
}

// ===================== PURE CUE SHEET PARSER & MATCHER (v2.4.0) =====================
function decodeCueBytesJs(input) {
  if (typeof input === 'string') return input.replace(/^\uFEFF/, '');
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input || []);
  if (bytes.length === 0) return '';
  // UTF-8 BOM
  if (bytes.length >= 3 && bytes[0] === 0xEF && bytes[1] === 0xBB && bytes[2] === 0xBF) {
    return new TextDecoder('utf-8').decode(bytes.subarray(3));
  }
  // UTF-16 LE BOM
  if (bytes.length >= 2 && bytes[0] === 0xFF && bytes[1] === 0xFE) {
    return new TextDecoder('utf-16le').decode(bytes.subarray(2));
  }
  // UTF-16 BE BOM
  if (bytes.length >= 2 && bytes[0] === 0xFE && bytes[1] === 0xFF) {
    return new TextDecoder('utf-16be').decode(bytes.subarray(2));
  }
  // Strict UTF-8, fallback Windows-1252
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
  } catch (_) {
    try {
      return new TextDecoder('windows-1252').decode(bytes);
    } catch (_) {
      return new TextDecoder('latin1').decode(bytes);
    }
  }
}

function cueTimeToMsJs(mm, ss, ff) {
  const safeMin = Math.max(0, Number(mm) || 0);
  const safeSec = Math.max(0, Number(ss) || 0);
  const safeFrames = Math.max(0, Math.min(74, Number(ff) || 0));
  const totalFrames = (safeMin * 60 + safeSec) * 75 + safeFrames;
  return Math.round((totalFrames * 1000) / 75);
}

function unquoteCueValueJs(raw) {
  const s = String(raw || '').trim();
  if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) {
    return s.slice(1, -1).trim();
  }
  return s;
}

function extractCueBaseNameJs(rawPath) {
  return String(rawPath || '').trim().split(/[\\/]/).pop() || '';
}

function extractCueStemJs(fileName) {
  const base = extractCueBaseNameJs(fileName);
  const dot = base.lastIndexOf('.');
  return dot > 0 ? base.slice(0, dot).trim() : base.trim();
}

function parseCueSheetJs(rawTextOrBytes, totalAudioDurationMs = null) {
  const text = decodeCueBytesJs(rawTextOrBytes).replace(/^\uFEFF/, '');
  if (!text.trim()) throw new Error('File .cue bị rỗng.');

  let albumTitle = null;
  let albumPerformer = null;
  let genre = null;
  let date = null;
  const files = [];
  let currentFile = '';
  const rawTracks = [];
  let currentTrack = null;

  for (const rawLine of text.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;

    const remMatch = /^REM\s+([A-Za-z0-9_-]+)\s+(.+)$/i.exec(line);
    if (remMatch) {
      const key = remMatch[1].toUpperCase();
      const val = unquoteCueValueJs(remMatch[2]);
      if (key === 'GENRE' && !genre && val) genre = val;
      if (key === 'DATE' && !date && val) date = val;
      continue;
    }

    const fileQuoted = /^FILE\s+"([^"]+)"(?:\s+\S.*)?$/i.exec(line);
    if (fileQuoted) {
      currentFile = fileQuoted[1].trim();
      if (currentFile && !files.includes(currentFile)) files.push(currentFile);
      continue;
    }
    if (/^FILE\s+/i.test(line)) {
      const fileUnquoted = /^FILE\s+(\S+)(?:\s+\S.*)?$/i.exec(line);
      if (fileUnquoted) {
        currentFile = unquoteCueValueJs(fileUnquoted[1]);
        if (currentFile && !files.includes(currentFile)) files.push(currentFile);
        continue;
      }
    }

    const trackMatch = /^TRACK\s+(\d{1,3})\s+(\S+)$/i.exec(line);
    if (trackMatch) {
      currentTrack = {
        trackNumber: Number(trackMatch[1]),
        fileName: currentFile,
        isAudio: trackMatch[2].toUpperCase() === 'AUDIO',
        title: null,
        performer: null,
        index00Ms: null,
        index01Ms: null
      };
      rawTracks.push(currentTrack);
      continue;
    }

    const idxMatch = /^INDEX\s+(\d{1,2})\s+(\d{1,4}):(\d{1,2}):(\d{1,2})\b/i.exec(line);
    if (idxMatch && currentTrack) {
      const idxNum = Number(idxMatch[1]);
      const ms = cueTimeToMsJs(idxMatch[2], idxMatch[3], idxMatch[4]);
      if (idxNum === 0 && currentTrack.index00Ms === null) currentTrack.index00Ms = ms;
      if (idxNum === 1) currentTrack.index01Ms = ms;
      continue;
    }

    const dirMatch = /^(TITLE|PERFORMER)\s+(.+)$/i.exec(line);
    if (dirMatch) {
      const kind = dirMatch[1].toUpperCase();
      const val = unquoteCueValueJs(dirMatch[2]);
      if (!val) continue;
      if (kind === 'TITLE') {
        if (!currentTrack) { if (!albumTitle) albumTitle = val; }
        else if (!currentTrack.title) currentTrack.title = val;
      } else if (kind === 'PERFORMER') {
        if (!currentTrack) { if (!albumPerformer) albumPerformer = val; }
        else if (!currentTrack.performer) currentTrack.performer = val;
      }
    }
  }

  const audioTracks = rawTracks.filter((t) => t.isAudio && (t.index01Ms !== null || t.index00Ms !== null));
  if (audioTracks.length === 0) throw new Error('File .cue không chứa TRACK AUDIO hợp lệ nào.');

  const tracks = audioTracks.map((t, idx) => {
    const startMs = t.index01Ms !== null ? t.index01Ms : (t.index00Ms || 0);
    const next = audioTracks[idx + 1];
    const nextSameFile = next && next.fileName.toLowerCase() === t.fileName.toLowerCase() ? next : null;
    const nextStartMs = nextSameFile ? (nextSameFile.index01Ms !== null ? nextSameFile.index01Ms : nextSameFile.index00Ms) : null;
    let endMs = null;
    if (nextStartMs !== null && nextStartMs > startMs) {
      endMs = nextStartMs;
    } else if (!nextSameFile && Number.isFinite(totalAudioDurationMs) && totalAudioDurationMs > startMs) {
      endMs = totalAudioDurationMs;
    }
    const durationMs = endMs !== null && endMs > startMs ? endMs - startMs : 0;
    return {
      trackNumber: t.trackNumber,
      title: t.title || `Track ${String(t.trackNumber).padStart(2, '0')}`,
      performer: t.performer || albumPerformer || '',
      fileName: t.fileName,
      startMs,
      pregapStartMs: t.index00Ms,
      endMs,
      durationMs
    };
  });

  return { albumTitle, albumPerformer, genre, date, files, tracks };
}

function matchCueAudioFileJs(cueFileName, refFileName, candidates, totalCueCount = 1) {
  if (!Array.isArray(candidates) || candidates.length === 0) return null;
  const refBase = refFileName ? extractCueBaseNameJs(refFileName).toLowerCase() : '';
  const refStem = refBase ? extractCueStemJs(refBase).toLowerCase() : '';

  if (refBase) {
    const exact = candidates.find((c) => extractCueBaseNameJs(c.name).toLowerCase() === refBase);
    if (exact) return exact;
  }
  if (refStem) {
    const stemMatch = candidates.find((c) => extractCueStemJs(c.name).toLowerCase() === refStem);
    if (stemMatch) return stemMatch;
  }
  const cueNoExt = extractCueBaseNameJs(cueFileName).replace(/\.cue$/i, '').trim().toLowerCase();
  const cueStem = extractCueStemJs(cueNoExt).toLowerCase();
  const byCueName = candidates.find((c) => {
    const cb = extractCueBaseNameJs(c.name).toLowerCase();
    const cs = extractCueStemJs(cb).toLowerCase();
    return cb === cueNoExt || cs === cueNoExt || cs === cueStem;
  });
  if (byCueName) return byCueName;

  if (totalCueCount === 1 && candidates.length === 1) return candidates[0];
  return null;
}

function expandDriveFolderWithCuesJs(audioFiles, parsedCues, defaultAlbumName, defaultArtist) {
  if (!Array.isArray(audioFiles) || audioFiles.length === 0) return [];
  if (!Array.isArray(parsedCues) || parsedCues.length === 0) {
    return audioFiles.map((f) => ({ isCue: false, file: f }));
  }

  const matchedIds = new Set();
  const result = [];
  for (const entry of parsedCues) {
    const sheet = entry.sheet;
    if (!sheet || !Array.isArray(sheet.tracks)) continue;
    const byFile = new Map();
    for (const tr of sheet.tracks) {
      const key = tr.fileName || '';
      if (!byFile.has(key)) byFile.set(key, []);
      byFile.get(key).push(tr);
    }
    for (const [refFile, cueTracks] of byFile.entries()) {
      const matched = matchCueAudioFileJs(entry.cueFileName, refFile, audioFiles, parsedCues.length);
      if (!matched || matchedIds.has(matched.id)) continue;
      matchedIds.add(matched.id);
      const albumTitle = sheet.albumTitle || defaultAlbumName;
      for (const ct of cueTracks) {
        result.push({
          isCue: true,
          file: matched,
          cueTrack: ct,
          albumTitle,
          artist: ct.performer || sheet.albumPerformer || defaultArtist
        });
      }
    }
  }
  for (const f of audioFiles) {
    if (!matchedIds.has(f.id)) {
      result.push({ isCue: false, file: f });
    }
  }
  return result;
}

// ===================== PURE PARAMETRIC EQ / AUTOEQ / CUE EXPORTER (100% parity with Android) =====================
const PEQ_MAX_BANDS = 10;
const PEQ_MIN_FREQ_HZ = 20;
const PEQ_MAX_FREQ_HZ = 20000;
const PEQ_MIN_GAIN_DB = -24;
const PEQ_MAX_GAIN_DB = 24;
const PEQ_MIN_PREAMP_DB = -24;
const PEQ_MAX_PREAMP_DB = 12;
const PEQ_MIN_Q = 0.1;
const PEQ_MAX_Q = 20.0;

const BUILT_IN_AUTOEQ_CATALOG_JS = [
  {
    id: 'autoeq_sony_wh1000xm5',
    brand: 'Sony',
    modelName: 'WH-1000XM5',
    formFactor: 'Over-Ear',
    targetCurve: 'Harman Over-Ear 2018',
    preampDb: -4.2,
    bands: [
      { freqHz: 105, gainDb: -3.6, q: 0.70, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 190, gainDb: -2.8, q: 1.15, filterType: 'PEAK', enabled: true },
      { freqHz: 420, gainDb: 1.8, q: 1.40, filterType: 'PEAK', enabled: true },
      { freqHz: 1150, gainDb: -1.6, q: 1.90, filterType: 'PEAK', enabled: true },
      { freqHz: 2450, gainDb: 3.8, q: 1.65, filterType: 'PEAK', enabled: true },
      { freqHz: 4300, gainDb: 2.2, q: 2.30, filterType: 'PEAK', enabled: true },
      { freqHz: 6800, gainDb: -2.1, q: 3.20, filterType: 'PEAK', enabled: true },
      { freqHz: 10500, gainDb: 2.4, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_sony_wh1000xm4',
    brand: 'Sony',
    modelName: 'WH-1000XM4',
    formFactor: 'Over-Ear',
    targetCurve: 'Harman Over-Ear 2018',
    preampDb: -4.6,
    bands: [
      { freqHz: 105, gainDb: -4.5, q: 0.70, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 210, gainDb: -3.4, q: 1.10, filterType: 'PEAK', enabled: true },
      { freqHz: 520, gainDb: 1.5, q: 1.50, filterType: 'PEAK', enabled: true },
      { freqHz: 1500, gainDb: -1.8, q: 2.00, filterType: 'PEAK', enabled: true },
      { freqHz: 2950, gainDb: 4.2, q: 1.60, filterType: 'PEAK', enabled: true },
      { freqHz: 5200, gainDb: -2.6, q: 3.50, filterType: 'PEAK', enabled: true },
      { freqHz: 7900, gainDb: 2.5, q: 2.80, filterType: 'PEAK', enabled: true },
      { freqHz: 11000, gainDb: 2.0, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_sony_wf1000xm5',
    brand: 'Sony',
    modelName: 'WF-1000XM5',
    formFactor: 'True Wireless',
    targetCurve: 'Harman In-Ear 2019',
    preampDb: -4.0,
    bands: [
      { freqHz: 95, gainDb: -1.2, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 220, gainDb: -2.0, q: 1.30, filterType: 'PEAK', enabled: true },
      { freqHz: 1200, gainDb: -1.1, q: 1.80, filterType: 'PEAK', enabled: true },
      { freqHz: 2700, gainDb: 2.6, q: 1.90, filterType: 'PEAK', enabled: true },
      { freqHz: 4600, gainDb: 3.5, q: 2.10, filterType: 'PEAK', enabled: true },
      { freqHz: 7400, gainDb: -1.8, q: 3.40, filterType: 'PEAK', enabled: true },
      { freqHz: 10500, gainDb: 2.4, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_airpods_pro_2',
    brand: 'Apple',
    modelName: 'AirPods Pro 2',
    formFactor: 'True Wireless',
    targetCurve: 'Harman In-Ear 2019',
    preampDb: -3.4,
    bands: [
      { freqHz: 85, gainDb: 1.6, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 250, gainDb: -1.8, q: 1.20, filterType: 'PEAK', enabled: true },
      { freqHz: 1100, gainDb: -1.2, q: 1.60, filterType: 'PEAK', enabled: true },
      { freqHz: 2900, gainDb: 1.9, q: 2.00, filterType: 'PEAK', enabled: true },
      { freqHz: 4800, gainDb: 2.8, q: 2.40, filterType: 'PEAK', enabled: true },
      { freqHz: 6900, gainDb: -2.2, q: 3.60, filterType: 'PEAK', enabled: true },
      { freqHz: 11500, gainDb: 2.0, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_sennheiser_hd600',
    brand: 'Sennheiser',
    modelName: 'HD 600',
    formFactor: 'Over-Ear',
    targetCurve: 'Harman Over-Ear 2018',
    preampDb: -6.2,
    bands: [
      { freqHz: 105, gainDb: 5.8, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 185, gainDb: -1.6, q: 1.20, filterType: 'PEAK', enabled: true },
      { freqHz: 1250, gainDb: -1.0, q: 1.70, filterType: 'PEAK', enabled: true },
      { freqHz: 3300, gainDb: -2.4, q: 2.20, filterType: 'PEAK', enabled: true },
      { freqHz: 5400, gainDb: 1.6, q: 2.60, filterType: 'PEAK', enabled: true },
      { freqHz: 8000, gainDb: -1.4, q: 3.50, filterType: 'PEAK', enabled: true },
      { freqHz: 11000, gainDb: 2.2, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_sennheiser_hd650',
    brand: 'Sennheiser',
    modelName: 'HD 650 / HD 6XX',
    formFactor: 'Over-Ear',
    targetCurve: 'Harman Over-Ear 2018',
    preampDb: -6.0,
    bands: [
      { freqHz: 105, gainDb: 5.4, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 210, gainDb: -2.2, q: 1.10, filterType: 'PEAK', enabled: true },
      { freqHz: 1150, gainDb: -1.1, q: 1.60, filterType: 'PEAK', enabled: true },
      { freqHz: 3100, gainDb: -1.6, q: 2.00, filterType: 'PEAK', enabled: true },
      { freqHz: 5600, gainDb: 2.1, q: 2.40, filterType: 'PEAK', enabled: true },
      { freqHz: 10000, gainDb: 2.8, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_ath_m50x',
    brand: 'Audio-Technica',
    modelName: 'ATH-M50x',
    formFactor: 'Over-Ear',
    targetCurve: 'Harman Over-Ear 2018',
    preampDb: -4.8,
    bands: [
      { freqHz: 105, gainDb: -2.4, q: 0.70, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 160, gainDb: -2.6, q: 1.30, filterType: 'PEAK', enabled: true },
      { freqHz: 360, gainDb: 2.8, q: 1.40, filterType: 'PEAK', enabled: true },
      { freqHz: 1800, gainDb: -1.8, q: 2.10, filterType: 'PEAK', enabled: true },
      { freqHz: 3400, gainDb: 2.6, q: 2.20, filterType: 'PEAK', enabled: true },
      { freqHz: 4900, gainDb: -3.8, q: 3.80, filterType: 'PEAK', enabled: true },
      { freqHz: 7600, gainDb: 3.2, q: 2.90, filterType: 'PEAK', enabled: true },
      { freqHz: 10500, gainDb: -1.8, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_moondrop_aria',
    brand: 'Moondrop',
    modelName: 'Aria / Aria 2',
    formFactor: 'In-Ear (IEM)',
    targetCurve: 'Harman In-Ear 2019',
    preampDb: -3.2,
    bands: [
      { freqHz: 95, gainDb: 1.4, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 220, gainDb: -1.5, q: 1.25, filterType: 'PEAK', enabled: true },
      { freqHz: 1450, gainDb: -1.0, q: 1.80, filterType: 'PEAK', enabled: true },
      { freqHz: 3100, gainDb: 1.8, q: 2.10, filterType: 'PEAK', enabled: true },
      { freqHz: 5200, gainDb: -2.2, q: 3.50, filterType: 'PEAK', enabled: true },
      { freqHz: 8200, gainDb: -1.8, q: 4.00, filterType: 'PEAK', enabled: true },
      { freqHz: 11500, gainDb: 2.2, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_moondrop_chu2',
    brand: 'Moondrop',
    modelName: 'Chu II',
    formFactor: 'In-Ear (IEM)',
    targetCurve: 'Harman In-Ear 2019',
    preampDb: -2.8,
    bands: [
      { freqHz: 100, gainDb: 0.8, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 260, gainDb: -1.4, q: 1.30, filterType: 'PEAK', enabled: true },
      { freqHz: 1700, gainDb: 1.2, q: 1.80, filterType: 'PEAK', enabled: true },
      { freqHz: 3200, gainDb: 1.9, q: 2.20, filterType: 'PEAK', enabled: true },
      { freqHz: 6200, gainDb: -2.6, q: 3.60, filterType: 'PEAK', enabled: true },
      { freqHz: 11000, gainDb: 1.8, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_truthear_hexa',
    brand: 'Truthear',
    modelName: 'Hexa',
    formFactor: 'In-Ear (IEM)',
    targetCurve: 'Harman In-Ear 2019',
    preampDb: -4.2,
    bands: [
      { freqHz: 105, gainDb: 3.6, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 280, gainDb: -1.0, q: 1.40, filterType: 'PEAK', enabled: true },
      { freqHz: 1600, gainDb: -0.8, q: 1.90, filterType: 'PEAK', enabled: true },
      { freqHz: 3400, gainDb: 1.4, q: 2.20, filterType: 'PEAK', enabled: true },
      { freqHz: 6500, gainDb: -1.6, q: 3.40, filterType: 'PEAK', enabled: true },
      { freqHz: 12000, gainDb: 1.5, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  },
  {
    id: 'autoeq_koss_porta_pro',
    brand: 'Koss',
    modelName: 'Porta Pro',
    formFactor: 'On-Ear',
    targetCurve: 'Harman Over-Ear 2018',
    preampDb: -6.4,
    bands: [
      { freqHz: 55, gainDb: 4.2, q: 0.71, filterType: 'LOW_SHELF', enabled: true },
      { freqHz: 165, gainDb: -4.8, q: 0.95, filterType: 'PEAK', enabled: true },
      { freqHz: 650, gainDb: 1.4, q: 1.40, filterType: 'PEAK', enabled: true },
      { freqHz: 2100, gainDb: -1.6, q: 2.00, filterType: 'PEAK', enabled: true },
      { freqHz: 3800, gainDb: 4.5, q: 1.80, filterType: 'PEAK', enabled: true },
      { freqHz: 6800, gainDb: 3.2, q: 2.40, filterType: 'PEAK', enabled: true },
      { freqHz: 10500, gainDb: 3.0, q: 0.71, filterType: 'HIGH_SHELF', enabled: true }
    ]
  }
];

function normalizePeqFilterTypeJs(raw) {
  const token = String(raw || '').trim().toUpperCase();
  if (token === 'PK' || token === 'PEQ' || token === 'PEAK') return 'PEAK';
  if (token === 'LS' || token === 'LSC' || token === 'LSQ' || token === 'LOW_SHELF' || token === 'LOWSHELF') return 'LOW_SHELF';
  if (token === 'HS' || token === 'HSC' || token === 'HSQ' || token === 'HIGH_SHELF' || token === 'HIGHSHELF') return 'HIGH_SHELF';
  return null;
}

function sanitizePeqBandJs(raw) {
  const filterType = normalizePeqFilterTypeJs(raw && raw.filterType) || 'PEAK';
  const f = Number(raw && raw.freqHz);
  const g = Number(raw && raw.gainDb);
  const q = Number(raw && raw.q);
  const defaultQ = filterType === 'PEAK' ? 1.41 : 0.7071;
  return {
    freqHz: Number.isFinite(f) ? Math.min(PEQ_MAX_FREQ_HZ, Math.max(PEQ_MIN_FREQ_HZ, f)) : 1000,
    gainDb: Number.isFinite(g) ? Math.min(PEQ_MAX_GAIN_DB, Math.max(PEQ_MIN_GAIN_DB, g)) : 0,
    q: Number.isFinite(q) && q > 0 ? Math.min(PEQ_MAX_Q, Math.max(PEQ_MIN_Q, q)) : defaultQ,
    filterType,
    enabled: raw && raw.enabled !== undefined ? Boolean(raw.enabled) : true
  };
}

function encodePeqBandsJsonJs(bands) {
  if (!Array.isArray(bands) || bands.length === 0) return null;
  const normalized = bands.slice(0, PEQ_MAX_BANDS).map(sanitizePeqBandJs);
  return JSON.stringify(normalized);
}

function decodePeqBandsJsonJs(rawJson) {
  if (!rawJson) return [];
  try {
    const parsed = typeof rawJson === 'string' ? JSON.parse(rawJson) : rawJson;
    if (!Array.isArray(parsed)) return [];
    return parsed.slice(0, PEQ_MAX_BANDS).map(sanitizePeqBandJs);
  } catch (_) {
    return [];
  }
}

function parseAutoEqTextJs(rawText, suggestedName = null) {
  const lines = String(rawText || '').replace(/^\uFEFF/, '').split(/\r?\n/);
  let preampDb = 0;
  let parsedName = suggestedName ? String(suggestedName).trim() : null;
  const bands = [];
  let disabledFilterCount = 0;
  let truncatedFilterCount = 0;

  const preampRe = /^Preamp\s*:\s*([+-]?\d+(?:[.,]\d+)?)\s*(?:dB)?\b/i;
  const filterRe = /^Filter(?:\s+\d+)?\s*:\s*(ON|OFF)\s+([A-Za-z_]+)\b(.*)$/i;
  const fcRe = /\bFc\s+([+-]?\d+(?:[.,]\d+)?)\s*(kHz|Hz)?\b/i;
  const gainRe = /\bGain\s+([+-]?\d+(?:[.,]\d+)?)\s*(?:dB)?\b/i;
  const qRe = /\bQ\s+([+-]?\d+(?:[.,]\d+)?)\b/i;

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) continue;
    if (line.startsWith('#') || line.startsWith('//')) {
      const comment = line.replace(/^#+\s*|^\/\/\s*/, '').trim();
      if (!parsedName && comment && comment.length <= 80 && !/^(preamp|filter)/i.test(comment)) {
        parsedName = comment;
      }
      continue;
    }
    const pm = line.match(preampRe);
    if (pm) {
      const val = Number(pm[1].replace(',', '.'));
      if (Number.isFinite(val)) {
        preampDb = Math.min(PEQ_MAX_PREAMP_DB, Math.max(PEQ_MIN_PREAMP_DB, val));
      }
      continue;
    }
    const fm = line.match(filterRe);
    if (!fm) continue;
    const isOn = fm[1].toUpperCase() === 'ON';
    if (!isOn) {
      disabledFilterCount++;
      continue;
    }
    const filterType = normalizePeqFilterTypeJs(fm[2]);
    if (!filterType) continue;
    const rest = fm[3] || '';
    const fcMatch = rest.match(fcRe);
    const gainMatch = rest.match(gainRe);
    if (!fcMatch || !gainMatch) continue;
    let fcVal = Number(fcMatch[1].replace(',', '.'));
    if (!Number.isFinite(fcVal)) continue;
    if (fcMatch[2] && fcMatch[2].toLowerCase() === 'khz') fcVal *= 1000;
    const gainVal = Number(gainMatch[1].replace(',', '.'));
    if (!Number.isFinite(gainVal)) continue;
    const qMatch = rest.match(qRe);
    const defaultQ = filterType === 'PEAK' ? 1.41 : 0.7071;
    const qVal = qMatch ? Number(qMatch[1].replace(',', '.')) : defaultQ;

    if (bands.length >= PEQ_MAX_BANDS) {
      truncatedFilterCount++;
      continue;
    }
    bands.push(sanitizePeqBandJs({
      freqHz: fcVal,
      gainDb: gainVal,
      q: Number.isFinite(qVal) && qVal > 0 ? qVal : defaultQ,
      filterType,
      enabled: true
    }));
  }

  return {
    suggestedName: parsedName || null,
    preampDb: Math.round(preampDb * 10) / 10,
    bands,
    disabledFilterCount,
    truncatedFilterCount
  };
}

function exportAutoEqTextJs(presetName, preampDb, bands) {
  const out = [];
  const cleanTitle = String(presetName || '').trim();
  if (cleanTitle) out.push(`# ${cleanTitle}`);
  const safePreamp = Math.min(PEQ_MAX_PREAMP_DB, Math.max(PEQ_MIN_PREAMP_DB, Number(preampDb) || 0));
  out.push(`Preamp: ${safePreamp.toFixed(1)} dB`);
  (Array.isArray(bands) ? bands : []).slice(0, PEQ_MAX_BANDS).forEach((raw, idx) => {
    const b = sanitizePeqBandJs(raw);
    const state = b.enabled ? 'ON' : 'OFF';
    const typeToken = b.filterType === 'LOW_SHELF' ? 'LSC' : (b.filterType === 'HIGH_SHELF' ? 'HSC' : 'PK');
    const fcStr = Math.abs(b.freqHz - Math.round(b.freqHz)) < 0.05 ? String(Math.round(b.freqHz)) : b.freqHz.toFixed(1);
    out.push(`Filter ${idx + 1}: ${state} ${typeToken} Fc ${fcStr} Hz Gain ${b.gainDb.toFixed(1)} dB Q ${b.q.toFixed(2)}`);
  });
  return out.join('\n');
}

function computeBiquadCoeffsJs(band, sampleRateHz = 48000) {
  const b = sanitizePeqBandJs(band);
  if (!b.enabled || Math.abs(b.gainDb) < 0.05 || b.freqHz <= 10 || b.freqHz >= sampleRateHz * 0.48) {
    return null;
  }
  const A = Math.pow(10, b.gainDb / 40);
  const w0 = (2 * Math.PI * b.freqHz) / sampleRateHz;
  const cosW0 = Math.cos(w0);
  const sinW0 = Math.sin(w0);
  const alpha = sinW0 / (2 * Math.min(20, Math.max(0.1, b.q)));

  let b0, b1, b2, a0, a1, a2;
  if (b.filterType === 'LOW_SHELF') {
    const twoSqrtAAlpha = 2 * Math.sqrt(A) * alpha;
    a0 = (A + 1) + (A - 1) * cosW0 + twoSqrtAAlpha;
    b0 = (A * ((A + 1) - (A - 1) * cosW0 + twoSqrtAAlpha)) / a0;
    b1 = (2 * A * ((A - 1) - (A + 1) * cosW0)) / a0;
    b2 = (A * ((A + 1) - (A - 1) * cosW0 - twoSqrtAAlpha)) / a0;
    a1 = (-2 * ((A - 1) + (A + 1) * cosW0)) / a0;
    a2 = ((A + 1) + (A - 1) * cosW0 - twoSqrtAAlpha) / a0;
  } else if (b.filterType === 'HIGH_SHELF') {
    const twoSqrtAAlpha = 2 * Math.sqrt(A) * alpha;
    a0 = (A + 1) - (A - 1) * cosW0 + twoSqrtAAlpha;
    b0 = (A * ((A + 1) + (A - 1) * cosW0 + twoSqrtAAlpha)) / a0;
    b1 = (-2 * A * ((A - 1) + (A + 1) * cosW0)) / a0;
    b2 = (A * ((A + 1) + (A - 1) * cosW0 - twoSqrtAAlpha)) / a0;
    a1 = (2 * ((A - 1) - (A + 1) * cosW0)) / a0;
    a2 = ((A + 1) - (A - 1) * cosW0 - twoSqrtAAlpha) / a0;
  } else {
    a0 = 1 + alpha / A;
    b0 = (1 + alpha * A) / a0;
    b1 = (-2 * cosW0) / a0;
    b2 = (1 - alpha * A) / a0;
    a1 = (-2 * cosW0) / a0;
    a2 = (1 - alpha / A) / a0;
  }
  return { b0, b1, b2, a1, a2 };
}

function biquadMagnitudeDbJs(coeffs, freqHz, sampleRateHz = 48000) {
  if (!coeffs) return 0;
  const w = (2 * Math.PI * freqHz) / sampleRateHz;
  const cosW = Math.cos(w);
  const sinW = Math.sin(w);
  const cos2W = Math.cos(2 * w);
  const sin2W = Math.sin(2 * w);
  const numRe = coeffs.b0 + coeffs.b1 * cosW + coeffs.b2 * cos2W;
  const numIm = -coeffs.b1 * sinW - coeffs.b2 * sin2W;
  const denRe = 1 + coeffs.a1 * cosW + coeffs.a2 * cos2W;
  const denIm = -coeffs.a1 * sinW - coeffs.a2 * sin2W;
  const numSq = numRe * numRe + numIm * numIm;
  const denSq = Math.max(1e-24, denRe * denRe + denIm * denIm);
  return 10 * Math.log10(Math.max(1e-24, numSq / denSq));
}

function samplePeqCurveDbJs(bands, frequenciesHz, sampleRateHz = 48000, preampDb = 0) {
  const filters = (Array.isArray(bands) ? bands : [])
    .slice(0, PEQ_MAX_BANDS)
    .map((b) => computeBiquadCoeffsJs(b, sampleRateHz))
    .filter(Boolean);
  const pre = Number(preampDb) || 0;
  return frequenciesHz.map((f) => {
    let total = pre;
    for (const c of filters) {
      total += biquadMagnitudeDbJs(c, f, sampleRateHz);
    }
    return total;
  });
}

function recommendPeqPreampDbJs(bands, sampleRateHz = 48000, headroomDb = 0.5) {
  const active = (Array.isArray(bands) ? bands : [])
    .slice(0, PEQ_MAX_BANDS)
    .map(sanitizePeqBandJs)
    .filter((b) => b.enabled && Math.abs(b.gainDb) >= 0.05);
  if (active.length === 0) return 0;
  const logMin = Math.log(20);
  const logMax = Math.log(20000);
  const count = 96;
  const freqs = [];
  for (let i = 0; i < count; i++) {
    freqs.push(Math.exp(logMin + (i / (count - 1)) * (logMax - logMin)));
  }
  for (const b of active) {
    freqs.push(Math.min(sampleRateHz * 0.45, Math.max(20, b.freqHz)));
  }
  const curve = samplePeqCurveDbJs(active, freqs, sampleRateHz, 0);
  const maxPeak = curve.reduce((m, v) => (v > m ? v : m), -Infinity);
  if (!Number.isFinite(maxPeak) || maxPeak <= 0.05) return 0;
  const safeHeadroom = Math.min(3.0, Math.max(0, Number(headroomDb) || 0));
  const raw = -(Math.ceil((maxPeak + safeHeadroom) * 10) / 10);
  return Math.max(PEQ_MIN_PREAMP_DB, Math.min(0, raw));
}

function msToCueTimeJs(ms) {
  const safeMs = Math.max(0, Number(ms) || 0);
  const totalFrames = Math.round((safeMs * 75) / 1000);
  const frames = totalFrames % 75;
  const totalSec = Math.floor(totalFrames / 75);
  const secs = totalSec % 60;
  const mins = Math.floor(totalSec / 60);
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}:${String(frames).padStart(2, '0')}`;
}

function escapeCueQuoteJs(text) {
  return String(text || '').replace(/"/g, "'").replace(/[\r\n]+/g, ' ').trim();
}

function exportCueSheetTextJs({ albumTitle = '', albumPerformer = '', fileName = 'disc.flac', genre = '', date = '', tracks = [] }) {
  const out = [];
  if (genre && String(genre).trim()) out.push(`REM GENRE "${escapeCueQuoteJs(genre)}"`);
  if (date && String(date).trim()) out.push(`REM DATE ${escapeCueQuoteJs(date)}`);
  if (albumPerformer && String(albumPerformer).trim()) out.push(`PERFORMER "${escapeCueQuoteJs(albumPerformer)}"`);
  if (albumTitle && String(albumTitle).trim()) out.push(`TITLE "${escapeCueQuoteJs(albumTitle)}"`);
  const safeFile = escapeCueQuoteJs(fileName || 'disc.flac');
  const fileType = /\.mp3$/i.test(safeFile) ? 'MP3' : 'WAVE';
  out.push(`FILE "${safeFile}" ${fileType}`);

  const sorted = (Array.isArray(tracks) ? tracks : []).slice().sort((a, b) => {
    const na = Number(a.trackNumber || a.cue_track_number || 0);
    const nb = Number(b.trackNumber || b.cue_track_number || 0);
    if (na !== nb) return na - nb;
    return Number(a.startMs ?? a.cue_start_ms ?? 0) - Number(b.startMs ?? b.cue_start_ms ?? 0);
  });

  sorted.forEach((tr, idx) => {
    const num = Number(tr.trackNumber || tr.cue_track_number || (idx + 1));
    const title = escapeCueQuoteJs(tr.title || `Track ${String(num).padStart(2, '0')}`);
    const performer = escapeCueQuoteJs(tr.performer || tr.artist || albumPerformer || '');
    const startMs = Math.max(0, Number(tr.startMs ?? tr.cue_start_ms ?? 0));
    const pregapMs = tr.pregapStartMs != null ? Number(tr.pregapStartMs) : null;
    out.push(`  TRACK ${String(num).padStart(2, '0')} AUDIO`);
    out.push(`    TITLE "${title}"`);
    if (performer) out.push(`    PERFORMER "${performer}"`);
    if (pregapMs != null && Number.isFinite(pregapMs) && pregapMs >= 0 && pregapMs < startMs) {
      out.push(`    INDEX 00 ${msToCueTimeJs(pregapMs)}`);
    }
    out.push(`    INDEX 01 ${msToCueTimeJs(startMs)}`);
  });
  return out.join('\n') + '\n';
}

if (typeof module !== 'undefined' && module.exports) {
  module.exports = {
    buildTrackFingerprint,
    parseLyricsSourceMeta,
    parseLrcLines,
    stripLrcTimestamps,
    shiftLrcOffset,
    formatLrcTimestamp,
    resolveUniqueFileName,
    debounce,
    appendOrderTieBreaker,
    classifyLink,
    resolveRootOriginLabel,
    isGenericAlbumName,
    isSafeDuplicateReadOnlySource,
    validateVaultEnvelope,
    encryptVaultJs,
    decryptVaultJs,
    mergeSecretsBundlesJs,
    mergeUserSettingsPayload,
    normalizeTvCode,
    formatTvCode,
    parseTvPairingInput,
    encryptTvPairingPayloadJs,
    decryptTvPairingPayloadJs,
    decodeCueBytesJs,
    cueTimeToMsJs,
    parseCueSheetJs,
    matchCueAudioFileJs,
    expandDriveFolderWithCuesJs,
    BUILT_IN_AUTOEQ_CATALOG_JS,
    sanitizePeqBandJs,
    encodePeqBandsJsonJs,
    decodePeqBandsJsonJs,
    parseAutoEqTextJs,
    exportAutoEqTextJs,
    samplePeqCurveDbJs,
    recommendPeqPreampDbJs,
    msToCueTimeJs,
    exportCueSheetTextJs
  };
}

// Browser runtime guard so Node unit tests can import pure functions cleanly
if (typeof window !== 'undefined' && typeof document !== 'undefined') {
  // ===================== STATE =====================
  let session = null;
  let activeRefreshPromise = null;
  let savedSources = [];
  let allTracks = [];
  let lyricsByFingerprint = new Map();
  let albums = [];
  let currentSettingsRow = null;
  let syncedEqPresets = [];

  let activeView = 'library'; // 'library' | 'sources' | 'merge' | 'lyrics' | 'peq' | 'settings'
  let activeSettingsSubtab = 'general'; // 'general' | 'keys' | 'tv'
  let librarySubtab = 'albums'; // 'albums' | 'tracks' | 'favorites'
  let libraryFilter = 'all';
  let openAlbumId = null;

  // Multi-Cloud Sources state (merged from Companion)
  let selectedSourceIds = new Set();
  let expandedGroupKeys = new Set();
  let groupSourcesMode = true;

  // E2E API Keys Vault state (merged from Companion)
  let unlockedVault = createEmptyVault();
  let isVaultUnlocked = false;
  let lastLoadedVaultEnvelope = null;
  let vaultDeletedAiKeys = new Set();

  // Android TV Pairing state
  let pendingTvPairCode = null;

  // Drive OAuth state
  let driveAuth = { accessToken: '', expiresAtMs: 0, email: '', displayName: '' };
  let activeDriveRefreshPromise = null;
  let deferredPwaPrompt = null;

  // Merge Organizer state
  let mergeThreshold = 2;
  let mergeSelectedIds = new Set();
  let mergeExpandedIds = new Set();
  let readOnlyAuditMap = new Map(); // albumId -> { status: 'playable' | 'blocked' | 'error', count, error, folderId }
  let isMerging = false;
  let isBulkScanning = false;
  let scanningAlbumIds = new Set();
  let trackToAlbumId = new Map();

  // Lyrics Studio state
  let lyricsFilter = 'all';
  let lyricsAlbumFilter = 'all';
  let lyricsCollapsedAlbums = new Set();
  let selectedLyricsTrackId = null;
  let tapSyncActive = false;
  let tapSyncLines = [];
  let tapSyncCursor = 0;
  let lastActiveKaraokeIdx = -1;

  // Player state
  const audioEl = document.getElementById('audioEngine');
  let queue = [];
  let queueIndex = -1;
  let isShuffle = false;
  let repeatMode = 'off'; // 'off' | 'all' | 'one'
  let activeObjectUrl = null;
  let activePlaybackRequestId = 0;
  let activePlaybackAbortController = null;
  let activeLoadedSourceKey = '';
  let activeCueMetaByTrackId = loadCueMetaCache();

  // Parametric EQ (Web Audio API) & CUE Editor state
  let peqState = loadStudioPeqState();
  let peqCatalogQuery = '';
  let peqCatalogForm = 'all';
  let webAudioCtx = null;
  let webAudioSource = null;
  let webAudioPreamp = null;
  let webAudioFilters = [];
  let webAudioLimiter = null;
  let activeStreamIsCorsSafe = true;
  let cueEditorAlbumId = null;

  function loadStudioPeqState() {
    try {
      const raw = localStorage.getItem(STORAGE_STUDIO_PEQ_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        return {
          enabled: Boolean(parsed.enabled),
          presetId: parsed.presetId || null,
          presetName: String(parsed.presetName || 'Phẳng (Flat)'),
          preampDb: Math.min(PEQ_MAX_PREAMP_DB, Math.max(PEQ_MIN_PREAMP_DB, Number(parsed.preampDb) || 0)),
          bands: decodePeqBandsJsonJs(parsed.bands || [])
        };
      }
    } catch (_) {}
    return {
      enabled: false,
      presetId: null,
      presetName: 'Phẳng (Flat)',
      preampDb: 0,
      bands: []
    };
  }

  function persistStudioPeqState() {
    try {
      localStorage.setItem(STORAGE_STUDIO_PEQ_KEY, JSON.stringify(peqState));
    } catch (_) {}
  }

  function ensureWebAudioPeqGraph() {
    if (!activeStreamIsCorsSafe && !webAudioCtx) {
      // Do not attach MediaElementAudioSourceNode on an opaque cross-origin stream (browser outputs silence per W3C spec)
      return false;
    }
    if (webAudioCtx && webAudioSource) {
      if (webAudioCtx.state === 'suspended') {
        webAudioCtx.resume().catch(() => {});
      }
      return true;
    }
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx || !audioEl) return false;
    try {
      webAudioCtx = new AudioCtx();
      webAudioSource = webAudioCtx.createMediaElementSource(audioEl);
      webAudioPreamp = webAudioCtx.createGain();
      webAudioFilters = [];
      let prev = webAudioSource;
      prev.connect(webAudioPreamp);
      prev = webAudioPreamp;

      for (let i = 0; i < PEQ_MAX_BANDS; i++) {
        const filt = webAudioCtx.createBiquadFilter();
        filt.type = 'peaking';
        filt.frequency.value = 1000;
        filt.Q.value = 1.41;
        filt.gain.value = 0;
        prev.connect(filt);
        prev = filt;
        webAudioFilters.push(filt);
      }

      // Gentle true-peak safety limiter (-0.5 dB threshold) to prevent digital clipping on PC speakers/DAC
      webAudioLimiter = webAudioCtx.createDynamicsCompressor();
      webAudioLimiter.threshold.value = -0.5;
      webAudioLimiter.knee.value = 2;
      webAudioLimiter.ratio.value = 20;
      webAudioLimiter.attack.value = 0.002;
      webAudioLimiter.release.value = 0.08;
      prev.connect(webAudioLimiter);
      webAudioLimiter.connect(webAudioCtx.destination);

      if (webAudioCtx.state === 'suspended') {
        webAudioCtx.resume().catch(() => {});
      }
      return true;
    } catch (err) {
      console.warn('Web Audio PEQ init skipped:', err);
      return false;
    }
  }

  function applyWebAudioPeq() {
    updatePeqPlayerIndicator();
    if (!peqState.enabled && !webAudioCtx) return; // Keep pure browser audio until user enables PEQ
    if (!ensureWebAudioPeqGraph()) return;

    const now = webAudioCtx.currentTime;
    const isActive = Boolean(peqState.enabled);
    const preampLin = isActive ? Math.pow(10, (Number(peqState.preampDb) || 0) / 20) : 1.0;
    webAudioPreamp.gain.setTargetAtTime(preampLin, now, 0.015);

    const maxFreq = Math.max(16000, (webAudioCtx.sampleRate || 48000) * 0.48);
    for (let i = 0; i < webAudioFilters.length; i++) {
      const node = webAudioFilters[i];
      const rawBand = isActive ? peqState.bands[i] : null;
      if (rawBand && rawBand.enabled && Math.abs(Number(rawBand.gainDb) || 0) >= 0.05) {
        const b = sanitizePeqBandJs(rawBand);
        const type = b.filterType === 'LOW_SHELF'
          ? 'lowshelf'
          : (b.filterType === 'HIGH_SHELF' ? 'highshelf' : 'peaking');
        if (node.type !== type) node.type = type;
        node.frequency.setTargetAtTime(Math.min(maxFreq, b.freqHz), now, 0.015);
        node.Q.setTargetAtTime(b.q, now, 0.015);
        node.gain.setTargetAtTime(b.gainDb, now, 0.015);
      } else {
        if (node.type !== 'peaking') node.type = 'peaking';
        node.gain.setTargetAtTime(0, now, 0.015);
      }
    }
  }

  function updatePeqPlayerIndicator() {
    const activeCount = peqState.bands.filter((b) => b.enabled && Math.abs(b.gainDb) >= 0.05).length;
    const badge = $('badgePeqStatus');
    if (badge) {
      badge.textContent = peqState.enabled ? (activeCount > 0 ? `${activeCount}B` : 'ON') : 'OFF';
      badge.classList.toggle('active-peq', Boolean(peqState.enabled));
    }
    const playerBtn = $('btnOpenPeqFromPlayer');
    if (playerBtn) {
      playerBtn.classList.toggle('active', Boolean(peqState.enabled));
      playerBtn.title = peqState.enabled
        ? `PEQ đang bật: ${peqState.presetName} (${activeCount} filter)`
        : 'Mở Parametric EQ (PEQ Studio)';
    }
  }

  function loadCueMetaCache() {
    try {
      const raw = localStorage.getItem('music_c_cue_meta_v1');
      return raw ? JSON.parse(raw) : {};
    } catch (_) {
      return {};
    }
  }

  function saveCueMetaCache() {
    try {
      localStorage.setItem('music_c_cue_meta_v1', JSON.stringify(activeCueMetaByTrackId));
    } catch (_) {}
  }

  function attachCachedCueMeta(track) {
    if (!track) return track;
    if (track.cue_start_ms != null || (track.cue_track_number && track.cue_track_number > 0)) return track;
    const cached = activeCueMetaByTrackId[track.id];
    if (!cached) return track;
    return {
      ...track,
      cue_start_ms: cached.cue_start_ms,
      cue_end_ms: cached.cue_end_ms,
      cue_track_number: cached.cue_track_number || 0,
      cue_disc_file_name: cached.cue_disc_file_name || track.cue_disc_file_name || ''
    };
  }

  function getActiveCueBounds(track) {
    if (!track) return { isCue: false, startSec: 0, endSec: null };
    const startMs = track.cue_start_ms != null ? Number(track.cue_start_ms) : null;
    const trackNum = Number(track.cue_track_number || 0);
    if (startMs === null && trackNum <= 0) {
      return { isCue: false, startSec: 0, endSec: null };
    }
    const startSec = Math.max(0, (startMs || 0) / 1000);
    const endMs = track.cue_end_ms != null ? Number(track.cue_end_ms) : null;
    const endSec = endMs !== null && endMs > (startMs || 0) ? endMs / 1000 : null;
    return { isCue: true, startSec, endSec };
  }

  function getTrackRelativeCurrentSec() {
    const track = queueIndex >= 0 ? queue[queueIndex] : null;
    const b = getActiveCueBounds(track);
    const raw = audioEl.currentTime || 0;
    return b.isCue ? Math.max(0, raw - b.startSec) : raw;
  }

  function getTrackRelativeDurationSec() {
    const track = queueIndex >= 0 ? queue[queueIndex] : null;
    const b = getActiveCueBounds(track);
    const audioDur = Number.isFinite(audioEl.duration) && audioEl.duration > 0 ? audioEl.duration : 0;
    if (!b.isCue) return audioDur;
    if (b.endSec !== null) return Math.max(0, b.endSec - b.startSec);
    if (audioDur > b.startSec) return audioDur - b.startSec;
    return track && track.duration_ms > 0 ? track.duration_ms / 1000 : 0;
  }

  function seekTrackRelativeSec(relSec) {
    const track = queueIndex >= 0 ? queue[queueIndex] : null;
    const b = getActiveCueBounds(track);
    const dur = getTrackRelativeDurationSec();
    const clamped = dur > 0 ? Math.max(0, Math.min(relSec, dur)) : Math.max(0, relSec);
    audioEl.currentTime = b.isCue ? (b.startSec + clamped) : clamped;
  }
  let isSeeking = false;
  let lastVolume = 0.9;

  // ===================== DOM & UI HELPERS =====================
  const $ = (id) => document.getElementById(id);

  function escapeHtml(str) {
    return String(str || '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function showToast(msg, isError = false) {
    const el = $('toast');
    if (!el) return;
    el.textContent = msg;
    el.className = 'toast' + (isError ? ' error' : '');
    el.style.display = 'block';
    clearTimeout(window.__studioToastTimer);
    window.__studioToastTimer = setTimeout(() => { el.style.display = 'none'; }, 4200);
  }

  function formatTime(sec) {
    if (!Number.isFinite(sec) || sec < 0) return '0:00';
    const total = Math.floor(sec);
    const m = Math.floor(total / 60);
    const s = total % 60;
    return `${m}:${s < 10 ? '0' : ''}${s}`;
  }

  function formatDurationMs(ms) {
    if (!ms || ms <= 0) return '';
    return formatTime(ms / 1000);
  }

  function detectFormatBadge(mimeType, nameOrId) {
    const m = String(mimeType || '').toLowerCase();
    const n = String(nameOrId || '').toLowerCase();
    if (m.includes('flac') || n.endsWith('.flac')) return 'FLAC';
    if (m.includes('wav') || n.endsWith('.wav')) return 'WAV';
    if (m.includes('opus') || n.endsWith('.opus')) return 'OPUS';
    if (m.includes('ogg') || n.endsWith('.ogg')) return 'OGG';
    if (m.includes('mp4') || m.includes('aac') || n.endsWith('.m4a') || n.endsWith('.aac')) return 'M4A';
    if (m.includes('mpeg') || m.includes('mp3') || n.endsWith('.mp3')) return 'MP3';
    return 'AUDIO';
  }

  function stripAudioExt(name) {
    return String(name || '').replace(AUDIO_EXT_RE, '').trim();
  }

  function makeUuid() {
    if (crypto && crypto.randomUUID) return crypto.randomUUID();
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
      const r = (Math.random() * 16) | 0;
      return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
    });
  }

  function extractDriveFileId(raw) {
    const s = String(raw || '').trim();
    if (!s) return null;
    if (!s.includes('://') && !s.includes('/') && !s.includes(':')) return s;
    const m1 = s.match(/\/file\/d\/([a-zA-Z0-9_-]{10,})/);
    if (m1) return m1[1];
    const m2 = s.match(/[?&]id=([a-zA-Z0-9_-]{10,})/);
    if (m2) return m2[1];
    return null;
  }

  function isPersonalDriveWritableSource(src) {
    if (!src) return false;
    if (src.source_type === 'local_folder') return false;
    if (src.stream_url && String(src.stream_url).trim().length > 0) return false;
    const rid = String(src.remote_id || '').trim();
    return rid.length > 0 && !rid.includes(':') && src.source_type === 'folder';
  }

  const COVER_GRADIENTS = [
    'linear-gradient(135deg, #1b6b56, #0d2b24)',
    'linear-gradient(135deg, #275d7d, #102534)',
    'linear-gradient(135deg, #5c3b7a, #1f142e)',
    'linear-gradient(135deg, #7a4c2d, #2b1a10)',
    'linear-gradient(135deg, #296b6b, #10282b)',
    'linear-gradient(135deg, #6e3556, #28111f)',
    'linear-gradient(135deg, #3c6b3b, #142815)'
  ];

  function hashString(str) {
    let h = 0;
    const s = String(str || '');
    for (let i = 0; i < s.length; i++) {
      h = ((h << 5) - h + s.charCodeAt(i)) | 0;
    }
    return Math.abs(h);
  }

  function buildCoverStyleAndMonogram(name) {
    const clean = String(name || 'M').trim();
    const grad = COVER_GRADIENTS[hashString(clean) % COVER_GRADIENTS.length];
    const words = clean.split(/\s+/).filter(Boolean);
    const mono = words.length >= 2
      ? (words[0][0] + words[1][0]).toUpperCase()
      : clean.slice(0, 2).toUpperCase();
    return { grad, mono: mono || 'MC' };
  }

  function renderCoverInner(name, artworkUrl, sizeClass = 'album-monogram') {
    if (artworkUrl) {
      return `<img src="${escapeHtml(artworkUrl)}" alt="" loading="lazy" />`;
    }
    const { mono } = buildCoverStyleAndMonogram(name);
    return `<span class="${sizeClass}">${escapeHtml(mono)}</span>`;
  }

  function getTrackLyricsStatus(track) {
    const fp = buildTrackFingerprint(track.provider, track.remote_file_id, track.title, track.artist, track.cue_track_number || 0);
    const row = lyricsByFingerprint.get(fp);
    if (!row) return { status: 'none', label: 'Chưa có', pillClass: 'muted', row: null, fp };
    const meta = parseLyricsSourceMeta(row.source);
    const hasSynced = Boolean(row.synced_lrc && row.synced_lrc.trim());
    const hasPlain = Boolean(row.plain_lyrics && row.plain_lyrics.trim());
    if (meta.isStudioLocked) {
      return { status: 'locked', label: 'Khóa Studio', pillClass: 'lock', row, fp, meta };
    }
    if (hasSynced) return { status: 'lrc', label: 'Có LRC', pillClass: '', row, fp, meta };
    if (hasPlain) return { status: 'plain', label: 'Lời thường', pillClass: 'warn', row, fp, meta };
    return { status: 'none', label: 'Chưa có', pillClass: 'muted', row, fp, meta };
  }

  function sleepMs(ms, signal) {
    return new Promise((resolve, reject) => {
      if (signal && signal.aborted) return reject(new DOMException('Aborted', 'AbortError'));
      const timer = setTimeout(resolve, ms);
      if (signal) {
        signal.addEventListener('abort', () => {
          clearTimeout(timer);
          reject(new DOMException('Aborted', 'AbortError'));
        }, { once: true });
      }
    });
  }

  // ===================== SERVICE WORKER TOKEN SYNC =====================
  async function postSwMessageWithReply(message, timeoutMs = 1500) {
    if (!('serviceWorker' in navigator)) return null;
    const target = navigator.serviceWorker.controller ||
      (await navigator.serviceWorker.getRegistration().then((r) => r && r.active).catch(() => null));
    if (!target) return null;
    return new Promise((resolve) => {
      const ch = new MessageChannel();
      let done = false;
      const finish = (res) => {
        if (done) return;
        done = true;
        clearTimeout(t);
        resolve(res);
      };
      const t = setTimeout(() => finish(null), timeoutMs);
      ch.port1.onmessage = (ev) => finish(ev.data || null);
      try {
        target.postMessage(message, [ch.port2]);
      } catch (_) {
        finish(null);
      }
    });
  }

  async function syncDriveTokenToSw() {
    if (!driveAuth.accessToken) return false;
    const res = await postSwMessageWithReply({
      type: 'SET_DRIVE_TOKEN',
      token: driveAuth.accessToken,
      expiresAtMs: driveAuth.expiresAtMs || 0
    });
    return Boolean(res && res.ok);
  }

  async function clearDriveTokenInSw() {
    await postSwMessageWithReply({ type: 'CLEAR_DRIVE_TOKEN' }).catch(() => {});
  }

  function setupServiceWorkerBridge() {
    if (!('serviceWorker' in navigator) || window.location.protocol === 'file:') return;
    navigator.serviceWorker.register('./sw.js').then(() => {
      if (hasValidDriveToken()) syncDriveTokenToSw();
    }).catch(() => {});

    navigator.serviceWorker.addEventListener('controllerchange', () => {
      if (hasValidDriveToken()) syncDriveTokenToSw();
    });

    navigator.serviceWorker.addEventListener('message', async (event) => {
      const data = event.data || {};
      const replyPort = event.ports && event.ports[0];
      if (data.type !== 'REQUEST_DRIVE_TOKEN' || !replyPort) return;
      try {
        if (!data.forceRefresh && hasValidDriveToken()) {
          replyPort.postMessage({
            token: driveAuth.accessToken,
            expiresAtMs: driveAuth.expiresAtMs || 0
          });
          return;
        }
        const refreshedToken = await ensureValidDriveToken({
          forceRefresh: Boolean(data.forceRefresh),
          interactive: false
        });
        replyPort.postMessage({
          token: refreshedToken || '',
          expiresAtMs: driveAuth.expiresAtMs || 0
        });
      } catch (_) {
        replyPort.postMessage({ token: '', expiresAtMs: 0 });
      }
    });
  }

  // ===================== SUPABASE API =====================
  function authHeaders(extra = {}) {
    return {
      apikey: SUPABASE_KEY,
      Authorization: 'Bearer ' + session.access_token,
      'Content-Type': 'application/json',
      ...extra
    };
  }

  async function refreshAccessToken() {
    if (!session || !session.refresh_token) return false;
    if (activeRefreshPromise) return activeRefreshPromise;
    activeRefreshPromise = (async () => {
      try {
        const res = await fetch(SUPABASE_URL + '/auth/v1/token?grant_type=refresh_token', {
          method: 'POST',
          headers: { apikey: SUPABASE_KEY, 'Content-Type': 'application/json' },
          body: JSON.stringify({ refresh_token: session.refresh_token })
        });
        if (!res.ok) return false;
        const data = await res.json();
        if (!data || !data.access_token) return false;
        session = {
          access_token: data.access_token,
          refresh_token: data.refresh_token || session.refresh_token,
          user: data.user || session.user
        };
        localStorage.setItem(STORAGE_SESSION_KEY, JSON.stringify(session));
        return true;
      } catch (_) {
        return false;
      } finally {
        activeRefreshPromise = null;
      }
    })();
    return activeRefreshPromise;
  }

  async function supaFetch(path, options = {}, allowAutoRefresh = true) {
    const res = await fetch(SUPABASE_URL + path, options);
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (_) {}

    const errMsg = (data && (data.msg || data.message || data.error_description)) || ('HTTP ' + res.status);
    const isAuthExpired = res.status === 401 || /jwt\s*expired|invalid\s*jwt/i.test(String(errMsg));

    if (!res.ok && isAuthExpired && allowAutoRefresh && session && session.refresh_token && !path.startsWith('/auth/v1/token')) {
      const refreshed = await refreshAccessToken();
      if (refreshed) {
        const retryHeaders = { ...(options.headers || {}), Authorization: 'Bearer ' + session.access_token };
        return supaFetch(path, { ...options, headers: retryHeaders }, false);
      }
    }
    if (!res.ok) {
      const err = new Error(errMsg);
      err.status = res.status;
      throw err;
    }
    return data;
  }

  async function fetchAllSupaRows(basePath) {
    const orderedPath = appendOrderTieBreaker(basePath);
    const all = [];
    const seenKeys = new Set();
    const pageSize = 1000;
    const maxSafetyPages = 500; // 500,000 rows safety guard against infinite loops (removes old 20k cap)
    let offset = 0;

    for (let page = 0; page < maxSafetyPages; page++) {
      const sep = orderedPath.includes('?') ? '&' : '?';
      const batch = await supaFetch(`${orderedPath}${sep}limit=${pageSize}&offset=${offset}`, {
        headers: authHeaders()
      });
      if (!Array.isArray(batch) || batch.length === 0) break;
      for (const row of batch) {
        const dedup = row && (row.id || row.track_fingerprint);
        if (dedup) {
          if (seenKeys.has(dedup)) continue;
          seenKeys.add(dedup);
        }
        all.push(row);
      }
      if (batch.length < pageSize) break;
      offset += pageSize;
    }
    return all;
  }

  async function fetchLatestUserSettingsRow() {
    if (!session || !session.user || !session.user.id) return null;
    const rows = await supaFetch('/rest/v1/user_settings?user_id=eq.' + encodeURIComponent(session.user.id), {
      headers: authHeaders()
    });
    return Array.isArray(rows) && rows.length > 0 ? rows[0] : null;
  }

  // ===================== AUTH & COMPLETE SIGNOUT CLEANUP =====================
  async function signIn() {
    const email = $('loginEmail').value.trim();
    const password = $('loginPassword').value;
    if (!email || password.length < 6) {
      return showToast('Vui lòng nhập Email và Mật khẩu (>= 6 ký tự).', true);
    }
    $('btnSignIn').disabled = true;
    try {
      const data = await supaFetch('/auth/v1/token?grant_type=password', {
        method: 'POST',
        headers: { apikey: SUPABASE_KEY, 'Content-Type': 'application/json' },
        body: JSON.stringify({ email, password })
      });
      session = { access_token: data.access_token, refresh_token: data.refresh_token, user: data.user };
      localStorage.setItem(STORAGE_SESSION_KEY, JSON.stringify(session));
      enterStudio();
      await refreshAll();
      applyPendingTvPairUi();
      showToast('Đăng nhập Music-C Studio thành công!');
    } catch (e) {
      showToast('Đăng nhập thất bại: ' + e.message, true);
    } finally {
      $('btnSignIn').disabled = false;
    }
  }

  function resetPlayerOnSignOut() {
    activePlaybackRequestId++;
    if (activePlaybackAbortController) {
      try { activePlaybackAbortController.abort(); } catch (_) {}
      activePlaybackAbortController = null;
    }
    audioEl.pause();
    audioEl.removeAttribute('src');
    try { audioEl.load(); } catch (_) {}
    if (activeObjectUrl) {
      URL.revokeObjectURL(activeObjectUrl);
      activeObjectUrl = null;
    }
    queue = [];
    queueIndex = -1;
    updatePlayPauseIcons(false);
    $('playerTitle').textContent = 'Chưa phát bài hát';
    $('playerSub').textContent = 'Chọn 1 Album để bắt đầu nghe nhạc';
    $('playerFormatPill').classList.add('hidden');
    $('miniTitle').textContent = 'Chưa phát bài hát';
    $('miniSub').textContent = 'Chạm vào 1 bài hát để phát';
    $('miniProgressLine').style.width = '0%';
    $('timeCurrent').textContent = '0:00';
    $('timeTotal').textContent = '0:00';
    $('seekSlider').value = '0';
    $('sheetTimeCurrent').textContent = '0:00';
    $('sheetTimeTotal').textContent = '0:00';
    $('sheetSeekSlider').value = '0';
    $('nowPlayingSheet').classList.add('hidden');
    $('queueDrawer').classList.add('hidden');
    if ('mediaSession' in navigator) {
      try { navigator.mediaSession.metadata = null; } catch (_) {}
    }
  }

  function signOut() {
    session = null;
    activeRefreshPromise = null;

    // Stop playback, abort active stream, revoke ObjectURL
    resetPlayerOnSignOut();

    // Clear Drive auth in RAM, sessionStorage & Service Worker RAM
    driveAuth = { accessToken: '', expiresAtMs: 0, email: '', displayName: '' };
    activeDriveRefreshPromise = null;
    clearDriveTokenInSw();

    // Clear browser storage tokens/passphrase
    try { localStorage.removeItem(STORAGE_SESSION_KEY); } catch (_) {}
    try { sessionStorage.removeItem(SESSION_GDRIVE_TOKEN_KEY); } catch (_) {}
    try { sessionStorage.removeItem(SESSION_PASS_KEY); } catch (_) {}

    // Clear all in-memory user data & sensitive DOM fields
    savedSources = [];
    allTracks = [];
    albums = [];
    lyricsByFingerprint.clear();
    currentSettingsRow = null;
    unlockedVault = createEmptyVault();
    isVaultUnlocked = false;
    lastLoadedVaultEnvelope = null;
    vaultDeletedAiKeys.clear();
    selectedSourceIds.clear();
    expandedGroupKeys.clear();
    mergeSelectedIds.clear();
    mergeExpandedIds.clear();
    readOnlyAuditMap.clear();
    openAlbumId = null;
    selectedLyricsTrackId = null;
    stopTapSync();

    ['syncPassphrase', 'fpAudd', 'fpAcrHost', 'fpAcrKey', 'fpAcrSecret', 'fsEmail', 'fsPass', 'manualDriveTokenInput', 'loginPassword'].forEach((id) => {
      const el = $(id);
      if (el) el.value = '';
    });
    $('vaultEditor').classList.add('hidden');
    $('aiKeysList').innerHTML = '';
    $('albumGrid').innerHTML = '';
    $('allTracksList').innerHTML = '';
    $('detailTracksList').innerHTML = '';
    $('sourcesList').innerHTML = '';
    $('mergeAlbumList').innerHTML = '';
    $('lyricsTrackList').innerHTML = '';
    $('lyricsActiveEditor').classList.add('hidden');
    $('lyricsEmptyState').classList.remove('hidden');

    updateDriveStatusUi();
    $('accountPopover').classList.add('hidden');
    $('authScreen').classList.remove('hidden');
    $('studioShell').classList.add('hidden');
    $('desktopPlayerBar').classList.add('hidden');
    $('mobileMiniPlayer').classList.add('hidden');
    $('mobileBottomNav').classList.add('hidden');
    showToast('Đã đăng xuất và xóa sạch phiên cục bộ.');
  }

  function enterStudio() {
    $('authScreen').classList.add('hidden');
    $('studioShell').classList.remove('hidden');
    $('desktopPlayerBar').classList.remove('hidden');
    $('mobileMiniPlayer').classList.remove('hidden');
    $('mobileBottomNav').classList.remove('hidden');
    const email = (session && session.user && session.user.email) || 'Music-C User';
    $('accountEmailText').textContent = email;
    $('btnAccountMenu').textContent = email.charAt(0).toUpperCase();
    updateDriveStatusUi();
  }

  // ===================== GOOGLE DRIVE WEB OAUTH & RESILIENT API =====================
  function hasValidDriveToken() {
    return Boolean(driveAuth.accessToken) && (driveAuth.expiresAtMs === 0 || Date.now() < driveAuth.expiresAtMs - 30000);
  }

  function saveDriveAuthToSession() {
    try { sessionStorage.setItem(SESSION_GDRIVE_TOKEN_KEY, JSON.stringify(driveAuth)); } catch (_) {}
  }

  function loadDriveAuthFromSession() {
    try {
      const raw = sessionStorage.getItem(SESSION_GDRIVE_TOKEN_KEY);
      if (!raw) return;
      const parsed = JSON.parse(raw);
      if (parsed && parsed.accessToken && (!parsed.expiresAtMs || Date.now() < parsed.expiresAtMs - 30000)) {
        driveAuth = parsed;
      }
    } catch (_) {}
  }

  function updateDriveStatusUi() {
    const connected = hasValidDriveToken();
    $('sidebarDriveDot').classList.toggle('connected', connected);
    $('topbarDriveDot').classList.toggle('connected', connected);
    $('sidebarDriveTitle').textContent = connected ? (driveAuth.email || 'Drive đã kết nối') : 'Drive chưa kết nối';
    $('sidebarDriveSub').textContent = connected ? 'Sẵn sàng phát & gom Album' : 'Kết nối để phát & gom Album';
    $('btnConnectDriveSidebar').textContent = connected ? 'Gia hạn Google Drive' : 'Kết nối Google Drive';
    $('topbarDriveLabel').textContent = connected ? 'Drive OK' : 'Drive';
    $('btnDisconnectDrive').classList.toggle('hidden', !connected);
    $('libraryDriveHint').classList.toggle('hidden', connected);
  }

  async function fetchDriveUserProfile(token) {
    const res = await fetch('https://www.googleapis.com/drive/v3/about?fields=user(displayName,emailAddress)', {
      headers: { Authorization: 'Bearer ' + token }
    });
    if (!res.ok) {
      const err = new Error('Token Google Drive không hợp lệ hoặc đã hết hạn (HTTP ' + res.status + ').');
      err.status = res.status;
      throw err;
    }
    const data = await res.json();
    return (data && data.user) || {};
  }

  function getEffectiveDriveClientId() {
    return (localStorage.getItem(STORAGE_GDRIVE_CLIENT_ID) || '').trim() || DEFAULT_GOOGLE_WEB_CLIENT_ID;
  }

  function requestGoogleDriveToken({ prompt = '', silent = false } = {}) {
    if (activeDriveRefreshPromise) return activeDriveRefreshPromise;

    activeDriveRefreshPromise = new Promise((resolve, reject) => {
      const clientId = getEffectiveDriveClientId();
      if (!clientId) {
        return reject(new Error('Chưa có Google Web OAuth Client ID.'));
      }
      if (!window.google || !window.google.accounts || !window.google.accounts.oauth2) {
        return reject(new Error('Đang tải thư viện Google OAuth, thử lại sau 2 giây...'));
      }

      let settled = false;
      const timeoutMs = silent ? 20000 : 120000;
      const timer = setTimeout(() => {
        if (settled) return;
        settled = true;
        reject(new Error('Hết thời gian chờ xác thực Google Drive.'));
      }, timeoutMs);

      const finishResolve = (val) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        resolve(val);
      };
      const finishReject = (err) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        reject(err instanceof Error ? err : new Error(String(err)));
      };

      try {
        const client = window.google.accounts.oauth2.initTokenClient({
          client_id: clientId,
          scope: GDRIVE_SCOPE,
          callback: async (tokenResp) => {
            if (!tokenResp || tokenResp.error || !tokenResp.access_token) {
              const err = new Error('Kết nối Google Drive bị hủy: ' + ((tokenResp && (tokenResp.error_description || tokenResp.error)) || 'unknown'));
              err.status = 401;
              return finishReject(err);
            }
            try {
              let email = driveAuth.email || '';
              let displayName = driveAuth.displayName || '';
              if (!silent || !email) {
                const user = await fetchDriveUserProfile(tokenResp.access_token).catch(() => ({}));
                email = user.emailAddress || email;
                displayName = user.displayName || displayName;
              }
              driveAuth = {
                accessToken: tokenResp.access_token,
                expiresAtMs: Date.now() + Number(tokenResp.expires_in || 3500) * 1000,
                email,
                displayName
              };
              saveDriveAuthToSession();
              localStorage.setItem(STORAGE_GDRIVE_LINKED_FLAG, '1');
              await syncDriveTokenToSw();
              updateDriveStatusUi();
              finishResolve(driveAuth);
            } catch (err) {
              finishReject(err);
            }
          },
          error_callback: (errObj) => {
            const type = (errObj && (errObj.type || errObj.message)) || 'popup_error';
            const err = new Error(
              type === 'popup_closed'
                ? 'Bạn đã đóng cửa sổ đăng nhập Google Drive.'
                : type === 'popup_failed_to_open'
                  ? 'Trình duyệt chặn cửa sổ đăng nhập Google Drive (hãy cho phép popup).'
                  : 'Lỗi Google OAuth: ' + type
            );
            err.status = 401;
            err.code = type;
            finishReject(err);
          }
        });
        client.requestAccessToken({ prompt });
      } catch (e) {
        finishReject(e);
      }
    }).finally(() => {
      activeDriveRefreshPromise = null;
    });

    return activeDriveRefreshPromise;
  }

  async function ensureValidDriveToken({ forceRefresh = false, interactive = false } = {}) {
    if (!forceRefresh && hasValidDriveToken()) {
      return driveAuth.accessToken;
    }
    const wasLinked = localStorage.getItem(STORAGE_GDRIVE_LINKED_FLAG) === '1' || Boolean(driveAuth.accessToken);
    if (wasLinked && window.google && window.google.accounts && window.google.accounts.oauth2) {
      try {
        const refreshed = await requestGoogleDriveToken({ prompt: '', silent: true });
        if (refreshed && refreshed.accessToken) return refreshed.accessToken;
      } catch (err) {
        if (!interactive) {
          const e = new Error('Phiên Google Drive đã hết hạn — hãy bấm nút Drive để gia hạn.');
          e.status = 401;
          throw e;
        }
      }
    }
    if (interactive) {
      const auth = await requestGoogleDriveToken({ prompt: wasLinked ? '' : 'consent', silent: false });
      return auth.accessToken;
    }
    const err = new Error('Phiên Google Drive chưa kết nối hoặc đã hết hạn.');
    err.status = 401;
    throw err;
  }

  async function connectGoogleDrive(silent = false) {
    const clientId = getEffectiveDriveClientId();
    if (!clientId) {
      if (!silent) {
        switchView('settings');
        switchSettingsSubtab('general');
        showToast('Chưa có Google Web OAuth Client ID.', true);
      }
      return false;
    }
    try {
      const wasLinked = localStorage.getItem(STORAGE_GDRIVE_LINKED_FLAG) === '1';
      await requestGoogleDriveToken({
        prompt: (silent || wasLinked || hasValidDriveToken()) ? '' : 'consent',
        silent
      });
      if (!silent) showToast('Đã kết nối Google Drive: ' + (driveAuth.email || 'OK'));
      if (openAlbumId) openAlbumDetail(openAlbumId);
      return true;
    } catch (e) {
      if (!silent) showToast(e.message, true);
      return false;
    }
  }

  async function applyManualDriveToken() {
    const token = $('manualDriveTokenInput').value.trim();
    if (!token) return showToast('Vui lòng dán Google Drive Access Token.', true);
    try {
      const user = await fetchDriveUserProfile(token);
      driveAuth = {
        accessToken: token,
        expiresAtMs: Date.now() + 55 * 60 * 1000,
        email: user.emailAddress || '',
        displayName: user.displayName || ''
      };
      saveDriveAuthToSession();
      await syncDriveTokenToSw();
      $('manualDriveTokenInput').value = '';
      updateDriveStatusUi();
      showToast('Đã kết nối Google Drive: ' + (driveAuth.email || 'OK'));
    } catch (e) {
      showToast(e.message, true);
    }
  }

  function disconnectGoogleDrive() {
    driveAuth = { accessToken: '', expiresAtMs: 0, email: '', displayName: '' };
    activeDriveRefreshPromise = null;
    clearDriveTokenInSw();
    sessionStorage.removeItem(SESSION_GDRIVE_TOKEN_KEY);
    localStorage.removeItem(STORAGE_GDRIVE_LINKED_FLAG);
    updateDriveStatusUi();
    showToast('Đã ngắt kết nối Google Drive.');
  }

  function parseRetryAfterHeaderMs(res) {
    const raw = res && res.headers && res.headers.get('Retry-After');
    if (!raw) return 0;
    const secs = Number(raw);
    if (Number.isFinite(secs) && secs > 0) return Math.min(10000, Math.round(secs * 1000));
    const dateMs = Date.parse(raw);
    if (Number.isFinite(dateMs) && dateMs > Date.now()) return Math.min(10000, dateMs - Date.now());
    return 0;
  }

  async function gdriveFetchWithRetry(url, options = {}, { maxRetries = 3, allowSilentRefresh = true } = {}) {
    let token = await ensureValidDriveToken({ forceRefresh: false, interactive: false });
    let refreshedAuthOnce = false;
    const method = String(options.method || 'GET').toUpperCase();
    const isIdempotent = method === 'GET' || method === 'HEAD';

    for (let attempt = 0; attempt <= maxRetries; attempt++) {
      const headers = { Authorization: 'Bearer ' + token, ...(options.headers || {}) };
      let res;
      try {
        res = await fetch(url, { ...options, headers });
      } catch (netErr) {
        if (netErr && netErr.name === 'AbortError') throw netErr;
        if (isIdempotent && attempt < maxRetries) {
          const backoff = Math.min(8000, 500 * Math.pow(2, attempt)) + Math.random() * 250;
          await sleepMs(backoff, options.signal);
          continue;
        }
        const err = new Error('Lỗi mạng khi kết nối Google Drive: ' + (netErr && netErr.message || 'network_error'));
        err.status = 0;
        err.isNetworkError = true;
        throw err;
      }

      if (res.status === 401 && allowSilentRefresh && !refreshedAuthOnce) {
        refreshedAuthOnce = true;
        try {
          token = await ensureValidDriveToken({ forceRefresh: true, interactive: false });
          attempt--; // do not consume rate-limit retry slot
          continue;
        } catch (refreshErr) {
          const err = new Error('Phiên Google Drive đã hết hạn (401). Vui lòng kết nối lại.');
          err.status = 401;
          throw err;
        }
      }

      if ((res.status === 429 || res.status === 503 || res.status === 500 || res.status === 502 || res.status === 504) && attempt < maxRetries) {
        const retryAfter = parseRetryAfterHeaderMs(res);
        const backoff = retryAfter || (Math.min(8000, 500 * Math.pow(2, attempt)) + Math.random() * 250);
        await sleepMs(backoff, options.signal);
        continue;
      }

      if (!res.ok) {
        let errText = '';
        let data = null;
        try {
          errText = await res.text();
          data = errText ? JSON.parse(errText) : null;
        } catch (_) {}
        const msg = (data && data.error && data.error.message) || ('Google Drive HTTP ' + res.status);
        const reasons = ((data && data.error && data.error.errors) || []).map((e) => String(e && e.reason || '').toLowerCase());
        const isRateLimit403 = res.status === 403 && (
          reasons.some((r) => r.includes('ratelimit') || r.includes('userratelimit')) ||
          msg.toLowerCase().includes('rate limit')
        );
        if (isRateLimit403 && attempt < maxRetries) {
          const retryAfter = parseRetryAfterHeaderMs(res);
          const backoff = retryAfter || (Math.min(20000, 1500 * Math.pow(2, attempt)) + Math.random() * 500);
          await sleepMs(backoff, options.signal);
          continue;
        }
        const err = new Error(msg);
        err.status = res.status;
        err.reason = reasons[0] || '';
        err.reasons = reasons;
        err.isNetworkError = false;
        throw err;
      }

      return res;
    }

    const err = new Error('Google Drive quá tải sau nhiều lần thử lại.');
    err.status = 503;
    throw err;
  }

  async function gdriveFetchJson(url, options = {}, retryOpts = {}) {
    const res = await gdriveFetchWithRetry(url, options, retryOpts);
    const text = await res.text();
    try { return text ? JSON.parse(text) : null; } catch (_) { return null; }
  }

  async function listDriveFolderFiles(folderId, audioOnly = true) {
    const files = [];
    let pageToken = '';
    const safeId = String(folderId).replace(/'/g, "\\'");
    const q = `'${safeId}' in parents and trashed = false`;
    do {
      const params = new URLSearchParams({
        q,
        fields: 'nextPageToken,files(id,name,mimeType,size,parents,thumbnailLink,capabilities(canCopy,canDownload))',
        pageSize: '200',
        supportsAllDrives: 'true',
        includeItemsFromAllDrives: 'true',
        orderBy: 'name_natural'
      });
      if (pageToken) params.set('pageToken', pageToken);
      const data = await gdriveFetchJson('https://www.googleapis.com/drive/v3/files?' + params.toString());
      const batch = (data && data.files) || [];
      for (const f of batch) {
        if (!audioOnly) {
          files.push(f);
        } else {
          const mime = String(f.mimeType || '').toLowerCase();
          const isAudio = mime.startsWith('audio/') || mime === 'application/ogg' || AUDIO_EXT_RE.test(f.name || '');
          if (isAudio && mime !== 'application/vnd.google-apps.folder') files.push(f);
        }
      }
      pageToken = (data && data.nextPageToken) || '';
    } while (pageToken);
    return files;
  }

  function partitionDriveFolderItems(items) {
    const audioFiles = [];
    const subfolders = [];
    const sidecars = [];
    for (const f of (items || [])) {
      const mime = String(f.mimeType || '').toLowerCase();
      if (mime === 'application/vnd.google-apps.folder') {
        subfolders.push(f);
      } else if (mime.startsWith('audio/') || mime === 'application/ogg' || AUDIO_EXT_RE.test(f.name || '')) {
        audioFiles.push(f);
      } else {
        sidecars.push(f);
      }
    }
    return { audioFiles, subfolders, sidecars };
  }

  function resolveAlbumDriveTarget(alb) {
    if (!alb) return null;
    const folderId = extractSharedDriveFolderIdPure(alb);
    if (folderId) {
      const url = String(alb.streamUrl || (alb.source && alb.source.stream_url) || '').trim();
      const srcType = String((alb.source && alb.source.source_type) || '').toLowerCase();
      if (url && /\/file\/d\//i.test(url) && !/\/folders\//i.test(url)) {
        const fid = extractDriveFileId(url);
        return fid ? { type: 'file', id: fid } : null;
      }
      if (srcType === 'direct_url' && url && /drive\.google\.com/i.test(url) && !/\/folders\//i.test(url)) {
        const fid = extractDriveFileId(url);
        return fid ? { type: 'file', id: fid } : null;
      }
      return { type: 'folder', id: folderId };
    }
    const url = String(alb.streamUrl || (alb.source && alb.source.stream_url) || '').trim();
    if (url && /drive\.google\.com/i.test(url)) {
      const fid = extractDriveFileId(url);
      if (fid) return { type: 'file', id: fid };
    }
    return null;
  }

  async function listDriveFolderAudioRecursive(rootFolderId, maxDepth = 3, maxFolders = 25) {
    const result = await listDriveFolderAudioAndCuesRecursive(rootFolderId, maxDepth, maxFolders);
    return result.audioFiles;
  }

  async function listDriveFolderAudioAndCuesRecursive(rootFolderId, maxDepth = 3, maxFolders = 25) {
    const audioFiles = [];
    const cueFiles = [];
    const visited = new Set();
    const queueFolders = [{ id: rootFolderId, depth: 0 }];
    let scannedCount = 0;

    while (queueFolders.length > 0 && scannedCount < maxFolders) {
      const current = queueFolders.shift();
      if (!current || !current.id || visited.has(current.id)) continue;
      visited.add(current.id);
      scannedCount++;

      const allItems = await listDriveFolderFiles(current.id, false);
      const { audioFiles: directAudio, subfolders, sidecars } = partitionDriveFolderItems(allItems);
      for (const f of directAudio) audioFiles.push(f);
      for (const s of sidecars) {
        if (CUE_EXT_RE.test(s.name || '')) cueFiles.push(s);
      }
      if (current.depth < maxDepth && subfolders.length > 0) {
        for (const sub of subfolders) {
          if (sub && sub.id && !visited.has(sub.id)) {
            queueFolders.push({ id: sub.id, depth: current.depth + 1 });
          }
        }
      }
    }
    return { audioFiles, cueFiles };
  }

  async function downloadDriveCueBytes(fileId) {
    try {
      const url = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
      const res = await gdriveFetchWithRetry(url);
      const buf = await res.arrayBuffer();
      return new Uint8Array(buf);
    } catch (_) {
      return null;
    }
  }

  // ===================== DATA SYNC & AGGREGATION =====================
  async function refreshAll() {
    if (!session) return;
    try {
      const [sourcesData, tracksData, lyricsData, settingsRow, eqPresetsData] = await Promise.all([
        fetchAllSupaRows('/rest/v1/saved_sources?deleted_at=is.null&order=updated_at.desc'),
        fetchAllSupaRows('/rest/v1/tracks?deleted_at=is.null&order=album.asc,title.asc'),
        fetchAllSupaRows('/rest/v1/track_lyrics?deleted_at=is.null').catch(() => []),
        fetchLatestUserSettingsRow().catch(() => null),
        fetchAllSupaRows('/rest/v1/eq_presets?deleted_at=is.null&order=is_system.desc,name.asc').catch(() => [])
      ]);
      savedSources = Array.isArray(sourcesData) ? sourcesData : [];
      allTracks = (Array.isArray(tracksData) ? tracksData : []).map(attachCachedCueMeta);
      currentSettingsRow = settingsRow;
      syncedEqPresets = Array.isArray(eqPresetsData) ? eqPresetsData : [];

      lyricsByFingerprint = new Map();
      if (Array.isArray(lyricsData)) {
        for (const row of lyricsData) {
          if (row && row.track_fingerprint) lyricsByFingerprint.set(row.track_fingerprint, row);
        }
      }
      rebuildAlbums();
      renderAllViews();
      renderSettingsForm();
      updateVaultStatusBanner();
    } catch (e) {
      if (e.status === 401 || String(e.message).includes('JWT') || String(e.message).includes('401')) {
        showToast('Phiên đăng nhập hết hạn, vui lòng đăng nhập lại.', true);
        signOut();
      } else {
        showToast('Lỗi đồng bộ Supabase: ' + e.message, true);
      }
    }
  }

  function rebuildAlbums() {
    const activeNonLocalSources = savedSources.filter((src) => src.source_type !== 'local_folder');
    const sourceById = new Map();
    const sourceIdsByName = new Map();
    for (const src of activeNonLocalSources) {
      sourceById.set(src.id, src);
      const normName = String(src.display_name || '').trim().toLowerCase();
      if (normName) {
        if (!sourceIdsByName.has(normName)) sourceIdsByName.set(normName, []);
        sourceIdsByName.get(normName).push(src.id);
      }
    }

    const tracksBySource = new Map();
    trackToAlbumId = new Map();
    for (const t of allTracks) {
      let key = null;
      if (t.saved_source_id && sourceById.has(t.saved_source_id)) {
        key = t.saved_source_id;
      } else {
        // Fallback: attach tracks whose album name uniquely matches an active saved source
        const normAlbum = String(t.album || '').trim().toLowerCase();
        const nameMatches = normAlbum ? sourceIdsByName.get(normAlbum) : null;
        if (nameMatches && nameMatches.length === 1) {
          key = nameMatches[0];
        } else {
          key = t.saved_source_id || ('__album__:' + (t.album || 'Unknown Album'));
        }
      }
      trackToAlbumId.set(t.id, key);
      if (!tracksBySource.has(key)) tracksBySource.set(key, []);
      tracksBySource.get(key).push(t);
    }

    const sortAlbumTracks = (arr) => arr.slice().sort((a, b) =>
      String(a.title || '').localeCompare(String(b.title || ''), 'vi', { numeric: true, sensitivity: 'base' })
    );

    const list = [];
    const used = new Set();

    for (const src of activeNonLocalSources) {
      const srcTracks = sortAlbumTracks(tracksBySource.get(src.id) || []);
      used.add(src.id);
      const albObj = {
        id: src.id,
        name: src.display_name || 'Album chưa đặt tên',
        source: src,
        remoteId: src.remote_id || null,
        remotePath: src.remote_path || '',
        streamUrl: src.stream_url || null,
        isPersonalDrive: isPersonalDriveWritableSource(src),
        tracks: srcTracks,
        trackCount: srcTracks.length,
        updatedAt: src.updated_at || '',
        artworkUrl: (srcTracks.find((t) => t.artwork_url) || {}).artwork_url || null
      };
      albObj.driveTarget = resolveAlbumDriveTarget(albObj);
      list.push(albObj);
    }

    for (const [key, tList] of tracksBySource.entries()) {
      if (used.has(key)) continue;
      const sortedList = sortAlbumTracks(tList);
      const first = sortedList[0];
      list.push({
        id: key,
        name: (first && first.album) || 'Album khác',
        source: null,
        remoteId: null,
        remotePath: first ? first.provider : '',
        streamUrl: null,
        isPersonalDrive: false,
        driveTarget: null,
        tracks: sortedList,
        trackCount: sortedList.length,
        updatedAt: (first && first.updated_at) || '',
        artworkUrl: (sortedList.find((t) => t.artwork_url) || {}).artwork_url || null
      });
    }

    albums = list;
  }

  function renderAllViews() {
    $('badgeAlbumCount').textContent = String(albums.length);
    $('badgeSourcesCount').textContent = String(savedSources.length);
    const smallCount = albums.filter((a) => a.isPersonalDrive && a.trackCount <= mergeThreshold).length;
    $('badgeSmallCount').textContent = String(smallCount);

    let lockedCount = 0;
    for (const row of lyricsByFingerprint.values()) {
      if (parseLyricsSourceMeta(row.source).isStudioLocked) lockedCount++;
    }
    $('badgeLockedLyrics').textContent = String(lockedCount);

    const personalCount = albums.filter((a) => a.isPersonalDrive).length;
    const activeSourceIdSet = new Set(savedSources.map((s) => s.id));
    const orphanTracksCount = allTracks.filter((t) => !t.saved_source_id || !activeSourceIdSet.has(t.saved_source_id)).length;
    const orphanNote = orphanTracksCount > 0
      ? `<br><span style="color: var(--warn, #f5b942);">⚠ Có <b>${orphanTracksCount}</b> bài hát mồ côi (nguồn đã xóa trước đó) — bấm <b>Dọn sạch bài mồ côi (Reconcile)</b> để xóa sạch trên Web, Điện thoại &amp; TV.</span>`
      : '';
    $('syncStatsBox').innerHTML =
      `Đã đồng bộ <b>${savedSources.length}</b> nguồn (<b>${personalCount}</b> thư mục Google Drive cá nhân), <b>${allTracks.length}</b> bài hát và <b>${lyricsByFingerprint.size}</b> bản Lyric (<b>${lockedCount}</b> khóa Studio).${orphanNote}`;

    if (selectedLyricsTrackId && !allTracks.some((t) => t.id === selectedLyricsTrackId)) {
      selectedLyricsTrackId = null;
      stopTapSync();
      $('lyricsActiveEditor').classList.add('hidden');
      $('lyricsEmptyState').classList.remove('hidden');
      hideQuotaRecoveryBanner();
    }

    renderLibraryView();
    renderSourcesView();
    renderPeqView();
    renderMergeView();
    renderLyricsTrackList();
    if (openAlbumId) {
      if (albums.some((a) => a.id === openAlbumId)) renderAlbumDetail(openAlbumId);
      else closeAlbumDetail();
    }
  }

  // ===================== NAVIGATION =====================
  function switchView(view) {
    activeView = view;
    const titles = {
      library: openAlbumId ? (albums.find((a) => a.id === openAlbumId)?.name || 'Album') : 'Thư viện',
      sources: 'Nguồn Cloud',
      merge: 'Gom Album',
      lyrics: 'Lyrics Studio',
      peq: 'Parametric EQ (PC ↔ Phone ↔ TV)',
      settings: 'Cài đặt & Đồng bộ'
    };
    $('topbarTitle').textContent = titles[view] || 'Music-C Studio';
    $('btnTopbarBack').classList.toggle('hidden', !(view === 'library' && openAlbumId));

    ['library', 'sources', 'merge', 'lyrics', 'peq', 'settings'].forEach((v) => {
      const el = $('view' + v.charAt(0).toUpperCase() + v.slice(1));
      if (el) el.classList.toggle('hidden', v !== view);
    });
    document.querySelectorAll('.nav-btn, .mobile-nav-item').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.view === view);
    });
    if (view === 'peq') renderPeqView();
  }

  function switchSettingsSubtab(subtab) {
    activeSettingsSubtab = subtab;
    ['general', 'keys', 'tv'].forEach((t) => {
      const panel = $('settingsPanel' + t.charAt(0).toUpperCase() + t.slice(1));
      if (panel) panel.classList.toggle('hidden', t !== subtab);
    });
    $('settingsSubtabGroup').querySelectorAll('button[data-ssubtab]').forEach((b) => {
      b.classList.toggle('active', b.dataset.ssubtab === subtab);
    });
  }

  function getActiveSearchQuery() {
    const g = ($('globalSearchInput').value || '').trim().toLowerCase();
    const m = ($('mobileSearchInput').value || '').trim().toLowerCase();
    return g || m;
  }

  // ===================== VIEW 1: LIBRARY =====================
  function renderLibraryView() {
    const q = getActiveSearchQuery();
    const sortMode = $('librarySortSelect').value || 'az';

    $('albumGrid').classList.toggle('hidden', librarySubtab !== 'albums');
    $('allTracksList').classList.toggle('hidden', librarySubtab === 'albums');
    $('libraryFilterChips').classList.toggle('hidden', librarySubtab !== 'albums');

    if (librarySubtab === 'albums') {
      let list = albums.filter((alb) => {
        if (libraryFilter === 'personal_drive' && !alb.isPersonalDrive) return false;
        if (libraryFilter === 'shared' && alb.isPersonalDrive) return false;
        if (libraryFilter === 'has_tracks' && alb.trackCount === 0) return false;
        if (libraryFilter === 'empty' && alb.trackCount > 0) return false;
        if (!q) return true;
        if (alb.name.toLowerCase().includes(q) || alb.remotePath.toLowerCase().includes(q)) return true;
        return alb.tracks.some((t) =>
          String(t.title || '').toLowerCase().includes(q) ||
          String(t.artist || '').toLowerCase().includes(q)
        );
      });

      list = list.slice().sort((a, b) => {
        if (sortMode === 'most') return b.trackCount - a.trackCount || a.name.localeCompare(b.name, 'vi');
        if (sortMode === 'least') return a.trackCount - b.trackCount || a.name.localeCompare(b.name, 'vi');
        if (sortMode === 'recent') return String(b.updatedAt).localeCompare(String(a.updatedAt));
        return a.name.localeCompare(b.name, 'vi', { sensitivity: 'base' });
      });

      const grid = $('albumGrid');
      if (list.length === 0) {
        grid.innerHTML = `<div class="card" style="grid-column: 1 / -1;"><div class="sub">Không tìm thấy Album phù hợp.</div></div>`;
        return;
      }

      grid.innerHTML = list.map((alb) => {
        const { grad } = buildCoverStyleAndMonogram(alb.name);
        const badge = alb.isPersonalDrive
          ? '<span class="pill">Drive</span>'
          : '<span class="pill warn">Share</span>';
        return `
          <div class="album-card" data-album-id="${escapeHtml(alb.id)}">
            <div class="album-cover" style="background: ${grad};">
              ${renderCoverInner(alb.name, alb.artworkUrl)}
              <button class="album-play-fab" data-play-album="${escapeHtml(alb.id)}" title="Phát Album">
                <svg class="ico ico-sm" viewBox="0 0 24 24">${SVG_PLAY}</svg>
              </button>
            </div>
            <div class="album-name" title="${escapeHtml(alb.name)}">${escapeHtml(alb.name)}</div>
            <div class="album-meta">
              ${badge}
              <span>${alb.trackCount} bài</span>
            </div>
          </div>
        `;
      }).join('');
    } else {
      let tracks = librarySubtab === 'favorites'
        ? allTracks.filter((t) => Boolean(t.is_favorite))
        : allTracks.slice();
      if (q) {
        tracks = tracks.filter((t) =>
          String(t.title || '').toLowerCase().includes(q) ||
          String(t.artist || '').toLowerCase().includes(q) ||
          String(t.album || '').toLowerCase().includes(q)
        );
      }
      renderTrackRowsInto($('allTracksList'), tracks.slice(0, 300), tracks);
    }
  }

  function renderTrackRowsInto(container, displayTracks, fullListForQueue, emptyHtml = null) {
    if (!displayTracks || displayTracks.length === 0) {
      container.innerHTML = emptyHtml || `<div class="card"><div class="sub">Chưa có bài hát nào phù hợp.</div></div>`;
      container._tracksRef = [];
      return;
    }
    const currentId = queueIndex >= 0 && queue[queueIndex] ? queue[queueIndex].id : null;
    container.innerHTML = displayTracks.map((t, idx) => {
      const isPlaying = currentId && currentId === t.id;
      const fmt = detectFormatBadge(t.mime_type, t.title || t.remote_file_id);
      const dur = formatDurationMs(t.duration_ms);
      const ly = getTrackLyricsStatus(t);
      const isCue = t.cue_start_ms != null || Number(t.cue_track_number || 0) > 0;
      const cueBadge = isCue ? `<span class="pill" style="font-size:10px;padding:1px 6px;background:rgba(124,92,255,.18);color:#b9a5ff;">CUE</span>` : '';
      const lyBadge = ly.status !== 'none' ? `<span class="pill ${ly.pillClass}" style="font-size:10px;padding:1px 6px;">${ly.label}</span>` : '';
      return `
        <div class="track-row ${isPlaying ? 'playing' : ''}" data-track-id="${escapeHtml(t.id)}" data-row-idx="${idx}">
          <div class="track-num">${isPlaying ? '▶' : (isCue && t.cue_track_number ? t.cue_track_number : (idx + 1))}</div>
          <div class="track-body">
            <div class="track-title" title="${escapeHtml(t.title)}">${escapeHtml(t.title)}</div>
            <div class="track-sub">
              <span>${escapeHtml(t.artist || 'Nghệ sĩ chưa rõ')}</span>
              <span>·</span>
              <span class="pill muted" style="font-size:10px;padding:1px 6px;">${fmt}</span>
              ${cueBadge}
              ${dur ? `<span>· ${dur}</span>` : ''}
              ${lyBadge}
            </div>
          </div>
          <div class="track-actions">
            <button class="secondary sm" data-open-lyrics="${escapeHtml(t.id)}" title="Mở trong Lyrics Studio" style="display:inline-flex;align-items:center;gap:4px;padding:4px 8px;font-size:11.5px;">
              <svg class="ico ico-sm" viewBox="0 0 24 24"><path d="M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3Z"/><path d="M19 10v1a7 7 0 0 1-14 0v-1"/></svg>
              <span>Lyrics</span>
            </button>
          </div>
        </div>
      `;
    }).join('');
    container._tracksRef = fullListForQueue || displayTracks;
  }

  async function openAlbumDetail(albumId) {
    const alb = albums.find((a) => a.id === albumId);
    if (!alb) return closeAlbumDetail();
    openAlbumId = albumId;

    if (activeView !== 'library') {
      switchView('library');
    }
    $('libraryBrowserWrap').classList.add('hidden');
    $('albumDetailWrap').classList.remove('hidden');
    $('btnTopbarBack').classList.remove('hidden');
    $('topbarTitle').textContent = alb.name;
    $('detailTrackSearch').value = '';
    renderAlbumDetail(albumId);

    if (alb.trackCount === 0 && alb.driveTarget && hasValidDriveToken()) {
      await liveScanAlbumFromDrive(alb, { interactive: false });
    }
  }

  function closeAlbumDetail() {
    openAlbumId = null;
    $('albumDetailWrap').classList.add('hidden');
    $('libraryBrowserWrap').classList.remove('hidden');
    if (activeView === 'library') {
      $('btnTopbarBack').classList.add('hidden');
      $('topbarTitle').textContent = 'Thư viện';
    }
  }

  function buildEmptyAlbumTracksHtml(alb) {
    const isScanning = scanningAlbumIds.has(alb.id);
    if (isScanning) {
      return `
        <div class="card" style="text-align:center;padding:24px 16px;">
          <div style="font-weight:600;margin-bottom:6px;">Đang quét danh sách bài hát từ Google Drive…</div>
          <div class="sub">Hệ thống đang đọc các file nhạc (kể cả thư mục con) và lưu chỉ mục lên Cloud.</div>
        </div>
      `;
    }
    if (alb.driveTarget) {
      const hasDrive = hasValidDriveToken();
      const btnText = hasDrive ? 'Quét danh sách bài từ Google Drive' : 'Kết nối Google Drive & Tải danh sách bài';
      return `
        <div class="card" style="padding:20px 18px;">
          <div style="font-weight:600;margin-bottom:6px;">Album này chưa có danh sách bài hát trên Web</div>
          <div class="sub" style="margin-bottom:12px;line-height:1.5;">
            ${hasDrive
              ? 'Bấm nút bên dưới để đọc trực tiếp toàn bộ bài hát trong thư mục Google Drive này (hỗ trợ cả Drive cá nhân lẫn Link chia sẻ).'
              : 'Trên Điện thoại chế độ đồng bộ mặc định chỉ đồng bộ danh sách nguồn (siêu nhẹ). Hãy kết nối Google Drive trên Web để tải danh sách bài hát trực tiếp vào Album này và làm Lyrics ngay.'}
          </div>
          <button type="button" data-detail-scan-drive="${escapeHtml(alb.id)}">${btnText}</button>
        </div>
      `;
    }
    const openOriginalLink = /^https?:\/\//i.test(alb.streamUrl || '')
      ? `<a class="btn-link secondary sm" href="${escapeHtml(alb.streamUrl)}" target="_blank" rel="noopener noreferrer" style="margin-top:10px;display:inline-flex;">Mở link gốc</a>`
      : '';
    return `
      <div class="card" style="padding:20px 18px;">
        <div style="font-weight:600;margin-bottom:6px;">Chưa có danh sách bài hát đồng bộ cho nguồn này</div>
        <div class="sub" style="line-height:1.5;">
          Với nguồn ngoài Google Drive (OneDrive, Dropbox, Fshare, MEGA, Direct URL…), trình duyệt không thể tự quét thư mục do giới hạn CORS.
          Hãy mở <b>Music-C trên Điện thoại → Cài đặt → Đồng bộ đám mây → bật "Đồng bộ danh sách bài hát"</b> rồi bấm <b>Đồng bộ ngay</b>, sau đó tải lại trang Web để xem đủ bài và biên tập Lyrics.
        </div>
        ${openOriginalLink}
      </div>
    `;
  }

  function renderAlbumDetail(albumId) {
    const alb = albums.find((a) => a.id === albumId);
    if (!alb) return;
    const { grad } = buildCoverStyleAndMonogram(alb.name);
    const coverEl = $('detailHeroCover');
    coverEl.style.background = grad;
    coverEl.innerHTML = renderCoverInner(alb.name, alb.artworkUrl);

    $('detailSourcePill').textContent = alb.isPersonalDrive ? 'Drive cá nhân' : 'Link chia sẻ';
    $('detailSourcePill').className = 'pill' + (alb.isPersonalDrive ? '' : ' warn');
    $('detailTrackCountPill').textContent = `${alb.trackCount} bài`;

    const lyricsPill = $('detailLyricsStatsPill');
    if (lyricsPill) {
      if (alb.trackCount > 0) {
        const withLyrics = alb.tracks.filter((t) => getTrackLyricsStatus(t).status !== 'none').length;
        lyricsPill.textContent = `${withLyrics}/${alb.trackCount} có lời`;
        lyricsPill.classList.remove('hidden');
      } else {
        lyricsPill.classList.add('hidden');
      }
    }

    $('detailAlbumTitle').textContent = alb.name;
    $('detailAlbumPath').textContent = alb.remotePath || alb.streamUrl || '';

    const canScanDrive = Boolean(alb.driveTarget);
    const isScanning = scanningAlbumIds.has(alb.id);
    const scanBtn = $('btnScanDetailDrive');
    scanBtn.classList.toggle('hidden', !canScanDrive);
    scanBtn.disabled = isScanning;
    const scanLbl = $('btnScanDetailDriveLabel');
    if (scanLbl) {
      scanLbl.textContent = isScanning
        ? 'Đang quét…'
        : (alb.trackCount > 0 ? 'Quét lại Drive' : 'Quét bài từ Drive');
    }

    const lyBtn = $('btnOpenAlbumLyrics');
    if (lyBtn) lyBtn.classList.toggle('hidden', alb.trackCount === 0);
    const cueBtn = $('btnManageDetailCue');
    if (cueBtn) {
      const hasCueTracks = alb.tracks.some((t) => t.cue_start_ms != null || Number(t.cue_track_number || 0) > 0);
      cueBtn.classList.toggle('hidden', !hasCueTracks);
    }
    $('btnRenameDetailAlbum').classList.toggle('hidden', !alb.source);
    $('btnDeleteDetailAlbum').classList.toggle('hidden', !alb.source);

    const q = ($('detailTrackSearch').value || '').trim().toLowerCase();
    const filtered = q
      ? alb.tracks.filter((t) =>
          String(t.title || '').toLowerCase().includes(q) ||
          String(t.artist || '').toLowerCase().includes(q)
        )
      : alb.tracks;
    const emptyHtml = q
      ? `<div class="card"><div class="sub">Không có bài hát nào khớp từ khóa "${escapeHtml(q)}".</div></div>`
      : buildEmptyAlbumTracksHtml(alb);
    renderTrackRowsInto($('detailTracksList'), filtered, filtered, emptyHtml);
  }

  async function liveScanAlbumFromDrive(alb, options = {}) {
    if (!alb) return false;
    const target = alb.driveTarget || resolveAlbumDriveTarget(alb);
    if (!target || !target.id) {
      showToast('Album này không có mã thư mục/file Google Drive để quét.', true);
      return false;
    }
    if (scanningAlbumIds.has(alb.id)) return false;

    const interactive = Boolean(options.interactive);
    scanningAlbumIds.add(alb.id);
    if (openAlbumId === alb.id) renderAlbumDetail(alb.id);
    if (activeView === 'lyrics') renderLyricsTrackList();

    try {
      await ensureValidDriveToken({ interactive });

      let files = [];
      let cueFiles = [];
      if (target.type === 'file') {
        const meta = await gdriveFetchJson(
          `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(target.id)}?fields=id,name,mimeType,size,thumbnailLink&supportsAllDrives=true`
        );
        if (meta && meta.id) files = [meta];
      } else {
        const scanned = await listDriveFolderAudioAndCuesRecursive(target.id, 3, 25);
        files = scanned.audioFiles;
        cueFiles = scanned.cueFiles;
      }

      const parsedCues = [];
      for (const cf of cueFiles) {
        const bytes = await downloadDriveCueBytes(cf.id);
        if (!bytes) continue;
        try {
          parsedCues.push({ cueFileName: cf.name, sheet: parseCueSheetJs(bytes) });
        } catch (_) {}
      }

      const nowIso = new Date().toISOString();

      // Reuse existing track IDs & user metadata (favorites, play_count, artist, duration)
      const existingByRemoteId = new Map();
      const existingByCueKey = new Map();
      for (const t of allTracks) {
        if (t.remote_file_id) {
          if (t.cue_track_number > 0) {
            existingByCueKey.set(`${t.remote_file_id}#${t.cue_track_number}`, t);
          } else if (!existingByRemoteId.has(t.remote_file_id) || t.saved_source_id === alb.id) {
            existingByRemoteId.set(t.remote_file_id, t);
          }
        }
      }

      const defaultArtist = alb.isPersonalDrive ? 'Google Drive' : 'Google Drive (Chia sẻ)';
      const expandedEntries = expandDriveFolderWithCuesJs(files, parsedCues, alb.name, defaultArtist);

      const mapped = expandedEntries.map((entry) => {
        const f = entry.file;
        if (entry.isCue) {
          const ct = entry.cueTrack;
          const prev = existingByCueKey.get(`${f.id}#${ct.trackNumber}`);
          const trackId = (prev && prev.id) || makeUuid();
          activeCueMetaByTrackId[trackId] = {
            cue_start_ms: ct.startMs,
            cue_end_ms: ct.endMs,
            cue_track_number: ct.trackNumber,
            cue_disc_file_name: f.name || ct.fileName || ''
          };
          return {
            id: trackId,
            user_id: session.user.id,
            saved_source_id: alb.id,
            provider: 'google_drive',
            remote_file_id: f.id,
            title: ct.title,
            artist: entry.artist || defaultArtist,
            album: entry.albumTitle || alb.name,
            duration_ms: Number(ct.durationMs || (prev && prev.duration_ms) || 0),
            file_size_bytes: Number(f.size || (prev && prev.file_size_bytes) || 0),
            mime_type: f.mimeType || (prev && prev.mime_type) || null,
            artwork_url: (prev && prev.artwork_url) || f.thumbnailLink || null,
            is_favorite: Boolean(prev && prev.is_favorite),
            play_count: Number((prev && prev.play_count) || 0),
            last_position_ms: Number((prev && prev.last_position_ms) || 0),
            cue_start_ms: ct.startMs,
            cue_end_ms: ct.endMs,
            cue_track_number: ct.trackNumber,
            cue_disc_file_name: f.name || ct.fileName || '',
            updated_at: nowIso,
            deleted_at: null
          };
        }
        const prev = existingByRemoteId.get(f.id);
        return {
          id: (prev && prev.id) || makeUuid(),
          user_id: session.user.id,
          saved_source_id: alb.id,
          provider: 'google_drive',
          remote_file_id: f.id,
          title: (prev && prev.title) || stripAudioExt(f.name) || f.name,
          artist: (prev && prev.artist) || defaultArtist,
          album: alb.name,
          duration_ms: Number((prev && prev.duration_ms) || 0),
          file_size_bytes: Number(f.size || (prev && prev.file_size_bytes) || 0),
          mime_type: f.mimeType || (prev && prev.mime_type) || null,
          artwork_url: (prev && prev.artwork_url) || f.thumbnailLink || null,
          is_favorite: Boolean(prev && prev.is_favorite),
          play_count: Number((prev && prev.play_count) || 0),
          last_position_ms: Number((prev && prev.last_position_ms) || 0),
          updated_at: nowIso,
          deleted_at: null
        };
      });

      if (parsedCues.length > 0) saveCueMetaCache();

      if (mapped.length > 0) {
        // Strip local-only CUE properties before upserting to Supabase tracks table (schema-safe)
        const supaRows = mapped.map(({ cue_start_ms, cue_end_ms, cue_track_number, cue_disc_file_name, ...rest }) => rest);
        for (let i = 0; i < supaRows.length; i += 80) {
          await supaFetch('/rest/v1/tracks', {
            method: 'POST',
            headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
            body: JSON.stringify(supaRows.slice(i, i + 80))
          });
        }
      }

      if (alb.source) {
        try {
          await supaFetch('/rest/v1/saved_sources?id=eq.' + encodeURIComponent(alb.id), {
            method: 'PATCH',
            headers: authHeaders(),
            body: JSON.stringify({
              last_scanned_at: nowIso,
              remote_id: alb.remoteId || target.id,
              updated_at: nowIso
            })
          });
          alb.source.last_scanned_at = nowIso;
          if (!alb.source.remote_id) alb.source.remote_id = target.id;
        } catch (_) {}
      }

      // Sync allTracks in RAM cleanly (keep other albums' tracks, replace/merge scanned tracks)
      const scannedIds = new Set(mapped.map((t) => t.id));
      allTracks = allTracks.filter((t) => t.saved_source_id !== alb.id && !scannedIds.has(t.id));
      allTracks.push(...mapped);
      rebuildAlbums();
      scanningAlbumIds.delete(alb.id);
      renderAllViews();

      if (mapped.length > 0) {
        showToast(`Đã tải ${mapped.length} bài hát của Album "${alb.name}" từ Google Drive!`);
      } else {
        showToast(`Thư mục "${alb.name}" không chứa file âm thanh nào (hoặc không có quyền truy cập).`, true);
      }
      return mapped.length > 0;
    } catch (e) {
      scanningAlbumIds.delete(alb.id);
      if (openAlbumId === alb.id) renderAlbumDetail(alb.id);
      if (activeView === 'lyrics') renderLyricsTrackList();
      showToast('Quét Drive thất bại: ' + e.message, true);
      return false;
    }
  }

  async function renameCurrentAlbum() {
    const alb = albums.find((a) => a.id === openAlbumId);
    if (!alb || !alb.source) return;
    const nextName = prompt('Nhập tên Album mới:', alb.name);
    if (!nextName || !nextName.trim() || nextName.trim() === alb.name) return;
    const clean = nextName.trim();
    const nowIso = new Date().toISOString();
    try {
      await supaFetch('/rest/v1/saved_sources?id=eq.' + encodeURIComponent(alb.id), {
        method: 'PATCH',
        headers: authHeaders(),
        body: JSON.stringify({ display_name: clean, updated_at: nowIso })
      });
      await supaFetch('/rest/v1/tracks?saved_source_id=eq.' + encodeURIComponent(alb.id) + '&deleted_at=is.null', {
        method: 'PATCH',
        headers: authHeaders(),
        body: JSON.stringify({ album: clean, updated_at: nowIso })
      });
      await refreshAll();
      $('topbarTitle').textContent = clean;
      showToast(`Đã đổi tên Album thành "${clean}".`);
    } catch (e) {
      showToast('Đổi tên thất bại: ' + e.message, true);
    }
  }

  async function softDeleteSourcesOnSupabase(sourceIds) {
    const nowIso = new Date().toISOString();
    const deletingSet = new Set(sourceIds);
    const deletedAlbumNames = new Set(
      savedSources
        .filter((s) => deletingSet.has(s.id))
        .map((s) => String(s.display_name || '').trim().toLowerCase())
        .filter(Boolean)
    );
    const remainingActiveIds = new Set(
      savedSources.filter((s) => !deletingSet.has(s.id)).map((s) => s.id)
    );

    for (const id of sourceIds) {
      await supaFetch('/rest/v1/saved_sources?id=eq.' + encodeURIComponent(id), {
        method: 'PATCH',
        headers: authHeaders(),
        body: JSON.stringify({ deleted_at: nowIso, updated_at: nowIso })
      });
      await supaFetch('/rest/v1/tracks?saved_source_id=eq.' + encodeURIComponent(id) + '&deleted_at=is.null', {
        method: 'PATCH',
        headers: authHeaders(),
        body: JSON.stringify({ deleted_at: nowIso, updated_at: nowIso })
      });
    }

    // Also clean up any legacy/orphaned tracks matching the deleted album name whose source is not active
    const extraOrphanTrackIds = allTracks
      .filter((t) => {
        if (t.saved_source_id && deletingSet.has(t.saved_source_id)) return false;
        if (t.saved_source_id && remainingActiveIds.has(t.saved_source_id)) return false;
        const albLower = String(t.album || '').trim().toLowerCase();
        return albLower && deletedAlbumNames.has(albLower);
      })
      .map((t) => t.id);

    for (let i = 0; i < extraOrphanTrackIds.length; i += 80) {
      const batch = extraOrphanTrackIds.slice(i, i + 80);
      const inClause = batch.map((tid) => `"${String(tid).replace(/"/g, '')}"`).join(',');
      await supaFetch('/rest/v1/tracks?id=in.(' + encodeURIComponent(inClause) + ')&deleted_at=is.null', {
        method: 'PATCH',
        headers: authHeaders(),
        body: JSON.stringify({ deleted_at: nowIso, updated_at: nowIso })
      });
    }
  }

  async function reconcileOrphanedTracksOnSupabase() {
    if (!session) return;
    await refreshAll();
    const activeSourceIds = new Set(savedSources.map((s) => s.id));
    const orphanIds = allTracks
      .filter((t) => !t.saved_source_id || !activeSourceIds.has(t.saved_source_id))
      .map((t) => t.id);

    if (orphanIds.length === 0) {
      showToast('Thư viện đã sạch 100%, không có bài hát mồ côi nào!');
      return;
    }

    if (!confirm(
      `Tìm thấy ${orphanIds.length} bài hát mồ côi (thuộc các nguồn đã xóa trước đó, không còn trong ${savedSources.length} Nguồn Cloud hiện tại).\n\n` +
      `Xóa sạch ${orphanIds.length} bài này khỏi Supabase để đồng bộ gọn gàng cho Web Studio, Điện thoại & Android TV?`
    )) return;

    const nowIso = new Date().toISOString();
    try {
      for (let i = 0; i < orphanIds.length; i += 80) {
        const batch = orphanIds.slice(i, i + 80);
        const inClause = batch.map((tid) => `"${String(tid).replace(/"/g, '')}"`).join(',');
        await supaFetch('/rest/v1/tracks?id=in.(' + encodeURIComponent(inClause) + ')&deleted_at=is.null', {
          method: 'PATCH',
          headers: authHeaders(),
          body: JSON.stringify({ deleted_at: nowIso, updated_at: nowIso })
        });
      }
      await refreshAll();
      showToast(`Đã dọn sạch ${orphanIds.length} bài hát mồ côi & đồng bộ Supabase!`);
    } catch (e) {
      showToast('Lỗi dọn bài mồ côi: ' + e.message, true);
    }
  }

  // ===================== VIEW 2: MULTI-CLOUD SOURCES (100% EVENT DELEGATION) =====================
  function buildOriginGroups(sources) {
    const map = new Map();
    for (const src of sources) {
      const label = resolveRootOriginLabel(src);
      if (!label) continue;
      const key = label.toLowerCase();
      if (!map.has(key)) map.set(key, { key, label, sources: [] });
      map.get(key).sources.push(src);
    }
    const multi = new Map();
    for (const [k, v] of map.entries()) {
      if (v.sources.length >= 2) multi.set(k, v);
    }
    return multi;
  }

  function buildDuplicateUrlSet(sources) {
    const counts = new Map();
    for (const src of sources) {
      const u = String(src.stream_url || '').trim().toLowerCase();
      if (!u) continue;
      counts.set(u, (counts.get(u) || 0) + 1);
    }
    const dups = new Set();
    for (const [u, c] of counts.entries()) {
      if (c >= 2) dups.add(u);
    }
    return dups;
  }

  function detectSourceHost(src) {
    const url = String(src.stream_url || '');
    if (url) return classifyLink(url).host;
    const path = String(src.remote_path || '').toLowerCase();
    if (path.includes('youtube')) return 'YouTube';
    if (path.includes('google drive')) return 'Google Drive';
    if (path.includes('onedrive')) return 'OneDrive';
    if (path.includes('mega')) return 'MEGA';
    if (path.includes('mediafire')) return 'MediaFire';
    if (path.includes('fshare')) return 'Fshare';
    if (path.includes('dropbox')) return 'Dropbox';
    return 'HTTPS';
  }

  function getFilteredSources() {
    const q = ($('sourceSearchInput')?.value || '').trim().toLowerCase();
    const filter = $('sourceHostFilter')?.value || 'all';
    const originGroups = buildOriginGroups(savedSources);
    const dupUrls = buildDuplicateUrlSet(savedSources);

    return savedSources.filter((src) => {
      const host = detectSourceHost(src);
      const originLabel = resolveRootOriginLabel(src);
      const inMultiGroup = originLabel && originGroups.has(originLabel.toLowerCase());
      const normUrl = String(src.stream_url || '').trim().toLowerCase();
      const isDup = Boolean(normUrl && dupUrls.has(normUrl));

      if (filter === 'unscanned' && src.last_scanned_at) return false;
      else if (filter === 'multi_group' && !inMultiGroup) return false;
      else if (filter === 'duplicate' && !isDup) return false;
      else if (!['all', 'unscanned', 'multi_group', 'duplicate'].includes(filter) && host !== filter) return false;

      if (q) {
        const hay = `${src.display_name || ''} ${src.stream_url || ''} ${src.remote_path || ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }

  function updateSourceBatchDeleteButton() {
    const btn = $('btnDeleteSelectedSources');
    if (!btn) return;
    const validIds = new Set(savedSources.map((s) => s.id));
    for (const id of Array.from(selectedSourceIds)) {
      if (!validIds.has(id)) selectedSourceIds.delete(id);
    }
    const n = selectedSourceIds.size;
    btn.disabled = n === 0;
    btn.textContent = `Xóa đã chọn (${n})`;
  }

  function renderSingleSourceCard(src, dupUrls, showOriginTag) {
    const linkedAlbum = albums.find((a) => a.id === src.id);
    const trackCount = linkedAlbum ? linkedAlbum.trackCount : 0;
    const scannedBadge = src.last_scanned_at
      ? '<span class="pill">Đã quét</span>'
      : '<span class="pill warn">Chờ quét</span>';
    const trackBadge = trackCount > 0
      ? `<span class="pill muted">${trackCount} bài</span>`
      : '';
    const host = detectSourceHost(src);
    const normUrl = String(src.stream_url || '').trim().toLowerCase();
    const dupBadge = (normUrl && dupUrls.has(normUrl))
      ? '<span class="pill danger">Trùng link</span>'
      : '';
    const originLabel = showOriginTag ? resolveRootOriginLabel(src) : null;
    const originLine = originLabel
      ? `<div class="source-item-sub" style="color: var(--primary);">Nguồn gốc: ${escapeHtml(originLabel)}</div>`
      : '';
    const checkedAttr = selectedSourceIds.has(src.id) ? 'checked' : '';
    const safeId = escapeHtml(src.id);
    const openLinkBtn = /^https?:\/\//i.test(src.stream_url || '')
      ? `<a class="btn-link secondary sm" href="${escapeHtml(src.stream_url)}" target="_blank" rel="noopener noreferrer">Mở link</a>`
      : '';
    const viewTracksBtn = linkedAlbum
      ? `<button class="secondary sm" data-src-action="view-tracks" data-src-id="${safeId}">${trackCount > 0 ? 'Xem ' + trackCount + ' bài' : 'Xem bài'}</button>`
      : '';

    return `
      <div class="source-item">
        <div class="source-item-head">
          <input type="checkbox" data-src-check="${safeId}" ${checkedAttr} style="margin-top: 2px;" />
          <div style="flex: 1; min-width: 0; cursor: pointer;" data-src-action="view-tracks" data-src-id="${safeId}">
            <div class="source-item-title">${scannedBadge}${trackBadge}${dupBadge}<span>${escapeHtml(src.display_name)}</span></div>
            <div class="source-item-sub">${escapeHtml(host)} · ${escapeHtml(src.stream_url || src.remote_path || '')}</div>
            ${originLine}
          </div>
        </div>
        <div class="source-item-actions">
          ${viewTracksBtn}
          ${openLinkBtn}
          <button class="secondary sm" data-src-action="edit" data-src-id="${safeId}">Sửa</button>
          <button class="danger sm" data-src-action="delete" data-src-id="${safeId}">Xóa</button>
        </div>
      </div>
    `;
  }

  function renderSourcesView() {
    $('sourcesCountInline').textContent = String(savedSources.length);
    const list = $('sourcesList');
    const filtered = getFilteredSources();
    const dupUrls = buildDuplicateUrlSet(savedSources);

    $('filteredStatsLabel').textContent = `Hiển thị ${filtered.length}/${savedSources.length} nguồn`;
    updateSourceBatchDeleteButton();

    if (savedSources.length === 0) {
      list.innerHTML = '<div class="sub">Chưa có nguồn nào. Dán link nhạc ở khung trên để đồng bộ sang Điện thoại &amp; TV!</div>';
      return;
    }
    if (filtered.length === 0) {
      list.innerHTML = '<div class="sub">Không tìm thấy nguồn nào khớp bộ lọc hiện tại.</div>';
      return;
    }

    if (!groupSourcesMode) {
      list.innerHTML = filtered.map((src) => renderSingleSourceCard(src, dupUrls, true)).join('');
      return;
    }

    const groupedMap = new Map();
    const standalone = [];
    for (const src of filtered) {
      const lbl = resolveRootOriginLabel(src);
      if (!lbl) {
        standalone.push(src);
        continue;
      }
      const key = lbl.toLowerCase();
      if (!groupedMap.has(key)) groupedMap.set(key, { key, label: lbl, items: [] });
      groupedMap.get(key).items.push(src);
    }

    const multiGroups = [];
    for (const g of groupedMap.values()) {
      if (g.items.length >= 2) multiGroups.push(g);
      else standalone.push(...g.items);
    }
    multiGroups.sort((a, b) => b.items.length - a.items.length);

    let html = '';
    for (const g of multiGroups) {
      const isExpanded = expandedGroupKeys.has(g.key);
      const allChecked = g.items.every((s) => selectedSourceIds.has(s.id));
      const safeKey = escapeHtml(g.key);
      const itemsHtml = isExpanded
        ? `<div class="source-group-children">${g.items.map((s) => renderSingleSourceCard(s, dupUrls, false)).join('')}</div>`
        : '';
      html += `
        <div class="source-item source-group">
          <div class="source-item-head">
            <input type="checkbox" data-group-check="${safeKey}" ${allChecked ? 'checked' : ''} style="margin-top: 2px;" />
            <div style="flex: 1; min-width: 0; cursor: pointer;" data-src-action="toggle-group" data-group-key="${safeKey}">
              <div class="source-item-title" style="color: var(--primary);">${escapeHtml(g.label)}</div>
              <div class="source-item-sub">Nhóm nguồn gốc gồm <b>${g.items.length}</b> Album/thư mục con · Bấm để ${isExpanded ? 'thu gọn' : 'xem danh sách'}</div>
            </div>
          </div>
          <div class="source-item-actions">
            <button class="secondary sm" data-src-action="toggle-group" data-group-key="${safeKey}">${isExpanded ? 'Thu gọn' : 'Xem ' + g.items.length + ' album'}</button>
            <button class="danger sm" data-src-action="delete-group" data-group-key="${safeKey}">Xóa cả nhóm (${g.items.length})</button>
          </div>
          ${itemsHtml}
        </div>
      `;
    }
    if (standalone.length > 0) {
      html += standalone.map((src) => renderSingleSourceCard(src, dupUrls, false)).join('');
    }
    list.innerHTML = html;
  }

  async function addBulkSources() {
    const raw = $('bulkUrls').value;
    const customName = $('customSourceName').value.trim();
    const lines = raw.split(/\r?\n/).map((s) => s.trim()).filter((s) => /^https?:\/\//i.test(s));
    if (lines.length === 0) {
      return showToast('Vui lòng dán ít nhất 1 đường dẫn bắt đầu bằng http:// hoặc https://', true);
    }

    const nowIso = new Date().toISOString();
    const rows = lines.map((url, idx) => {
      const info = classifyLink(url);
      const displayName = (lines.length === 1 && customName)
        ? customName
        : `Nguồn ${info.host} (${new Date().toLocaleDateString('vi-VN')}${lines.length > 1 ? ' #' + (idx + 1) : ''})`;
      const ytPlaylistMatch = url.match(/[?&]list=([a-zA-Z0-9_-]+)/);
      const ytVideoMatch = url.match(/[?&]v=([a-zA-Z0-9_-]{11})/) ||
        url.match(/youtu\.be\/([a-zA-Z0-9_-]{11})/) ||
        url.match(/\/(?:shorts|live|embed|v)\/([a-zA-Z0-9_-]{11})/);
      const inferredRemoteId = extractSharedDriveFolderIdPure({ streamUrl: url }) ||
        (info.host === 'YouTube' ? (info.isFolder ? ytPlaylistMatch?.[1] : ytVideoMatch?.[1]) : null) ||
        null;
      return {
        id: makeUuid(),
        user_id: session.user.id,
        source_type: info.sourceType,
        display_name: displayName,
        remote_id: inferredRemoteId,
        remote_path: `${info.host} (Từ Studio)`,
        stream_url: url,
        auto_sync: true,
        last_scanned_at: null,
        updated_at: nowIso,
        deleted_at: null
      };
    });

    try {
      await supaFetch('/rest/v1/saved_sources', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify(rows)
      });
      $('bulkUrls').value = '';
      $('customSourceName').value = '';
      await refreshAll();
      showToast(`Đã lưu ${rows.length} nguồn lên Đám mây! Điện thoại & TV bấm "Đồng bộ ngay" sẽ tự quét.`);
    } catch (e) {
      showToast('Không lưu được nguồn: ' + e.message, true);
    }
  }

  async function editSourcePrompt(id) {
    const src = savedSources.find((s) => s.id === id);
    if (!src) return;
    const newName = prompt('Tên hiển thị của nguồn:', src.display_name || '');
    if (newName === null) return;
    const newUrl = prompt('Đường dẫn mới (giữ nguyên nếu chỉ đổi tên):', src.stream_url || '');
    if (newUrl === null) return;

    const cleanName = newName.trim() || src.display_name;
    const cleanUrl = newUrl.trim();
    const urlChanged = Boolean(cleanUrl && cleanUrl !== String(src.stream_url || '').trim());
    if (urlChanged && !/^https?:\/\//i.test(cleanUrl)) {
      return showToast('Đường dẫn mới phải bắt đầu bằng http:// hoặc https://', true);
    }

    try {
      const nowIso = new Date().toISOString();
      const patch = { display_name: cleanName, updated_at: nowIso };
      if (urlChanged) {
        patch.stream_url = cleanUrl;
        patch.last_scanned_at = null;
      }
      await supaFetch('/rest/v1/saved_sources?id=eq.' + encodeURIComponent(id), {
        method: 'PATCH',
        headers: authHeaders(),
        body: JSON.stringify(patch)
      });
      await refreshAll();
      showToast(urlChanged
        ? `Đã cập nhật link mới cho "${cleanName}"!`
        : `Đã đổi tên nguồn thành "${cleanName}".`);
    } catch (e) {
      showToast('Lỗi cập nhật nguồn: ' + e.message, true);
    }
  }

  async function softDeleteSourceBatch(ids, labelText) {
    if (!ids || ids.length === 0) return;
    try {
      await softDeleteSourcesOnSupabase(ids);
      ids.forEach((id) => selectedSourceIds.delete(id));
      await refreshAll();
      showToast(`Đã xóa ${labelText}! Bấm "Đồng bộ ngay" trên điện thoại để dọn sạch các Album liên quan.`);
    } catch (e) {
      showToast('Lỗi xóa nguồn: ' + e.message, true);
    }
  }

  // ===================== VIEW 3: MERGE SMALL ALBUMS =====================
  function getFilteredMergeAlbums() {
    const q = ($('mergeSearchInput').value || '').trim().toLowerCase();
    return albums.filter((alb) => {
      if (mergeThreshold === 0) {
        if (alb.trackCount !== 0) return false;
      } else if (alb.trackCount > mergeThreshold) {
        return false;
      }
      if (q && !alb.name.toLowerCase().includes(q) && !alb.remotePath.toLowerCase().includes(q)) return false;
      return true;
    }).sort((a, b) => a.trackCount - b.trackCount || a.name.localeCompare(b.name, 'vi'));
  }

  function renderMergeView() {
    const list = getFilteredMergeAlbums();
    const hasReadOnly = list.some((a) => !a.isPersonalDrive);
    $('mergeReadOnlyWarning').classList.toggle('hidden', !hasReadOnly);

    const validIds = new Set(albums.filter((a) => a.isPersonalDrive).map((a) => a.id));
    for (const id of Array.from(mergeSelectedIds)) {
      if (!validIds.has(id)) mergeSelectedIds.delete(id);
    }
    updateMergeFloatingBar();

    const container = $('mergeAlbumList');
    if (list.length === 0) {
      container.innerHTML = `<div class="card"><div class="sub">Không có Album nào khớp bộ lọc hiện tại.</div></div>`;
      return;
    }

    container.innerHTML = list.map((alb) => {
      const checked = mergeSelectedIds.has(alb.id) ? 'checked' : '';
      const disabled = alb.isPersonalDrive ? '' : 'disabled';
      const roClass = alb.isPersonalDrive ? '' : 'readonly';
      const expanded = mergeExpandedIds.has(alb.id);
      const audit = readOnlyAuditMap.get(alb.id);
      let badge;
      let extraActionBtn = '';
      if (alb.isPersonalDrive) {
        badge = '<span class="pill">Drive cá nhân</span>';
      } else if (audit && audit.status === 'playable') {
        badge = '<span class="pill">Chỉ đọc · Nghe được</span>';
        extraActionBtn = `<button class="secondary sm" data-copy-shared="${escapeHtml(alb.id)}">Chép về Drive</button>`;
      } else if (audit && audit.status === 'blocked') {
        badge = '<span class="pill danger">Không có quyền nghe · Nên chép về Drive</span>';
        if (audit.folderId) {
          extraActionBtn = `<button class="secondary sm" data-copy-shared="${escapeHtml(alb.id)}">Thử chép về Drive</button>`;
        }
      } else if (audit && audit.status === 'error') {
        badge = '<span class="pill warn">Lỗi tạm thời khi kiểm tra (giữ nguyên)</span>';
      } else {
        badge = '<span class="pill warn">Chỉ đọc</span>';
        const sharedFolderId = extractSharedDriveFolderIdPure(alb);
        if (sharedFolderId) {
          extraActionBtn = `<button class="secondary sm" data-copy-shared="${escapeHtml(alb.id)}">Chép về Drive</button>`;
        }
      }
      const previewHtml = expanded
        ? `<div class="merge-preview-body">
            ${alb.tracks.length > 0
              ? alb.tracks.slice(0, 12).map((t, i) => `<div>${i + 1}. ${escapeHtml(t.title)}</div>`).join('') +
                (alb.tracks.length > 12 ? `<div>… và ${alb.tracks.length - 12} bài khác</div>` : '')
              : '<div>Chưa có chỉ mục bài hát trên Supabase (khi gom hoặc quét sẽ đọc trực tiếp từ Google Drive).</div>'}
          </div>`
        : '';
      return `
        <div class="merge-item ${roClass}">
          <div class="merge-item-head">
            <input type="checkbox" class="merge-checkbox" data-merge-id="${escapeHtml(alb.id)}" ${checked} ${disabled} />
            <div style="flex: 1; min-width: 0;">
              <div style="font-weight: 600; font-size: 13.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">${escapeHtml(alb.name)}</div>
              <div class="sub" style="margin-top: 2px;">${badge} · <b>${alb.trackCount} bài</b></div>
            </div>
            ${extraActionBtn}
            <button class="ghost sm" data-toggle-expand="${escapeHtml(alb.id)}">${expanded ? 'Thu gọn' : 'Xem bài'}</button>
          </div>
          ${previewHtml}
        </div>
      `;
    }).join('');
  }

  async function bulkScanPersonalDriveAlbums() {
    if (isBulkScanning) return;
    try {
      await ensureValidDriveToken({ interactive: false });
    } catch (e) {
      showToast('Hãy bấm nút Drive để kết nối Google Drive trước khi quét!', true);
      return;
    }
    const targets = albums.filter((a) => a.isPersonalDrive && a.remoteId && a.trackCount === 0);
    const scanList = targets.length > 0 ? targets : albums.filter((a) => a.isPersonalDrive && a.remoteId);
    if (scanList.length === 0) {
      return showToast('Không có thư mục Google Drive cá nhân nào để quét.');
    }

    isBulkScanning = true;
    const btn = $('btnBulkScanDrive');
    const statusEl = $('bulkScanStatus');
    btn.disabled = true;
    statusEl.classList.remove('hidden');

    let done = 0;
    let totalFound = 0;
    let failedFolders = 0;
    let firstDriveError = '';
    const allNewTracks = [];
    const existingByRemoteId = new Map();
    for (const t of allTracks) {
      if (t.remote_file_id) existingByRemoteId.set(t.remote_file_id, t);
    }
    const nowIso = new Date().toISOString();
    const concurrency = 4;
    let cursor = 0;
    statusEl.textContent = `Bắt đầu quét ${scanList.length} thư mục trên Google Drive...`;

    async function worker() {
      while (cursor < scanList.length) {
        const alb = scanList[cursor++];
        try {
          const files = await listDriveFolderFiles(alb.remoteId, true);
          const mapped = files.map((f) => {
            const prev = existingByRemoteId.get(f.id);
            return {
              id: (prev && prev.id) || makeUuid(),
              user_id: session.user.id,
              saved_source_id: alb.id,
              provider: 'google_drive',
              remote_file_id: f.id,
              title: (prev && prev.title) || stripAudioExt(f.name) || f.name,
              artist: (prev && prev.artist) || 'Google Drive',
              album: alb.name,
              duration_ms: Number((prev && prev.duration_ms) || 0),
              file_size_bytes: Number(f.size || 0),
              mime_type: f.mimeType || (prev && prev.mime_type) || null,
              artwork_url: (prev && prev.artwork_url) || f.thumbnailLink || null,
              is_favorite: Boolean(prev && prev.is_favorite),
              play_count: Number((prev && prev.play_count) || 0),
              last_position_ms: Number((prev && prev.last_position_ms) || 0),
              updated_at: nowIso,
              deleted_at: null
            };
          });
          alb.tracks = mapped;
          alb.trackCount = mapped.length;
          totalFound += mapped.length;
          allNewTracks.push(...mapped);
        } catch (err) {
          failedFolders++;
          if (!firstDriveError) firstDriveError = (err && err.message) || String(err);
        } finally {
          done++;
          statusEl.textContent = `Đang quét Google Drive: ${done}/${scanList.length} thư mục (tìm thấy ${totalFound} bài${failedFolders ? `, lỗi ${failedFolders}` : ''})...`;
        }
      }
    }

    try {
      await Promise.all(Array.from({ length: Math.min(concurrency, scanList.length) }, () => worker()));

      const uniqueMap = new Map();
      for (const t of allNewTracks) uniqueMap.set(t.id, t);
      const uniqueTracks = Array.from(uniqueMap.values());

      const mergedTrackMap = new Map();
      for (const t of allTracks) mergedTrackMap.set(t.id, t);
      for (const t of uniqueTracks) mergedTrackMap.set(t.id, t);
      allTracks = Array.from(mergedTrackMap.values());
      rebuildAlbums();
      renderAllViews();

      let supaSaved = 0;
      let supaErr = '';
      if (uniqueTracks.length > 0) {
        statusEl.textContent = `Đã tìm thấy ${uniqueTracks.length} bài! Đang lưu chỉ mục lên Supabase...`;
        for (let i = 0; i < uniqueTracks.length; i += 80) {
          const chunk = uniqueTracks.slice(i, i + 80);
          try {
            await supaFetch('/rest/v1/tracks', {
              method: 'POST',
              headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
              body: JSON.stringify(chunk)
            });
            supaSaved += chunk.length;
          } catch (e) {
            if (!supaErr) supaErr = (e && e.message) || String(e);
          }
        }
      }

      if (supaErr) {
        statusEl.textContent = `Đã quét ${totalFound} bài từ ${scanList.length} thư mục (lưu Supabase ${supaSaved}/${uniqueTracks.length} — lỗi: ${supaErr}).`;
        showToast('Quét Drive xong nhưng lưu Supabase có lỗi: ' + supaErr, true);
      } else if (failedFolders > 0 && totalFound === 0) {
        statusEl.textContent = `Lỗi quét Google Drive (${failedFolders}/${scanList.length} thư mục): ${firstDriveError}`;
        showToast('Lỗi quét Drive: ' + firstDriveError, true);
      } else {
        statusEl.textContent = `✓ Quét xong ${scanList.length} thư mục Drive: tìm thấy ${totalFound} bài hát và đã lưu ${supaSaved} chỉ mục lên Supabase!`;
        showToast(`Đã quét xong ${totalFound} bài hát từ ${scanList.length} Album Drive!`);
      }
    } catch (e) {
      statusEl.textContent = 'Lỗi quét Drive: ' + e.message;
      showToast('Quét Drive thất bại: ' + e.message, true);
    } finally {
      isBulkScanning = false;
      btn.disabled = false;
    }
  }

  async function smartAuditAndCleanLibrary() {
    if (isBulkScanning) return;
    try {
      await ensureValidDriveToken({ interactive: false });
    } catch (_) {
      return showToast('Hãy kết nối Google Drive trước để rà soát & dọn thư viện!', true);
    }
    if (!confirm(
      'Rà soát & Dọn thông minh (An toàn v2.2.2):\n' +
      '• Chỉ xóa thư mục Drive cá nhân khi xác nhận thành công 0 bài & không chứa subfolder/sidecar\n' +
      '• KHÔNG xóa album khi gặp lỗi mạng, 401, 429 hoặc 5xx\n' +
      '• Chỉ xóa nguồn Chỉ đọc khi trùng chính xác Folder ID hoặc trùng tên riêng + ≥ 60% bài hát (không xóa trùng tên phổ thông như CD1/Nhạc Vàng)\n\nTiếp tục?'
    )) return;

    isBulkScanning = true;
    const btn = $('btnSmartAuditClean');
    const statusEl = $('bulkScanStatus');
    btn.disabled = true;
    statusEl.classList.remove('hidden');

    const emptyPersonalToTrash = [];
    const emptyReadOnlyIds = [];
    const duplicateReadOnlyIds = [];
    let keptPlayableReadOnly = 0;
    let blockedReadOnly = 0;
    let skippedDueToError = 0;
    let skippedHasSubitems = 0;

    const existingByRemoteId = new Map();
    for (const t of allTracks) {
      if (t.remote_file_id) existingByRemoteId.set(t.remote_file_id, t);
    }

    try {
      // 1. Verify 0-track personal Drive albums directly on Drive (NEVER delete on error!)
      const personalZero = albums.filter((a) => a.isPersonalDrive && a.remoteId && a.trackCount === 0);
      for (let i = 0; i < personalZero.length; i++) {
        const alb = personalZero[i];
        statusEl.textContent = `Kiểm tra thư mục Drive cá nhân rỗng (${i + 1}/${personalZero.length})...`;
        try {
          const allItems = await listDriveFolderFiles(alb.remoteId, false);
          const { audioFiles, subfolders, sidecars } = partitionDriveFolderItems(allItems);
          if (audioFiles.length === 0) {
            if (subfolders.length === 0 && sidecars.length === 0) {
              emptyPersonalToTrash.push(alb);
            } else {
              skippedHasSubitems++;
            }
          }
        } catch (err) {
          // NEVER delete album on network/401/429/5xx error!
          skippedDueToError++;
        }
      }

      const personalAlbums = albums.filter((a) => a.isPersonalDrive);
      const readOnlyAlbums = albums.filter((a) => !a.isPersonalDrive && a.source);
      const newTracksToSave = [];
      const nowIso = new Date().toISOString();

      // 2. Audit read-only / shared albums safely
      for (let i = 0; i < readOnlyAlbums.length; i++) {
        const alb = readOnlyAlbums[i];
        statusEl.textContent = `Đang rà soát nguồn chỉ đọc (${i + 1}/${readOnlyAlbums.length}): ${alb.name}...`;

        // Fast exact-duplicate check when tracks already indexed (never matches generic names alone!)
        if (isSafeDuplicateReadOnlySource(alb, personalAlbums, null)) {
          duplicateReadOnlyIds.push(alb.id);
          continue;
        }

        const folderId = extractSharedDriveFolderIdPure(alb);
        if (!folderId) {
          if (alb.trackCount > 0) {
            readOnlyAuditMap.set(alb.id, { status: 'playable', count: alb.trackCount, folderId: null });
            keptPlayableReadOnly++;
          }
          // Non-Drive sources with 0 indexed tracks might just be awaiting phone scan -> do NOT delete blindly
          continue;
        }

        try {
          const files = await listDriveFolderFiles(folderId, true);
          if (files.length === 0) {
            emptyReadOnlyIds.push(alb.id);
          } else if (isSafeDuplicateReadOnlySource(alb, personalAlbums, files.map((f) => f.name))) {
            duplicateReadOnlyIds.push(alb.id);
          } else {
            readOnlyAuditMap.set(alb.id, { status: 'playable', count: files.length, folderId });
            keptPlayableReadOnly++;
            if (alb.trackCount === 0) {
              const mapped = files.map((f) => {
                const prev = existingByRemoteId.get(f.id);
                return {
                  id: (prev && prev.id) || makeUuid(),
                  user_id: session.user.id,
                  saved_source_id: alb.id,
                  provider: 'google_drive',
                  remote_file_id: f.id,
                  title: (prev && prev.title) || stripAudioExt(f.name) || f.name,
                  artist: (prev && prev.artist) || 'Google Drive (Chia sẻ)',
                  album: alb.name,
                  duration_ms: Number((prev && prev.duration_ms) || 0),
                  file_size_bytes: Number(f.size || 0),
                  mime_type: f.mimeType || (prev && prev.mime_type) || null,
                  artwork_url: (prev && prev.artwork_url) || f.thumbnailLink || null,
                  is_favorite: Boolean(prev && prev.is_favorite),
                  play_count: Number((prev && prev.play_count) || 0),
                  last_position_ms: Number((prev && prev.last_position_ms) || 0),
                  updated_at: nowIso,
                  deleted_at: null
                };
              });
              newTracksToSave.push(...mapped);
            }
          }
        } catch (err) {
          const st = Number(err && err.status || 0);
          if (err && (err.isNetworkError || st === 0 || st === 429 || st >= 500)) {
            readOnlyAuditMap.set(alb.id, { status: 'error', error: err.message, folderId });
            skippedDueToError++;
          } else {
            readOnlyAuditMap.set(alb.id, { status: 'blocked', error: err.message, folderId });
            blockedReadOnly++;
          }
        }
      }

      // 3. Trash verified-empty personal folders & soft-delete on Supabase
      statusEl.textContent = 'Đang dọn thư mục 0 bài & nguồn trùng xác thực trên Supabase...';
      for (const alb of emptyPersonalToTrash) {
        try {
          await gdriveFetchJson(
            `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(alb.remoteId)}?supportsAllDrives=true`,
            { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ trashed: true }) }
          );
        } catch (_) {}
      }

      const idsToSoftDelete = [
        ...emptyPersonalToTrash.map((a) => a.id),
        ...emptyReadOnlyIds,
        ...duplicateReadOnlyIds
      ];
      if (idsToSoftDelete.length > 0) {
        await softDeleteSourcesOnSupabase(idsToSoftDelete);
      }

      if (newTracksToSave.length > 0) {
        for (let i = 0; i < newTracksToSave.length; i += 80) {
          await supaFetch('/rest/v1/tracks', {
            method: 'POST',
            headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
            body: JSON.stringify(newTracksToSave.slice(i, i + 80))
          });
        }
      }

      await refreshAll();
      const emptyCount = emptyPersonalToTrash.length + emptyReadOnlyIds.length;
      const extraNotes = [];
      if (blockedReadOnly > 0) extraNotes.push(`Cảnh báo ${blockedReadOnly} nguồn không có quyền nghe`);
      if (skippedDueToError > 0) extraNotes.push(`Bỏ qua an toàn ${skippedDueToError} nguồn do lỗi mạng/API`);
      if (skippedHasSubitems > 0) extraNotes.push(`Giữ ${skippedHasSubitems} thư mục có subfolder/sidecar`);
      statusEl.textContent =
        `✓ Dọn xong: xóa ${emptyCount} folder rỗng, ${duplicateReadOnlyIds.length} nguồn trùng xác thực • ` +
        `Giữ ${keptPlayableReadOnly} nguồn chỉ đọc nghe được` +
        (extraNotes.length ? ` • ${extraNotes.join(' • ')}` : '');
      showToast(`Rà soát xong: dọn ${idsToSoftDelete.length} nguồn rỗng/trùng!`);
    } catch (e) {
      statusEl.textContent = 'Lỗi rà soát: ' + e.message;
      showToast('Rà soát thất bại: ' + e.message, true);
    } finally {
      isBulkScanning = false;
      btn.disabled = false;
    }
  }

  let quotaRecoveryContext = null; // { albumId, albumName, trackId, oldRemoteFileId, trackTitle }

  function isDriveQuotaError(err) {
    const msg = String((err && err.message) || err || '').toLowerCase();
    return msg.includes('download quota') || msg.includes('downloadquotaexceeded') || msg.includes('quota for this file');
  }

  function hideQuotaRecoveryBanner() {
    quotaRecoveryContext = null;
    const banner = $('quotaRecoveryBanner');
    if (banner) banner.classList.add('hidden');
    const prog = $('quotaRecoveryProgress');
    if (prog) {
      prog.classList.add('hidden');
      prog.textContent = '';
    }
  }

  function showQuotaRecoveryBanner(track) {
    const banner = $('quotaRecoveryBanner');
    if (!banner || !track) return;
    const alb = albums.find((a) => a.id === track.saved_source_id) ||
      albums.find((a) => (a.tracks || []).some((t) => t.id === track.id));
    const srcFolderId = extractSharedDriveFolderIdPure(alb);
    if (!alb || !srcFolderId) return;

    quotaRecoveryContext = {
      albumId: alb.id,
      albumName: alb.name,
      srcFolderId,
      trackId: track.id,
      oldRemoteFileId: String(track.remote_file_id || '').trim(),
      trackTitle: track.title || 'Bài hát'
    };
    const countLabel = alb.trackCount > 0 ? ` (${alb.trackCount} bài)` : '';
    $('quotaRecoveryText').textContent =
      `Bài "${quotaRecoveryContext.trackTitle}" thuộc album "${alb.name}"${countLabel}. ` +
      `Bấm nút bên cạnh để chép nguyên album về Google Drive cá nhân, tự xóa nguồn cũ tránh trùng lặp và đồng bộ ngay sang Điện thoại & Android TV.`;
    const openLink = $('btnQuotaOpenDriveFolder');
    if (openLink) {
      openLink.href = `https://drive.google.com/drive/folders/${encodeURIComponent(srcFolderId)}`;
      openLink.classList.remove('hidden');
    }
    const prog = $('quotaRecoveryProgress');
    prog.classList.add('hidden');
    prog.textContent = '';
    $('btnQuotaCopyAlbum').disabled = false;
    banner.classList.remove('hidden');
    populateDriveParentFolderDropdown($('quotaTargetParentSelect'), {
      includeNewFolderOption: true,
      rememberKey: 'music_c_copy_parent_folder_v1'
    });
  }

  function formatGb(bytes) {
    return (Number(bytes || 0) / (1024 * 1024 * 1024)).toFixed(2) + ' GB';
  }

  async function copySharedAlbumToPersonalDrive(albumId, options = {}) {
    if (isBulkScanning) {
      showToast('Đang có tiến trình chép/quét khác, vui lòng chờ hoàn tất.', true);
      return null;
    }
    try {
      await ensureValidDriveToken({ interactive: false });
    } catch (_) {
      showToast('Hãy kết nối Google Drive trước khi chép Album!', true);
      return null;
    }
    const alb = albums.find((a) => a.id === albumId);
    if (!alb) return null;
    const srcFolderId = extractSharedDriveFolderIdPure(alb);
    if (!srcFolderId) {
      showToast('Nguồn này không phải thư mục Google Drive nên không thể chép tự động.', true);
      return null;
    }

    const reportProgress = (msg) => {
      const statusEl = $('bulkScanStatus');
      if (statusEl) {
        statusEl.classList.remove('hidden');
        statusEl.textContent = msg;
      }
      if (typeof options.onProgress === 'function') {
        options.onProgress(msg);
      }
    };

    isBulkScanning = true;
    reportProgress(`Đang kiểm tra dung lượng Drive & đọc danh sách bài trong "${alb.name}"...`);

    let createdFolder = null;
    let createdFreshFolder = false;

    try {
      const files = await listDriveFolderFiles(srcFolderId, true);
      if (files.length === 0) {
        throw new Error('Thư mục chia sẻ không có file nhạc hoặc không có quyền đọc.');
      }

      // Check owner copy restrictions upfront
      const ownerBlockedCount = files.filter((f) => f.capabilities && f.capabilities.canCopy === false).length;
      if (ownerBlockedCount === files.length) {
        throw new Error('Chủ sở hữu thư mục chia sẻ đã tắt quyền sao chép/tải xuống (canCopy = false) cho toàn bộ file trong album này.');
      }

      // Resolve optional target parent folder (existing folder or newly created parent folder)
      let targetParentId = String(options.parentFolderId || '').trim();
      let targetParentName = String(options.parentFolderName || '').trim();
      const requestedNewParentName = String(options.newParentFolderName || '').trim();

      if (requestedNewParentName) {
        const safeParentName = requestedNewParentName.replace(/\\/g, '\\\\').replace(/'/g, "\\'");
        const parentFindParams = new URLSearchParams({
          q: `'root' in parents and trashed = false and mimeType = 'application/vnd.google-apps.folder' and name = '${safeParentName}'`,
          fields: 'files(id,name)',
          pageSize: '5',
          supportsAllDrives: 'true',
          includeItemsFromAllDrives: 'true'
        });
        const existingParents = await gdriveFetchJson('https://www.googleapis.com/drive/v3/files?' + parentFindParams.toString());
        const hitParent = existingParents && existingParents.files && existingParents.files[0];
        if (hitParent) {
          targetParentId = hitParent.id;
          targetParentName = hitParent.name;
        } else {
          reportProgress(`Đang tạo thư mục cha "${requestedNewParentName}" trên Google Drive cá nhân...`);
          const createdParent = await gdriveFetchJson(
            'https://www.googleapis.com/drive/v3/files?fields=id,name&supportsAllDrives=true',
            {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ name: requestedNewParentName, mimeType: 'application/vnd.google-apps.folder' })
            },
            { maxRetries: 3 }
          );
          targetParentId = createdParent.id;
          targetParentName = createdParent.name;
        }
        try { localStorage.setItem('music_c_copy_parent_folder_v1', targetParentId); } catch (_) {}
      }

      const parentQueryRef = targetParentId ? `'${targetParentId.replace(/'/g, "\\'")}'` : "'root'";
      const targetLocationLabel = targetParentName ? `My Drive / ${targetParentName}` : 'My Drive';

      // Smart resume: reuse existing folder with exact same name inside target parent if a previous attempt was interrupted
      const existingByNameLower = new Map();
      try {
        const safeFolderName = String(alb.name || '').replace(/\\/g, '\\\\').replace(/'/g, "\\'");
        const findParams = new URLSearchParams({
          q: `${parentQueryRef} in parents and trashed = false and mimeType = 'application/vnd.google-apps.folder' and name = '${safeFolderName}'`,
          fields: 'files(id,name)',
          pageSize: '5',
          supportsAllDrives: 'true',
          includeItemsFromAllDrives: 'true'
        });
        const existingFolders = await gdriveFetchJson('https://www.googleapis.com/drive/v3/files?' + findParams.toString());
        const matchFolder = existingFolders && existingFolders.files && existingFolders.files.find((x) => x.id !== srcFolderId);
        if (matchFolder) {
          createdFolder = matchFolder;
          reportProgress(`Tìm thấy thư mục "${alb.name}" trong ${targetLocationLabel} — đang kiểm tra bài đã chép sẵn...`);
          const alreadyCopied = await listDriveFolderFiles(createdFolder.id, true);
          for (const ef of alreadyCopied) {
            existingByNameLower.set(String(ef.name || '').toLowerCase(), ef);
          }
        }
      } catch (_) {}

      // Check personal Google Drive free storage quota against remaining files to copy
      let freeDriveBytes = null;
      let driveLimitBytes = null;
      try {
        const about = await gdriveFetchJson('https://www.googleapis.com/drive/v3/about?fields=storageQuota');
        const sq = about && about.storageQuota;
        if (sq && Number(sq.limit || 0) > 0) {
          driveLimitBytes = Number(sq.limit);
          freeDriveBytes = Math.max(0, driveLimitBytes - Number(sq.usage || 0));
          const neededBytes = files.reduce((sum, f) => {
            if (existingByNameLower.has(String(f.name || '').toLowerCase())) return sum;
            return sum + Number(f.size || 0);
          }, 0);
          if (neededBytes > 0 && freeDriveBytes < neededBytes) {
            throw new Error(
              `Google Drive cá nhân không đủ dung lượng trống: còn ${formatGb(freeDriveBytes)} / ${formatGb(driveLimitBytes)}, ` +
              `trong khi album cần chép thêm ${formatGb(neededBytes)}. Hãy dọn bớt Drive hoặc nâng gói dung lượng.`
            );
          }
        }
      } catch (quotaCheckErr) {
        if (quotaCheckErr && String(quotaCheckErr.message || '').includes('không đủ dung lượng')) {
          throw quotaCheckErr;
        }
      }

      if (!createdFolder) {
        reportProgress(`Đang tạo thư mục "${alb.name}" trong ${targetLocationLabel}...`);
        const createBody = { name: alb.name, mimeType: 'application/vnd.google-apps.folder' };
        if (targetParentId) createBody.parents = [targetParentId];
        createdFolder = await gdriveFetchJson(
          'https://www.googleapis.com/drive/v3/files?fields=id,name&supportsAllDrives=true',
          {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(createBody)
          },
          { maxRetries: 3 }
        );
        createdFreshFolder = true;
      }

      const oldTrackByRemoteId = new Map();
      for (const t of (alb.tracks || [])) {
        const rid = extractDriveFileId(t.remote_file_id) || String(t.remote_file_id || '').trim();
        if (rid) oldTrackByRemoteId.set(rid, t);
      }

      // Reuse existing personal saved_source if one already points to createdFolder.id
      const existingPersonalSource = savedSources.find(
        (s) => !s.deleted_at && s.id !== alb.id && String(s.remote_id || '').trim() === createdFolder.id
      );
      const newSourceId = (existingPersonalSource && existingPersonalSource.id) || makeUuid();

      const copiedTracks = [];
      const skippedFiles = [];
      const oldToNewFileId = new Map();
      const nowIso = new Date().toISOString();
      let resumedCount = 0;
      let freshlyCopiedCount = 0;
      let consecutiveRateLimited = 0;
      let stoppedEarlyReason = '';

      for (let i = 0; i < files.length; i++) {
        const f = files[i];
        const existingHit = existingByNameLower.get(String(f.name || '').toLowerCase());
        let copied = null;

        if (existingHit) {
          copied = existingHit;
          resumedCount++;
          consecutiveRateLimited = 0;
          reportProgress(`Đã có sẵn (${i + 1}/${files.length}): ${f.name}`);
        } else if (f.capabilities && f.capabilities.canCopy === false) {
          skippedFiles.push({ index: i + 1, name: f.name, reason: 'cannotCopyFile', message: 'Chủ sở hữu tắt quyền sao chép' });
          continue;
        } else {
          const skipTag = skippedFiles.length > 0 ? ` · bỏ qua ${skippedFiles.length} bài bị chặn` : '';
          const resumeTag = resumedCount > 0 ? ` · có sẵn ${resumedCount}` : '';
          reportProgress(`Đang chép server-side (${i + 1}/${files.length}${resumeTag}${skipTag}): ${f.name}...`);
          try {
            copied = await gdriveFetchJson(
              `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(f.id)}/copy?supportsAllDrives=true&fields=id,name,mimeType,size,thumbnailLink`,
              {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ name: f.name, parents: [createdFolder.id] })
              },
              { maxRetries: 2 }
            );
            freshlyCopiedCount++;
            consecutiveRateLimited = 0;
            // Gentle pacing to stay below Google Drive write burst cap on large albums
            if (files.length > 5 && i < files.length - 1) {
              await sleepMs(350);
            }
          } catch (copyErr) {
            const errReason = String((copyErr && copyErr.reason) || '').toLowerCase();
            const errMsg = String((copyErr && copyErr.message) || copyErr || '');
            skippedFiles.push({ index: i + 1, name: f.name, reason: errReason, message: errMsg });

            if (errReason === 'storagequotaexceeded' || errMsg.toLowerCase().includes('storage quota')) {
              stoppedEarlyReason = 'Google Drive cá nhân đã hết dung lượng lưu trữ (storageQuotaExceeded).';
              break;
            }
            const isRateOrQuota = errReason.includes('ratelimit') || errReason.includes('quota') ||
              errMsg.toLowerCase().includes('rate limit') || errMsg.toLowerCase().includes('quota');
            if (isRateOrQuota) {
              consecutiveRateLimited++;
              if (consecutiveRateLimited >= 5) {
                stoppedEarlyReason =
                  `Google Drive chặn liên tiếp ${consecutiveRateLimited} bài (HTTP ${copyErr.status || 403} ${errReason || 'userRateLimitExceeded'}). ` +
                  `Nguyên nhân: file chia sẻ công khai đang bị Google khóa cả tải lẫn sao chép trong 24h, hoặc tài khoản vừa đạt hạn mức sao chép liên tục trong ngày. ` +
                  `Cách xử lý: bấm "Mở trên Drive" để kiểm tra trực tiếp trên Google Drive Web, đổi sang tài khoản Gmail khác, hoặc thử lại sau 24h.` +
                  (freeDriveBytes !== null ? ` (Drive cá nhân hiện còn ${formatGb(freeDriveBytes)} trống).` : '');
                break;
              }
            }
            continue;
          }
        }

        oldToNewFileId.set(f.id, copied.id);
        const oldT = oldTrackByRemoteId.get(f.id);
        copiedTracks.push({
          id: makeUuid(),
          user_id: session.user.id,
          saved_source_id: newSourceId,
          provider: 'google_drive',
          remote_file_id: copied.id,
          title: (oldT && oldT.title) || stripAudioExt(copied.name) || copied.name,
          artist: (oldT && oldT.artist) || 'Google Drive',
          album: alb.name,
          duration_ms: Number((oldT && oldT.duration_ms) || 0),
          file_size_bytes: Number(copied.size || f.size || (oldT && oldT.file_size_bytes) || 0),
          mime_type: copied.mimeType || f.mimeType || (oldT && oldT.mime_type) || null,
          artwork_url: copied.thumbnailLink || (oldT && oldT.artwork_url) || null,
          is_favorite: Boolean(oldT && oldT.is_favorite),
          play_count: Number((oldT && oldT.play_count) || 0),
          last_position_ms: 0,
          updated_at: nowIso,
          deleted_at: null
        });
      }

      // If 0 tracks could be copied, clean up empty folder if freshly created and explain exact cause
      if (copiedTracks.length === 0) {
        if (createdFreshFolder && createdFolder && createdFolder.id) {
          try {
            await gdriveFetchJson(
              `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(createdFolder.id)}?supportsAllDrives=true`,
              { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ trashed: true }) }
            );
          } catch (_) {}
        }
        const firstErr = skippedFiles[0];
        const detail = stoppedEarlyReason ||
          (firstErr ? `Không chép được bài nào (bài #${firstErr.index} "${firstErr.name}": ${firstErr.message}).` : 'Không chép được bài nào.');
        throw new Error(detail);
      }

      reportProgress(`Đang lưu ${copiedTracks.length}/${files.length} bài lên Supabase để đồng bộ Điện thoại & TV...`);
      await supaFetch('/rest/v1/saved_sources', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify([{
          id: newSourceId,
          user_id: session.user.id,
          source_type: 'folder',
          display_name: alb.name,
          remote_id: createdFolder.id,
          remote_path: targetParentName ? `Google Drive / ${targetParentName} / ${alb.name}` : ('Google Drive / ' + alb.name),
          stream_url: null,
          auto_sync: true,
          last_scanned_at: null,
          updated_at: nowIso,
          deleted_at: null
        }])
      });

      // Avoid duplicating track rows when resuming into an already-saved personal source
      const existingRemoteIdsInTarget = new Set(
        allTracks.filter((t) => t.saved_source_id === newSourceId).map((t) => String(t.remote_file_id || '').trim())
      );
      const tracksToInsert = copiedTracks.filter((t) => !existingRemoteIdsInTarget.has(t.remote_file_id));
      for (let i = 0; i < tracksToInsert.length; i += 80) {
        await supaFetch('/rest/v1/tracks', {
          method: 'POST',
          headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
          body: JSON.stringify(tracksToInsert.slice(i, i + 80))
        });
      }

      const isComplete = copiedTracks.length >= files.length && skippedFiles.length === 0;
      if (isComplete) {
        reportProgress(`Đang xóa nguồn album cũ "${alb.name}" khỏi Supabase (tránh trùng lặp)...`);
        await softDeleteSourcesOnSupabase([alb.id]);
        readOnlyAuditMap.delete(alb.id);
      }
      await refreshAll();

      const newAlbumTracks = allTracks.filter((t) => t.saved_source_id === newSourceId);
      const preferredOldId = extractDriveFileId(options.preferredOldRemoteFileId) || options.preferredOldRemoteFileId;
      const mappedNewId = preferredOldId ? oldToNewFileId.get(preferredOldId) : null;
      let targetIdx = mappedNewId ? newAlbumTracks.findIndex((t) => t.remote_file_id === mappedNewId) : -1;
      if (targetIdx < 0 && options.preferredTrackTitle) {
        targetIdx = newAlbumTracks.findIndex((t) => t.title === options.preferredTrackTitle);
      }
      if (targetIdx < 0) targetIdx = 0;
      const targetTrack = newAlbumTracks[targetIdx] || null;

      if (targetTrack && (options.reselectInLyrics || activeView === 'lyrics')) {
        selectTrackForLyrics(targetTrack.id);
      }
      if (targetTrack && options.autoPlayAfterCopy) {
        playTrackList(newAlbumTracks, targetIdx);
      }

      if (isComplete) {
        reportProgress(`✓ Đã chép xong toàn bộ "${alb.name}" (${copiedTracks.length} bài) về Drive cá nhân, xóa nguồn cũ & sẵn sàng đồng bộ Điện thoại/TV!`);
        showToast(`Chép xong "${alb.name}" (${copiedTracks.length} bài), đã xóa nguồn cũ & đồng bộ!`);
      } else {
        const remainCount = files.length - copiedTracks.length;
        const partialMsg =
          `⚠ Đã chép được ${copiedTracks.length}/${files.length} bài về Drive cá nhân (mới chép ${freshlyCopiedCount}, có sẵn ${resumedCount}). ` +
          `Còn ${remainCount} bài tạm bị Google Drive chặn — đã giữ nguồn cũ để chép nối tiếp sau 24h.` +
          (stoppedEarlyReason ? ` ${stoppedEarlyReason}` : '');
        reportProgress(partialMsg);
        showToast(`Chép được ${copiedTracks.length}/${files.length} bài (còn ${remainCount} bài bị Google chặn tạm thời).`, true);
      }
      return { newSourceId, targetTrack, copiedCount: copiedTracks.length, skippedCount: files.length - copiedTracks.length, isComplete };
    } catch (e) {
      reportProgress(`Lỗi chép "${alb.name}": ${e.message}`);
      showToast('Chép về Drive thất bại: ' + e.message, true);
      return null;
    } finally {
      isBulkScanning = false;
    }
  }

  function updateMergeFloatingBar() {
    const selected = albums.filter((a) => mergeSelectedIds.has(a.id));
    const count = selected.length;
    const tracksTotal = selected.reduce((s, a) => s + a.trackCount, 0);
    $('mergeSelectedCount').textContent = String(count);
    $('mergeSelectedTracks').textContent = String(tracksTotal);
    $('mergeFloatingBar').classList.toggle('hidden', count === 0);
  }

  function openMergeModal() {
    if (!hasValidDriveToken()) {
      showToast('Vui lòng kết nối Google Drive trước khi gom Album!', true);
      switchView('settings');
      switchSettingsSubtab('general');
      return;
    }
    const selectedAlbums = albums.filter((a) => mergeSelectedIds.has(a.id) && a.isPersonalDrive);
    if (selectedAlbums.length === 0) return;

    const totalIndexed = selectedAlbums.reduce((s, a) => s + a.trackCount, 0);
    $('mergeModalSummary').innerHTML =
      `Đã chọn <b>${selectedAlbums.length}</b> thư mục Album trên Google Drive cá nhân (ước tính <b>${totalIndexed}</b> bài — sẽ quét thực tế từng thư mục trước khi chuyển).`;

    const destCandidates = albums.filter((a) => a.isPersonalDrive && a.remoteId);
    $('mergeDestExistingSelect').innerHTML = destCandidates.map((a) => {
      const tag = mergeSelectedIds.has(a.id) ? ' (đang chọn — giữ làm đích)' : '';
      return `<option value="${escapeHtml(a.id)}">${escapeHtml(a.name)} (${a.trackCount} bài)${tag}</option>`;
    }).join('');

    $('mergeProgressWrap').classList.add('hidden');
    $('mergeLogBox').innerHTML = '';
    $('mergeProgressFill').style.width = '0%';
    $('mergeProgressPct').textContent = '0%';
    $('btnExecuteMerge').disabled = false;
    $('mergeModal').classList.remove('hidden');
    populateDriveParentFolderDropdown();
  }

  async function populateDriveParentFolderDropdown(selectEl = $('mergeNewParentSelect'), { includeNewFolderOption = false, rememberKey = null } = {}) {
    const sel = selectEl;
    if (!sel) return;
    const baseOpts = ['<option value="">Thư mục gốc (My Drive)</option>'];
    if (includeNewFolderOption) baseOpts.push('<option value="__NEW__">+ Tạo thư mục cha mới...</option>');
    sel.innerHTML = baseOpts.join('') + '<option value="" disabled>Đang tải danh sách thư mục Drive...</option>';
    try {
      const q = "mimeType = 'application/vnd.google-apps.folder' and trashed = false and 'root' in parents";
      const params = new URLSearchParams({
        q,
        fields: 'files(id,name)',
        pageSize: '100',
        orderBy: 'name_natural',
        supportsAllDrives: 'true',
        includeItemsFromAllDrives: 'true'
      });
      const data = await gdriveFetchJson('https://www.googleapis.com/drive/v3/files?' + params.toString());
      const rootFolders = (data && data.files) || [];
      const opts = [...baseOpts];
      for (const f of rootFolders) {
        opts.push(`<option value="${escapeHtml(f.id)}" data-name="${escapeHtml(f.name)}">My Drive / ${escapeHtml(f.name)}</option>`);
      }
      sel.innerHTML = opts.join('');
      if (rememberKey) {
        const saved = localStorage.getItem(rememberKey) || '';
        if (saved && Array.from(sel.options).some((o) => o.value === saved)) {
          sel.value = saved;
        }
      }
    } catch (_) {
      sel.innerHTML = baseOpts.join('');
    }
  }

  function appendMergeLog(line) {
    const box = $('mergeLogBox');
    const div = document.createElement('div');
    div.textContent = line;
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
  }

  function setMergeProgress(pct, label) {
    const clamped = Math.max(0, Math.min(100, Math.round(pct)));
    $('mergeProgressFill').style.width = clamped + '%';
    $('mergeProgressPct').textContent = clamped + '%';
    if (label) $('mergeProgressLabel').textContent = label;
  }

  async function executeMergeAlbums() {
    if (isMerging) return;
    try {
      await ensureValidDriveToken({ interactive: false });
    } catch (e) {
      return showToast(e.message, true);
    }

    const mode = $('mergeTargetMode').value;
    let destFolderId = '';
    let destFolderName = '';
    let destSourceId = null;
    let destRemotePath = '';

    const selectedAll = albums.filter((a) => mergeSelectedIds.has(a.id) && a.isPersonalDrive && a.remoteId);
    if (selectedAll.length === 0) return;

    if (mode === 'existing') {
      const picked = albums.find((a) => a.id === $('mergeDestExistingSelect').value);
      if (!picked || !picked.remoteId) return showToast('Chọn Album đích hợp lệ.', true);
      destFolderId = picked.remoteId;
      destFolderName = picked.name;
      destSourceId = picked.id;
      destRemotePath = picked.remotePath || ('Google Drive / ' + destFolderName);
    } else {
      destFolderName = $('mergeNewFolderName').value.trim();
      if (!destFolderName) return showToast('Nhập tên thư mục Album lớn mới.', true);
    }

    const sourcesToMerge = selectedAll.filter((a) => a.remoteId !== destFolderId);
    if (sourcesToMerge.length === 0) {
      return showToast('Cần chọn ít nhất 1 Album nguồn khác với Album đích.', true);
    }

    isMerging = true;
    $('btnExecuteMerge').disabled = true;
    $('btnCancelMerge').disabled = true;
    $('mergeProgressWrap').classList.remove('hidden');
    $('mergeLogBox').innerHTML = '';

    try {
      // Pre-scan all source folders FIRST (audio + subfolders + sidecar files) before creating/modifying anything
      const sourcePlans = [];
      const foldersWithExtras = [];
      let totalFilesToMove = 0;

      for (let i = 0; i < sourcesToMerge.length; i++) {
        const srcAlb = sourcesToMerge[i];
        setMergeProgress(5 + (i / sourcesToMerge.length) * 15, `Đang kiểm tra "${srcAlb.name}"...`);
        const allItems = await listDriveFolderFiles(srcAlb.remoteId, false);
        const { audioFiles, subfolders, sidecars } = partitionDriveFolderItems(allItems);
        sourcePlans.push({ album: srcAlb, files: audioFiles, subfolders, sidecars });
        totalFilesToMove += audioFiles.length;
        if (subfolders.length > 0 || sidecars.length > 0) {
          foldersWithExtras.push(`• "${srcAlb.name}": ${subfolders.length} thư mục con, ${sidecars.length} file đi kèm (LRC/ảnh/cue...)`);
        }
        appendMergeLog(`• "${srcAlb.name}": ${audioFiles.length} nhạc${subfolders.length ? `, ${subfolders.length} subfolder` : ''}${sidecars.length ? `, ${sidecars.length} sidecar` : ''}`);
      }

      if (foldersWithExtras.length > 0) {
        const ok = confirm(
          'Cảnh báo: Một số thư mục nguồn đang chứa subfolder hoặc file đi kèm (sidecar):\n\n' +
          foldersWithExtras.join('\n') +
          '\n\nQuá trình gom chỉ di chuyển file nhạc, KHÔNG đưa thư mục còn subfolder/sidecar vào Thùng rác Drive.\nBạn vẫn muốn tiếp tục gom?'
        );
        if (!ok) {
          appendMergeLog('! Đã hủy gom Album theo yêu cầu người dùng.');
          return;
        }
      }

      if (mode === 'new') {
        setMergeProgress(22, 'Đang tạo thư mục đích trên Google Drive...');
        const parentId = ($('mergeNewParentSelect') && $('mergeNewParentSelect').value || '').trim();
        const body = { name: destFolderName, mimeType: 'application/vnd.google-apps.folder' };
        if (parentId) body.parents = [parentId];
        const created = await gdriveFetchJson(
          'https://www.googleapis.com/drive/v3/files?fields=id,name&supportsAllDrives=true',
          { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
        );
        destFolderId = created.id;
        destSourceId = makeUuid();
        const parentLabel = parentId && $('mergeNewParentSelect').selectedOptions[0]
          ? $('mergeNewParentSelect').selectedOptions[0].textContent.replace(/^My Drive\s*\/\s*/, '').trim()
          : '';
        destRemotePath = parentLabel ? `Google Drive / ${parentLabel} / ${destFolderName}` : ('Google Drive / ' + destFolderName);
        appendMergeLog(`✓ Tạo thư mục đích "${destFolderName}"`);
      }

      setMergeProgress(25, 'Đang kiểm tra file tại thư mục đích...');
      const existingDestFiles = await listDriveFolderFiles(destFolderId, false);
      const existingNamesLower = new Set(existingDestFiles.map((f) => String(f.name || '').toLowerCase()));

      let movedGlobal = 0;
      let keptOnDriveCount = 0;
      const autoRemoveNonEmptySources = !$('mergeAutoRemoveSources') || Boolean($('mergeAutoRemoveSources').checked);
      const movedSourceIds = [];
      const softDeleteCandidateIds = [];
      const copiedIdUpdates = []; // { oldFileId, newFileId, srcSourceId }

      for (const plan of sourcePlans) {
        const srcAlb = plan.album;
        let srcFailed = 0;
        for (const file of plan.files) {
          const currentParents = Array.isArray(file.parents) && file.parents.length > 0
            ? file.parents
            : [srcAlb.remoteId];
          if (currentParents.includes(destFolderId)) {
            movedGlobal++;
            continue;
          }
          const { finalName, renamed } = resolveUniqueFileName(file.name, existingNamesLower);
          const removeParentsParam = currentParents.join(',');
          const moveUrl = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(file.id)}` +
            `?addParents=${encodeURIComponent(destFolderId)}` +
            `&removeParents=${encodeURIComponent(removeParentsParam)}` +
            `&supportsAllDrives=true&fields=id,name`;
          try {
            await gdriveFetchJson(moveUrl, {
              method: 'PATCH',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify(renamed ? { name: finalName } : {})
            });
            movedGlobal++;
            const pct = totalFilesToMove > 0 ? (28 + (movedGlobal / totalFilesToMove) * 54) : 82;
            setMergeProgress(pct, `Đang chuyển (${movedGlobal}/${totalFilesToMove}): ${finalName}`);
            if (renamed) appendMergeLog(`  ↪ Trùng tên: "${file.name}" → "${finalName}"`);
          } catch (err) {
            // ONLY fallback to server-side copy on explicit permission/not-found errors (403/404)
            const status = Number(err && err.status || 0);
            if (status === 403 || status === 404) {
              try {
                const copied = await gdriveFetchJson(
                  `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(file.id)}/copy?supportsAllDrives=true&fields=id,name`,
                  {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ name: finalName, parents: [destFolderId] })
                  }
                );
                copiedIdUpdates.push({
                  oldFileId: file.id,
                  newFileId: copied.id,
                  srcSourceId: srcAlb.id
                });
                movedGlobal++;
                const pct = totalFilesToMove > 0 ? (28 + (movedGlobal / totalFilesToMove) * 54) : 82;
                setMergeProgress(pct, `Đang chép (${movedGlobal}/${totalFilesToMove}): ${finalName}`);
                appendMergeLog(`  ↪ Chép server-side "${finalName}" (lỗi quyền HTTP ${status}, ID mới: ${copied.id})`);
              } catch (copyErr) {
                srcFailed++;
                appendMergeLog(`  ✗ Lỗi chép "${file.name}": ${copyErr.message}`);
              }
            } else {
              srcFailed++;
              appendMergeLog(`  ✗ Lỗi chuyển "${file.name}" (HTTP ${status || 'net'}): ${err.message}`);
            }
          }
        }

        if (srcFailed === 0) {
          movedSourceIds.push(srcAlb.id);
          try {
            const remaining = await listDriveFolderFiles(srcAlb.remoteId, false);
            if (remaining.length === 0) {
              await gdriveFetchJson(
                `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(srcAlb.remoteId)}?supportsAllDrives=true`,
                { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ trashed: true }) }
              );
              appendMergeLog(`✓ Đưa thư mục rỗng "${srcAlb.name}" vào Thùng rác Drive`);
              softDeleteCandidateIds.push(srcAlb.id);
            } else {
              keptOnDriveCount++;
              const { subfolders, sidecars } = partitionDriveFolderItems(remaining);
              if (autoRemoveNonEmptySources) {
                softDeleteCandidateIds.push(srcAlb.id);
                appendMergeLog(`! "${srcAlb.name}" còn ${remaining.length} mục (${subfolders.length} subfolder, ${sidecars.length} file khác) → giữ nguyên trên Drive, tự gỡ nguồn khỏi Music-C`);
              } else {
                appendMergeLog(`! "${srcAlb.name}" còn ${remaining.length} mục (${subfolders.length} subfolder, ${sidecars.length} file khác) → giữ nguyên trên Drive & Music-C`);
              }
            }
          } catch (err) {
            appendMergeLog(`! Không kiểm tra/xóa được thư mục Drive "${srcAlb.name}": ${err.message}`);
          }
        } else {
          appendMergeLog(`! Giữ nguyên nguồn "${srcAlb.name}" vì có ${srcFailed} file chuyển thất bại.`);
        }
      }

      if (movedSourceIds.length === 0 && mode !== 'new') {
        throw new Error('Không có Album nguồn nào chuyển hoàn tất 100%, đã hủy cập nhật Supabase để bảo toàn dữ liệu.');
      }

      // SAFE SUPABASE WRITE ORDER (Fail-Fast — zero swallowed errors!):
      // Step 1: Upsert destination saved_source FIRST
      setMergeProgress(86, 'Bước 1/3: Lưu Album đích lên Supabase...');
      const nowIso = new Date().toISOString();
      await supaFetch('/rest/v1/saved_sources', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify([{
          id: destSourceId,
          user_id: session.user.id,
          source_type: 'folder',
          display_name: destFolderName,
          remote_id: destFolderId,
          remote_path: destRemotePath,
          stream_url: null,
          auto_sync: true,
          last_scanned_at: null,
          updated_at: nowIso,
          deleted_at: null
        }])
      });

      // Step 2: Patch copied tracks with new remote_file_id AND patch all moved tracks (FAIL-FAST!)
      setMergeProgress(91, 'Bước 2/3: Cập nhật chỉ mục bài hát sang Album đích...');
      for (const upd of copiedIdUpdates) {
        await supaFetch(
          '/rest/v1/tracks?saved_source_id=eq.' + encodeURIComponent(upd.srcSourceId) +
          '&remote_file_id=eq.' + encodeURIComponent(upd.oldFileId) + '&deleted_at=is.null',
          {
            method: 'PATCH',
            headers: authHeaders(),
            body: JSON.stringify({
              remote_file_id: upd.newFileId,
              saved_source_id: destSourceId,
              album: destFolderName,
              updated_at: nowIso
            })
          }
        );
      }

      for (const oldId of movedSourceIds) {
        await supaFetch(
          '/rest/v1/tracks?saved_source_id=eq.' + encodeURIComponent(oldId) + '&deleted_at=is.null',
          {
            method: 'PATCH',
            headers: authHeaders(),
            body: JSON.stringify({
              saved_source_id: destSourceId,
              album: destFolderName,
              updated_at: nowIso
            })
          }
        );
      }

      // Step 3: Soft-delete old saved_sources LAST (only after Step 1 & Step 2 succeeded!)
      setMergeProgress(96, 'Bước 3/3: Dọn các nguồn Album cũ đã rỗng...');
      for (const oldId of softDeleteCandidateIds) {
        await supaFetch('/rest/v1/saved_sources?id=eq.' + encodeURIComponent(oldId), {
          method: 'PATCH',
          headers: authHeaders(),
          body: JSON.stringify({ deleted_at: nowIso, updated_at: nowIso })
        });
      }

      setMergeProgress(100, 'Hoàn tất gom Album!');
      const keptNote = keptOnDriveCount > 0
        ? ` (${keptOnDriveCount} thư mục nguồn còn file khác được giữ an toàn trên Drive)`
        : '';
      appendMergeLog(`✓ XONG! Đã gom ${movedGlobal} bài từ ${movedSourceIds.length} Album vào "${destFolderName}"${keptNote}.`);
      mergeSelectedIds.clear();
      await refreshAll();
      showToast(`Gom xong ${movedGlobal} bài vào "${destFolderName}"!`);
    } catch (e) {
      appendMergeLog('✗ Lỗi: ' + e.message);
      showToast('Gom Album thất bại: ' + e.message, true);
    } finally {
      isMerging = false;
      $('btnCancelMerge').disabled = false;
      $('btnExecuteMerge').disabled = false;
    }
  }

  // ===================== VIEW 4: LYRICS STUDIO =====================
  function getLyricsAlbumKey(track) {
    return trackToAlbumId.get(track.id) || track.saved_source_id || ('__album__:' + (track.album || 'Album khác'));
  }

  function getLyricsAlbumLabel(track) {
    const albId = getLyricsAlbumKey(track);
    const alb = albums.find((a) => a.id === albId);
    return (alb && alb.name) || track.album || 'Album khác';
  }

  function populateLyricsAlbumDropdown() {
    const sel = $('lyricsAlbumFilter');
    if (!sel) return;
    const statsByAlbum = new Map();
    for (const alb of albums) {
      let hasLyrics = 0;
      let locked = 0;
      for (const t of alb.tracks) {
        const ly = getTrackLyricsStatus(t);
        if (ly.status !== 'none') hasLyrics++;
        if (ly.status === 'locked') locked++;
      }
      statsByAlbum.set(alb.id, {
        key: alb.id,
        name: alb.name,
        total: alb.trackCount,
        hasLyrics,
        locked,
        canScanDrive: Boolean(alb.driveTarget)
      });
    }
    for (const t of allTracks) {
      const key = getLyricsAlbumKey(t);
      if (!statsByAlbum.has(key)) {
        statsByAlbum.set(key, { key, name: getLyricsAlbumLabel(t), total: 0, hasLyrics: 0, locked: 0, canScanDrive: false });
        const st = statsByAlbum.get(key);
        st.total++;
        const ly = getTrackLyricsStatus(t);
        if (ly.status !== 'none') st.hasLyrics++;
        if (ly.status === 'locked') st.locked++;
      }
    }
    const sorted = Array.from(statsByAlbum.values()).sort((a, b) => a.name.localeCompare(b.name, 'vi'));
    const opts = [`<option value="all">Tất cả Album (${sorted.length} album · ${allTracks.length} bài)</option>`];
    for (const alb of sorted) {
      const progressTag = alb.total === 0
        ? (alb.canScanDrive ? ' · chưa quét Drive' : ' · chưa có bài')
        : (alb.hasLyrics > 0 ? ` · ${alb.hasLyrics}/${alb.total} có lời` : ` · 0/${alb.total}`);
      opts.push(`<option value="${escapeHtml(alb.key)}">${escapeHtml(alb.name)} (${alb.total} bài${progressTag})</option>`);
    }
    sel.innerHTML = opts.join('');
    if (lyricsAlbumFilter !== 'all' && statsByAlbum.has(lyricsAlbumFilter)) {
      sel.value = lyricsAlbumFilter;
    } else {
      lyricsAlbumFilter = 'all';
      sel.value = 'all';
    }
  }

  function renderLyricsTrackRowHtml(t) {
    const st = getTrackLyricsStatus(t);
    const activeCls = t.id === selectedLyricsTrackId ? 'active' : '';
    return `
      <div class="lyrics-track-item ${activeCls}" data-ly-track-id="${escapeHtml(t.id)}">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">
          <div style="font-weight:600;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${escapeHtml(t.title)}</div>
          <span class="pill ${st.pillClass}" style="font-size:10px;padding:1px 6px;">${st.label}</span>
        </div>
        <div class="sub" style="font-size:11.5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">
          ${escapeHtml(t.artist || 'Nghệ sĩ chưa rõ')}${lyricsAlbumFilter === 'all' ? '' : ' · ' + escapeHtml(t.album || '')}
        </div>
      </div>
    `;
  }

  function renderLyricsTrackList() {
    populateLyricsAlbumDropdown();
    const q = ($('lyricsSearchInput').value || '').trim().toLowerCase();
    const list = allTracks.filter((t) => {
      if (lyricsAlbumFilter !== 'all' && getLyricsAlbumKey(t) !== lyricsAlbumFilter) return false;
      const st = getTrackLyricsStatus(t);
      if (lyricsFilter !== 'all' && st.status !== lyricsFilter) return false;
      if (!q) return true;
      return String(t.title || '').toLowerCase().includes(q) ||
        String(t.artist || '').toLowerCase().includes(q) ||
        String(t.album || '').toLowerCase().includes(q);
    });

    const box = $('lyricsTrackList');
    if (list.length === 0) {
      $('lyricsTrackCountLabel').textContent = `0 / ${allTracks.length} bài hát`;
      const focusedAlb = lyricsAlbumFilter !== 'all'
        ? albums.find((a) => a.id === lyricsAlbumFilter)
        : null;
      if (focusedAlb && focusedAlb.trackCount === 0 && !q) {
        if (scanningAlbumIds.has(focusedAlb.id)) {
          box.innerHTML = `<div class="sub" style="padding: 12px;">Đang quét danh sách bài hát từ Google Drive…</div>`;
        } else if (focusedAlb.driveTarget) {
          const btnLabel = hasValidDriveToken() ? 'Quét bài từ Google Drive' : 'Kết nối Drive & Quét bài';
          box.innerHTML = `
            <div style="padding: 12px; display: flex; flex-direction: column; gap: 8px;">
              <div class="sub">Album "${escapeHtml(focusedAlb.name)}" chưa có danh sách bài hát trên Web.</div>
              <button type="button" class="sm" data-lyrics-scan-album="${escapeHtml(focusedAlb.id)}">${btnLabel}</button>
            </div>
          `;
        } else {
          box.innerHTML = `<div class="sub" style="padding: 12px;">Album "${escapeHtml(focusedAlb.name)}" chưa đồng bộ danh sách bài hát từ Điện thoại (bật "Đồng bộ danh sách bài hát" trên app Điện thoại).</div>`;
        }
      } else {
        box.innerHTML = `<div class="sub" style="padding: 8px;">Không có bài hát phù hợp bộ lọc.</div>`;
      }
      return;
    }

    // Focused single-album view: show ALL tracks in the album cleanly without cap
    if (lyricsAlbumFilter !== 'all') {
      const doneInAlbum = list.filter((t) => getTrackLyricsStatus(t).status !== 'none').length;
      $('lyricsTrackCountLabel').textContent = `${list.length} bài trong Album (${doneInAlbum}/${list.length} có lời)`;
      box.innerHTML = list.map(renderLyricsTrackRowHtml).join('');
      return;
    }

    // Grouped-by-Album view when viewing "Tất cả Album"
    const groups = new Map();
    for (const t of list) {
      const key = getLyricsAlbumKey(t);
      if (!groups.has(key)) groups.set(key, { key, name: getLyricsAlbumLabel(t), tracks: [], withLyrics: 0 });
      const g = groups.get(key);
      g.tracks.push(t);
      if (getTrackLyricsStatus(t).status !== 'none') g.withLyrics++;
    }
    const sortedGroups = Array.from(groups.values()).sort((a, b) => a.name.localeCompare(b.name, 'vi'));
    $('lyricsTrackCountLabel').textContent = `${list.length} bài · ${sortedGroups.length} Album (bấm tên Album để thu gọn/mở rộng)`;

    const htmlParts = [];
    let renderedTracks = 0;
    const MAX_EXPANDED_TRACKS = 300;
    for (const g of sortedGroups) {
      const isCollapsed = !q && lyricsCollapsedAlbums.has(g.key);
      const chevron = isCollapsed ? '▸' : '▾';
      htmlParts.push(`
        <div class="lyrics-album-header" data-ly-album-toggle="${escapeHtml(g.key)}">
          <div class="lyrics-album-title">${chevron} ${escapeHtml(g.name)}</div>
          <span class="pill muted" style="font-size:10px;padding:1px 6px;flex-shrink:0;">${g.withLyrics}/${g.tracks.length}</span>
          <button class="ghost sm" data-ly-album-focus="${escapeHtml(g.key)}" title="Chỉ xem Album này" style="padding:2px 6px;font-size:10.5px;">Lọc</button>
        </div>
      `);
      if (!isCollapsed) {
        if (renderedTracks < MAX_EXPANDED_TRACKS) {
          const slice = g.tracks.slice(0, MAX_EXPANDED_TRACKS - renderedTracks);
          for (const t of slice) htmlParts.push(renderLyricsTrackRowHtml(t));
          renderedTracks += slice.length;
          if (slice.length < g.tracks.length) {
            htmlParts.push(`<div class="sub" style="padding:4px 8px;font-size:11px;">… còn ${g.tracks.length - slice.length} bài — chọn Album ở menu trên để xem đủ</div>`);
          }
        } else {
          htmlParts.push(`<div class="sub" style="padding:4px 8px;font-size:11px;">Chọn Album ở menu phía trên hoặc bấm "Lọc" để xem ${g.tracks.length} bài</div>`);
        }
      }
    }
    box.innerHTML = htmlParts.join('');
  }

  function selectTrackForLyrics(trackId) {
    const track = allTracks.find((t) => t.id === trackId);
    if (!track) return;
    selectedLyricsTrackId = track.id;
    stopTapSync();
    renderLyricsTrackList();

    $('lyricsEmptyState').classList.add('hidden');
    $('lyricsActiveEditor').classList.remove('hidden');

    const st = getTrackLyricsStatus(track);
    $('lyTrackTitle').textContent = track.title || 'Không rõ tên bài';
    $('lyStatusPill').textContent = st.label;
    $('lyStatusPill').className = 'pill ' + st.pillClass;
    $('lyTrackMeta').textContent = `${track.artist || 'Nghệ sĩ chưa rõ'} · ${track.album || ''} · ${st.fp}`;

    $('lrclibTitle').value = track.title || '';
    $('lrclibArtist').value = (track.artist && track.artist !== 'Google Drive' && track.artist !== 'Nghệ sĩ chưa rõ') ? track.artist : '';
    $('lrclibAlbum').value = track.album || '';
    $('lrclibDuration').value = track.duration_ms > 0 ? String(Math.round(track.duration_ms / 1000)) : '';
    $('lrclibResultsBox').innerHTML = '';

    const initialText = (st.row && (st.row.synced_lrc || st.row.plain_lyrics)) || '';
    $('lyEditorTextarea').value = initialText;
    renderKaraokePreview();
  }

  async function searchLrclib() {
    const title = $('lrclibTitle').value.trim();
    const artist = $('lrclibArtist').value.trim();
    const album = $('lrclibAlbum').value.trim();
    const targetDurSec = Number($('lrclibDuration').value || 0);
    if (!title && !artist) return showToast('Nhập ít nhất Tên bài hát hoặc Ca sĩ để tìm LRCLIB.', true);

    const btn = $('btnSearchLrclib');
    btn.disabled = true;
    btn.textContent = 'Đang tìm...';
    const box = $('lrclibResultsBox');
    box.innerHTML = '<div class="sub">Đang truy vấn LRCLIB...</div>';

    try {
      const params = new URLSearchParams();
      if (title) params.set('track_name', title);
      if (artist) params.set('artist_name', artist);
      if (album) params.set('album_name', album);

      let res = await fetch('https://lrclib.net/api/search?' + params.toString());
      let items = res.ok ? await res.json() : [];
      if (!Array.isArray(items) || items.length === 0) {
        const qParams = new URLSearchParams({ q: `${title} ${artist}`.trim() });
        res = await fetch('https://lrclib.net/api/search?' + qParams.toString());
        items = res.ok ? await res.json() : [];
      }

      if (!Array.isArray(items) || items.length === 0) {
        box.innerHTML = '<div class="sub">Không tìm thấy kết quả trên LRCLIB. Hãy thử bỏ tên Album hoặc sửa tên bài ngắn gọn hơn.</div>';
        return;
      }

      items.sort((a, b) => {
        const aHas = Boolean(a.syncedLyrics) ? 1 : 0;
        const bHas = Boolean(b.syncedLyrics) ? 1 : 0;
        if (aHas !== bHas) return bHas - aHas;
        if (targetDurSec > 0) {
          return Math.abs((a.duration || 0) - targetDurSec) - Math.abs((b.duration || 0) - targetDurSec);
        }
        return 0;
      });

      window.__lrclibLastResults = items.slice(0, 12);
      box.innerHTML = window.__lrclibLastResults.map((item, idx) => {
        const hasSynced = Boolean(item.syncedLyrics && item.syncedLyrics.trim());
        const durSec = Math.round(item.duration || 0);
        const deltaStr = targetDurSec > 0 && durSec > 0
          ? ` (lệch ${durSec - targetDurSec >= 0 ? '+' : ''}${durSec - targetDurSec}s)`
          : '';
        const preview = (item.syncedLyrics || item.plainLyrics || '').split(/\r?\n/).slice(0, 3).join(' / ');
        return `
          <div class="lrclib-item">
            <div class="row" style="justify-content: space-between;">
              <div style="min-width: 0; flex: 1;">
                <b style="font-size: 13px;">${escapeHtml(item.trackName || '')}</b> — <span class="sub">${escapeHtml(item.artistName || '')}</span>
                <div class="sub" style="font-size: 11.5px;">
                  ${hasSynced ? '<span class="pill">LRC đồng bộ</span>' : '<span class="pill warn">Lời thường</span>'}
                  ${durSec > 0 ? ` · ${formatTime(durSec)}${deltaStr}` : ''}
                  ${item.albumName ? ` · ${escapeHtml(item.albumName)}` : ''}
                </div>
              </div>
              <button class="sm" data-load-lrclib="${idx}">Nạp vào khung</button>
            </div>
            <div class="sub" style="font-size: 11.5px; opacity: 0.8; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">${escapeHtml(preview)}</div>
          </div>
        `;
      }).join('');
    } catch (e) {
      box.innerHTML = `<div class="sub" style="color: var(--danger);">Lỗi tìm LRCLIB: ${escapeHtml(e.message)}</div>`;
    } finally {
      btn.disabled = false;
      btn.textContent = 'Tìm LRCLIB';
    }
  }

  const aiDiscoveredModelsCache = new Map(); // cacheKey -> { fetchedAt, models: string[] }
  const GEMINI_VERSION_RE = /gemini-(\d+)(?:\.(\d+))?/i;
  const GEMINI_EXCLUDED_KW = [
    'embedding', 'imagen', 'veo', 'tts', 'audio', 'image', 'robotics',
    'computer-use', 'deep-research', 'aqa', 'bison', 'gecko', 'live',
    'learnlm', 'vision', 'nano'
  ];

  function normalizeGeminiModelId(raw) {
    return String(raw || '').trim().replace(/^models\//i, '').trim();
  }

  function scoreGeminiModelId(modelId) {
    const id = modelId.toLowerCase();
    let score = 0;
    if (id.includes('flash-lite')) score += 480;
    else if (id.includes('flash')) score += 380;
    else if (id.includes('pro')) score += 180;
    else score += 100;

    const m = GEMINI_VERSION_RE.exec(id);
    if (m) {
      const major = Number(m[1]) || 0;
      const minor = Number(m[2]) || 0;
      score += major * 40 + minor * 4;
    } else if (id.endsWith('-latest')) {
      score += 110;
    }
    if (id.includes('-exp')) score -= 90;
    if (id.includes('preview')) score -= 60;
    if (id.includes('thinking')) score -= 60;
    if (/-\d{2}-\d{2}$/.test(id)) score -= 10;
    return score;
  }

  function buildGeminiGenerationConfig(modelId, { temperature = 0.2, maxOutputTokens = 4096 } = {}) {
    const cfg = { temperature, maxOutputTokens };
    const id = normalizeGeminiModelId(modelId).toLowerCase();
    const m = GEMINI_VERSION_RE.exec(id);
    const major = m ? (Number(m[1]) || 0) : 0;
    const minor = m ? (Number(m[2]) || 0) : 0;
    if (major >= 3) {
      cfg.thinkingConfig = { thinkingLevel: (id.includes('flash-lite') || minor < 8) ? 'minimal' : 'low' };
    } else if (major === 2 && minor >= 5) {
      cfg.thinkingConfig = { thinkingBudget: 0 };
    }
    return cfg;
  }

  function isAiModelUnsupportedError(status, msg) {
    if (status === 404) return true;
    const low = String(msg || '').toLowerCase();
    return (status === 400 || status === 403) && (
      low.includes('not found') ||
      low.includes('does not exist') ||
      low.includes('do not have access') ||
      low.includes('decommissioned') ||
      low.includes('not supported') ||
      low.includes('no longer available') ||
      low.includes('deprecated') ||
      low.includes('retired') ||
      low.includes('is not enabled') ||
      low.includes('invalid model')
    );
  }

  async function resolveGeminiCandidateModels(baseUrl, apiKey, entry) {
    const cacheKey = `GEMINI:${baseUrl}:${apiKey.slice(-10)}`;
    let discovered = [];
    const cached = aiDiscoveredModelsCache.get(cacheKey);
    if (cached && (Date.now() - cached.fetchedAt) < 15 * 60 * 1000) {
      discovered = cached.models;
    } else {
      try {
        const res = await fetch(`${baseUrl}/models?key=${encodeURIComponent(apiKey)}&pageSize=100`);
        if (res.ok) {
          const data = await res.json().catch(() => null);
          const rawList = Array.isArray(data && data.models) ? data.models : [];
          const eligible = rawList
            .filter((d) => {
              const id = normalizeGeminiModelId(d && d.name).toLowerCase();
              const methods = Array.isArray(d && d.supportedGenerationMethods) ? d.supportedGenerationMethods : [];
              const supportsGen = methods.some((m) => String(m).toLowerCase() === 'generatecontent');
              return supportsGen && id.startsWith('gemini-') && !GEMINI_EXCLUDED_KW.some((kw) => id.includes(kw));
            })
            .map((d) => normalizeGeminiModelId(d.name));
          const unique = Array.from(new Set(eligible));
          unique.sort((a, b) => (scoreGeminiModelId(b) - scoreGeminiModelId(a)) || (a.length - b.length) || a.localeCompare(b));
          discovered = unique;
          aiDiscoveredModelsCache.set(cacheKey, { fetchedAt: Date.now(), models: discovered });
        }
      } catch (_) {}
    }

    const candidates = [];
    const addUnique = (m) => {
      const clean = normalizeGeminiModelId(m);
      if (!clean || clean.toLowerCase() === 'auto') return;
      if (!candidates.some((x) => x.toLowerCase() === clean.toLowerCase())) candidates.push(clean);
    };

    const explicitModel = normalizeGeminiModelId(entry && entry.model);
    const resolvedModel = normalizeGeminiModelId(entry && entry.resolvedModel);
    if (explicitModel && explicitModel.toLowerCase() !== 'auto') {
      if (discovered.length === 0 || discovered.some((m) => m.toLowerCase() === explicitModel.toLowerCase())) {
        addUnique(explicitModel);
      }
    }
    if (resolvedModel && (discovered.length === 0 || discovered.some((m) => m.toLowerCase() === resolvedModel.toLowerCase()))) {
      addUnique(resolvedModel);
    }
    for (const m of discovered.slice(0, 6)) addUnique(m);
    for (const fb of ['gemini-flash-lite-latest', 'gemini-flash-latest', 'gemini-2.5-flash-lite', 'gemini-2.5-flash']) {
      addUnique(fb);
    }
    return candidates;
  }

  async function resolveOpenAiCompatChatModels(baseUrl, apiKey, provider, entry) {
    const defaults = PROVIDER_DEFAULTS[provider] || PROVIDER_DEFAULTS.OPENAI;
    const explicit = String((entry && entry.model) || '').trim();
    const resolved = String((entry && entry.resolvedModel) || '').trim();
    const candidates = [];
    const addUnique = (m) => {
      const clean = String(m || '').trim();
      if (!clean || clean.toLowerCase() === 'auto') return;
      if (!candidates.includes(clean)) candidates.push(clean);
    };
    addUnique(explicit);
    addUnique(resolved);
    if (provider === 'GROQ') {
      addUnique('llama-3.3-70b-versatile');
      addUnique('llama-3.1-8b-instant');
    } else if (provider === 'OPENROUTER') {
      addUnique('google/gemini-2.5-flash');
      addUnique('openai/gpt-4o-mini');
    } else {
      addUnique(defaults.model);
      addUnique('gpt-4o-mini');
    }
    return candidates;
  }

  async function callAiProviderForLyrics(entry, promptText) {
    const provider = String(entry.provider || 'GEMINI').toUpperCase();
    const defaults = PROVIDER_DEFAULTS[provider] || PROVIDER_DEFAULTS.GEMINI;
    const baseUrl = String(entry.baseUrl || defaults.baseUrl || '').trim().replace(/\/+$/, '');
    const apiKey = String(entry.apiKey || '').trim();
    if (!apiKey) throw new Error('Thiếu API Key');

    if (provider === 'GEMINI') {
      const candidateModels = await resolveGeminiCandidateModels(baseUrl, apiKey, entry);
      let lastErr = null;
      for (const model of candidateModels) {
        const url = `${baseUrl}/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(apiKey)}`;
        const res = await fetch(url, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            contents: [{ role: 'user', parts: [{ text: promptText }] }],
            generationConfig: buildGeminiGenerationConfig(model, { temperature: 0.2, maxOutputTokens: 4096 })
          })
        });
        const data = await res.json().catch(() => null);
        if (!res.ok) {
          const msg = (data && data.error && data.error.message) || `Gemini HTTP ${res.status}`;
          lastErr = new Error(msg);
          if (isAiModelUnsupportedError(res.status, msg)) continue;
          if (res.status === 429 || res.status === 503) continue;
          throw lastErr;
        }
        const text = (data && data.candidates && data.candidates[0] && data.candidates[0].content && data.candidates[0].content.parts)
          ? data.candidates[0].content.parts.map((p) => p.text || '').join('\n').trim()
          : '';
        if (text) {
          entry.resolvedModel = model;
          return { text, modelUsed: model, providerLabel: `Gemini (${model})` };
        }
      }
      throw lastErr || new Error('Gemini không trả về nội dung.');
    }

    // OpenAI-compatible (GROQ, OPENROUTER, OPENAI, OPENAI_COMPATIBLE)
    const candidateModels = await resolveOpenAiCompatChatModels(baseUrl, apiKey, provider, entry);
    const headers = {
      'Content-Type': 'application/json',
      'Authorization': 'Bearer ' + apiKey
    };
    if (provider === 'OPENROUTER') {
      headers['HTTP-Referer'] = window.location.origin;
      headers['X-Title'] = 'Music-C Studio';
    }
    let lastErr = null;
    for (const model of candidateModels) {
      const res = await fetch(`${baseUrl}/chat/completions`, {
        method: 'POST',
        headers,
        body: JSON.stringify({
          model,
          temperature: 0.2,
          messages: [
            { role: 'system', content: 'Bạn là chuyên gia tra cứu lời bài hát và siêu dữ liệu âm nhạc chính xác.' },
            { role: 'user', content: promptText }
          ]
        })
      });
      const data = await res.json().catch(() => null);
      if (!res.ok) {
        const msg = (data && data.error && data.error.message) || `${provider} HTTP ${res.status}`;
        lastErr = new Error(msg);
        if (isAiModelUnsupportedError(res.status, msg)) continue;
        throw lastErr;
      }
      const text = (data && data.choices && data.choices[0] && data.choices[0].message && data.choices[0].message.content)
        ? String(data.choices[0].message.content).trim()
        : '';
      if (text) {
        entry.resolvedModel = model;
        return { text, modelUsed: model, providerLabel: `${defaults.label} (${model})` };
      }
    }
    throw lastErr || new Error(`${provider} không trả về nội dung.`);
  }

  function parseAiLyricsResponse(rawText) {
    const cleaned = String(rawText || '').trim();
    const jsonMatch = cleaned.match(/```(?:json)?\s*([\s\S]*?)```/i);
    const jsonCandidate = jsonMatch ? jsonMatch[1].trim() : cleaned;
    try {
      const obj = JSON.parse(jsonCandidate);
      if (obj && typeof obj === 'object') {
        return {
          cleanTitle: String(obj.cleanTitle || obj.title || '').trim(),
          cleanArtist: String(obj.cleanArtist || obj.artist || '').trim(),
          lyrics: String(obj.lyrics || '').trim(),
          note: String(obj.note || '').trim()
        };
      }
    } catch (_) {}
    return { cleanTitle: '', cleanArtist: '', lyrics: cleaned, note: '' };
  }

  async function searchLyricsWithAi() {
    const title = $('lrclibTitle').value.trim();
    const artist = $('lrclibArtist').value.trim();
    const album = $('lrclibAlbum').value.trim();
    if (!title && !artist) return showToast('Nhập ít nhất Tên bài hát hoặc Ca sĩ để tìm bằng AI.', true);

    const box = $('lrclibResultsBox');
    const activeKeys = (unlockedVault && Array.isArray(unlockedVault.aiKeys))
      ? unlockedVault.aiKeys.filter((k) => k && k.enabled !== false && String(k.apiKey || '').trim())
      : [];

    if (activeKeys.length === 0) {
      box.innerHTML = `
        <div class="lrclib-item" style="border-color: var(--primary);">
          <div class="row" style="justify-content: space-between; gap: 8px; flex-wrap: wrap;">
            <div style="flex: 1; min-width: 200px;">
              <b style="font-size: 13px;">Chưa mở khóa Kho AI API Keys (E2E)</b>
              <div class="sub" style="font-size: 12px;">Mở tab <b>Cài đặt → Kho API Keys (E2E)</b> và nhập mật khẩu E2E (hoặc thêm key Gemini / Groq / OpenRouter / OpenAI) để tìm lời bài hát bằng AI.</div>
            </div>
            <button class="sm" data-open-ai-keys="1">Mở Kho API Keys</button>
          </div>
        </div>
      `;
      return;
    }

    const btn = $('btnSearchAiLyrics');
    btn.disabled = true;
    btn.textContent = 'AI đang tìm...';
    box.innerHTML = `<div class="sub">Đang hỏi AI (${escapeHtml(activeKeys[0].label || activeKeys[0].provider)}) để nhận diện bài hát &amp; tìm lời...</div>`;

    const promptText =
      `Hãy xác định chính xác bài hát sau và cung cấp đầy đủ lời bài hát:\n` +
      `- Tên file/bài hát: ${title || '(không rõ)'}\n` +
      `- Ca sĩ: ${artist || '(không rõ)'}\n` +
      `- Album: ${album || '(không rõ)'}\n\n` +
      `Yêu cầu trả về đúng 1 JSON object hợp lệ (không thêm giải thích bên ngoài) theo mẫu:\n` +
      `{\n` +
      `  "cleanTitle": "Tên bài hát chuẩn (đã bỏ ký tự rác/codec)",\n` +
      `  "cleanArtist": "Tên ca sĩ chuẩn",\n` +
      `  "lyrics": "Toàn bộ lời bài hát đầy đủ từng dòng cách nhau bằng \\n (không bịa lời; nếu không chắc chắn hãy để rỗng)",\n` +
      `  "note": "Ghi chú ngắn nếu cần"\n` +
      `}`;

    try {
      let aiRes = null;
      const errors = [];
      for (const keyEntry of activeKeys) {
        try {
          aiRes = await callAiProviderForLyrics(keyEntry, promptText);
          break;
        } catch (err) {
          errors.push(`${keyEntry.label || keyEntry.provider}: ${err.message}`);
        }
      }
      if (!aiRes) {
        throw new Error(errors.join(' | ') || 'Tất cả AI Key đều thất bại.');
      }

      const parsed = parseAiLyricsResponse(aiRes.text);
      window.__aiLastLyricsResult = parsed;
      const preview = parsed.lyrics ? parsed.lyrics.split(/\r?\n/).slice(0, 4).join(' / ') : '(AI không có lời chắc chắn — bạn có thể bấm "Tìm LRCLIB bằng tên chuẩn" bên cạnh)';
      const hasCleanMeta = Boolean(parsed.cleanTitle || parsed.cleanArtist);

      box.innerHTML = `
        <div class="lrclib-item" style="border-color: var(--primary);">
          <div class="row" style="justify-content: space-between; gap: 8px; flex-wrap: wrap;">
            <div style="min-width: 0; flex: 1;">
              <div class="row" style="gap: 6px; margin-bottom: 3px; flex-wrap: wrap;">
                <span class="pill">AI · ${escapeHtml(aiRes.providerLabel)}</span>
                <b style="font-size: 13px;">${escapeHtml(parsed.cleanTitle || title)}</b>
                ${parsed.cleanArtist ? `<span class="sub">— ${escapeHtml(parsed.cleanArtist)}</span>` : ''}
              </div>
              ${parsed.note ? `<div class="sub" style="font-size: 11.5px;">${escapeHtml(parsed.note)}</div>` : ''}
            </div>
            <div class="row" style="gap: 6px;">
              ${hasCleanMeta ? '<button class="secondary sm" data-ai-search-lrclib="1">Tìm LRCLIB theo tên chuẩn</button>' : ''}
              ${parsed.lyrics ? '<button class="sm" data-load-ai-lyrics="1">Nạp lời vào khung</button>' : ''}
            </div>
          </div>
          <div class="sub" style="font-size: 11.5px; opacity: 0.85; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">${escapeHtml(preview)}</div>
        </div>
      `;
    } catch (e) {
      box.innerHTML = `<div class="sub" style="color: var(--danger);">Lỗi tìm bằng AI: ${escapeHtml(e.message)}</div>`;
    } finally {
      btn.disabled = false;
      btn.textContent = 'Tìm bằng AI';
    }
  }

  function encodeMonoWavFromFloat32(samples, sampleRate) {
    const numSamples = samples.length;
    const buffer = new ArrayBuffer(44 + numSamples * 2);
    const view = new DataView(buffer);
    const writeStr = (offset, str) => {
      for (let i = 0; i < str.length; i++) view.setUint8(offset + i, str.charCodeAt(i));
    };
    writeStr(0, 'RIFF');
    view.setUint32(4, 36 + numSamples * 2, true);
    writeStr(8, 'WAVE');
    writeStr(12, 'fmt ');
    view.setUint32(16, 16, true);
    view.setUint16(20, 1, true); // PCM
    view.setUint16(22, 1, true); // mono
    view.setUint32(24, sampleRate, true);
    view.setUint32(28, sampleRate * 2, true);
    view.setUint16(32, 2, true);
    view.setUint16(34, 16, true);
    writeStr(36, 'data');
    view.setUint32(40, numSamples * 2, true);
    let offset = 44;
    for (let i = 0; i < numSamples; i++, offset += 2) {
      const s = Math.max(-1, Math.min(1, samples[i]));
      view.setInt16(offset, s < 0 ? s * 0x8000 : s * 0x7fff, true);
    }
    return new Uint8Array(buffer);
  }

  function uint8ToBase64Chunked(bytes) {
    const chunkSize = 0x8000;
    const parts = [];
    for (let i = 0; i < bytes.length; i += chunkSize) {
      parts.push(String.fromCharCode.apply(null, bytes.subarray(i, i + chunkSize)));
    }
    return btoa(parts.join(''));
  }

  async function compressAudioBufferToLightWav(arrayBuffer, targetMaxBytes = 18 * 1024 * 1024) {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx) throw new Error('Trình duyệt không hỗ trợ Web Audio API để nén file nhạc.');
    const ctx = new AudioCtx();
    try {
      const decoded = await ctx.decodeAudioData(arrayBuffer.slice(0));
      const durationSec = decoded.duration || 1;
      // Pick 16kHz mono (crisp for vocals) or downsample to 12kHz/8kHz for very long tracks (> 9 min)
      let targetRate = 16000;
      if (durationSec * targetRate * 2 > targetMaxBytes) targetRate = 12000;
      if (durationSec * targetRate * 2 > targetMaxBytes) targetRate = 8000;
      const maxDurationSec = Math.floor((targetMaxBytes - 44) / (targetRate * 2));
      const renderDuration = Math.min(durationSec, maxDurationSec);
      const frameCount = Math.max(1, Math.ceil(renderDuration * targetRate));
      const offline = new OfflineAudioContext(1, frameCount, targetRate);
      const src = offline.createBufferSource();
      src.buffer = decoded;
      src.connect(offline.destination);
      src.start(0);
      const rendered = await offline.startRendering();
      const wavBytes = encodeMonoWavFromFloat32(rendered.getChannelData(0), targetRate);
      return { wavBytes, sampleRate: targetRate, durationSec: renderDuration, truncated: renderDuration < durationSec - 1 };
    } finally {
      ctx.close().catch(() => {});
    }
  }

  async function transcribeAudioWithWhisperApi(entry, wavBytes, { format, lang, trackTitle }) {
    const provider = String(entry.provider || 'GROQ').toUpperCase();
    const defaults = PROVIDER_DEFAULTS[provider] || PROVIDER_DEFAULTS.GROQ;
    const baseUrl = String(entry.baseUrl || defaults.baseUrl || '').trim().replace(/\/+$/, '');
    const apiKey = String(entry.apiKey || '').trim();
    const candidateModels = provider === 'GROQ'
      ? ['whisper-large-v3-turbo', 'whisper-large-v3']
      : ['whisper-1'];

    let lastErr = null;
    for (const model of candidateModels) {
      const form = new FormData();
      form.append('file', new Blob([wavBytes], { type: 'audio/wav' }), 'track.wav');
      form.append('model', model);
      form.append('response_format', 'verbose_json');
      if (lang && lang !== 'auto') form.append('language', lang);
      if (trackTitle) form.append('prompt', `Lời bài hát: ${trackTitle}`);

      const res = await fetch(`${baseUrl}/audio/transcriptions`, {
        method: 'POST',
        headers: { Authorization: 'Bearer ' + apiKey },
        body: form
      });
      const data = await res.json().catch(() => null);
      if (!res.ok) {
        const msg = (data && data.error && data.error.message) || `${provider} Whisper HTTP ${res.status}`;
        lastErr = new Error(msg);
        if (isAiModelUnsupportedError(res.status, msg)) continue;
        throw lastErr;
      }

      const segments = Array.isArray(data && data.segments) ? data.segments : [];
      let outputText = '';
      if (format === 'lrc' && segments.length > 0) {
        outputText = segments
          .map((seg) => {
            const line = String(seg.text || '').trim();
            if (!line) return '';
            return `${formatLrcTimestamp(Number(seg.start || 0))} ${line}`;
          })
          .filter(Boolean)
          .join('\n');
      } else if (segments.length > 0) {
        outputText = segments.map((seg) => String(seg.text || '').trim()).filter(Boolean).join('\n');
      } else {
        outputText = String((data && data.text) || '').trim();
      }
      if (outputText) {
        return { lyrics: outputText, providerLabel: `${defaults.label} (${model})`, hasTimestamps: format === 'lrc' && segments.length > 0 };
      }
    }
    throw lastErr || new Error(`${provider} Whisper không nghe thấy lời hát trong file.`);
  }

  async function transcribeAudioWithGemini(entry, wavBytes, { format, lang, trackTitle, trackArtist }) {
    const defaults = PROVIDER_DEFAULTS.GEMINI;
    const baseUrl = String(entry.baseUrl || defaults.baseUrl).trim().replace(/\/+$/, '');
    const apiKey = String(entry.apiKey || '').trim();
    const candidateModels = await resolveGeminiCandidateModels(baseUrl, apiKey, entry);

    const langHint = lang && lang !== 'auto' ? `Ngôn ngữ bài hát: ${lang}. ` : '';
    const prompt = format === 'lrc'
      ? `Hãy nghe kỹ đoạn âm thanh bài hát "${trackTitle || ''}" (${trackArtist || ''}) và chuyển toàn bộ lời hát thành định dạng LRC chuẩn có mốc thời gian chính xác [mm:ss.xx] ở đầu mỗi câu hát. ${langHint}Chỉ trả về nội dung lời bài hát định dạng LRC, không thêm giải thích, không bọc markdown.`
      : `Hãy nghe kỹ đoạn âm thanh bài hát "${trackTitle || ''}" (${trackArtist || ''}) và chép lại toàn bộ lời bài hát chính xác từng câu theo từng dòng (không cần mốc thời gian). ${langHint}Chỉ trả về lời bài hát thuần túy, không thêm giải thích.`;

    const b64Audio = uint8ToBase64Chunked(wavBytes);
    let lastErr = null;
    for (const model of candidateModels) {
      const url = `${baseUrl}/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(apiKey)}`;
      const res = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          contents: [{
            role: 'user',
            parts: [
              { text: prompt },
              { inlineData: { mimeType: 'audio/wav', data: b64Audio } }
            ]
          }],
          generationConfig: buildGeminiGenerationConfig(model, { temperature: 0.1, maxOutputTokens: 8192 })
        })
      });
      const data = await res.json().catch(() => null);
      if (!res.ok) {
        const msg = (data && data.error && data.error.message) || `Gemini HTTP ${res.status}`;
        lastErr = new Error(msg);
        if (isAiModelUnsupportedError(res.status, msg) || res.status === 429 || res.status === 503) continue;
        throw lastErr;
      }
      const rawText = (data && data.candidates && data.candidates[0] && data.candidates[0].content && data.candidates[0].content.parts)
        ? data.candidates[0].content.parts.map((p) => p.text || '').join('\n').trim()
        : '';
      const cleaned = rawText.replace(/^```(?:lrc|text)?\s*/i, '').replace(/\s*```$/i, '').trim();
      if (cleaned) {
        entry.resolvedModel = model;
        return { lyrics: cleaned, providerLabel: `Gemini (${model})`, hasTimestamps: /\[\d{1,2}:\d{2}/.test(cleaned) };
      }
    }
    throw lastErr || new Error('Gemini không trả về lời bài hát từ âm thanh.');
  }

  async function transcribeCurrentTrackWithAi() {
    const track = allTracks.find((t) => t.id === selectedLyricsTrackId);
    if (!track) return showToast('Vui lòng chọn 1 bài hát ở cột bên trái trước.', true);

    const box = $('lrclibResultsBox');
    const format = ($('aiTranscribeFormat') && $('aiTranscribeFormat').value) || 'lrc';
    const lang = ($('aiTranscribeLang') && $('aiTranscribeLang').value) || 'auto';
    const engineChoice = ($('aiTranscribeEngine') && $('aiTranscribeEngine').value) || 'auto';

    const allEnabledKeys = (unlockedVault && Array.isArray(unlockedVault.aiKeys))
      ? unlockedVault.aiKeys.filter((k) => k && k.enabled !== false && String(k.apiKey || '').trim())
      : [];

    const audioSupportedProviders = ['GROQ', 'GEMINI', 'OPENAI'];
    let candidateKeys = allEnabledKeys.filter((k) => audioSupportedProviders.includes(String(k.provider || '').toUpperCase()));
    if (engineChoice !== 'auto') {
      candidateKeys = candidateKeys.filter((k) => String(k.provider || '').toUpperCase() === engineChoice);
    } else {
      const order = { GROQ: 0, GEMINI: 1, OPENAI: 2 };
      candidateKeys.sort((a, b) => (order[String(a.provider || '').toUpperCase()] ?? 9) - (order[String(b.provider || '').toUpperCase()] ?? 9));
    }

    if (candidateKeys.length === 0) {
      box.innerHTML = `
        <div class="lrclib-item" style="border-color: var(--primary);">
          <div class="row" style="justify-content: space-between; gap: 8px; flex-wrap: wrap;">
            <div style="flex: 1; min-width: 220px;">
              <b style="font-size: 13px;">Cần API Key Groq, Gemini hoặc OpenAI để nghe nhạc &amp; chép lời</b>
              <div class="sub" style="font-size: 12px;">
                Khuyên dùng <b>Groq API Key (miễn phí, Whisper v3 Turbo cực nhanh &amp; chuẩn mốc [mm:ss])</b> hoặc <b>Google Gemini API Key</b> trong <b>Cài đặt → Kho API Keys (E2E)</b>.
              </div>
            </div>
            <button class="sm" data-open-ai-keys="1">Mở Kho API Keys</button>
          </div>
        </div>
      `;
      return;
    }

    const btn = $('btnAiTranscribeAudio');
    btn.disabled = true;
    btn.textContent = 'Đang xử lý...';

    try {
      const rawRemote = String(track.remote_file_id || '').trim();
      const isDriveTrack = track.provider === 'google_drive' || rawRemote.includes('drive.google.com') || rawRemote.includes('drive.usercontent.google.com');
      let audioArrayBuffer = null;

      if (isDriveTrack) {
        activeStreamIsCorsSafe = true;
        audioEl.removeAttribute('crossorigin');
        const fileId = extractDriveFileId(rawRemote);
        if (!fileId) throw new Error('Không tìm thấy File ID Google Drive của bài hát này.');
        box.innerHTML = '<div class="sub">Bước 1/3: Đang tải âm thanh từ Google Drive...</div>';
        await ensureValidDriveToken({ forceRefresh: false, interactive: false });
        const streamUrl = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
        const res = await gdriveFetchWithRetry(streamUrl);
        audioArrayBuffer = await res.arrayBuffer();
      } else if (/^https?:\/\//i.test(rawRemote)) {
        box.innerHTML = '<div class="sub">Bước 1/3: Đang tải âm thanh từ URL trực tiếp...</div>';
        const res = await fetch(rawRemote);
        if (!res.ok) throw new Error(`Không tải được file nhạc (HTTP ${res.status}).`);
        audioArrayBuffer = await res.arrayBuffer();
      } else {
        throw new Error(`Nguồn "${track.provider}" chưa hỗ trợ tải trực tiếp trên trình duyệt.`);
      }

      const rawMb = (audioArrayBuffer.byteLength / (1024 * 1024)).toFixed(1);
      box.innerHTML = `<div class="sub">Bước 2/3: Đang nén file nhạc (${rawMb} MB) về WAV 16kHz mono siêu nhẹ ngay trên trình duyệt...</div>`;
      const { wavBytes, sampleRate, truncated } = await compressAudioBufferToLightWav(audioArrayBuffer);
      const wavMb = (wavBytes.byteLength / (1024 * 1024)).toFixed(1);

      let result = null;
      const errors = [];
      for (const keyEntry of candidateKeys) {
        const prov = String(keyEntry.provider || '').toUpperCase();
        box.innerHTML = `<div class="sub">Bước 3/3: Đang gửi âm thanh (${wavMb} MB, ${sampleRate / 1000}kHz) sang <b>${escapeHtml(keyEntry.label || prov)}</b> để nghe &amp; chép lời...</div>`;
        try {
          if (prov === 'GROQ' || prov === 'OPENAI') {
            result = await transcribeAudioWithWhisperApi(keyEntry, wavBytes, {
              format,
              lang,
              trackTitle: $('lrclibTitle').value.trim() || track.title
            });
          } else if (prov === 'GEMINI') {
            result = await transcribeAudioWithGemini(keyEntry, wavBytes, {
              format,
              lang,
              trackTitle: $('lrclibTitle').value.trim() || track.title,
              trackArtist: $('lrclibArtist').value.trim() || track.artist
            });
          }
          if (result && result.lyrics) break;
        } catch (err) {
          errors.push(`${keyEntry.label || prov}: ${err.message}`);
        }
      }

      if (!result || !result.lyrics) {
        throw new Error(errors.join(' | ') || 'AI không chuyển được lời từ file âm thanh.');
      }

      window.__aiTranscribedLyrics = result.lyrics;
      $('lyEditorTextarea').value = result.lyrics;
      stopTapSync();
      renderKaraokePreview();

      const lineCount = result.lyrics.split(/\r?\n/).filter((l) => l.trim()).length;
      const truncNote = truncated ? ' · Lưu ý: bài quá dài nên chỉ xử lý phần đầu.' : '';
      box.innerHTML = `
        <div class="lrclib-item" style="border-color: var(--primary);">
          <div class="row" style="justify-content: space-between; gap: 8px; flex-wrap: wrap;">
            <div>
              <span class="pill">AI Audio → Lyric · ${escapeHtml(result.providerLabel)}</span>
              <span class="sub" style="margin-left: 6px; font-size: 12px;">
                Đã chép xong <b>${lineCount} dòng</b> ${result.hasTimestamps ? '(có mốc [mm:ss.xx])' : '(text thuần)'} và nạp sẵn vào khung biên tập!${truncNote}
              </span>
            </div>
          </div>
          <div class="sub" style="font-size: 11.5px;">Hãy nghe thử Karaoke Preview bên dưới, chỉnh chính tả / dịch offset nếu cần, rồi bấm <b>Lưu &amp; Khóa Studio</b> để đồng bộ sang Điện thoại &amp; TV.</div>
        </div>
      `;
      showToast(`AI đã chép xong ${lineCount} dòng lời và nạp vào khung biên tập!`);
    } catch (e) {
      if (isDriveQuotaError(e)) {
        showQuotaRecoveryBanner(track);
      }
      box.innerHTML = `<div class="sub" style="color: var(--danger);">Lỗi AI chép lời từ nhạc: ${escapeHtml(e.message)}</div>`;
      showToast('AI chép lời thất bại: ' + e.message, true);
    } finally {
      btn.disabled = false;
      btn.textContent = 'Nghe nhạc & Chép lời (AI)';
    }
  }

  function renderKaraokePreview() {
    const raw = $('lyEditorTextarea').value;
    const lines = parseLrcLines(raw);
    const box = $('karaokePreviewBox');
    box._parsedLines = lines;
    lastActiveKaraokeIdx = -1;

    if (lines.length === 0) {
      box.innerHTML = '<div class="sub">Chưa có nội dung lời. Tìm từ LRCLIB ở trên hoặc dán lời bài hát vào khung bên dưới.</div>';
      return;
    }

    box.innerHTML = lines.map((line, idx) => `
      <div class="karaoke-line" data-k-idx="${idx}" data-k-sec="${line.timeSec !== null ? line.timeSec : ''}">
        <span class="karaoke-ts">${line.timeSec !== null ? formatLrcTimestamp(line.timeSec) : '[--:--.--]'}</span>
        <span>${escapeHtml(line.text || '♪')}</span>
      </div>
    `).join('');
    syncKaraokeHighlight();
  }

  function syncKaraokeHighlight() {
    if (activeView !== 'lyrics' || !selectedLyricsTrackId) return;
    const playingTrack = queueIndex >= 0 ? queue[queueIndex] : null;
    if (!playingTrack || playingTrack.id !== selectedLyricsTrackId) return;

    const box = $('karaokePreviewBox');
    const lines = box._parsedLines || [];
    if (lines.length === 0) return;

    const nowSec = getTrackRelativeCurrentSec();
    let activeIdx = -1;
    for (let i = 0; i < lines.length; i++) {
      if (lines[i].timeSec !== null && lines[i].timeSec <= nowSec + 0.08) {
        activeIdx = i;
      }
    }
    if (activeIdx === lastActiveKaraokeIdx) return;
    lastActiveKaraokeIdx = activeIdx;

    const nodes = box.querySelectorAll('.karaoke-line');
    nodes.forEach((node, idx) => {
      node.classList.toggle('active', idx === activeIdx);
    });
    if (activeIdx >= 0 && nodes[activeIdx]) {
      nodes[activeIdx].scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }

  function syncTapSyncLinesToEditor() {
    $('lyEditorTextarea').value = tapSyncLines
      .map((l) => (l.timeSec !== null ? `${formatLrcTimestamp(l.timeSec)} ${l.text}` : l.text))
      .join('\n');
    renderKaraokePreview();
  }

  function toggleTapSync() {
    if (tapSyncActive) {
      stopTapSync();
    } else {
      const plain = stripLrcTimestamps($('lyEditorTextarea').value);
      const lines = plain.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
      if (lines.length === 0) {
        return showToast('Hãy dán lời bài hát vào khung bên dưới trước khi bật Tap-Sync.', true);
      }
      tapSyncLines = lines.map((text) => ({ timeSec: null, text }));
      tapSyncCursor = 0;
      tapSyncActive = true;
      $('tapSyncPanel').classList.remove('hidden');
      $('btnToggleTapSync').textContent = 'Tắt Tap-Sync';
      $('btnToggleTapSync').classList.add('danger');
      updateTapSyncUi();

      const playing = queueIndex >= 0 ? queue[queueIndex] : null;
      const track = allTracks.find((t) => t.id === selectedLyricsTrackId);
      if (track && (!playing || playing.id !== track.id)) {
        playTrackList([track], 0);
      } else if (audioEl.paused) {
        audioEl.play().catch(() => {});
      }
    }
  }

  function stopTapSync() {
    tapSyncActive = false;
    $('tapSyncPanel').classList.add('hidden');
    $('btnToggleTapSync').textContent = 'Bật Tap-Sync (Space)';
    $('btnToggleTapSync').classList.remove('danger');
  }

  function updateTapSyncUi() {
    $('tapSyncCursorInfo').textContent = `${Math.min(tapSyncCursor + 1, tapSyncLines.length)}/${tapSyncLines.length}`;
    $('tapSyncNextLine').textContent = tapSyncCursor < tapSyncLines.length
      ? `→ ${tapSyncLines[tapSyncCursor].text}`
      : '✓ Đã chấm mốc xong tất cả dòng! Bấm "Lưu & Khóa Studio".';
  }

  function stampTapSyncCurrentLine() {
    if (!tapSyncActive || tapSyncCursor >= tapSyncLines.length) return;
    tapSyncLines[tapSyncCursor].timeSec = getTrackRelativeCurrentSec();
    tapSyncCursor++;
    syncTapSyncLinesToEditor();
    updateTapSyncUi();
  }

  function undoTapSyncLine() {
    if (!tapSyncActive || tapSyncCursor <= 0) return;
    tapSyncCursor--;
    tapSyncLines[tapSyncCursor].timeSec = null;
    syncTapSyncLinesToEditor();
    updateTapSyncUi();
  }

  async function saveLyricsStudioLocked() {
    const track = allTracks.find((t) => t.id === selectedLyricsTrackId);
    if (!track) return;
    const raw = $('lyEditorTextarea').value.trim();
    if (!raw) return showToast('Nội dung lời đang trống.', true);

    const parsed = parseLrcLines(raw);
    const hasSynced = parsed.some((p) => p.timeSec !== null);
    const syncedLrc = hasSynced ? raw : null;
    const plainLyrics = stripLrcTimestamps(raw) || raw;
    const fp = buildTrackFingerprint(track.provider, track.remote_file_id, track.title, track.artist, track.cue_track_number || 0);
    const existing = lyricsByFingerprint.get(fp);
    const rowId = (existing && existing.id) || makeUuid();
    const nowIso = new Date().toISOString();

    const payload = [{
      id: rowId,
      user_id: session.user.id,
      track_fingerprint: fp,
      track_id: track.id,
      provider: track.provider || '',
      remote_file_id: track.remote_file_id || '',
      synced_lrc: syncedLrc,
      plain_lyrics: plainLyrics,
      source: 'studio_locked',
      updated_at: nowIso,
      deleted_at: null
    }];

    try {
      await supaFetch('/rest/v1/track_lyrics?on_conflict=user_id,track_fingerprint', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify(payload)
      });
      lyricsByFingerprint.set(fp, payload[0]);
      stopTapSync();
      renderAllViews();
      selectTrackForLyrics(track.id);
      showToast('Đã lưu & khóa cứng Lyric (studio_locked) lên Supabase!');
    } catch (e) {
      showToast('Lưu Lyric thất bại: ' + e.message, true);
    }
  }

  // ===================== VIEW 5: APP SETTINGS, E2E KEYS VAULT & TV PAIRING =====================
  function renderSettingsForm() {
    const s = currentSettingsRow || {};
    $('setTheme').value = s.theme_mode || 'system';
    $('setCrossfade').value = String(s.crossfade_ms || 0);
    $('setSpeed').value = String(s.playback_speed || 1.0);
    $('setDynamicColor').checked = s.dynamic_color !== false;
    $('setSkipSilence').checked = Boolean(s.skip_silence_enabled);
    $('setSyncTracks').checked = Boolean(s.sync_tracks_metadata);
  }

  async function saveSettingsToCloud(vaultOverride = undefined) {
    if (!session || !session.user) return;
    const nowIso = new Date().toISOString();
    try {
      // ALWAYS re-fetch latest user_settings row before saving so eq_settings / last_handoff / vault are NEVER clobbered!
      const latestRow = await fetchLatestUserSettingsRow();
      let patch;
      if (vaultOverride !== undefined) {
        patch = {
          encrypted_secrets_vault: vaultOverride,
          secrets_updated_at: nowIso
        };
      } else {
        const speedVal = Math.min(2.0, Math.max(0.5, parseFloat($('setSpeed').value) || 1.0));
        patch = {
          theme_mode: $('setTheme').value,
          dynamic_color: $('setDynamicColor').checked,
          crossfade_ms: parseInt($('setCrossfade').value, 10) || 0,
          skip_silence_enabled: $('setSkipSilence').checked,
          playback_speed: Number(speedVal.toFixed(2)),
          sync_tracks_metadata: $('setSyncTracks').checked
        };
      }

      const payload = mergeUserSettingsPayload(latestRow || currentSettingsRow, session.user.id, patch, nowIso);
      await supaFetch('/rest/v1/user_settings', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify(payload)
      });
      currentSettingsRow = payload;
      if (vaultOverride !== undefined) {
        lastLoadedVaultEnvelope = vaultOverride;
      }
      updateVaultStatusBanner();
      showToast(vaultOverride !== undefined
        ? 'Đã mã hóa E2E & lưu toàn bộ API Keys lên Đám mây!'
        : 'Đã lưu Cài đặt App lên Đám mây (giữ nguyên EQ & Handoff)!');
    } catch (e) {
      showToast('Lỗi lưu cài đặt: ' + e.message, true);
    }
  }

  function updateVaultStatusBanner() {
    const el = $('vaultStatus');
    if (!el) return;
    if (currentSettingsRow && currentSettingsRow.encrypted_secrets_vault) {
      el.innerHTML = isVaultUnlocked
        ? '<span style="color: var(--primary);">✓ Kho mã hóa E2E đã mở khóa — sẵn sàng chỉnh sửa &amp; gộp 2 chiều.</span>'
        : '<span style="color: var(--warn);">Kho API Keys đã mã hóa trên Đám mây. Nhập Mật khẩu đồng bộ rồi bấm "Mở khóa / Giải mã".</span>';
    } else {
      el.textContent = 'Chưa có kho API Keys trên Đám mây. Nhập mật khẩu mới rồi bấm "Mở khóa / Giải mã" để khởi tạo.';
    }
  }

  async function unlockVault(silent = false) {
    const pass = $('syncPassphrase').value.trim();
    if (pass.length < 4) {
      if (!silent) showToast('Mật khẩu đồng bộ cần ít nhất 4 ký tự.', true);
      return false;
    }

    try {
      const latestRow = await fetchLatestUserSettingsRow().catch(() => currentSettingsRow);
      if (latestRow) currentSettingsRow = latestRow;

      if (currentSettingsRow && currentSettingsRow.encrypted_secrets_vault) {
        const decoded = await decryptVaultJs(currentSettingsRow.encrypted_secrets_vault, pass);
        unlockedVault = {
          aiKeys: Array.isArray(decoded.aiKeys) ? decoded.aiKeys : [],
          fingerprintConfig: decoded.fingerprintConfig || { auddApiToken: '', acrHost: '', acrAccessKey: '', acrAccessSecret: '' },
          fshareVip: decoded.fshareVip || null,
          updatedAtEpochMs: Number(decoded.updatedAtEpochMs || Date.now())
        };
        lastLoadedVaultEnvelope = currentSettingsRow.encrypted_secrets_vault;
        if (!silent) showToast(`Giải mã thành công (${unlockedVault.aiKeys.length} AI Key)!`);
      } else {
        unlockedVault = createEmptyVault();
        unlockedVault.updatedAtEpochMs = Date.now();
        lastLoadedVaultEnvelope = null;
        if (!silent) showToast('Đã khởi tạo kho mã hóa E2E mới!');
      }
      vaultDeletedAiKeys.clear();
      isVaultUnlocked = true;
      if ($('rememberPassSession').checked) {
        sessionStorage.setItem(SESSION_PASS_KEY, pass);
      }
      $('vaultEditor').classList.remove('hidden');
      renderVaultEditor();
      updateVaultStatusBanner();
      return true;
    } catch (e) {
      if (!silent) showToast('Giải mã thất bại: ' + e.message, true);
      return false;
    }
  }

  function renderVaultEditor() {
    const list = $('aiKeysList');
    if (unlockedVault.aiKeys.length === 0) {
      list.innerHTML = '<div class="sub">Chưa có AI API Key nào. Thêm nhanh ở khung trên!</div>';
    } else {
      list.innerHTML = unlockedVault.aiKeys.map((k, idx) => {
        const keyStr = String(k.apiKey || '');
        const masked = keyStr.length > 8 ? keyStr.slice(0, 4) + '••••••' + keyStr.slice(-4) : '••••••';
        return `
          <div class="vault-key-row">
            <div style="min-width: 0; flex: 1;">
              <div style="font-weight: 600; font-size: 13.5px; display: flex; align-items: center; gap: 6px; flex-wrap: wrap;">
                <span class="pill">${escapeHtml(k.provider)}</span>
                <span>${escapeHtml(k.label || k.provider)}</span>
              </div>
              <div class="sub" style="margin-top: 2px;">${escapeHtml(masked)} · Model: ${escapeHtml(k.model || 'auto')}</div>
            </div>
            <button class="danger sm" data-remove-ai-idx="${idx}">Xóa</button>
          </div>
        `;
      }).join('');
    }
    const fp = unlockedVault.fingerprintConfig || {};
    $('fpAudd').value = fp.auddApiToken || '';
    $('fpAcrHost').value = fp.acrHost || '';
    $('fpAcrKey').value = fp.acrAccessKey || '';
    $('fpAcrSecret').value = fp.acrAccessSecret || '';

    const fs = unlockedVault.fshareVip || {};
    $('fsEmail').value = fs.email || '';
    $('fsPass').value = fs.password || '';
    $('fsAppKey').value = fs.appKey || DEFAULT_FSHARE_APP_KEY;
  }

  function addAiKeysFromForm() {
    const provider = $('newAiProvider').value;
    const defaults = PROVIDER_DEFAULTS[provider] || PROVIDER_DEFAULTS.GEMINI;
    const label = $('newAiLabel').value.trim();
    const model = $('newAiModel').value.trim() || defaults.model;
    const baseUrl = $('newAiBaseUrl').value.trim() || defaults.baseUrl;
    const rawKeys = $('newAiKey').value.split(/[\r\n,;]+/).map((s) => s.trim()).filter(Boolean);
    if (rawKeys.length === 0) return showToast('Vui lòng dán ít nhất 1 API Key.', true);

    rawKeys.forEach((key, i) => {
      const dedupKey = `${provider}:${key}`;
      vaultDeletedAiKeys.delete(dedupKey);
      const existsIdx = unlockedVault.aiKeys.findIndex((e) => e.provider === provider && e.apiKey === key);
      const entry = {
        id: makeUuid(),
        label: label ? (rawKeys.length === 1 ? label : `${label} #${i + 1}`) : `${defaults.label} #${unlockedVault.aiKeys.length + 1}`,
        provider,
        apiKey: key,
        model,
        baseUrl,
        enabled: true,
        resolvedModel: null
      };
      if (existsIdx >= 0) {
        unlockedVault.aiKeys[existsIdx] = { ...unlockedVault.aiKeys[existsIdx], ...entry, id: unlockedVault.aiKeys[existsIdx].id };
      } else {
        unlockedVault.aiKeys.push(entry);
      }
    });
    $('newAiKey').value = '';
    $('newAiLabel').value = '';
    renderVaultEditor();
    showToast(`Đã thêm ${rawKeys.length} Key (bấm "Mã hóa E2E & Đẩy lên Đám mây" để đồng bộ!).`);
  }

  function removeAiKeyByIndex(idx) {
    if (idx < 0 || idx >= unlockedVault.aiKeys.length) return;
    const [removed] = unlockedVault.aiKeys.splice(idx, 1);
    if (removed && removed.provider && removed.apiKey) {
      vaultDeletedAiKeys.add(`${removed.provider}:${String(removed.apiKey).trim()}`);
    }
    renderVaultEditor();
  }

  async function saveVaultToCloud() {
    const pass = $('syncPassphrase').value.trim();
    if (pass.length < 4) return showToast('Cần nhập Mật khẩu đồng bộ (>= 4 ký tự) trước khi mã hóa.', true);
    if (!isVaultUnlocked) return showToast('Hãy bấm "Mở khóa / Giải mã" trước để tránh ghi đè mất khóa cũ trên Cloud.', true);

    const fsEmail = $('fsEmail').value.trim();
    const fsPass = $('fsPass').value;
    const fsAppKey = $('fsAppKey').value.trim() || DEFAULT_FSHARE_APP_KEY;

    let localBundle = {
      aiKeys: unlockedVault.aiKeys.slice(),
      fingerprintConfig: {
        auddApiToken: $('fpAudd').value.trim(),
        acrHost: $('fpAcrHost').value.trim(),
        acrAccessKey: $('fpAcrKey').value.trim(),
        acrAccessSecret: $('fpAcrSecret').value.trim()
      },
      fshareVip: (fsEmail && fsPass) ? {
        email: fsEmail,
        password: fsPass,
        appKey: fsAppKey,
        userAgent: 'MusicC-Fshare-1.2'
      } : null,
      updatedAtEpochMs: Date.now()
    };

    try {
      // 2-way merge with latest remote vault if changed on another device (Phone/TV) while Studio was open
      const latestRow = await fetchLatestUserSettingsRow();
      if (latestRow) currentSettingsRow = latestRow;

      if (latestRow && latestRow.encrypted_secrets_vault && latestRow.encrypted_secrets_vault !== lastLoadedVaultEnvelope) {
        try {
          const remoteBundle = await decryptVaultJs(latestRow.encrypted_secrets_vault, pass);
          localBundle = mergeSecretsBundlesJs(localBundle, remoteBundle, vaultDeletedAiKeys);
          showToast('Đã tự động gộp 2 chiều (2-way merge) các khóa mới từ thiết bị khác!');
        } catch (_) {
          const overwrite = confirm(
            'Kho API Keys trên Đám mây vừa được thay đổi (có thể bằng Mật khẩu E2E khác).\nBạn vẫn muốn ghi đè bằng bản hiện tại trên Studio?'
          );
          if (!overwrite) return;
        }
      }

      const hasAnySecret =
        localBundle.aiKeys.length > 0 ||
        Boolean(localBundle.fingerprintConfig.auddApiToken) ||
        Boolean(localBundle.fingerprintConfig.acrHost && localBundle.fingerprintConfig.acrAccessKey) ||
        Boolean(localBundle.fshareVip);
      if (!hasAnySecret) {
        if (!confirm('Kho hiện tại chưa có API Key hay Fshare VIP nào (0 khóa). Bạn vẫn muốn lưu kho rỗng này lên Đám mây?')) {
          return;
        }
      }

      const envelopeJson = await encryptVaultJs(localBundle, pass);
      unlockedVault = localBundle;
      await saveSettingsToCloud(envelopeJson);
      vaultDeletedAiKeys.clear();
      renderVaultEditor();
    } catch (e) {
      showToast('Lỗi mã hóa E2E: ' + e.message, true);
    }
  }

  async function approveTvPairing() {
    if (!session || !session.refresh_token) {
      return showToast('Phiên đăng nhập thiếu refresh token. Hãy đăng xuất rồi đăng nhập lại.', true);
    }
    const parsed = parseTvPairingInput($('tvPairCode').value);
    if (!parsed) {
      return showToast('Mã ghép đôi TV phải gồm 8 ký tự (XXXX-YYYY) hoặc 12 ký tự (XXXX-YYYY-ZZZZ).', true);
    }

    const includePass = $('tvIncludePassphrase').checked;
    const currentPass = (($('syncPassphrase') && $('syncPassphrase').value) || sessionStorage.getItem(SESSION_PASS_KEY) || '').trim();
    const syncPassphrase = (includePass && currentPass.length >= 4) ? currentPass : null;

    const btn = $('btnApproveTv');
    const statusEl = $('tvPairStatus');
    btn.disabled = true;
    statusEl.textContent = `Đang mã hóa E2E (v${parsed.version}) & gửi xác nhận lên Android TV...`;

    try {
      const payload = {
        refreshToken: session.refresh_token,
        email: (session.user && session.user.email) || null,
        syncPassphrase,
        issuedAtEpochMs: Date.now()
      };
      const encryptedPayload = await encryptTvPairingPayloadJs(payload, parsed);
      const result = await supaFetch('/rest/v1/rpc/approve_tv_pairing_session', {
        method: 'POST',
        headers: authHeaders(),
        body: JSON.stringify({
          p_code: parsed.sessionId,
          p_encrypted_payload: encryptedPayload
        })
      });

      if (result && result.ok) {
        $('tvPairCode').value = '';
        pendingTvPairCode = null;
        statusEl.innerHTML = `<span style="color: var(--primary);">✓ Liên kết Android TV thành công (chuẩn E2E v${parsed.version})! Màn hình TV sẽ tự đăng nhập trong 2–3 giây.</span>`;
        showToast(`Đã liên kết Android TV thành công!${syncPassphrase ? ' (Kèm khóa E2E)' : ''}`);
      } else {
        const reason = result && result.reason === 'not_found_or_expired'
          ? 'Mã ghép đôi không tồn tại hoặc đã hết hạn (5 phút). Hãy bấm "Tạo mã mới" trên TV.'
          : ('Không thể xác nhận liên kết TV (' + ((result && result.reason) || 'unknown') + ').');
        statusEl.innerHTML = `<span style="color: var(--danger);">⚠ ${escapeHtml(reason)}</span>`;
        showToast(reason, true);
      }
    } catch (e) {
      statusEl.innerHTML = `<span style="color: var(--danger);">⚠ Lỗi liên kết TV: ${escapeHtml(e.message)}</span>`;
      showToast('Lỗi liên kết TV: ' + e.message, true);
    } finally {
      btn.disabled = false;
    }
  }

  function applyPendingTvPairUi() {
    if (!pendingTvPairCode) return;
    const input = $('tvPairCode');
    if (input) input.value = pendingTvPairCode;
    if (session && session.access_token) {
      switchView('settings');
      switchSettingsSubtab('tv');
      $('tvPairPendingBanner').classList.add('hidden');
    } else {
      const banner = $('tvPairPendingBanner');
      banner.innerHTML = `<span>Đã nhận mã liên kết Android TV <b>${escapeHtml(pendingTvPairCode)}</b> từ mã QR! Đăng nhập bên dưới để xác nhận liên kết TV trong 1 chạm.</span>`;
      banner.classList.remove('hidden');
    }
  }

  // ===================== WEB PLAYER (SW RANGE-STREAMING + ABORT + REQUESTID GUARD) =====================
  function updatePlayPauseIcons(isPlaying) {
    const svg = isPlaying ? SVG_PAUSE : SVG_PLAY;
    $('icoPlayPause').innerHTML = svg;
    $('icoMiniPlayPause').innerHTML = svg;
    $('icoSheetPlayPause').innerHTML = svg;
  }

  function renderQueueDrawer() {
    $('queueCountLabel').textContent = String(queue.length);
    const box = $('queueListBox');
    if (queue.length === 0) {
      box.innerHTML = '<div class="sub">Hàng đợi phát đang trống.</div>';
      return;
    }
    box.innerHTML = queue.map((t, idx) => `
      <div class="track-row ${idx === queueIndex ? 'playing' : ''}" data-queue-idx="${idx}">
        <div class="track-num">${idx === queueIndex ? '▶' : (idx + 1)}</div>
        <div class="track-body">
          <div class="track-title">${escapeHtml(t.title)}</div>
          <div class="track-sub">${escapeHtml(t.artist || '')}</div>
        </div>
      </div>
    `).join('');
  }

  function playTrackList(tracksList, startIndex = 0) {
    if (!tracksList || tracksList.length === 0) {
      return showToast('Không có bài hát nào để phát.', true);
    }
    queue = tracksList.slice();
    queueIndex = Math.max(0, Math.min(startIndex, queue.length - 1));
    loadAndPlayCurrentTrack();
  }

  function updateMediaSession(track) {
    if (!('mediaSession' in navigator) || !track) return;
    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: track.title || 'Music-C',
        artist: track.artist || 'Music-C Studio',
        album: track.album || '',
        artwork: [{ src: track.artwork_url || './ic_cloudpulse_512.png', sizes: '512x512', type: 'image/png' }]
      });
      navigator.mediaSession.setActionHandler('play', () => audioEl.play().catch(() => {}));
      navigator.mediaSession.setActionHandler('pause', () => audioEl.pause());
      navigator.mediaSession.setActionHandler('previoustrack', playPrevTrack);
      navigator.mediaSession.setActionHandler('nexttrack', playNextTrack);
      navigator.mediaSession.setActionHandler('seekto', (details) => {
        if (details && Number.isFinite(details.seekTime)) seekTrackRelativeSec(details.seekTime);
      });
    } catch (_) {}
  }

  async function loadAndPlayCurrentTrack() {
    const track = queue[queueIndex];
    if (!track) return;

    const requestId = ++activePlaybackRequestId;
    if (activePlaybackAbortController) {
      try { activePlaybackAbortController.abort(); } catch (_) {}
    }
    const controller = new AbortController();
    activePlaybackAbortController = controller;

    const title = track.title || 'Không rõ tên bài';
    const sub = `${track.artist || 'Nghệ sĩ chưa rõ'} · ${track.album || ''}`;
    const fmt = detectFormatBadge(track.mime_type, track.title || track.remote_file_id);
    const { grad } = buildCoverStyleAndMonogram(track.album || title);
    const coverHtml = renderCoverInner(track.album || title, track.artwork_url, 'album-monogram');

    $('playerTitle').textContent = title;
    $('playerSub').textContent = sub;
    $('playerFormatPill').textContent = fmt;
    $('playerFormatPill').classList.remove('hidden');
    $('playerThumb').style.background = grad;
    $('playerThumb').innerHTML = track.artwork_url ? `<img src="${escapeHtml(track.artwork_url)}" alt="" />` : buildCoverStyleAndMonogram(track.album || title).mono;

    $('miniTitle').textContent = title;
    $('miniSub').textContent = sub;
    $('miniThumb').style.background = grad;
    $('miniThumb').innerHTML = $('playerThumb').innerHTML;

    $('sheetTitle').textContent = title;
    $('sheetSub').textContent = `${sub} · ${fmt}`;
    $('sheetCover').style.background = grad;
    $('sheetCover').innerHTML = coverHtml;

    updateMediaSession(track);
    renderQueueDrawer();
    if (openAlbumId) renderAlbumDetail(openAlbumId);

    const rawRemote = String(track.remote_file_id || '').trim();
    const isDriveTrack = track.provider === 'google_drive' || rawRemote.includes('drive.google.com') || rawRemote.includes('drive.usercontent.google.com');
    const cueBounds = getActiveCueBounds(track);
    const sourceKey = isDriveTrack ? `drive:${extractDriveFileId(rawRemote) || rawRemote}` : `raw:${rawRemote}`;

    const seekToCueStartAndPlay = async () => {
      if (cueBounds.isCue && cueBounds.startSec > 0) {
        if (audioEl.readyState < 1) {
          await new Promise((resolve) => {
            const onMeta = () => { cleanup(); resolve(); };
            const onErr = () => { cleanup(); resolve(); };
            const cleanup = () => {
              audioEl.removeEventListener('loadedmetadata', onMeta);
              audioEl.removeEventListener('error', onErr);
            };
            audioEl.addEventListener('loadedmetadata', onMeta, { once: true });
            audioEl.addEventListener('error', onErr, { once: true });
          });
        }
        if (requestId !== activePlaybackRequestId || controller.signal.aborted) return;
        audioEl.currentTime = cueBounds.startSec;
      }
      await audioEl.play();
    };

    try {
      // Instant gapless jump when switching between virtual CUE tracks on the SAME already-loaded disc!
      if (cueBounds.isCue && activeLoadedSourceKey === sourceKey && audioEl.src && audioEl.readyState >= 1) {
        audioEl.currentTime = cueBounds.startSec;
        await audioEl.play();
        if (requestId !== activePlaybackRequestId) return;
        hideQuotaRecoveryBanner();
        updatePlayPauseIcons(true);
        return;
      }

      audioEl.pause();
      activeLoadedSourceKey = '';
      if (activeObjectUrl) {
        URL.revokeObjectURL(activeObjectUrl);
        activeObjectUrl = null;
      }

      if (isDriveTrack) {
        activeStreamIsCorsSafe = true;
        audioEl.removeAttribute('crossorigin');
        const fileId = extractDriveFileId(rawRemote);
        if (!fileId) throw new Error('Không tìm thấy File ID Google Drive.');

        // Ensure token is valid (triggers silent GIS refresh if expired)
        await ensureValidDriveToken({ forceRefresh: false, interactive: false });
        if (requestId !== activePlaybackRequestId || controller.signal.aborted) return;

        const inferredMime = (() => {
          const rawMime = String(track.mime_type || '').trim().toLowerCase();
          if (rawMime && rawMime.startsWith('audio/') && rawMime !== 'audio/x-unknown') return rawMime;
          const lowerName = String(track.title || track.remote_file_id || '').toLowerCase();
          if (lowerName.endsWith('.flac')) return 'audio/flac';
          if (lowerName.endsWith('.mp3')) return 'audio/mpeg';
          if (lowerName.endsWith('.m4a') || lowerName.endsWith('.alac')) return 'audio/mp4';
          if (lowerName.endsWith('.wav')) return 'audio/wav';
          if (lowerName.endsWith('.ogg')) return 'audio/ogg';
          if (lowerName.endsWith('.opus')) return 'audio/opus';
          if (lowerName.endsWith('.aac')) return 'audio/aac';
          return '';
        })();

        const loadDriveViaDirectBlob = async () => {
          const streamUrl = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
          const res = await gdriveFetchWithRetry(streamUrl, { signal: controller.signal });
          const rawBlob = await res.blob();
          if (requestId !== activePlaybackRequestId || controller.signal.aborted) return false;
          const typedBlob = (!rawBlob.type || rawBlob.type === 'application/octet-stream') && inferredMime
            ? new Blob([rawBlob], { type: inferredMime })
            : rawBlob;
          const nextObjUrl = URL.createObjectURL(typedBlob);
          if (requestId !== activePlaybackRequestId || controller.signal.aborted) {
            URL.revokeObjectURL(nextObjUrl);
            return false;
          }
          if (activeObjectUrl) URL.revokeObjectURL(activeObjectUrl);
          activeObjectUrl = nextObjUrl;
          audioEl.src = activeObjectUrl;
          activeLoadedSourceKey = sourceKey;
          return true;
        };

        // Primary path: Service Worker Range-streaming proxy (ONLY if active SW actually confirms SET_DRIVE_TOKEN!)
        const swReady = Boolean('serviceWorker' in navigator && navigator.serviceWorker.controller);
        const swSynced = swReady ? await syncDriveTokenToSw() : false;
        if (requestId !== activePlaybackRequestId || controller.signal.aborted) return;

        if (swSynced) {
          const mimeQuery = inferredMime ? `?mime=${encodeURIComponent(inferredMime)}` : '';
          audioEl.src = `./gdrive-stream/${encodeURIComponent(fileId)}${mimeQuery}`;
          activeLoadedSourceKey = sourceKey;
          try {
            await seekToCueStartAndPlay();
            if (requestId !== activePlaybackRequestId) return;
            hideQuotaRecoveryBanner();
            updatePlayPauseIcons(true);
            return;
          } catch (swPlayErr) {
            if (requestId !== activePlaybackRequestId || (swPlayErr && swPlayErr.name === 'AbortError')) return;
            if (swPlayErr && swPlayErr.name === 'NotAllowedError') throw swPlayErr;
            // Automatic resilient fallback to direct Drive Blob fetch if SW proxy fails / unsupported source
            const loaded = await loadDriveViaDirectBlob();
            if (!loaded) return;
          }
        } else {
          const loaded = await loadDriveViaDirectBlob();
          if (!loaded) return;
        }
      } else if (/^https?:\/\//i.test(rawRemote)) {
        const isSameOrigin = (() => {
          try {
            return new URL(rawRemote, window.location.href).origin === window.location.origin;
          } catch (_) {
            return false;
          }
        })();
        activeStreamIsCorsSafe = isSameOrigin;
        if (isSameOrigin) {
          audioEl.removeAttribute('crossorigin');
        } else if (webAudioCtx) {
          // If Web Audio graph is already attached, request anonymous CORS so compatible servers work with PEQ
          audioEl.crossOrigin = 'anonymous';
          showToast('Lưu ý: Link HTTPS ngoài domain cần hỗ trợ CORS để chạy PEQ trên trình duyệt.');
        } else {
          audioEl.removeAttribute('crossorigin');
        }
        audioEl.src = rawRemote;
        activeLoadedSourceKey = sourceKey;
      } else {
        throw new Error(`Nguồn "${track.provider}" chưa hỗ trợ phát trực tiếp trên trình duyệt.`);
      }

      if (requestId !== activePlaybackRequestId || controller.signal.aborted) return;
      await seekToCueStartAndPlay();
      if (requestId !== activePlaybackRequestId) return;
      hideQuotaRecoveryBanner();
      updatePlayPauseIcons(true);
    } catch (e) {
      if (requestId !== activePlaybackRequestId || (e && e.name === 'AbortError')) return;
      updatePlayPauseIcons(false);
      if (isDriveTrack && isDriveQuotaError(e)) {
        showQuotaRecoveryBanner(track);
      }
      showToast('Không phát được "' + title + '": ' + (e && e.message || String(e)), true);
    }
  }

  function togglePlayPause() {
    if (!audioEl.src || audioEl.error || audioEl.networkState === HTMLMediaElement.NETWORK_NO_SOURCE) {
      if (queue.length > 0 && queueIndex >= 0) return loadAndPlayCurrentTrack();
      return;
    }
    if (audioEl.paused) {
      audioEl.play().catch((e) => {
        if (e && e.name === 'NotSupportedError' && queue.length > 0 && queueIndex >= 0) {
          loadAndPlayCurrentTrack();
          return;
        }
        showToast('Lỗi phát: ' + e.message, true);
      });
    } else {
      audioEl.pause();
    }
  }

  function playNextTrack() {
    if (queue.length === 0) return;
    if (isShuffle && queue.length > 1) {
      let nextIdx = queueIndex;
      while (nextIdx === queueIndex) nextIdx = Math.floor(Math.random() * queue.length);
      queueIndex = nextIdx;
    } else if (queueIndex + 1 < queue.length) {
      queueIndex++;
    } else if (repeatMode === 'all') {
      queueIndex = 0;
    } else {
      return;
    }
    loadAndPlayCurrentTrack();
  }

  function playPrevTrack() {
    if (queue.length === 0) return;
    if (audioEl.currentTime > 3) { audioEl.currentTime = 0; return; }
    queueIndex = queueIndex > 0 ? queueIndex - 1 : queue.length - 1;
    loadAndPlayCurrentTrack();
  }

  function toggleShuffleState() {
    isShuffle = !isShuffle;
    $('btnShuffle').classList.toggle('active', isShuffle);
    $('btnSheetShuffle').classList.toggle('active', isShuffle);
  }

  function toggleRepeatState() {
    repeatMode = repeatMode === 'off' ? 'all' : repeatMode === 'all' ? 'one' : 'off';
    const isActive = repeatMode !== 'off';
    $('btnRepeat').classList.toggle('active', isActive);
    $('btnSheetRepeat').classList.toggle('active', isActive);
    $('btnRepeat').title = repeatMode === 'one' ? 'Lặp 1 bài' : repeatMode === 'all' ? 'Lặp toàn bộ' : 'Không lặp';
  }

  // ===================== VIEW 5B: PARAMETRIC EQ STUDIO (WEB AUDIO API + SUPABASE 2-WAY SYNC) =====================
  function getSyncedPeqEntries() {
    const peqMap = (currentSettingsRow && currentSettingsRow.eq_settings && currentSettingsRow.eq_settings.peqPresetsMap) || {};
    const out = [];
    const seen = new Set();

    for (const row of syncedEqPresets) {
      if (!row || !row.id) continue;
      const rawPeq = peqMap[row.id];
      const bands = decodePeqBandsJsonJs(rawPeq);
      if (bands.length === 0) continue;
      seen.add(row.id);
      out.push({
        id: row.id,
        name: row.name || 'PEQ Preset',
        preampDb: Number(row.preamp_db) || 0,
        assignedDeviceKey: row.assigned_device_key || '',
        bands
      });
    }

    // Also show any PEQ entries present in eq_settings.peqPresetsMap even if eq_presets row wasn't fetched
    for (const [id, rawJson] of Object.entries(peqMap)) {
      if (seen.has(id)) continue;
      const bands = decodePeqBandsJsonJs(rawJson);
      if (bands.length === 0) continue;
      out.push({
        id,
        name: `Synced PEQ (${id.slice(0, 6)})`,
        preampDb: recommendPeqPreampDbJs(bands, 48000, 0.5),
        assignedDeviceKey: '',
        bands
      });
    }
    return out;
  }

  function renderPeqCurveSvg() {
    const svg = $('peqCurveSvg');
    if (!svg) return;
    const W = 640;
    const H = 160;
    const padL = 34;
    const padR = 14;
    const padT = 14;
    const padB = 24;
    const plotW = W - padL - padR;
    const plotH = H - padT - padB;
    const minDb = -15;
    const maxDb = 15;
    const logMin = Math.log10(20);
    const logMax = Math.log10(20000);

    const xOfFreq = (f) => padL + ((Math.log10(Math.min(20000, Math.max(20, f))) - logMin) / (logMax - logMin)) * plotW;
    const yOfDb = (db) => {
      const clamped = Math.min(maxDb, Math.max(minDb, db));
      return padT + ((maxDb - clamped) / (maxDb - minDb)) * plotH;
    };

    const gridFreqs = [30, 60, 125, 250, 500, 1000, 2000, 4000, 8000, 16000];
    const gridLabels = ['30', '60', '125', '250', '500', '1k', '2k', '4k', '8k', '16k'];
    const gridDbs = [-12, -6, 0, 6, 12];

    let gridHtml = '';
    for (const db of gridDbs) {
      const y = yOfDb(db).toFixed(1);
      const isZero = db === 0;
      gridHtml += `<line x1="${padL}" y1="${y}" x2="${W - padR}" y2="${y}" stroke="${isZero ? 'rgba(255,255,255,0.24)' : 'rgba(255,255,255,0.08)'}" stroke-width="${isZero ? 1.2 : 1}" />`;
      gridHtml += `<text x="${padL - 5}" y="${Number(y) + 3.5}" fill="rgba(180,205,197,0.7)" font-size="9.5" text-anchor="end">${db > 0 ? '+' + db : db}</text>`;
    }
    gridFreqs.forEach((f, idx) => {
      const x = xOfFreq(f).toFixed(1);
      gridHtml += `<line x1="${x}" y1="${padT}" x2="${x}" y2="${H - padB}" stroke="rgba(255,255,255,0.06)" stroke-width="1" />`;
      gridHtml += `<text x="${x}" y="${H - 7}" fill="rgba(180,205,197,0.7)" font-size="9.5" text-anchor="middle">${gridLabels[idx]}</text>`;
    });

    const sampleCount = 120;
    const freqs = [];
    for (let i = 0; i < sampleCount; i++) {
      const ratio = i / (sampleCount - 1);
      freqs.push(Math.pow(10, logMin + ratio * (logMax - logMin)));
    }
    const curve = peqState.enabled
      ? samplePeqCurveDbJs(peqState.bands, freqs, 48000, peqState.preampDb)
      : freqs.map(() => 0);

    const pts = freqs.map((f, i) => `${xOfFreq(f).toFixed(1)},${yOfDb(curve[i]).toFixed(1)}`);
    const zeroY = yOfDb(0).toFixed(1);
    const areaPath = `M ${xOfFreq(freqs[0]).toFixed(1)},${zeroY} L ${pts.join(' L ')} L ${xOfFreq(freqs[freqs.length - 1]).toFixed(1)},${zeroY} Z`;
    const strokeColor = peqState.enabled ? '#3de0ad' : '#6f8780';
    const fillColor = peqState.enabled ? 'rgba(61,224,173,0.16)' : 'rgba(111,135,128,0.08)';

    let dotsHtml = '';
    if (peqState.enabled) {
      peqState.bands.forEach((b, idx) => {
        if (!b.enabled) return;
        const cx = xOfFreq(b.freqHz).toFixed(1);
        const cy = yOfDb(samplePeqCurveDbJs(peqState.bands, [b.freqHz], 48000, peqState.preampDb)[0]).toFixed(1);
        dotsHtml += `<circle cx="${cx}" cy="${cy}" r="3.5" fill="#3de0ad" stroke="#090e0d" stroke-width="1.2"><title>#${idx + 1} ${escapeHtml(b.filterType)} ${b.freqHz} Hz (${b.gainDb >= 0 ? '+' : ''}${b.gainDb} dB)</title></circle>`;
      });
    }

    svg.innerHTML = `${gridHtml}<path d="${areaPath}" fill="${fillColor}" /><polyline points="${pts.join(' ')}" fill="none" stroke="${strokeColor}" stroke-width="2.2" stroke-linejoin="round" stroke-linecap="round" />${dotsHtml}`;
  }

  function renderPeqView() {
    const viewEl = $('viewPeq');
    if (!viewEl) return;

    $('peqEnabledToggle').checked = Boolean(peqState.enabled);
    $('peqPresetNameInput').value = peqState.presetName || 'PEQ tùy chỉnh';
    $('peqPreampSlider').value = String(peqState.preampDb);
    const preampSign = peqState.preampDb > 0 ? '+' : '';
    $('peqPreampValue').textContent = `${preampSign}${Number(peqState.preampDb).toFixed(1)} dB`;

    const activeBandsCount = peqState.bands.filter((b) => b.enabled).length;
    $('peqSummarySub').textContent = peqState.enabled
      ? `Đang bật Web Audio PEQ (${activeBandsCount}/${peqState.bands.length} filter) • Preamp ${preampSign}${Number(peqState.preampDb).toFixed(1)} dB • Limiter -0.5 dB`
      : 'Đang tắt (Bypass nguyên bản) — bật công tắc để xử lý âm thanh Web Audio API trực tiếp trên trình duyệt.';

    renderPeqCurveSvg();

    // Render band rows
    const bandsBox = $('peqBandsList');
    if (peqState.bands.length === 0) {
      bandsBox.innerHTML = `<div class="sub" style="padding: 10px 4px;">Chưa có filter PEQ nào. Hãy chọn 1 tai nghe ở <b>Kho AutoEq</b> bên dưới, <b>Nhập AutoEq (.txt)</b>, hoặc bấm <b>+ Thêm band PEQ</b>.</div>`;
    } else {
      bandsBox.innerHTML = peqState.bands.map((b, idx) => `
        <div class="peq-band-row ${b.enabled ? '' : 'disabled'}" data-peq-idx="${idx}">
          <label class="peq-band-check" title="Bật/tắt filter #${idx + 1}">
            <input type="checkbox" data-peq-field="enabled" ${b.enabled ? 'checked' : ''} />
            <span>#${idx + 1}</span>
          </label>
          <select data-peq-field="filterType" title="Kiểu bộ lọc">
            <option value="PEAK" ${b.filterType === 'PEAK' ? 'selected' : ''}>PK (Peak)</option>
            <option value="LOW_SHELF" ${b.filterType === 'LOW_SHELF' ? 'selected' : ''}>LS (Low-Shelf)</option>
            <option value="HIGH_SHELF" ${b.filterType === 'HIGH_SHELF' ? 'selected' : ''}>HS (High-Shelf)</option>
          </select>
          <div class="peq-field">
            <span>Fc (Hz)</span>
            <input type="number" data-peq-field="freqHz" min="20" max="20000" step="1" value="${Math.round(b.freqHz * 10) / 10}" />
          </div>
          <div class="peq-field">
            <span>Gain (dB)</span>
            <input type="number" data-peq-field="gainDb" min="-24" max="24" step="0.1" value="${Number(b.gainDb).toFixed(1)}" />
          </div>
          <div class="peq-field">
            <span>Q</span>
            <input type="number" data-peq-field="q" min="0.1" max="20" step="0.05" value="${Number(b.q).toFixed(2)}" />
          </div>
          <button class="danger sm" data-peq-remove="${idx}" title="Xóa band này">✕</button>
        </div>
      `).join('');
    }

    const addBtn = $('btnAddPeqBand');
    if (addBtn) {
      addBtn.disabled = peqState.bands.length >= PEQ_MAX_BANDS;
      addBtn.textContent = `+ Thêm band PEQ (${peqState.bands.length}/${PEQ_MAX_BANDS})`;
    }

    // Render Synced Cloud Presets (Phone <-> TV <-> PC)
    const syncedList = getSyncedPeqEntries();
    const syncedBox = $('peqSyncedList');
    if (syncedList.length === 0) {
      syncedBox.innerHTML = `<div class="sub">Chưa có Preset PEQ nào đồng bộ từ Điện thoại/TV. Chọn tai nghe hoặc tạo PEQ rồi bấm <b>Lưu &amp; Đồng bộ Cloud</b> để dùng chung trên mọi thiết bị.</div>`;
    } else {
      syncedBox.innerHTML = syncedList.map((p) => {
        const isCurrent = peqState.presetId && peqState.presetId === p.id;
        return `
          <div class="peq-preset-card ${isCurrent ? 'active' : ''}">
            <div style="min-width: 0; flex: 1;">
              <div style="font-weight: 700; font-size: 13.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">${escapeHtml(p.name)}</div>
              <div class="sub" style="font-size: 11.5px;">Preamp ${p.preampDb >= 0 ? '+' : ''}${Number(p.preampDb).toFixed(1)} dB • ${p.bands.length} filter${p.assignedDeviceKey ? ' • ' + escapeHtml(p.assignedDeviceKey) : ''}</div>
            </div>
            <div class="row" style="gap: 6px; flex-shrink: 0;">
              <button class="secondary sm" data-apply-synced-peq="${escapeHtml(p.id)}">Áp dụng</button>
              <button class="danger sm" data-delete-synced-peq="${escapeHtml(p.id)}" title="Xóa preset này trên Cloud">✕</button>
            </div>
          </div>
        `;
      }).join('');
    }

    // Render Built-in 11 AutoEq Headphone Catalog
    const q = peqCatalogQuery.trim().toLowerCase();
    const filteredCatalog = BUILT_IN_AUTOEQ_CATALOG_JS.filter((entry) => {
      if (peqCatalogForm !== 'all' && entry.formFactor !== peqCatalogForm) return false;
      if (!q) return true;
      return `${entry.brand} ${entry.modelName} ${entry.formFactor}`.toLowerCase().includes(q);
    });
    const catBox = $('peqCatalogGrid');
    if (filteredCatalog.length === 0) {
      catBox.innerHTML = `<div class="sub">Không có mẫu tai nghe khớp từ khóa. Bạn có thể tải file <code>.txt</code> từ autoeq.app và bấm <b>Nhập AutoEq</b>.</div>`;
    } else {
      catBox.innerHTML = filteredCatalog.map((entry) => `
        <div class="peq-catalog-card" data-apply-catalog-peq="${escapeHtml(entry.id)}">
          <div class="row" style="justify-content: space-between; gap: 6px;">
            <b style="font-size: 13.5px;">${escapeHtml(entry.brand)} ${escapeHtml(entry.modelName)}</b>
            <span class="pill muted" style="font-size: 10px;">${escapeHtml(entry.formFactor)}</span>
          </div>
          <div class="sub" style="font-size: 11.5px; margin-top: 3px;">${escapeHtml(entry.targetCurve)} • Preamp ${entry.preampDb.toFixed(1)} dB • ${entry.bands.length} filter</div>
        </div>
      `).join('');
    }

    // Display synced Android audiophile DSP telemetry badge if present
    const syncedAudiophile = currentSettingsRow && currentSettingsRow.eq_settings && currentSettingsRow.eq_settings.audiophile;
    const dspBadgeEl = $('peqSyncedAudiophileNote');
    if (dspBadgeEl) {
      if (syncedAudiophile) {
        const parts = [];
        if (syncedAudiophile.monoDownmix) parts.push('Mono');
        else if (syncedAudiophile.crossfeedEnabled) parts.push(`BS2B Crossfeed (${syncedAudiophile.crossfeedLevel || 'medium'})`);
        if (Math.abs(Number(syncedAudiophile.balance) || 0) >= 0.01) parts.push(`Balance ${Math.round(syncedAudiophile.balance * 100)}%`);
        if (syncedAudiophile.replayGainMode && syncedAudiophile.replayGainMode !== 'off') parts.push(`ReplayGain (${syncedAudiophile.replayGainMode})`);
        dspBadgeEl.textContent = parts.length > 0
          ? `DSP Android đang đồng bộ: ${parts.join(' · ')}`
          : 'DSP Android đang đồng bộ: Bypass / Flat';
      } else {
        dspBadgeEl.textContent = 'Đồng bộ 2 chiều qua user_settings.eq_settings (Phone ↔ Android TV ↔ PC).';
      }
    }

    updatePeqPlayerIndicator();
  }

  function updatePeqStateAndApply(mutator) {
    mutator(peqState);
    peqState.preampDb = Math.min(PEQ_MAX_PREAMP_DB, Math.max(PEQ_MIN_PREAMP_DB, Math.round((Number(peqState.preampDb) || 0) * 10) / 10));
    peqState.bands = peqState.bands.slice(0, PEQ_MAX_BANDS).map(sanitizePeqBandJs);
    persistStudioPeqState();
    applyWebAudioPeq();
    renderPeqView();
  }

  function createRandomUuidV4() {
    if (window.crypto && typeof window.crypto.randomUUID === 'function') {
      return window.crypto.randomUUID();
    }
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
      const r = (Math.random() * 16) | 0;
      const v = c === 'x' ? r : (r & 0x3) | 0x8;
      return v.toString(16);
    });
  }

  async function savePeqPresetToCloud() {
    if (!session || !session.user) {
      return showToast('Hãy đăng nhập Music-C để đồng bộ PEQ lên Cloud.', true);
    }
    if (peqState.bands.length === 0) {
      return showToast('Hãy chọn 1 tai nghe hoặc thêm ít nhất 1 band PEQ trước khi lưu.', true);
    }
    const cleanName = ($('peqPresetNameInput').value || peqState.presetName || '').trim() || 'Web Studio PEQ';
    const encodedPeq = encodePeqBandsJsonJs(peqState.bands);
    if (!encodedPeq) return;

    const btn = $('btnSavePeqCloud');
    if (btn) btn.disabled = true;
    try {
      const nowIso = new Date().toISOString();
      const existingMatch = syncedEqPresets.find((p) =>
        (peqState.presetId && p.id === peqState.presetId) ||
        (!p.is_system && String(p.name || '').trim().toLowerCase() === cleanName.toLowerCase())
      );
      const presetId = existingMatch ? existingMatch.id : createRandomUuidV4();

      // 1. Upsert into eq_presets table
      const eqRow = {
        id: presetId,
        user_id: session.user.id,
        name: cleanName,
        is_system: false,
        preamp_db: Number(peqState.preampDb) || 0,
        bass_boost_db: 0,
        treble_db: 0,
        limiter_enabled: true,
        bands_db_json: '[0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0]',
        assigned_device_key: existingMatch ? (existingMatch.assigned_device_key || null) : null,
        updated_at: nowIso,
        deleted_at: null
      };
      await supaFetch('/rest/v1/eq_presets', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify(eqRow)
      });

      // 2. Re-fetch latest user_settings & merge peqPresetsMap without touching routeProfilesJson / vault / handoff
      const latestRow = await fetchLatestUserSettingsRow();
      const existingEqSettings = (latestRow && latestRow.eq_settings && typeof latestRow.eq_settings === 'object')
        ? { ...latestRow.eq_settings }
        : ((currentSettingsRow && currentSettingsRow.eq_settings && typeof currentSettingsRow.eq_settings === 'object')
          ? { ...currentSettingsRow.eq_settings }
          : {});
      const nextPeqMap = { ...(existingEqSettings.peqPresetsMap || {}) };
      nextPeqMap[presetId] = encodedPeq;
      existingEqSettings.peqPresetsMap = nextPeqMap;

      const payload = mergeUserSettingsPayload(
        latestRow || currentSettingsRow,
        session.user.id,
        { eq_settings: existingEqSettings },
        nowIso
      );
      await supaFetch('/rest/v1/user_settings', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify(payload)
      });

      currentSettingsRow = payload;
      syncedEqPresets = [eqRow, ...syncedEqPresets.filter((p) => p.id !== presetId)];
      peqState.presetId = presetId;
      peqState.presetName = cleanName;
      persistStudioPeqState();
      renderPeqView();
      showToast(`Đã lưu & đồng bộ Preset PEQ "${cleanName}" lên Cloud (Phone & TV sẽ nhận khi Sync)!`);
    } catch (e) {
      showToast('Lỗi đồng bộ PEQ lên Cloud: ' + e.message, true);
    } finally {
      if (btn) btn.disabled = false;
    }
  }

  async function deleteSyncedPeqPreset(presetId) {
    if (!session || !session.user || !presetId) return;
    if (!confirm('Xóa Preset PEQ này khỏi đám mây (Phone / TV / PC)?')) return;
    try {
      const nowIso = new Date().toISOString();
      await supaFetch('/rest/v1/eq_presets?id=eq.' + encodeURIComponent(presetId), {
        method: 'PATCH',
        headers: authHeaders(),
        body: JSON.stringify({ deleted_at: nowIso, updated_at: nowIso })
      }).catch(() => {});

      const latestRow = await fetchLatestUserSettingsRow();
      if (latestRow && latestRow.eq_settings && latestRow.eq_settings.peqPresetsMap) {
        const nextEq = { ...latestRow.eq_settings, peqPresetsMap: { ...latestRow.eq_settings.peqPresetsMap } };
        delete nextEq.peqPresetsMap[presetId];
        const payload = mergeUserSettingsPayload(latestRow, session.user.id, { eq_settings: nextEq }, nowIso);
        await supaFetch('/rest/v1/user_settings', {
          method: 'POST',
          headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
          body: JSON.stringify(payload)
        });
        currentSettingsRow = payload;
      }

      syncedEqPresets = syncedEqPresets.filter((p) => p.id !== presetId);
      if (peqState.presetId === presetId) peqState.presetId = null;
      persistStudioPeqState();
      renderPeqView();
      showToast('Đã xóa Preset PEQ trên Cloud.');
    } catch (e) {
      showToast('Lỗi xóa Preset PEQ: ' + e.message, true);
    }
  }

  function downloadTextFile(filename, content) {
    const blob = new Blob([content], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  // ===================== CUE SHEET QUICK EDITOR & UTF-8 EXPORTER MODAL =====================
  function openCueEditorModal(albumId) {
    const alb = albums.find((a) => a.id === albumId);
    if (!alb) return;
    const cueTracks = alb.tracks
      .filter((t) => t.cue_start_ms != null || Number(t.cue_track_number || 0) > 0)
      .slice()
      .sort((a, b) => Number(a.cue_track_number || 0) - Number(b.cue_track_number || 0) || Number(a.cue_start_ms || 0) - Number(b.cue_start_ms || 0));
    if (cueTracks.length === 0) {
      return showToast('Album này không có track tách từ CUE Sheet.', true);
    }

    cueEditorAlbumId = albumId;
    $('cueEditAlbumTitle').value = alb.name || '';
    const firstArtist = cueTracks.find((t) => t.artist && t.artist !== 'Nghệ sĩ chưa rõ')?.artist || '';
    $('cueEditAlbumPerformer').value = firstArtist;
    const discGuess = (cueTracks[0].cue_disc_file_name || `${alb.name || 'disc'}.flac`);
    $('cueEditDiscFile').value = discGuess;

    const listEl = $('cueEditTracksList');
    listEl.innerHTML = cueTracks.map((t, idx) => {
      const trNum = Number(t.cue_track_number || (idx + 1));
      const idxStr = msToCueTimeJs(t.cue_start_ms || 0);
      return `
        <div class="cue-edit-row" data-cue-track-id="${escapeHtml(t.id)}" data-cue-start-ms="${Number(t.cue_start_ms || 0)}" data-cue-track-num="${trNum}">
          <span class="cue-edit-num">#${String(trNum).padStart(2, '0')}</span>
          <span class="cue-edit-ts" title="INDEX 01 (mm:ss:ff)">${idxStr}</span>
          <input type="text" data-cue-field="title" value="${escapeHtml(t.title || '')}" placeholder="Tên bài hát" />
          <input type="text" data-cue-field="artist" value="${escapeHtml(t.artist || '')}" placeholder="Ca sĩ" />
        </div>
      `;
    }).join('');

    $('cueEditorModal').classList.remove('hidden');
  }

  function collectCueEditorForm() {
    const albumTitle = ($('cueEditAlbumTitle').value || '').trim();
    const albumPerformer = ($('cueEditAlbumPerformer').value || '').trim();
    const fileName = ($('cueEditDiscFile').value || '').trim() || 'disc.flac';
    const rows = Array.from(document.querySelectorAll('#cueEditTracksList .cue-edit-row')).map((rowEl, idx) => ({
      id: rowEl.dataset.cueTrackId,
      trackNumber: Number(rowEl.dataset.cueTrackNum || (idx + 1)),
      startMs: Number(rowEl.dataset.cueStartMs || 0),
      title: (rowEl.querySelector('[data-cue-field="title"]')?.value || '').trim() || `Track ${String(idx + 1).padStart(2, '0')}`,
      performer: (rowEl.querySelector('[data-cue-field="artist"]')?.value || '').trim()
    }));
    return { albumTitle, albumPerformer, fileName, tracks: rows };
  }

  function applyCueEditsToStudio() {
    const form = collectCueEditorForm();
    if (form.tracks.length === 0) return;
    const byId = new Map(form.tracks.map((r) => [r.id, r]));
    for (const t of allTracks) {
      const edited = byId.get(t.id);
      if (!edited) continue;
      t.title = edited.title;
      if (edited.performer) t.artist = edited.performer;
      if (form.albumTitle) t.album = form.albumTitle;
      t.cue_disc_file_name = form.fileName;
      if (activeCueMetaByTrackId[t.id]) {
        activeCueMetaByTrackId[t.id] = {
          ...activeCueMetaByTrackId[t.id],
          cue_disc_file_name: form.fileName
        };
      }
    }
    saveCueMetaCache();
    rebuildAlbums();
    renderAllViews();
    if (openAlbumId) renderAlbumDetail(openAlbumId);
    showToast(`Đã cập nhật ${form.tracks.length} track CUE trên Web Studio!`);
  }

  function downloadEditedCueFile() {
    const form = collectCueEditorForm();
    if (form.tracks.length === 0) return;
    const cueContent = exportCueSheetTextJs(form);
    const safeName = (form.albumTitle || 'Album').replace(/[\\/:*?"<>|]+/g, ' ').trim() || 'Album';
    downloadTextFile(`${safeName}.cue`, cueContent);
    showToast(`Đã tải file "${safeName}.cue" (chuẩn UTF-8)!`);
  }

  // ===================== EVENT BINDINGS (100% EVENT DELEGATION) =====================
  function bindEvents() {
    const debouncedLibraryRender = debounce(renderLibraryView, 160);
    const debouncedAlbumDetailRender = debounce(() => { if (openAlbumId) renderAlbumDetail(openAlbumId); }, 150);
    const debouncedSourcesRender = debounce(renderSourcesView, 160);
    const debouncedMergeRender = debounce(renderMergeView, 160);
    const debouncedLyricsRender = debounce(renderLyricsTrackList, 160);

    $('btnSignIn').addEventListener('click', signIn);
    $('loginPassword').addEventListener('keydown', (e) => { if (e.key === 'Enter') signIn(); });
    $('btnSignOut').addEventListener('click', signOut);
    $('btnRefreshAll').addEventListener('click', () => refreshAll().then(() => showToast('Đã đồng bộ lại từ Supabase.')));
    $('btnSettingsRefresh').addEventListener('click', () => refreshAll().then(() => showToast('Đã đồng bộ lại từ Supabase.')));
    $('btnRefreshSources').addEventListener('click', () => refreshAll().then(() => showToast('Đã tải lại danh sách nguồn.')));
    $('btnReconcileOrphansSources').addEventListener('click', reconcileOrphanedTracksOnSupabase);
    $('btnReconcileOrphansSettings').addEventListener('click', reconcileOrphanedTracksOnSupabase);

    // Account popover + quick shortcuts
    $('btnAccountMenu').addEventListener('click', (e) => {
      e.stopPropagation();
      $('accountPopover').classList.toggle('hidden');
    });
    $('accountPopover').addEventListener('click', (e) => {
      const gotoBtn = e.target.closest('[data-goto-settings]');
      if (gotoBtn) {
        $('accountPopover').classList.add('hidden');
        switchView('settings');
        switchSettingsSubtab(gotoBtn.dataset.gotoSettings);
      }
    });
    document.addEventListener('click', (e) => {
      if (!e.target.closest('#accountPopover') && !e.target.closest('#btnAccountMenu')) {
        $('accountPopover').classList.add('hidden');
      }
    });

    // Navigation (Sidebar + Mobile Bottom Nav + Back + Settings Subtabs)
    document.querySelectorAll('.nav-btn, .mobile-nav-item').forEach((btn) => {
      btn.addEventListener('click', () => switchView(btn.dataset.view));
    });
    $('btnTopbarBack').addEventListener('click', closeAlbumDetail);
    $('settingsSubtabGroup').addEventListener('click', (e) => {
      const btn = e.target.closest('button[data-ssubtab]');
      if (btn) switchSettingsSubtab(btn.dataset.ssubtab);
    });

    // Drive controls
    $('btnConnectDriveSidebar').addEventListener('click', () => connectGoogleDrive(false));
    $('btnConnectDriveSettings').addEventListener('click', () => connectGoogleDrive(false));
    $('btnTopbarDrive').addEventListener('click', () => connectGoogleDrive(false));
    $('btnHintConnectDrive').addEventListener('click', () => connectGoogleDrive(false));
    $('btnDisconnectDrive').addEventListener('click', disconnectGoogleDrive);
    $('btnSaveGoogleClientId').addEventListener('click', () => {
      const val = $('googleWebClientIdInput').value.trim();
      localStorage.setItem(STORAGE_GDRIVE_CLIENT_ID, val);
      showToast(val ? 'Đã lưu Google Web OAuth Client ID.' : 'Đã xóa Client ID riêng (dùng mặc định).');
    });
    $('btnApplyManualDriveToken').addEventListener('click', applyManualDriveToken);

    // Library search (debounced), subtabs, filters, sort
    $('globalSearchInput').addEventListener('input', () => {
      $('mobileSearchInput').value = $('globalSearchInput').value;
      debouncedLibraryRender();
    });
    $('mobileSearchInput').addEventListener('input', () => {
      $('globalSearchInput').value = $('mobileSearchInput').value;
      debouncedLibraryRender();
    });
    $('librarySortSelect').addEventListener('change', renderLibraryView);
    $('librarySubtabGroup').addEventListener('click', (e) => {
      const btn = e.target.closest('button[data-subtab]');
      if (!btn) return;
      librarySubtab = btn.dataset.subtab;
      $('librarySubtabGroup').querySelectorAll('button').forEach((b) => b.classList.toggle('active', b === btn));
      renderLibraryView();
    });
    $('libraryFilterChips').addEventListener('click', (e) => {
      const chip = e.target.closest('.chip[data-filter]');
      if (!chip) return;
      libraryFilter = chip.dataset.filter;
      $('libraryFilterChips').querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c === chip));
      renderLibraryView();
    });

    // Album Grid clicks
    $('albumGrid').addEventListener('click', (e) => {
      const playBtn = e.target.closest('[data-play-album]');
      if (playBtn) {
        e.stopPropagation();
        const alb = albums.find((a) => a.id === playBtn.dataset.playAlbum);
        if (alb) {
          if (alb.tracks.length > 0) playTrackList(alb.tracks, 0);
          else openAlbumDetail(alb.id);
        }
        return;
      }
      const card = e.target.closest('.album-card');
      if (card && card.dataset.albumId) openAlbumDetail(card.dataset.albumId);
    });

    // Shared track list click handler
    [$('allTracksList'), $('detailTracksList')].forEach((listEl) => {
      listEl.addEventListener('click', (e) => {
        const scanBtn = e.target.closest('[data-detail-scan-drive]');
        if (scanBtn) {
          e.stopPropagation();
          const alb = albums.find((a) => a.id === scanBtn.dataset.detailScanDrive);
          if (alb) liveScanAlbumFromDrive(alb, { interactive: true });
          return;
        }
        const lyBtn = e.target.closest('[data-open-lyrics]');
        if (lyBtn) {
          e.stopPropagation();
          switchView('lyrics');
          selectTrackForLyrics(lyBtn.dataset.openLyrics);
          return;
        }
        const row = e.target.closest('.track-row');
        if (!row) return;
        const tracksRef = listEl._tracksRef || [];
        const idx = Number(row.dataset.rowIdx || 0);
        playTrackList(tracksRef, idx);
      });
    });

    // Album Detail actions
    $('detailTrackSearch').addEventListener('input', debouncedAlbumDetailRender);
    $('btnPlayDetailAlbum').addEventListener('click', () => {
      const alb = albums.find((a) => a.id === openAlbumId);
      if (alb) playTrackList(alb.tracks, 0);
    });
    $('btnShuffleDetailAlbum').addEventListener('click', () => {
      const alb = albums.find((a) => a.id === openAlbumId);
      if (!alb || alb.tracks.length === 0) return;
      const shuffled = alb.tracks.slice().sort(() => Math.random() - 0.5);
      playTrackList(shuffled, 0);
    });
    $('btnOpenAlbumLyrics').addEventListener('click', () => {
      const alb = albums.find((a) => a.id === openAlbumId);
      if (!alb || alb.tracks.length === 0) return;
      lyricsAlbumFilter = alb.id;
      lyricsFilter = 'all';
      $('lyricsFilterChips').querySelectorAll('.chip').forEach((c) => {
        c.classList.toggle('active', c.dataset.lfilter === 'all');
      });
      switchView('lyrics');
      renderLyricsTrackList();
      const firstNeedsLyrics = alb.tracks.find((t) => getTrackLyricsStatus(t).status === 'none') || alb.tracks[0];
      if (firstNeedsLyrics) selectTrackForLyrics(firstNeedsLyrics.id);
    });
    $('btnScanDetailDrive').addEventListener('click', () => {
      const alb = albums.find((a) => a.id === openAlbumId);
      if (alb) liveScanAlbumFromDrive(alb, { interactive: true });
    });
    $('btnRenameDetailAlbum').addEventListener('click', renameCurrentAlbum);
    $('btnDeleteDetailAlbum').addEventListener('click', async () => {
      const alb = albums.find((a) => a.id === openAlbumId);
      if (!alb || !alb.source) return;
      if (!confirm(`Xóa Album "${alb.name}" khỏi thư viện đồng bộ (Điện thoại & TV cũng sẽ tự xóa)?`)) return;
      try {
        await softDeleteSourcesOnSupabase([alb.id]);
        closeAlbumDetail();
        await refreshAll();
        showToast(`Đã xóa Album "${alb.name}".`);
      } catch (e) {
        showToast('Xóa thất bại: ' + e.message, true);
      }
    });

    // Multi-Cloud Sources view (100% event delegation)
    $('btnAddBulkSources').addEventListener('click', addBulkSources);
    $('sourceSearchInput').addEventListener('input', debouncedSourcesRender);
    $('sourceHostFilter').addEventListener('change', renderSourcesView);
    $('btnToggleGroupMode').addEventListener('click', () => {
      groupSourcesMode = !groupSourcesMode;
      $('btnToggleGroupMode').textContent = groupSourcesMode ? 'Gom theo nhóm: BẬT' : 'Danh sách phẳng';
      renderSourcesView();
    });
    $('btnSelectAllSources').addEventListener('click', () => {
      getFilteredSources().forEach((s) => selectedSourceIds.add(s.id));
      renderSourcesView();
    });
    $('btnClearSelectedSources').addEventListener('click', () => {
      selectedSourceIds.clear();
      renderSourcesView();
    });
    $('btnSelectDuplicateSources').addEventListener('click', () => {
      const seen = new Set();
      selectedSourceIds.clear();
      for (const src of savedSources) {
        const u = String(src.stream_url || '').trim().toLowerCase();
        if (!u) continue;
        if (seen.has(u)) selectedSourceIds.add(src.id);
        else seen.add(u);
      }
      renderSourcesView();
      if (selectedSourceIds.size === 0) showToast('Không phát hiện link URL nào bị trùng lặp!');
      else showToast(`Đã tự động tick ${selectedSourceIds.size} nguồn trùng URL (giữ lại 1 bản mới nhất).`);
    });
    $('btnDeleteSelectedSources').addEventListener('click', async () => {
      const ids = Array.from(selectedSourceIds);
      if (ids.length === 0) return;
      if (!confirm(`Xóa ${ids.length} nguồn đã tick? Khi điện thoại đồng bộ, các Album/bài hát thuộc những nguồn này cũng sẽ được dọn sạch.`)) return;
      await softDeleteSourceBatch(ids, `${ids.length} nguồn`);
    });
    $('sourcesList').addEventListener('change', (e) => {
      const srcCb = e.target.closest('input[data-src-check]');
      if (srcCb) {
        const id = srcCb.dataset.srcCheck;
        if (srcCb.checked) selectedSourceIds.add(id);
        else selectedSourceIds.delete(id);
        updateSourceBatchDeleteButton();
        return;
      }
      const grpCb = e.target.closest('input[data-group-check]');
      if (grpCb) {
        const gKey = grpCb.dataset.groupCheck;
        for (const src of getFilteredSources()) {
          const lbl = resolveRootOriginLabel(src);
          if (lbl && lbl.toLowerCase() === gKey) {
            if (grpCb.checked) selectedSourceIds.add(src.id);
            else selectedSourceIds.delete(src.id);
          }
        }
        renderSourcesView();
      }
    });
    $('sourcesList').addEventListener('click', async (e) => {
      const actEl = e.target.closest('[data-src-action]');
      if (!actEl) return;
      const action = actEl.dataset.srcAction;
      if (action === 'view-tracks') {
        await openAlbumDetail(actEl.dataset.srcId);
      } else if (action === 'edit') {
        await editSourcePrompt(actEl.dataset.srcId);
      } else if (action === 'delete') {
        const id = actEl.dataset.srcId;
        const src = savedSources.find((s) => s.id === id);
        const name = (src && src.display_name) || 'nguồn này';
        if (!confirm(`Xóa nguồn "${name}" khỏi danh sách đồng bộ?`)) return;
        await softDeleteSourceBatch([id], `nguồn "${name}"`);
      } else if (action === 'toggle-group') {
        const gKey = actEl.dataset.groupKey;
        if (expandedGroupKeys.has(gKey)) expandedGroupKeys.delete(gKey);
        else expandedGroupKeys.add(gKey);
        renderSourcesView();
      } else if (action === 'delete-group') {
        const gKey = actEl.dataset.groupKey;
        const groups = buildOriginGroups(savedSources);
        const group = groups.get(gKey);
        if (!group) return;
        if (!confirm(`Xóa cả nhóm nguồn gốc "${group.label}" gồm ${group.sources.length} Album/thư mục con?`)) return;
        await softDeleteSourceBatch(group.sources.map((s) => s.id), `nhóm "${group.label}" (${group.sources.length} nguồn)`);
      }
    });

    // Merge Organizer controls
    $('mergeThresholdChips').addEventListener('click', (e) => {
      const chip = e.target.closest('.chip[data-threshold]');
      if (!chip) return;
      mergeThreshold = Number(chip.dataset.threshold);
      $('mergeThresholdChips').querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c === chip));
      renderMergeView();
      $('badgeSmallCount').textContent = String(albums.filter((a) => a.isPersonalDrive && a.trackCount <= mergeThreshold).length);
    });
    $('mergeSearchInput').addEventListener('input', debouncedMergeRender);
    $('btnBulkScanDrive').addEventListener('click', bulkScanPersonalDriveAlbums);
    $('btnSmartAuditClean').addEventListener('click', smartAuditAndCleanLibrary);
    $('btnMergeSelectAll').addEventListener('click', () => {
      getFilteredMergeAlbums().filter((a) => a.isPersonalDrive).forEach((a) => mergeSelectedIds.add(a.id));
      renderMergeView();
    });
    $('btnMergeClearAll').addEventListener('click', () => { mergeSelectedIds.clear(); renderMergeView(); });
    $('mergeAlbumList').addEventListener('change', (e) => {
      const cb = e.target.closest('.merge-checkbox');
      if (!cb) return;
      if (cb.checked) mergeSelectedIds.add(cb.dataset.mergeId);
      else mergeSelectedIds.delete(cb.dataset.mergeId);
      updateMergeFloatingBar();
    });
    $('mergeAlbumList').addEventListener('click', (e) => {
      const copyBtn = e.target.closest('[data-copy-shared]');
      if (copyBtn) {
        copySharedAlbumToPersonalDrive(copyBtn.dataset.copyShared);
        return;
      }
      const exp = e.target.closest('[data-toggle-expand]');
      if (!exp) return;
      const id = exp.dataset.toggleExpand;
      if (mergeExpandedIds.has(id)) mergeExpandedIds.delete(id);
      else mergeExpandedIds.add(id);
      renderMergeView();
    });
    $('btnQuotaDismiss').addEventListener('click', hideQuotaRecoveryBanner);
    $('quotaTargetParentSelect').addEventListener('change', (e) => {
      const val = e.target.value;
      const newInput = $('quotaNewParentInput');
      if (val === '__NEW__') {
        newInput.classList.remove('hidden');
        newInput.focus();
      } else {
        newInput.classList.add('hidden');
        try { localStorage.setItem('music_c_copy_parent_folder_v1', val); } catch (_) {}
      }
    });
    $('btnQuotaCopyAlbum').addEventListener('click', async () => {
      if (!quotaRecoveryContext) return;
      const ctx = { ...quotaRecoveryContext };
      const sel = $('quotaTargetParentSelect');
      const selVal = sel ? sel.value : '';
      let parentFolderId = '';
      let parentFolderName = '';
      let newParentFolderName = '';
      if (selVal === '__NEW__') {
        newParentFolderName = ($('quotaNewParentInput').value || '').trim();
        if (!newParentFolderName) {
          showToast('Vui lòng nhập tên thư mục cha mới trên Google Drive!', true);
          $('quotaNewParentInput').focus();
          return;
        }
      } else if (selVal) {
        parentFolderId = selVal;
        const opt = sel.options[sel.selectedIndex];
        parentFolderName = (opt && opt.dataset && opt.dataset.name) || '';
      }

      const btn = $('btnQuotaCopyAlbum');
      const prog = $('quotaRecoveryProgress');
      btn.disabled = true;
      prog.classList.remove('hidden');
      const result = await copySharedAlbumToPersonalDrive(ctx.albumId, {
        parentFolderId,
        parentFolderName,
        newParentFolderName,
        preferredOldRemoteFileId: ctx.oldRemoteFileId,
        preferredTrackTitle: ctx.trackTitle,
        reselectInLyrics: activeView === 'lyrics',
        autoPlayAfterCopy: true,
        onProgress: (msg) => {
          prog.textContent = msg;
        }
      });
      if (result && result.isComplete) {
        hideQuotaRecoveryBanner();
      } else {
        btn.disabled = false;
      }
    });

    $('btnOpenMergeModal').addEventListener('click', openMergeModal);
    $('btnCloseMergeModal').addEventListener('click', () => { if (!isMerging) $('mergeModal').classList.add('hidden'); });
    $('btnCancelMerge').addEventListener('click', () => { if (!isMerging) $('mergeModal').classList.add('hidden'); });
    $('mergeTargetMode').addEventListener('change', () => {
      const isNew = $('mergeTargetMode').value === 'new';
      $('mergeExistingBox').classList.toggle('hidden', isNew);
      $('mergeNewBox').classList.toggle('hidden', !isNew);
    });
    $('btnExecuteMerge').addEventListener('click', executeMergeAlbums);
    $('btnDeleteSelectedMerge').addEventListener('click', async () => {
      const ids = Array.from(mergeSelectedIds);
      if (ids.length === 0) return;
      if (!confirm(`Xóa mềm ${ids.length} nguồn Album đã chọn khỏi thư viện đồng bộ (không xóa file trên Drive)?`)) return;
      try {
        await softDeleteSourcesOnSupabase(ids);
        mergeSelectedIds.clear();
        await refreshAll();
        showToast(`Đã xóa ${ids.length} nguồn Album.`);
      } catch (e) {
        showToast('Lỗi xóa nguồn: ' + e.message, true);
      }
    });

    // Lyrics Studio controls
    $('lyricsSearchInput').addEventListener('input', debouncedLyricsRender);
    $('lyricsAlbumFilter').addEventListener('change', async (e) => {
      lyricsAlbumFilter = e.target.value || 'all';
      renderLyricsTrackList();
      if (lyricsAlbumFilter !== 'all') {
        const alb = albums.find((a) => a.id === lyricsAlbumFilter);
        if (alb && alb.trackCount === 0 && alb.driveTarget && hasValidDriveToken()) {
          await liveScanAlbumFromDrive(alb, { interactive: false });
        }
      }
    });
    $('lyricsFilterChips').addEventListener('click', (e) => {
      const chip = e.target.closest('.chip[data-lfilter]');
      if (!chip) return;
      lyricsFilter = chip.dataset.lfilter;
      $('lyricsFilterChips').querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c === chip));
      renderLyricsTrackList();
    });
    $('lyricsTrackList').addEventListener('click', async (e) => {
      const scanAlbBtn = e.target.closest('[data-lyrics-scan-album]');
      if (scanAlbBtn) {
        e.stopPropagation();
        const alb = albums.find((a) => a.id === scanAlbBtn.dataset.lyricsScanAlbum);
        if (alb) await liveScanAlbumFromDrive(alb, { interactive: true });
        return;
      }
      const focusBtn = e.target.closest('[data-ly-album-focus]');
      if (focusBtn) {
        e.stopPropagation();
        lyricsAlbumFilter = focusBtn.dataset.lyAlbumFocus;
        $('lyricsAlbumFilter').value = lyricsAlbumFilter;
        renderLyricsTrackList();
        return;
      }
      const toggleHdr = e.target.closest('[data-ly-album-toggle]');
      if (toggleHdr) {
        const key = toggleHdr.dataset.lyAlbumToggle;
        if (lyricsCollapsedAlbums.has(key)) lyricsCollapsedAlbums.delete(key);
        else lyricsCollapsedAlbums.add(key);
        renderLyricsTrackList();
        return;
      }
      const item = e.target.closest('[data-ly-track-id]');
      if (item) selectTrackForLyrics(item.dataset.lyTrackId);
    });
    $('btnLyPlayTrack').addEventListener('click', () => {
      const track = allTracks.find((t) => t.id === selectedLyricsTrackId);
      if (track) playTrackList([track], 0);
    });
    $('btnSearchLrclib').addEventListener('click', searchLrclib);
    $('btnSearchAiLyrics').addEventListener('click', searchLyricsWithAi);
    $('btnAiTranscribeAudio').addEventListener('click', transcribeCurrentTrackWithAi);
    $('lrclibResultsBox').addEventListener('click', (e) => {
      if (e.target.closest('[data-open-ai-keys]')) {
        switchView('settings');
        switchSettingsSubtab('keys');
        return;
      }
      if (e.target.closest('[data-load-ai-lyrics]')) {
        const parsed = window.__aiLastLyricsResult;
        if (!parsed || !parsed.lyrics) return;
        $('lyEditorTextarea').value = parsed.lyrics;
        stopTapSync();
        renderKaraokePreview();
        showToast('Đã nạp lời bài hát từ AI — bạn có thể bấm Bật Tap-Sync (Space) hoặc Lưu & Khóa Studio!');
        return;
      }
      if (e.target.closest('[data-ai-search-lrclib]')) {
        const parsed = window.__aiLastLyricsResult;
        if (!parsed) return;
        if (parsed.cleanTitle) $('lrclibTitle').value = parsed.cleanTitle;
        if (parsed.cleanArtist) $('lrclibArtist').value = parsed.cleanArtist;
        $('lrclibAlbum').value = '';
        searchLrclib();
        return;
      }
      const btn = e.target.closest('[data-load-lrclib]');
      if (!btn) return;
      const item = (window.__lrclibLastResults || [])[Number(btn.dataset.loadLrclib)];
      if (!item) return;
      $('lyEditorTextarea').value = item.syncedLyrics || item.plainLyrics || '';
      stopTapSync();
      renderKaraokePreview();
      showToast('Đã nạp lời từ LRCLIB vào khung biên tập!');
    });
    $('lyEditorTextarea').addEventListener('input', renderKaraokePreview);
    $('btnStripTimestamps').addEventListener('click', () => {
      $('lyEditorTextarea').value = stripLrcTimestamps($('lyEditorTextarea').value);
      renderKaraokePreview();
    });
    $('karaokePreviewBox').addEventListener('click', (e) => {
      const line = e.target.closest('.karaoke-line');
      if (!line || !line.dataset.kSec) return;
      // Block seeking if another track (or no track) is currently playing!
      const playingTrack = queueIndex >= 0 ? queue[queueIndex] : null;
      if (!playingTrack || !selectedLyricsTrackId || playingTrack.id !== selectedLyricsTrackId) {
        showToast('Đang phát bài khác — hãy bấm "Phát bài này" để tua đúng bài đang biên tập.', true);
        return;
      }
      const sec = Number(line.dataset.kSec);
      if (Number.isFinite(sec)) {
        seekTrackRelativeSec(sec);
        if (audioEl.paused) audioEl.play().catch(() => {});
      }
    });
    $('btnToggleTapSync').addEventListener('click', toggleTapSync);
    $('btnTapStampNow').addEventListener('click', stampTapSyncCurrentLine);
    $('btnTapUndo').addEventListener('click', undoTapSyncLine);
    $('btnSeekBack3').addEventListener('click', () => { seekTrackRelativeSec(Math.max(0, getTrackRelativeCurrentSec() - 3)); });
    $('btnSeekFwd3').addEventListener('click', () => { seekTrackRelativeSec(getTrackRelativeCurrentSec() + 3); });
    document.querySelectorAll('[data-offset]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const delta = Number(btn.dataset.offset || 0);
        $('lyEditorTextarea').value = shiftLrcOffset($('lyEditorTextarea').value, delta);
        renderKaraokePreview();
        showToast(`Đã dịch mốc LRC ${delta > 0 ? '+' : ''}${delta}ms`);
      });
    });
    $('btnLySaveLocked').addEventListener('click', saveLyricsStudioLocked);
    $('btnLySaveLockedBottom').addEventListener('click', saveLyricsStudioLocked);

    // Settings, E2E Vault & TV Pairing controls
    $('btnSaveAppSettings').addEventListener('click', () => saveSettingsToCloud(undefined));
    $('syncPassphrase').addEventListener('keydown', (e) => { if (e.key === 'Enter') unlockVault(false); });
    $('btnUnlockVault').addEventListener('click', () => unlockVault(false));
    $('btnSaveVaultTop').addEventListener('click', saveVaultToCloud);
    $('btnSaveVaultBottom').addEventListener('click', saveVaultToCloud);
    $('rememberPassSession').addEventListener('change', () => {
      if (!$('rememberPassSession').checked) {
        sessionStorage.removeItem(SESSION_PASS_KEY);
      } else {
        const pass = $('syncPassphrase').value.trim();
        if (pass.length >= 4 && isVaultUnlocked) sessionStorage.setItem(SESSION_PASS_KEY, pass);
      }
    });
    $('btnAddAiKeys').addEventListener('click', addAiKeysFromForm);
    $('aiKeysList').addEventListener('click', (e) => {
      const delBtn = e.target.closest('[data-remove-ai-idx]');
      if (!delBtn) return;
      removeAiKeyByIndex(Number(delBtn.dataset.removeAiIdx));
    });
    $('tvPairCode').addEventListener('keydown', (e) => { if (e.key === 'Enter') approveTvPairing(); });
    $('btnApproveTv').addEventListener('click', approveTvPairing);

    // Player, Sheet & Queue bindings
    $('btnPlayPause').addEventListener('click', togglePlayPause);
    $('btnMiniPlayPause').addEventListener('click', togglePlayPause);
    $('btnSheetPlayPause').addEventListener('click', togglePlayPause);
    $('btnNext').addEventListener('click', playNextTrack);
    $('btnMiniNext').addEventListener('click', playNextTrack);
    $('btnSheetNext').addEventListener('click', playNextTrack);
    $('btnPrev').addEventListener('click', playPrevTrack);
    $('btnSheetPrev').addEventListener('click', playPrevTrack);
    $('btnShuffle').addEventListener('click', toggleShuffleState);
    $('btnSheetShuffle').addEventListener('click', toggleShuffleState);
    $('btnRepeat').addEventListener('click', toggleRepeatState);
    $('btnSheetRepeat').addEventListener('click', toggleRepeatState);

    $('miniOpenSheetArea').addEventListener('click', () => $('nowPlayingSheet').classList.remove('hidden'));
    $('btnCloseSheet').addEventListener('click', () => $('nowPlayingSheet').classList.add('hidden'));
    $('btnOpenQueue').addEventListener('click', () => { renderQueueDrawer(); $('queueDrawer').classList.remove('hidden'); });
    $('btnSheetOpenQueue').addEventListener('click', () => { renderQueueDrawer(); $('queueDrawer').classList.remove('hidden'); });
    $('btnCloseQueue').addEventListener('click', () => $('queueDrawer').classList.add('hidden'));
    $('queueDrawer').addEventListener('click', (e) => { if (e.target === $('queueDrawer')) $('queueDrawer').classList.add('hidden'); });
    $('queueListBox').addEventListener('click', (e) => {
      const row = e.target.closest('[data-queue-idx]');
      if (!row) return;
      queueIndex = Number(row.dataset.queueIdx);
      loadAndPlayCurrentTrack();
    });

    const openLyricsForPlaying = () => {
      const cur = queueIndex >= 0 ? queue[queueIndex] : null;
      $('nowPlayingSheet').classList.add('hidden');
      switchView('lyrics');
      if (cur) selectTrackForLyrics(cur.id);
    };
    $('btnOpenLyricsFromPlayer').addEventListener('click', openLyricsForPlaying);
    $('btnSheetOpenLyrics').addEventListener('click', openLyricsForPlaying);

    const openPeqView = () => {
      $('nowPlayingSheet').classList.add('hidden');
      switchView('peq');
    };
    if ($('btnOpenPeqFromPlayer')) $('btnOpenPeqFromPlayer').addEventListener('click', openPeqView);
    if ($('btnSheetOpenPeq')) $('btnSheetOpenPeq').addEventListener('click', openPeqView);

    // PEQ Studio event bindings
    if ($('peqEnabledToggle')) {
      $('peqEnabledToggle').addEventListener('change', (e) => {
        updatePeqStateAndApply((s) => { s.enabled = Boolean(e.target.checked); });
      });
    }
    if ($('peqPresetNameInput')) {
      $('peqPresetNameInput').addEventListener('input', (e) => {
        peqState.presetName = e.target.value;
        persistStudioPeqState();
      });
    }
    if ($('peqPreampSlider')) {
      $('peqPreampSlider').addEventListener('input', (e) => {
        updatePeqStateAndApply((s) => {
          s.preampDb = Number(e.target.value) || 0;
          s.enabled = true;
        });
      });
    }
    if ($('btnPeqAutoPreamp')) {
      $('btnPeqAutoPreamp').addEventListener('click', () => {
        const rec = recommendPeqPreampDbJs(peqState.bands, 48000, 0.5);
        updatePeqStateAndApply((s) => {
          s.preampDb = rec;
          s.enabled = true;
        });
        showToast(`Đã tự tính Preamp chống clipping: ${rec.toFixed(1)} dB`);
      });
    }
    if ($('btnPeqResetFlat')) {
      $('btnPeqResetFlat').addEventListener('click', () => {
        updatePeqStateAndApply((s) => {
          s.presetId = null;
          s.presetName = 'Phẳng (Flat)';
          s.preampDb = 0;
          s.bands = [];
        });
        showToast('Đã đặt lại PEQ về phẳng (0 dB).');
      });
    }
    if ($('btnAddPeqBand')) {
      $('btnAddPeqBand').addEventListener('click', () => {
        if (peqState.bands.length >= PEQ_MAX_BANDS) return;
        updatePeqStateAndApply((s) => {
          s.enabled = true;
          s.bands.push({ freqHz: 1000, gainDb: 0, q: 1.41, filterType: 'PEAK', enabled: true });
        });
      });
    }
    if ($('peqBandsList')) {
      $('peqBandsList').addEventListener('change', (e) => {
        const row = e.target.closest('.peq-band-row');
        if (!row) return;
        const idx = Number(row.dataset.peqIdx);
        if (!Number.isInteger(idx) || !peqState.bands[idx]) return;
        const field = e.target.dataset.peqField;
        if (!field) return;
        updatePeqStateAndApply((s) => {
          const b = { ...s.bands[idx] };
          if (field === 'enabled') b.enabled = Boolean(e.target.checked);
          else if (field === 'filterType') b.filterType = e.target.value;
          else if (field === 'freqHz') b.freqHz = Number(e.target.value) || 1000;
          else if (field === 'gainDb') b.gainDb = Number(e.target.value) || 0;
          else if (field === 'q') b.q = Number(e.target.value) || 1.41;
          s.bands[idx] = sanitizePeqBandJs(b);
        });
      });
      $('peqBandsList').addEventListener('click', (e) => {
        const rmBtn = e.target.closest('[data-peq-remove]');
        if (!rmBtn) return;
        const idx = Number(rmBtn.dataset.peqRemove);
        if (!Number.isInteger(idx)) return;
        updatePeqStateAndApply((s) => { s.bands.splice(idx, 1); });
      });
    }
    if ($('btnSavePeqCloud')) {
      $('btnSavePeqCloud').addEventListener('click', savePeqPresetToCloud);
    }
    if ($('btnExportPeqTxt')) {
      $('btnExportPeqTxt').addEventListener('click', () => {
        if (peqState.bands.length === 0) return showToast('Chưa có filter PEQ để xuất.', true);
        const name = (peqState.presetName || 'Music-C_PEQ').replace(/[\\/:*?"<>|]+/g, ' ').trim() || 'Music-C_PEQ';
        const txt = exportAutoEqTextJs(name, peqState.preampDb, peqState.bands);
        downloadTextFile(`${name} ParametricEQ.txt`, txt);
        showToast(`Đã xuất file "${name} ParametricEQ.txt"!`);
      });
    }
    if ($('btnImportPeqFile') && $('peqImportFileInput')) {
      $('btnImportPeqFile').addEventListener('click', () => $('peqImportFileInput').click());
      $('peqImportFileInput').addEventListener('change', async (e) => {
        const file = e.target.files && e.target.files[0];
        if (!file) return;
        const text = await file.text();
        const fallbackName = file.name.replace(/\.txt$/i, '').replace(/ParametricEQ/i, '').trim();
        const parsed = parseAutoEqTextJs(text, fallbackName);
        if (parsed.bands.length === 0) {
          showToast('Không tìm thấy filter hợp lệ trong file AutoEq (.txt).', true);
        } else {
          updatePeqStateAndApply((s) => {
            s.enabled = true;
            s.presetId = null;
            s.presetName = parsed.suggestedName || fallbackName || 'Imported AutoEq';
            s.preampDb = parsed.preampDb;
            s.bands = parsed.bands;
          });
          showToast(`Đã nhập "${peqState.presetName}" (${parsed.bands.length} filter, Preamp ${parsed.preampDb.toFixed(1)} dB)!`);
        }
        e.target.value = '';
      });
    }
    if ($('btnImportPeqPaste')) {
      $('btnImportPeqPaste').addEventListener('click', () => {
        const raw = prompt('Dán nội dung AutoEq / Equalizer APO (.txt):\n(Ví dụ: Preamp: -6.2 dB + Filter 1: ON PK Fc 105 Hz Gain 4.5 dB Q 0.70)');
        if (!raw || !raw.trim()) return;
        const parsed = parseAutoEqTextJs(raw);
        if (parsed.bands.length === 0) {
          return showToast('Nội dung không có dòng Filter hợp lệ (VD: Filter 1: ON PK Fc 100 Hz Gain 3.0 dB Q 1.0).', true);
        }
        updatePeqStateAndApply((s) => {
          s.enabled = true;
          s.presetId = null;
          s.presetName = parsed.suggestedName || 'AutoEq (Dán text)';
          s.preampDb = parsed.preampDb;
          s.bands = parsed.bands;
        });
        showToast(`Đã áp dụng ${parsed.bands.length} filter PEQ (Preamp ${parsed.preampDb.toFixed(1)} dB)!`);
      });
    }
    if ($('peqSyncedList')) {
      $('peqSyncedList').addEventListener('click', (e) => {
        const applyBtn = e.target.closest('[data-apply-synced-peq]');
        if (applyBtn) {
          const entry = getSyncedPeqEntries().find((p) => p.id === applyBtn.dataset.applySyncedPeq);
          if (!entry) return;
          updatePeqStateAndApply((s) => {
            s.enabled = true;
            s.presetId = entry.id;
            s.presetName = entry.name;
            s.preampDb = entry.preampDb;
            s.bands = entry.bands.map((b) => ({ ...b }));
          });
          showToast(`Đã kích hoạt Preset PEQ "${entry.name}" trên Web Audio!`);
          return;
        }
        const delBtn = e.target.closest('[data-delete-synced-peq]');
        if (delBtn) {
          deleteSyncedPeqPreset(delBtn.dataset.deleteSyncedPeq);
        }
      });
    }
    if ($('peqCatalogSearch')) {
      $('peqCatalogSearch').addEventListener('input', (e) => {
        peqCatalogQuery = e.target.value || '';
        renderPeqView();
      });
    }
    if ($('peqCatalogFormChips')) {
      $('peqCatalogFormChips').addEventListener('click', (e) => {
        const chip = e.target.closest('.chip[data-peq-form]');
        if (!chip) return;
        peqCatalogForm = chip.dataset.peqForm || 'all';
        $('peqCatalogFormChips').querySelectorAll('.chip').forEach((c) => {
          c.classList.toggle('active', c.dataset.peqForm === peqCatalogForm);
        });
        renderPeqView();
      });
    }
    if ($('peqCatalogGrid')) {
      $('peqCatalogGrid').addEventListener('click', (e) => {
        const card = e.target.closest('[data-apply-catalog-peq]');
        if (!card) return;
        const entry = BUILT_IN_AUTOEQ_CATALOG_JS.find((x) => x.id === card.dataset.applyCatalogPeq);
        if (!entry) return;
        updatePeqStateAndApply((s) => {
          s.enabled = true;
          s.presetId = null;
          s.presetName = `${entry.brand} ${entry.modelName}`;
          s.preampDb = entry.preampDb;
          s.bands = entry.bands.map((b) => ({ ...b }));
        });
        showToast(`Đã áp dụng hồ sơ AutoEq "${entry.brand} ${entry.modelName}" (${entry.bands.length} filter)!`);
      });
    }

    // CUE Sheet Quick Editor Modal bindings
    if ($('btnManageDetailCue')) {
      $('btnManageDetailCue').addEventListener('click', () => {
        if (openAlbumId) openCueEditorModal(openAlbumId);
      });
    }
    if ($('btnCloseCueModal')) {
      $('btnCloseCueModal').addEventListener('click', () => $('cueEditorModal').classList.add('hidden'));
    }
    if ($('btnCancelCueModal')) {
      $('btnCancelCueModal').addEventListener('click', () => $('cueEditorModal').classList.add('hidden'));
    }
    if ($('btnApplyCueEdits')) {
      $('btnApplyCueEdits').addEventListener('click', () => {
        applyCueEditsToStudio();
        $('cueEditorModal').classList.add('hidden');
      });
    }
    if ($('btnDownloadCueFile')) {
      $('btnDownloadCueFile').addEventListener('click', downloadEditedCueFile);
    }

    // Volume & Seek
    audioEl.volume = lastVolume;
    $('volumeSlider').addEventListener('input', (e) => {
      const v = Number(e.target.value);
      audioEl.volume = v;
      audioEl.muted = v === 0;
      if (v > 0) lastVolume = v;
    });
    $('btnMute').addEventListener('click', () => {
      audioEl.muted = !audioEl.muted;
      $('volumeSlider').value = audioEl.muted ? '0' : String(lastVolume);
    });

    [$('seekSlider'), $('sheetSeekSlider')].forEach((slider) => {
      slider.addEventListener('input', () => {
        isSeeking = true;
        const relDur = getTrackRelativeDurationSec();
        if (relDur > 0) {
          const target = (Number(slider.value) / 1000) * relDur;
          $('timeCurrent').textContent = formatTime(target);
          $('sheetTimeCurrent').textContent = formatTime(target);
        }
      });
      slider.addEventListener('change', () => {
        const relDur = getTrackRelativeDurationSec();
        if (relDur > 0) {
          seekTrackRelativeSec((Number(slider.value) / 1000) * relDur);
        }
        isSeeking = false;
      });
    });

    audioEl.addEventListener('timeupdate', () => {
      const currentTrack = queueIndex >= 0 ? queue[queueIndex] : null;
      const cueBounds = getActiveCueBounds(currentTrack);
      if (cueBounds.isCue && cueBounds.endSec !== null && !audioEl.paused && audioEl.currentTime >= cueBounds.endSec - 0.08) {
        if (repeatMode === 'one') {
          audioEl.currentTime = cueBounds.startSec;
          audioEl.play().catch(() => {});
        } else {
          playNextTrack();
        }
        return;
      }

      syncKaraokeHighlight();
      const relDur = getTrackRelativeDurationSec();
      if (isSeeking || relDur <= 0) return;
      const relCur = getTrackRelativeCurrentSec();
      const ratio = Math.max(0, Math.min(1, relCur / relDur));
      const curStr = formatTime(relCur);
      const totStr = formatTime(relDur);
      const val = String(Math.round(ratio * 1000));
      $('timeCurrent').textContent = curStr;
      $('timeTotal').textContent = totStr;
      $('seekSlider').value = val;
      $('sheetTimeCurrent').textContent = curStr;
      $('sheetTimeTotal').textContent = totStr;
      $('sheetSeekSlider').value = val;
      $('miniProgressLine').style.width = (ratio * 100).toFixed(2) + '%';
    });
    audioEl.addEventListener('play', () => {
      updatePlayPauseIcons(true);
      if (peqState.enabled || webAudioCtx) {
        applyWebAudioPeq();
      }
    });
    audioEl.addEventListener('pause', () => updatePlayPauseIcons(false));
    audioEl.addEventListener('ended', () => {
      const currentTrack = queueIndex >= 0 ? queue[queueIndex] : null;
      const cueBounds = getActiveCueBounds(currentTrack);
      if (repeatMode === 'one') {
        audioEl.currentTime = cueBounds.isCue ? cueBounds.startSec : 0;
        audioEl.play().catch(() => {});
      } else {
        playNextTrack();
      }
    });

    // Keyboard shortcuts
    document.addEventListener('keydown', (e) => {
      const tag = (document.activeElement && document.activeElement.tagName || '').toLowerCase();
      const isTyping = tag === 'input' || tag === 'textarea' || tag === 'select';

      if (tapSyncActive && activeView === 'lyrics' && !isTyping) {
        if (e.code === 'Space') {
          e.preventDefault();
          stampTapSyncCurrentLine();
          return;
        }
        if (e.code === 'ArrowLeft') {
          e.preventDefault();
          seekTrackRelativeSec(Math.max(0, getTrackRelativeCurrentSec() - 3));
          return;
        }
        if (e.code === 'ArrowRight') {
          e.preventDefault();
          seekTrackRelativeSec(getTrackRelativeCurrentSec() + 3);
          return;
        }
      }

      if (e.code === 'Space' && !isTyping && tag !== 'button' && session) {
        e.preventDefault();
        togglePlayPause();
      }
    });

    // PWA Install Prompt
    const triggerInstall = async () => {
      if (!deferredPwaPrompt) return;
      deferredPwaPrompt.prompt();
      const res = await deferredPwaPrompt.userChoice;
      if (res && res.outcome === 'accepted') {
        $('btnInstallPwa').classList.add('hidden');
        $('btnPopoverInstallPwa').classList.add('hidden');
        showToast('Đang cài đặt Music-C Studio lên máy!');
      }
      deferredPwaPrompt = null;
    };
    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      deferredPwaPrompt = e;
      $('btnInstallPwa').classList.remove('hidden');
      $('btnPopoverInstallPwa').classList.remove('hidden');
    });
    $('btnInstallPwa').addEventListener('click', triggerInstall);
    $('btnPopoverInstallPwa').addEventListener('click', triggerInstall);
  }

  (async function boot() {
    bindEvents();
    updatePeqPlayerIndicator();

    if (!window.crypto || !window.crypto.subtle) {
      ['cryptoWarningAuth', 'cryptoWarningVault', 'cryptoWarningTv'].forEach((id) => {
        const el = $(id);
        if (el) el.classList.remove('hidden');
      });
    }

    $('googleWebClientIdInput').value = localStorage.getItem(STORAGE_GDRIVE_CLIENT_ID) || '';
    loadDriveAuthFromSession();
    setupServiceWorkerBridge();

    // Parse ?tvPair= query param (for Android TV QR scans, both v1 8-char and v2 12-char)
    try {
      const urlParams = new URLSearchParams(window.location.search || '');
      const qrPairRaw = urlParams.get('tvPair') || urlParams.get('tvpair');
      if (qrPairRaw) {
        const parsed = parseTvPairingInput(qrPairRaw);
        if (parsed) pendingTvPairCode = parsed.displayCode;
      }
    } catch (_) {}

    const savedPass = sessionStorage.getItem(SESSION_PASS_KEY);
    if (savedPass) $('syncPassphrase').value = savedPass;

    try {
      const saved = localStorage.getItem(STORAGE_SESSION_KEY);
      if (saved) {
        session = JSON.parse(saved);
        if (session && session.access_token && session.user && session.user.id) {
          enterStudio();
          await refreshAll();
          if (savedPass && savedPass.length >= 4 && currentSettingsRow && currentSettingsRow.encrypted_secrets_vault) {
            await unlockVault(true);
          }
        }
      }
    } catch (_) {}

    applyPendingTvPairUi();
  })();
}
