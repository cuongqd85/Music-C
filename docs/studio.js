'use strict';

// ===================== SHARED CONFIG (matches docs/companion.html) =====================
const SUPABASE_URL = 'https://ukyqmabaqqlbumqevofg.supabase.co';
const SUPABASE_KEY = 'sb_publishable_GcDqKvFcCMr4Czhemmpfnw_gYroRMkU';
const STORAGE_SESSION_KEY = 'music_c_companion_session_v1';
const STORAGE_GDRIVE_CLIENT_ID = 'music_c_web_gdrive_client_id_v1';
const STORAGE_GDRIVE_LINKED_FLAG = 'music_c_web_gdrive_linked_v1';
const SESSION_GDRIVE_TOKEN_KEY = 'music_c_web_gdrive_token_v1';
const DEFAULT_GOOGLE_WEB_CLIENT_ID = '907521549005-8868j3fgltj8q81uqu8kgsdu0o2fhdfk.apps.googleusercontent.com';

const GDRIVE_SCOPE = 'https://www.googleapis.com/auth/drive';
const AUDIO_EXT_RE = /\.(mp3|flac|wav|m4a|ogg|opus|aac|wma|aiff|alac)$/i;

const SVG_PLAY = '<polygon points="6 4 20 12 6 20 6 4" fill="currentColor" stroke="none"/>';
const SVG_PAUSE = '<rect x="6" y="4" width="4" height="16" rx="1" fill="currentColor" stroke="none"/><rect x="14" y="4" width="4" height="16" rx="1" fill="currentColor" stroke="none"/>';

// ===================== PURE HELPERS (100% parity with Android LyricsSyncCodec.kt) =====================
function normalizeKeyPart(raw) {
  return String(raw || '').trim().toLowerCase().replace(/\s+/g, ' ');
}

function buildTrackFingerprint(provider, remoteFileId, title = '', artist = '') {
  const cleanProvider = String(provider || '').trim().toLowerCase();
  const cleanRemoteId = String(remoteFileId || '').trim();
  if (cleanProvider && cleanProvider !== 'local' && cleanRemoteId) {
    return `${cleanProvider}:${cleanRemoteId}`;
  }
  const normTitle = normalizeKeyPart(title);
  const normArtist = normalizeKeyPart(artist);
  return `local:${normTitle}|${normArtist}`;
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

if (typeof module !== 'undefined' && module.exports) {
  module.exports = {
    buildTrackFingerprint,
    parseLrcLines,
    stripLrcTimestamps,
    shiftLrcOffset,
    formatLrcTimestamp,
    resolveUniqueFileName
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

  let activeView = 'library';
  let librarySubtab = 'albums'; // 'albums' | 'tracks' | 'favorites'
  let libraryFilter = 'all';
  let openAlbumId = null;

  // Drive OAuth state
  let driveAuth = { accessToken: '', expiresAtMs: 0, email: '', displayName: '' };
  let gisTokenClient = null;
  let deferredPwaPrompt = null;

  // Merge Organizer state
  let mergeThreshold = 2;
  let mergeSelectedIds = new Set();
  let mergeExpandedIds = new Set();
  let readOnlyAuditMap = new Map(); // albumId -> { status: 'playable' | 'blocked', count, error, folderId }
  let isMerging = false;

  // Lyrics Studio state
  let lyricsFilter = 'all';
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
    const fp = buildTrackFingerprint(track.provider, track.remote_file_id, track.title, track.artist);
    const row = lyricsByFingerprint.get(fp);
    if (!row) return { status: 'none', label: 'Chưa có', pillClass: 'muted', row: null, fp };
    const src = String(row.source || '').toLowerCase();
    const hasSynced = Boolean(row.synced_lrc && row.synced_lrc.trim());
    const hasPlain = Boolean(row.plain_lyrics && row.plain_lyrics.trim());
    if (src === 'studio_locked') {
      return { status: 'locked', label: 'Khóa Studio', pillClass: 'lock', row, fp };
    }
    if (hasSynced) return { status: 'lrc', label: 'Có LRC', pillClass: '', row, fp };
    if (hasPlain) return { status: 'plain', label: 'Lời thường', pillClass: 'warn', row, fp };
    return { status: 'none', label: 'Chưa có', pillClass: 'muted', row, fp };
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
    if (!res.ok) throw new Error(errMsg);
    return data;
  }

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
      showToast('Đăng nhập Music-C Studio thành công!');
    } catch (e) {
      showToast('Đăng nhập thất bại: ' + e.message, true);
    } finally {
      $('btnSignIn').disabled = false;
    }
  }

  function signOut() {
    session = null;
    localStorage.removeItem(STORAGE_SESSION_KEY);
    audioEl.pause();
    $('accountPopover').classList.add('hidden');
    $('authScreen').classList.remove('hidden');
    $('studioShell').classList.add('hidden');
    $('desktopPlayerBar').classList.add('hidden');
    $('mobileMiniPlayer').classList.add('hidden');
    $('mobileBottomNav').classList.add('hidden');
    showToast('Đã đăng xuất.');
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

  // ===================== GOOGLE DRIVE WEB OAUTH & API =====================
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
    if (!res.ok) throw new Error('Token Google Drive không hợp lệ hoặc đã hết hạn (HTTP ' + res.status + ').');
    const data = await res.json();
    return (data && data.user) || {};
  }

  function getEffectiveDriveClientId() {
    return (localStorage.getItem(STORAGE_GDRIVE_CLIENT_ID) || '').trim() || DEFAULT_GOOGLE_WEB_CLIENT_ID;
  }

  async function connectGoogleDrive(silent = false) {
    const clientId = getEffectiveDriveClientId();
    if (!clientId) {
      if (!silent) {
        switchView('settings');
        showToast('Chưa có Google Web OAuth Client ID.', true);
      }
      return;
    }
    if (!window.google || !window.google.accounts || !window.google.accounts.oauth2) {
      if (!silent) showToast('Đang tải thư viện Google OAuth, thử lại sau 2 giây...', true);
      return;
    }
    try {
      gisTokenClient = window.google.accounts.oauth2.initTokenClient({
        client_id: clientId,
        scope: GDRIVE_SCOPE,
        callback: async (tokenResp) => {
          if (!tokenResp || tokenResp.error || !tokenResp.access_token) {
            if (!silent) {
              showToast('Kết nối Google Drive bị hủy: ' + ((tokenResp && tokenResp.error) || 'unknown'), true);
            }
            return;
          }
          try {
            const user = await fetchDriveUserProfile(tokenResp.access_token);
            driveAuth = {
              accessToken: tokenResp.access_token,
              expiresAtMs: Date.now() + Number(tokenResp.expires_in || 3500) * 1000,
              email: user.emailAddress || '',
              displayName: user.displayName || ''
            };
            saveDriveAuthToSession();
            localStorage.setItem(STORAGE_GDRIVE_LINKED_FLAG, '1');
            updateDriveStatusUi();
            if (!silent) showToast('Đã kết nối Google Drive: ' + (driveAuth.email || 'OK'));
            if (openAlbumId) openAlbumDetail(openAlbumId);
          } catch (err) {
            if (!silent) showToast(err.message, true);
          }
        }
      });
      const wasLinked = localStorage.getItem(STORAGE_GDRIVE_LINKED_FLAG) === '1';
      gisTokenClient.requestAccessToken({ prompt: (silent || wasLinked || hasValidDriveToken()) ? '' : 'consent' });
    } catch (e) {
      if (!silent) showToast('Không khởi tạo được Google OAuth: ' + e.message, true);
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
      $('manualDriveTokenInput').value = '';
      updateDriveStatusUi();
      showToast('Đã kết nối Google Drive: ' + (driveAuth.email || 'OK'));
    } catch (e) {
      showToast(e.message, true);
    }
  }

  function disconnectGoogleDrive() {
    driveAuth = { accessToken: '', expiresAtMs: 0, email: '', displayName: '' };
    sessionStorage.removeItem(SESSION_GDRIVE_TOKEN_KEY);
    localStorage.removeItem(STORAGE_GDRIVE_LINKED_FLAG);
    updateDriveStatusUi();
    showToast('Đã ngắt kết nối Google Drive.');
  }

  async function gdriveFetchJson(url, options = {}) {
    if (!hasValidDriveToken()) {
      throw new Error('Phiên Google Drive chưa kết nối hoặc đã hết hạn.');
    }
    const headers = { Authorization: 'Bearer ' + driveAuth.accessToken, ...(options.headers || {}) };
    const res = await fetch(url, { ...options, headers });
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (_) {}
    if (!res.ok) {
      throw new Error((data && data.error && data.error.message) || ('Google Drive HTTP ' + res.status));
    }
    return data;
  }

  async function listDriveFolderFiles(folderId, audioOnly = true) {
    const files = [];
    let pageToken = '';
    const safeId = String(folderId).replace(/'/g, "\\'");
    const q = `'${safeId}' in parents and trashed = false`;
    do {
      const params = new URLSearchParams({
        q,
        fields: 'nextPageToken,files(id,name,mimeType,size,parents,thumbnailLink)',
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

  async function fetchAllSupaRows(basePath) {
    const all = [];
    const pageSize = 1000;
    let offset = 0;
    while (offset < 20000) {
      const sep = basePath.includes('?') ? '&' : '?';
      const batch = await supaFetch(`${basePath}${sep}limit=${pageSize}&offset=${offset}`, {
        headers: authHeaders()
      });
      if (!Array.isArray(batch) || batch.length === 0) break;
      all.push(...batch);
      if (batch.length < pageSize) break;
      offset += pageSize;
    }
    return all;
  }

  // ===================== DATA SYNC & AGGREGATION =====================
  async function refreshAll() {
    if (!session) return;
    try {
      const [sourcesData, tracksData, lyricsData] = await Promise.all([
        fetchAllSupaRows('/rest/v1/saved_sources?deleted_at=is.null&order=updated_at.desc'),
        fetchAllSupaRows('/rest/v1/tracks?deleted_at=is.null&order=album.asc,title.asc'),
        fetchAllSupaRows('/rest/v1/track_lyrics?deleted_at=is.null').catch(() => [])
      ]);
      savedSources = Array.isArray(sourcesData) ? sourcesData : [];
      allTracks = Array.isArray(tracksData) ? tracksData : [];
      lyricsByFingerprint = new Map();
      if (Array.isArray(lyricsData)) {
        for (const row of lyricsData) {
          if (row && row.track_fingerprint) lyricsByFingerprint.set(row.track_fingerprint, row);
        }
      }
      rebuildAlbums();
      renderAllViews();
    } catch (e) {
      if (String(e.message).includes('JWT') || String(e.message).includes('401')) {
        showToast('Phiên đăng nhập hết hạn, vui lòng đăng nhập lại.', true);
        signOut();
      } else {
        showToast('Lỗi đồng bộ Supabase: ' + e.message, true);
      }
    }
  }

  function rebuildAlbums() {
    const tracksBySource = new Map();
    for (const t of allTracks) {
      const key = t.saved_source_id || ('__album__:' + (t.album || 'Unknown Album'));
      if (!tracksBySource.has(key)) tracksBySource.set(key, []);
      tracksBySource.get(key).push(t);
    }

    const list = [];
    const used = new Set();

    for (const src of savedSources) {
      if (src.source_type === 'local_folder') continue;
      const srcTracks = tracksBySource.get(src.id) || [];
      used.add(src.id);
      list.push({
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
      });
    }

    for (const [key, tList] of tracksBySource.entries()) {
      if (used.has(key)) continue;
      const first = tList[0];
      list.push({
        id: key,
        name: (first && first.album) || 'Album khác',
        source: null,
        remoteId: null,
        remotePath: first ? first.provider : '',
        streamUrl: null,
        isPersonalDrive: false,
        tracks: tList,
        trackCount: tList.length,
        updatedAt: (first && first.updated_at) || '',
        artworkUrl: (tList.find((t) => t.artwork_url) || {}).artwork_url || null
      });
    }

    albums = list;
  }

  function renderAllViews() {
    $('badgeAlbumCount').textContent = String(albums.length);
    const smallCount = albums.filter((a) => a.isPersonalDrive && a.trackCount <= mergeThreshold).length;
    $('badgeSmallCount').textContent = String(smallCount);

    let lockedCount = 0;
    for (const row of lyricsByFingerprint.values()) {
      if (String(row.source || '').toLowerCase() === 'studio_locked') lockedCount++;
    }
    $('badgeLockedLyrics').textContent = String(lockedCount);

    const personalCount = albums.filter((a) => a.isPersonalDrive).length;
    $('syncStatsBox').innerHTML =
      `Đã đồng bộ <b>${savedSources.length}</b> nguồn (<b>${personalCount}</b> thư mục Google Drive cá nhân), <b>${allTracks.length}</b> bài hát và <b>${lyricsByFingerprint.size}</b> bản Lyric (<b>${lockedCount}</b> khóa Studio).`;

    renderLibraryView();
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
      merge: 'Gom Album',
      lyrics: 'Lyrics Studio',
      settings: 'Cài đặt'
    };
    $('topbarTitle').textContent = titles[view] || 'Music-C Studio';
    $('btnTopbarBack').classList.toggle('hidden', !(view === 'library' && openAlbumId));

    ['library', 'merge', 'lyrics', 'settings'].forEach((v) => {
      $('view' + v.charAt(0).toUpperCase() + v.slice(1)).classList.toggle('hidden', v !== view);
    });
    document.querySelectorAll('.nav-btn, .mobile-nav-item').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.view === view);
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

  function renderTrackRowsInto(container, displayTracks, fullListForQueue) {
    if (!displayTracks || displayTracks.length === 0) {
      container.innerHTML = `<div class="card"><div class="sub">Chưa có bài hát nào phù hợp.</div></div>`;
      return;
    }
    const currentId = queueIndex >= 0 && queue[queueIndex] ? queue[queueIndex].id : null;
    container.innerHTML = displayTracks.map((t, idx) => {
      const isPlaying = currentId && currentId === t.id;
      const fmt = detectFormatBadge(t.mime_type, t.title || t.remote_file_id);
      const dur = formatDurationMs(t.duration_ms);
      const ly = getTrackLyricsStatus(t);
      const lyBadge = ly.status !== 'none' ? `<span class="pill ${ly.pillClass}" style="font-size:10px;padding:1px 6px;">${ly.label}</span>` : '';
      return `
        <div class="track-row ${isPlaying ? 'playing' : ''}" data-track-id="${escapeHtml(t.id)}" data-row-idx="${idx}">
          <div class="track-num">${isPlaying ? '▶' : (idx + 1)}</div>
          <div class="track-body">
            <div class="track-title" title="${escapeHtml(t.title)}">${escapeHtml(t.title)}</div>
            <div class="track-sub">
              <span>${escapeHtml(t.artist || 'Nghệ sĩ chưa rõ')}</span>
              <span>·</span>
              <span class="pill muted" style="font-size:10px;padding:1px 6px;">${fmt}</span>
              ${dur ? `<span>· ${dur}</span>` : ''}
              ${lyBadge}
            </div>
          </div>
          <div class="track-actions">
            <button class="icon-btn" data-open-lyrics="${escapeHtml(t.id)}" title="Mở trong Lyrics Studio">
              <svg class="ico ico-sm" viewBox="0 0 24 24"><path d="M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3Z"/><path d="M19 10v1a7 7 0 0 1-14 0v-1"/></svg>
            </button>
          </div>
        </div>
      `;
    }).join('');
    container._tracksRef = fullListForQueue || displayTracks;
  }

  async function openAlbumDetail(albumId) {
    openAlbumId = albumId;
    const alb = albums.find((a) => a.id === albumId);
    if (!alb) return closeAlbumDetail();

    $('libraryBrowserWrap').classList.add('hidden');
    $('albumDetailWrap').classList.remove('hidden');
    $('btnTopbarBack').classList.remove('hidden');
    $('topbarTitle').textContent = alb.name;
    $('detailTrackSearch').value = '';
    renderAlbumDetail(albumId);

    if (alb.trackCount === 0 && alb.isPersonalDrive && alb.remoteId && hasValidDriveToken()) {
      await liveScanAlbumFromDrive(alb);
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
    $('detailAlbumTitle').textContent = alb.name;
    $('detailAlbumPath').textContent = alb.remotePath || '';
    $('btnScanDetailDrive').classList.toggle('hidden', !(alb.isPersonalDrive && alb.remoteId));
    $('btnRenameDetailAlbum').classList.toggle('hidden', !alb.source);
    $('btnDeleteDetailAlbum').classList.toggle('hidden', !alb.source);

    const q = ($('detailTrackSearch').value || '').trim().toLowerCase();
    const filtered = q
      ? alb.tracks.filter((t) =>
          String(t.title || '').toLowerCase().includes(q) ||
          String(t.artist || '').toLowerCase().includes(q)
        )
      : alb.tracks;
    renderTrackRowsInto($('detailTracksList'), filtered, filtered);
  }

  async function liveScanAlbumFromDrive(alb) {
    if (!hasValidDriveToken()) {
      return showToast('Hãy kết nối Google Drive trước để quét thư mục này.', true);
    }
    const btn = $('btnScanDetailDrive');
    btn.disabled = true;
    try {
      const files = await listDriveFolderFiles(alb.remoteId, true);
      const nowIso = new Date().toISOString();
      const mapped = files.map((f) => ({
        id: makeUuid(),
        user_id: session.user.id,
        saved_source_id: alb.id,
        provider: 'google_drive',
        remote_file_id: f.id,
        title: stripAudioExt(f.name) || f.name,
        artist: 'Google Drive',
        album: alb.name,
        duration_ms: 0,
        file_size_bytes: Number(f.size || 0),
        mime_type: f.mimeType || null,
        artwork_url: f.thumbnailLink || null,
        is_favorite: false,
        play_count: 0,
        last_position_ms: 0,
        updated_at: nowIso,
        deleted_at: null
      }));
      // Save scanned tracks to Supabase so Phone/TV/Web all keep the index
      if (mapped.length > 0) {
        for (let i = 0; i < mapped.length; i += 80) {
          await supaFetch('/rest/v1/tracks', {
            method: 'POST',
            headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
            body: JSON.stringify(mapped.slice(i, i + 80))
          });
        }
      }
      alb.tracks = mapped;
      alb.trackCount = mapped.length;
      renderAlbumDetail(alb.id);
      showToast(`Đã quét ${mapped.length} bài từ Google Drive!`);
    } catch (e) {
      showToast('Quét Drive thất bại: ' + e.message, true);
    } finally {
      btn.disabled = false;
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
      }).catch(() => {});
    }
  }

  // ===================== VIEW 2: MERGE SMALL ALBUMS =====================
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
      } else {
        badge = '<span class="pill warn">Chỉ đọc</span>';
        const sharedFolderId = extractSharedDriveFolderId(alb);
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

  let isBulkScanning = false;

  async function bulkScanPersonalDriveAlbums() {
    if (isBulkScanning) return;
    if (!hasValidDriveToken()) {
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
    const concurrency = 5;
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
              duration_ms: (prev && prev.duration_ms) || 0,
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

      // Deduplicate by id before upserting to Supabase
      const uniqueMap = new Map();
      for (const t of allNewTracks) {
        uniqueMap.set(t.id, t);
      }
      const uniqueTracks = Array.from(uniqueMap.values());

      // Immediately reflect scanned counts in UI even before Supabase round-trip
      const mergedTrackMap = new Map();
      for (const t of allTracks) mergedTrackMap.set(t.id, t);
      for (const t of uniqueTracks) mergedTrackMap.set(t.id, t);
      allTracks = Array.from(mergedTrackMap.values());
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

  function extractSharedDriveFolderId(alb) {
    if (!alb) return null;
    const rid = String(alb.remoteId || '').trim();
    if (rid && !rid.includes(':') && !rid.includes('/')) return rid;
    const url = String(alb.streamUrl || '').trim();
    const m = url.match(/\/folders\/([a-zA-Z0-9_-]{10,})/) || url.match(/[?&]id=([a-zA-Z0-9_-]{10,})/);
    return m ? m[1] : null;
  }

  async function smartAuditAndCleanLibrary() {
    if (isBulkScanning) return;
    if (!hasValidDriveToken()) {
      return showToast('Hãy kết nối Google Drive trước để rà soát & dọn thư viện!', true);
    }
    if (!confirm(
      'Rà soát & Dọn thông minh sẽ:\n' +
      '• Tự động xóa các thư mục 0 bài (rỗng)\n' +
      '• Tự động xóa nguồn Chỉ đọc bị trùng tên với Album đã có trên Drive cá nhân\n' +
      '• Giữ lại nguồn Chỉ đọc vẫn nghe được và cảnh báo nguồn bị chặn quyền để bạn chép về Drive\n\nTiếp tục?'
    )) return;

    isBulkScanning = true;
    const btn = $('btnSmartAuditClean');
    const statusEl = $('bulkScanStatus');
    btn.disabled = true;
    statusEl.classList.remove('hidden');

    const emptyPersonalIds = [];
    const emptyReadOnlyIds = [];
    const duplicateReadOnlyIds = [];
    let keptPlayableReadOnly = 0;
    let blockedReadOnly = 0;

    try {
      // 1. Verify 0-track personal Drive albums directly on Drive
      const personalZero = albums.filter((a) => a.isPersonalDrive && a.remoteId && a.trackCount === 0);
      for (let i = 0; i < personalZero.length; i++) {
        const alb = personalZero[i];
        statusEl.textContent = `Kiểm tra thư mục Drive cá nhân rỗng (${i + 1}/${personalZero.length})...`;
        try {
          const files = await listDriveFolderFiles(alb.remoteId, true);
          if (files.length === 0) {
            emptyPersonalIds.push(alb);
          }
        } catch (_) {
          emptyPersonalIds.push(alb);
        }
      }

      const activePersonalNames = new Set(
        albums
          .filter((a) => a.isPersonalDrive && a.trackCount > 0)
          .map((a) => a.name.trim().toLowerCase())
      );

      // 2. Audit read-only / shared albums
      const readOnlyAlbums = albums.filter((a) => !a.isPersonalDrive && a.source);
      const newTracksToSave = [];
      const nowIso = new Date().toISOString();

      for (let i = 0; i < readOnlyAlbums.length; i++) {
        const alb = readOnlyAlbums[i];
        statusEl.textContent = `Đang rà soát nguồn chỉ đọc (${i + 1}/${readOnlyAlbums.length}): ${alb.name}...`;
        if (activePersonalNames.has(alb.name.trim().toLowerCase())) {
          duplicateReadOnlyIds.push(alb.id);
          continue;
        }
        const folderId = extractSharedDriveFolderId(alb);
        if (!folderId) {
          if (alb.trackCount > 0) {
            readOnlyAuditMap.set(alb.id, { status: 'playable', count: alb.trackCount, folderId: null });
            keptPlayableReadOnly++;
          } else {
            emptyReadOnlyIds.push(alb.id);
          }
          continue;
        }
        try {
          const files = await listDriveFolderFiles(folderId, true);
          if (files.length === 0) {
            emptyReadOnlyIds.push(alb.id);
          } else {
            readOnlyAuditMap.set(alb.id, { status: 'playable', count: files.length, folderId });
            keptPlayableReadOnly++;
            if (alb.trackCount === 0) {
              const mapped = files.map((f) => ({
                id: makeUuid(),
                user_id: session.user.id,
                saved_source_id: alb.id,
                provider: 'google_drive',
                remote_file_id: f.id,
                title: stripAudioExt(f.name) || f.name,
                artist: 'Google Drive (Chia sẻ)',
                album: alb.name,
                duration_ms: 0,
                file_size_bytes: Number(f.size || 0),
                mime_type: f.mimeType || null,
                artwork_url: f.thumbnailLink || null,
                is_favorite: false,
                play_count: 0,
                last_position_ms: 0,
                updated_at: nowIso,
                deleted_at: null
              }));
              newTracksToSave.push(...mapped);
            }
          }
        } catch (err) {
          readOnlyAuditMap.set(alb.id, { status: 'blocked', error: err.message, folderId });
          blockedReadOnly++;
        }
      }

      // 3. Soft-delete empty personal folders (+ trash empty folder on Drive) & duplicate/empty read-only
      statusEl.textContent = 'Đang dọn thư mục 0 bài & nguồn trùng trên Supabase...';
      for (const alb of emptyPersonalIds) {
        try {
          const anyFiles = await listDriveFolderFiles(alb.remoteId, false);
          if (anyFiles.length === 0) {
            await gdriveFetchJson(
              `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(alb.remoteId)}?supportsAllDrives=true`,
              { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ trashed: true }) }
            ).catch(() => {});
          }
        } catch (_) {}
      }

      const idsToSoftDelete = [
        ...emptyPersonalIds.map((a) => a.id),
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
          }).catch(() => {});
        }
      }

      await refreshAll();
      const emptyCount = emptyPersonalIds.length + emptyReadOnlyIds.length;
      statusEl.textContent =
        `✓ Dọn xong: xóa ${emptyCount} folder 0 bài, ${duplicateReadOnlyIds.length} nguồn trùng • ` +
        `Giữ ${keptPlayableReadOnly} nguồn chỉ đọc nghe được` +
        (blockedReadOnly > 0 ? ` • Cảnh báo ${blockedReadOnly} nguồn không có quyền nghe (nên chép về Drive)` : '');
      showToast(`Rà soát xong: dọn ${idsToSoftDelete.length} nguồn rỗng/trùng!`);
    } catch (e) {
      statusEl.textContent = 'Lỗi rà soát: ' + e.message;
      showToast('Rà soát thất bại: ' + e.message, true);
    } finally {
      isBulkScanning = false;
      btn.disabled = false;
    }
  }

  async function copySharedAlbumToPersonalDrive(albumId) {
    if (isBulkScanning) return;
    if (!hasValidDriveToken()) {
      return showToast('Hãy kết nối Google Drive trước khi chép Album!', true);
    }
    const alb = albums.find((a) => a.id === albumId);
    if (!alb) return;
    const srcFolderId = extractSharedDriveFolderId(alb);
    if (!srcFolderId) {
      return showToast('Nguồn này không phải thư mục Google Drive nên không thể chép tự động.', true);
    }

    isBulkScanning = true;
    const statusEl = $('bulkScanStatus');
    statusEl.classList.remove('hidden');
    statusEl.textContent = `Đang đọc danh sách bài trong "${alb.name}"...`;

    try {
      const files = await listDriveFolderFiles(srcFolderId, true);
      if (files.length === 0) {
        throw new Error('Thư mục chia sẻ không có file nhạc hoặc không có quyền đọc.');
      }

      statusEl.textContent = `Đang tạo thư mục "${alb.name}" trên Google Drive cá nhân...`;
      const createdFolder = await gdriveFetchJson(
        'https://www.googleapis.com/drive/v3/files?fields=id,name&supportsAllDrives=true',
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ name: alb.name, mimeType: 'application/vnd.google-apps.folder' })
        }
      );

      const copiedTracks = [];
      const nowIso = new Date().toISOString();
      const newSourceId = makeUuid();

      for (let i = 0; i < files.length; i++) {
        const f = files[i];
        statusEl.textContent = `Đang chép server-side (${i + 1}/${files.length}): ${f.name}...`;
        const copied = await gdriveFetchJson(
          `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(f.id)}/copy?supportsAllDrives=true&fields=id,name,mimeType,size,thumbnailLink`,
          {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ name: f.name, parents: [createdFolder.id] })
          }
        );
        copiedTracks.push({
          id: makeUuid(),
          user_id: session.user.id,
          saved_source_id: newSourceId,
          provider: 'google_drive',
          remote_file_id: copied.id,
          title: stripAudioExt(copied.name) || copied.name,
          artist: 'Google Drive',
          album: alb.name,
          duration_ms: 0,
          file_size_bytes: Number(copied.size || f.size || 0),
          mime_type: copied.mimeType || f.mimeType || null,
          artwork_url: copied.thumbnailLink || null,
          is_favorite: false,
          play_count: 0,
          last_position_ms: 0,
          updated_at: nowIso,
          deleted_at: null
        });
      }

      statusEl.textContent = `Đang lưu Album mới và xóa nguồn Chỉ đọc cũ để tránh trùng...`;
      await supaFetch('/rest/v1/saved_sources', {
        method: 'POST',
        headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
        body: JSON.stringify([{
          id: newSourceId,
          user_id: session.user.id,
          source_type: 'folder',
          display_name: alb.name,
          remote_id: createdFolder.id,
          remote_path: 'Google Drive / ' + alb.name,
          stream_url: null,
          auto_sync: true,
          last_scanned_at: null,
          updated_at: nowIso,
          deleted_at: null
        }])
      });

      for (let i = 0; i < copiedTracks.length; i += 80) {
        await supaFetch('/rest/v1/tracks', {
          method: 'POST',
          headers: authHeaders({ Prefer: 'resolution=merge-duplicates' }),
          body: JSON.stringify(copiedTracks.slice(i, i + 80))
        });
      }

      // Automatically soft-delete the old read-only source to prevent duplicates!
      await softDeleteSourcesOnSupabase([alb.id]);
      readOnlyAuditMap.delete(alb.id);
      await refreshAll();

      statusEl.textContent = `✓ Đã chép xong "${alb.name}" (${copiedTracks.length} bài) về Drive cá nhân và tự xóa bản Chỉ đọc cũ!`;
      showToast(`Chép xong "${alb.name}" (${copiedTracks.length} bài) & đã xóa bản cũ!`);
    } catch (e) {
      statusEl.textContent = `Lỗi chép "${alb.name}": ${e.message}`;
      showToast('Chép về Drive thất bại: ' + e.message, true);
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

  async function populateDriveParentFolderDropdown() {
    const sel = $('mergeNewParentSelect');
    if (!sel) return;
    sel.innerHTML = '<option value="">📁 Thư mục gốc (My Drive)</option><option value="" disabled>⏳ Đang tải danh sách thư mục Drive...</option>';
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
      const opts = ['<option value="">📁 Thư mục gốc (My Drive)</option>'];
      for (const f of rootFolders) {
        opts.push(`<option value="${escapeHtml(f.id)}">📂 My Drive / ${escapeHtml(f.name)}</option>`);
      }
      sel.innerHTML = opts.join('');
    } catch (_) {
      sel.innerHTML = '<option value="">📁 Thư mục gốc (My Drive)</option>';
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
    if (isMerging || !hasValidDriveToken()) return;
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
      if (mode === 'new') {
        setMergeProgress(5, 'Đang tạo thư mục đích trên Google Drive...');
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
          ? $('mergeNewParentSelect').selectedOptions[0].textContent.replace(/^📂\s*My Drive\s*\/\s*/, '').trim()
          : '';
        destRemotePath = parentLabel ? `Google Drive / ${parentLabel} / ${destFolderName}` : ('Google Drive / ' + destFolderName);
        appendMergeLog(`✓ Tạo thư mục đích "${destFolderName}"`);
      }

      setMergeProgress(12, 'Đang kiểm tra file tại thư mục đích...');
      const existingDestFiles = await listDriveFolderFiles(destFolderId, false);
      const existingNamesLower = new Set(existingDestFiles.map((f) => String(f.name || '').toLowerCase()));

      const sourcePlans = [];
      let totalFilesToMove = 0;
      for (let i = 0; i < sourcesToMerge.length; i++) {
        const srcAlb = sourcesToMerge[i];
        setMergeProgress(12 + (i / sourcesToMerge.length) * 15, `Đang quét "${srcAlb.name}"...`);
        const audioFiles = await listDriveFolderFiles(srcAlb.remoteId, true);
        sourcePlans.push({ album: srcAlb, files: audioFiles });
        totalFilesToMove += audioFiles.length;
        appendMergeLog(`• "${srcAlb.name}": ${audioFiles.length} file nhạc`);
      }

      let movedGlobal = 0;
      const trashedSourceIds = [];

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
            const pct = totalFilesToMove > 0 ? (28 + (movedGlobal / totalFilesToMove) * 56) : 84;
            setMergeProgress(pct, `Đang chuyển (${movedGlobal}/${totalFilesToMove}): ${finalName}`);
            if (renamed) appendMergeLog(`  ↪ Trùng tên: "${file.name}" → "${finalName}"`);
          } catch (err) {
            // Fallback: if Drive rejects moving (e.g. file owned by another user / shared parent), server-side copy into destFolderId!
            try {
              await gdriveFetchJson(
                `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(file.id)}/copy?supportsAllDrives=true&fields=id,name`,
                {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: JSON.stringify({ name: finalName, parents: [destFolderId] })
                }
              );
              movedGlobal++;
              const pct = totalFilesToMove > 0 ? (28 + (movedGlobal / totalFilesToMove) * 56) : 84;
              setMergeProgress(pct, `Đang chép (${movedGlobal}/${totalFilesToMove}): ${finalName}`);
              appendMergeLog(`  ↪ Chép server-side "${finalName}" (file chia sẻ không cho di chuyển trực tiếp)`);
            } catch (copyErr) {
              srcFailed++;
              appendMergeLog(`  ✗ Lỗi "${file.name}": ${copyErr.message}`);
            }
          }
        }

        if (srcFailed === 0) {
          try {
            const remaining = await listDriveFolderFiles(srcAlb.remoteId, false);
            if (remaining.length === 0) {
              await gdriveFetchJson(
                `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(srcAlb.remoteId)}?supportsAllDrives=true`,
                { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ trashed: true }) }
              );
              appendMergeLog(`✓ Đưa thư mục rỗng "${srcAlb.name}" vào Thùng rác Drive`);
            }
            trashedSourceIds.push(srcAlb.id);
          } catch (err) {
            appendMergeLog(`! Không xóa được "${srcAlb.name}": ${err.message}`);
          }
        }
      }

      setMergeProgress(88, 'Đang cập nhật Supabase cho Điện thoại & TV...');
      const nowIso = new Date().toISOString();

      for (const oldId of trashedSourceIds) {
        await supaFetch('/rest/v1/saved_sources?id=eq.' + encodeURIComponent(oldId), {
          method: 'PATCH',
          headers: authHeaders(),
          body: JSON.stringify({ deleted_at: nowIso, updated_at: nowIso })
        });
      }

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

      for (const oldId of trashedSourceIds) {
        await supaFetch('/rest/v1/tracks?saved_source_id=eq.' + encodeURIComponent(oldId) + '&deleted_at=is.null', {
          method: 'PATCH',
          headers: authHeaders(),
          body: JSON.stringify({ saved_source_id: destSourceId, album: destFolderName, updated_at: nowIso })
        }).catch(() => {});
      }

      setMergeProgress(100, 'Hoàn tất gom Album!');
      appendMergeLog(`✓ XONG! Đã gom ${movedGlobal} bài từ ${trashedSourceIds.length} Album vào "${destFolderName}".`);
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

  // ===================== VIEW 3: LYRICS STUDIO (BATCH 3) =====================
  function renderLyricsTrackList() {
    const q = ($('lyricsSearchInput').value || '').trim().toLowerCase();
    const list = allTracks.filter((t) => {
      const st = getTrackLyricsStatus(t);
      if (lyricsFilter !== 'all' && st.status !== lyricsFilter) return false;
      if (!q) return true;
      return String(t.title || '').toLowerCase().includes(q) ||
        String(t.artist || '').toLowerCase().includes(q) ||
        String(t.album || '').toLowerCase().includes(q);
    });

    $('lyricsTrackCountLabel').textContent = `${list.length} / ${allTracks.length} bài hát`;
    const box = $('lyricsTrackList');
    if (list.length === 0) {
      box.innerHTML = `<div class="sub" style="padding: 8px;">Không có bài hát phù hợp bộ lọc.</div>`;
      return;
    }

    box.innerHTML = list.slice(0, 250).map((t) => {
      const st = getTrackLyricsStatus(t);
      const activeCls = t.id === selectedLyricsTrackId ? 'active' : '';
      return `
        <div class="lyrics-track-item ${activeCls}" data-ly-track-id="${escapeHtml(t.id)}">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">
            <div style="font-weight:600;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${escapeHtml(t.title)}</div>
            <span class="pill ${st.pillClass}" style="font-size:10px;padding:1px 6px;">${st.label}</span>
          </div>
          <div class="sub" style="font-size:11.5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">
            ${escapeHtml(t.artist || 'Nghệ sĩ chưa rõ')} · ${escapeHtml(t.album || '')}
          </div>
        </div>
      `;
    }).join('');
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

      // Sort: synced first, then closest duration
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

    const nowSec = audioEl.currentTime || 0;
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

      // Auto-play selected track if not already playing it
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
    tapSyncLines[tapSyncCursor].timeSec = audioEl.currentTime || 0;
    tapSyncCursor++;
    $('lyEditorTextarea').value = tapSyncLines
      .map((l) => (l.timeSec !== null ? `${formatLrcTimestamp(l.timeSec)} ${l.text}` : l.text))
      .join('\n');
    renderKaraokePreview();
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
    const fp = buildTrackFingerprint(track.provider, track.remote_file_id, track.title, track.artist);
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

  // ===================== WEB PLAYER + MEDIA SESSION + QUEUE =====================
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
        if (details && Number.isFinite(details.seekTime)) audioEl.currentTime = details.seekTime;
      });
    } catch (_) {}
  }

  async function loadAndPlayCurrentTrack() {
    const track = queue[queueIndex];
    if (!track) return;

    const title = track.title || 'Không rõ tên bài';
    const sub = `${track.artist || 'Nghệ sĩ chưa rõ'} · ${track.album || ''}`;
    const fmt = detectFormatBadge(track.mime_type, track.title || track.remote_file_id);
    const { grad } = buildCoverStyleAndMonogram(track.album || title);
    const coverHtml = renderCoverInner(track.album || title, track.artwork_url, 'album-monogram');

    // Update Desktop Player, Mobile Mini-Player & Fullscreen Sheet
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

    try {
      if (activeObjectUrl) {
        URL.revokeObjectURL(activeObjectUrl);
        activeObjectUrl = null;
      }
      if (isDriveTrack) {
        const fileId = extractDriveFileId(rawRemote);
        if (!fileId) throw new Error('Không tìm thấy File ID Google Drive.');
        if (!hasValidDriveToken()) throw new Error('Hãy kết nối Google Drive trước để phát nhạc.');
        const streamUrl = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
        const res = await fetch(streamUrl, { headers: { Authorization: 'Bearer ' + driveAuth.accessToken } });
        if (!res.ok) throw new Error('Không tải được luồng nhạc Drive (HTTP ' + res.status + ').');
        const blob = await res.blob();
        activeObjectUrl = URL.createObjectURL(blob);
        audioEl.src = activeObjectUrl;
      } else if (/^https?:\/\//i.test(rawRemote)) {
        audioEl.src = rawRemote;
      } else {
        throw new Error(`Nguồn "${track.provider}" chưa hỗ trợ phát trực tiếp trên trình duyệt.`);
      }
      await audioEl.play();
      updatePlayPauseIcons(true);
    } catch (e) {
      updatePlayPauseIcons(false);
      showToast('Không phát được "' + title + '": ' + e.message, true);
    }
  }

  function togglePlayPause() {
    if (!audioEl.src) {
      if (queue.length > 0 && queueIndex >= 0) return loadAndPlayCurrentTrack();
      return;
    }
    if (audioEl.paused) audioEl.play().catch((e) => showToast('Lỗi phát: ' + e.message, true));
    else audioEl.pause();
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

  // ===================== EVENT BINDINGS =====================
  function bindEvents() {
    $('btnSignIn').addEventListener('click', signIn);
    $('loginPassword').addEventListener('keydown', (e) => { if (e.key === 'Enter') signIn(); });
    $('btnSignOut').addEventListener('click', signOut);
    $('btnRefreshAll').addEventListener('click', () => refreshAll().then(() => showToast('Đã đồng bộ lại từ Supabase.')));
    $('btnSettingsRefresh').addEventListener('click', () => refreshAll().then(() => showToast('Đã đồng bộ lại từ Supabase.')));

    // Account popover
    $('btnAccountMenu').addEventListener('click', (e) => {
      e.stopPropagation();
      $('accountPopover').classList.toggle('hidden');
    });
    document.addEventListener('click', (e) => {
      if (!e.target.closest('#accountPopover') && !e.target.closest('#btnAccountMenu')) {
        $('accountPopover').classList.add('hidden');
      }
    });

    // Navigation (Sidebar + Mobile Bottom Nav + Back)
    document.querySelectorAll('.nav-btn, .mobile-nav-item').forEach((btn) => {
      btn.addEventListener('click', () => switchView(btn.dataset.view));
    });
    $('btnTopbarBack').addEventListener('click', closeAlbumDetail);

    // Drive controls
    $('btnConnectDriveSidebar').addEventListener('click', () => connectGoogleDrive(false));
    $('btnConnectDriveSettings').addEventListener('click', () => connectGoogleDrive(false));
    $('btnTopbarDrive').addEventListener('click', () => connectGoogleDrive(false));
    $('btnHintConnectDrive').addEventListener('click', () => connectGoogleDrive(false));
    $('btnDisconnectDrive').addEventListener('click', disconnectGoogleDrive);
    $('btnSaveGoogleClientId').addEventListener('click', () => {
      const val = $('googleWebClientIdInput').value.trim();
      localStorage.setItem(STORAGE_GDRIVE_CLIENT_ID, val);
      showToast(val ? 'Đã lưu Google Web OAuth Client ID.' : 'Đã xóa Client ID.');
    });
    $('btnApplyManualDriveToken').addEventListener('click', applyManualDriveToken);

    // Library search, subtabs, filters, sort
    $('globalSearchInput').addEventListener('input', () => {
      $('mobileSearchInput').value = $('globalSearchInput').value;
      renderLibraryView();
    });
    $('mobileSearchInput').addEventListener('input', () => {
      $('globalSearchInput').value = $('mobileSearchInput').value;
      renderLibraryView();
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

    // Shared track list click handler (All Tracks + Album Detail)
    [$('allTracksList'), $('detailTracksList')].forEach((listEl) => {
      listEl.addEventListener('click', (e) => {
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
    $('detailTrackSearch').addEventListener('input', () => { if (openAlbumId) renderAlbumDetail(openAlbumId); });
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
    $('btnScanDetailDrive').addEventListener('click', () => {
      const alb = albums.find((a) => a.id === openAlbumId);
      if (alb) liveScanAlbumFromDrive(alb);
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

    // Merge Organizer controls
    $('mergeThresholdChips').addEventListener('click', (e) => {
      const chip = e.target.closest('.chip[data-threshold]');
      if (!chip) return;
      mergeThreshold = Number(chip.dataset.threshold);
      $('mergeThresholdChips').querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c === chip));
      renderMergeView();
      $('badgeSmallCount').textContent = String(albums.filter((a) => a.isPersonalDrive && a.trackCount <= mergeThreshold).length);
    });
    $('mergeSearchInput').addEventListener('input', renderMergeView);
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
    $('lyricsSearchInput').addEventListener('input', renderLyricsTrackList);
    $('lyricsFilterChips').addEventListener('click', (e) => {
      const chip = e.target.closest('.chip[data-lfilter]');
      if (!chip) return;
      lyricsFilter = chip.dataset.lfilter;
      $('lyricsFilterChips').querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c === chip));
      renderLyricsTrackList();
    });
    $('lyricsTrackList').addEventListener('click', (e) => {
      const item = e.target.closest('[data-ly-track-id]');
      if (item) selectTrackForLyrics(item.dataset.lyTrackId);
    });
    $('btnLyPlayTrack').addEventListener('click', () => {
      const track = allTracks.find((t) => t.id === selectedLyricsTrackId);
      if (track) playTrackList([track], 0);
    });
    $('btnSearchLrclib').addEventListener('click', searchLrclib);
    $('lrclibResultsBox').addEventListener('click', (e) => {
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
      const sec = Number(line.dataset.kSec);
      if (Number.isFinite(sec)) {
        audioEl.currentTime = sec;
        if (audioEl.paused) audioEl.play().catch(() => {});
      }
    });
    $('btnToggleTapSync').addEventListener('click', toggleTapSync);
    $('btnTapStampNow').addEventListener('click', stampTapSyncCurrentLine);
    $('btnTapUndo').addEventListener('click', () => {
      if (!tapSyncActive || tapSyncCursor <= 0) return;
      tapSyncCursor--;
      tapSyncLines[tapSyncCursor].timeSec = null;
      updateTapSyncUi();
    });
    $('btnSeekBack3').addEventListener('click', () => { audioEl.currentTime = Math.max(0, (audioEl.currentTime || 0) - 3); });
    $('btnSeekFwd3').addEventListener('click', () => { audioEl.currentTime = (audioEl.currentTime || 0) + 3; });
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
        if (Number.isFinite(audioEl.duration) && audioEl.duration > 0) {
          const target = (Number(slider.value) / 1000) * audioEl.duration;
          $('timeCurrent').textContent = formatTime(target);
          $('sheetTimeCurrent').textContent = formatTime(target);
        }
      });
      slider.addEventListener('change', () => {
        if (Number.isFinite(audioEl.duration) && audioEl.duration > 0) {
          audioEl.currentTime = (Number(slider.value) / 1000) * audioEl.duration;
        }
        isSeeking = false;
      });
    });

    audioEl.addEventListener('timeupdate', () => {
      syncKaraokeHighlight();
      if (isSeeking || !Number.isFinite(audioEl.duration) || audioEl.duration <= 0) return;
      const ratio = audioEl.currentTime / audioEl.duration;
      const curStr = formatTime(audioEl.currentTime);
      const totStr = formatTime(audioEl.duration);
      const val = String(Math.round(ratio * 1000));
      $('timeCurrent').textContent = curStr;
      $('timeTotal').textContent = totStr;
      $('seekSlider').value = val;
      $('sheetTimeCurrent').textContent = curStr;
      $('sheetTimeTotal').textContent = totStr;
      $('sheetSeekSlider').value = val;
      $('miniProgressLine').style.width = (ratio * 100).toFixed(2) + '%';
    });
    audioEl.addEventListener('play', () => updatePlayPauseIcons(true));
    audioEl.addEventListener('pause', () => updatePlayPauseIcons(false));
    audioEl.addEventListener('ended', () => {
      if (repeatMode === 'one') {
        audioEl.currentTime = 0;
        audioEl.play().catch(() => {});
      } else {
        playNextTrack();
      }
    });

    // Keyboard shortcuts (Tap-Sync Space & ±3s arrows, or Play/Pause Space)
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
          audioEl.currentTime = Math.max(0, (audioEl.currentTime || 0) - 3);
          return;
        }
        if (e.code === 'ArrowRight') {
          e.preventDefault();
          audioEl.currentTime = (audioEl.currentTime || 0) + 3;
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
    $('googleWebClientIdInput').value = localStorage.getItem(STORAGE_GDRIVE_CLIENT_ID) || '';
    loadDriveAuthFromSession();

    if ('serviceWorker' in navigator && window.location.protocol !== 'file:') {
      navigator.serviceWorker.register('./sw.js').catch(() => {});
    }

    try {
      const saved = localStorage.getItem(STORAGE_SESSION_KEY);
      if (saved) {
        session = JSON.parse(saved);
        if (session && session.access_token && session.user && session.user.id) {
          enterStudio();
          await refreshAll();
        }
      }
    } catch (_) {}
  })();
}
