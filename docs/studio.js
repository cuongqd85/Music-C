'use strict';

// ===================== SHARED CONFIG (matches docs/companion.html) =====================
const SUPABASE_URL = 'https://ukyqmabaqqlbumqevofg.supabase.co';
const SUPABASE_KEY = 'sb_publishable_GcDqKvFcCMr4Czhemmpfnw_gYroRMkU';
const STORAGE_SESSION_KEY = 'music_c_companion_session_v1';
const STORAGE_GDRIVE_CLIENT_ID = 'music_c_web_gdrive_client_id_v1';
const SESSION_GDRIVE_TOKEN_KEY = 'music_c_web_gdrive_token_v1';

const GDRIVE_SCOPE = 'https://www.googleapis.com/auth/drive';
const AUDIO_EXT_RE = /\.(mp3|flac|wav|m4a|ogg|opus|aac|wma|aiff|alac)$/i;

// ===================== STATE =====================
let session = null;
let activeRefreshPromise = null;
let savedSources = [];
let allTracks = [];
let albums = [];
let activeView = 'library';
let openAlbumId = null;

// Google Drive Web OAuth state
let driveAuth = {
  accessToken: '',
  expiresAtMs: 0,
  email: '',
  displayName: ''
};
let gisTokenClient = null;
let deferredPwaPrompt = null;

// Merge selection state
let mergeSelectedIds = new Set();
let isMerging = false;

// Audio Player state
const audioEl = document.getElementById('audioEngine');
let queue = [];
let queueIndex = -1;
let isShuffle = false;
let repeatMode = 'off'; // 'off' | 'all' | 'one'
let activeObjectUrl = null;
let isSeeking = false;
let lastVolume = 0.9;

// ===================== DOM HELPERS =====================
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
  window.__studioToastTimer = setTimeout(() => {
    el.style.display = 'none';
  }, 4500);
}

function formatTime(sec) {
  if (!Number.isFinite(sec) || sec < 0) return '0:00';
  const total = Math.floor(sec);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${s < 10 ? '0' : ''}${s}`;
}

function formatDurationMs(ms) {
  if (!ms || ms <= 0) return '--:--';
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
  if (!s.includes('://') && !s.includes('/') && !s.includes(':')) {
    return s;
  }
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
  try {
    data = text ? JSON.parse(text) : null;
  } catch (_) {}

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
    session = {
      access_token: data.access_token,
      refresh_token: data.refresh_token,
      user: data.user
    };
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
  $('authScreen').classList.remove('hidden');
  $('studioShell').classList.add('hidden');
  $('playerBar').classList.add('hidden');
  showToast('Đã đăng xuất.');
}

function enterStudio() {
  $('authScreen').classList.add('hidden');
  $('studioShell').classList.remove('hidden');
  $('playerBar').classList.remove('hidden');
  $('userEmailPill').textContent = (session && session.user && session.user.email) || 'Music-C User';
  updateDriveStatusUi();
}

// ===================== GOOGLE DRIVE WEB OAUTH & API =====================
function hasValidDriveToken() {
  return Boolean(driveAuth.accessToken) && (driveAuth.expiresAtMs === 0 || Date.now() < driveAuth.expiresAtMs - 30000);
}

function saveDriveAuthToSession() {
  try {
    sessionStorage.setItem(SESSION_GDRIVE_TOKEN_KEY, JSON.stringify(driveAuth));
  } catch (_) {}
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
  const chip = $('driveStatusChip');
  if (chip) chip.classList.toggle('connected', connected);
  $('driveStatusLabel').textContent = connected
    ? ('Drive: ' + (driveAuth.email || driveAuth.displayName || 'Đã kết nối'))
    : 'Google Drive: Chưa kết nối';
  $('driveStatusSub').textContent = connected
    ? 'Sẵn sàng phát nhạc & gom Album'
    : 'Cần kết nối để phát & gom Album';
  $('btnConnectDriveSidebar').textContent = connected ? '↻ Gia hạn Google Drive' : '☁️ Kết nối Google Drive';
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

async function connectGoogleDrive() {
  const clientId = (localStorage.getItem(STORAGE_GDRIVE_CLIENT_ID) || '').trim();
  if (!clientId) {
    switchView('settings');
    $('googleWebClientIdInput').focus();
    return showToast('Vui lòng nhập Google Web OAuth Client ID (hoặc dán Access Token) trong Cài đặt & Đồng bộ.', true);
  }
  if (!window.google || !window.google.accounts || !window.google.accounts.oauth2) {
    return showToast('Thư viện Google Identity Services đang tải, thử lại sau 2 giây...', true);
  }
  try {
    gisTokenClient = window.google.accounts.oauth2.initTokenClient({
      client_id: clientId,
      scope: GDRIVE_SCOPE,
      callback: async (tokenResp) => {
        if (!tokenResp || tokenResp.error || !tokenResp.access_token) {
          return showToast('Kết nối Google Drive bị hủy hoặc lỗi: ' + (tokenResp && tokenResp.error || 'unknown'), true);
        }
        try {
          const user = await fetchDriveUserProfile(tokenResp.access_token);
          const expiresIn = Number(tokenResp.expires_in || 3500);
          driveAuth = {
            accessToken: tokenResp.access_token,
            expiresAtMs: Date.now() + expiresIn * 1000,
            email: user.emailAddress || '',
            displayName: user.displayName || ''
          };
          saveDriveAuthToSession();
          updateDriveStatusUi();
          showToast('Đã kết nối Google Drive: ' + (driveAuth.email || 'Thành công'));
          if (openAlbumId) openAlbumDetail(openAlbumId);
        } catch (err) {
          showToast(err.message, true);
        }
      }
    });
    gisTokenClient.requestAccessToken({ prompt: hasValidDriveToken() ? '' : 'consent' });
  } catch (e) {
    showToast('Không thể khởi tạo Google OAuth: ' + e.message, true);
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
    showToast('Đã kết nối Google Drive bằng Token: ' + (driveAuth.email || 'OK'));
  } catch (e) {
    showToast(e.message, true);
  }
}

function disconnectGoogleDrive() {
  driveAuth = { accessToken: '', expiresAtMs: 0, email: '', displayName: '' };
  sessionStorage.removeItem(SESSION_GDRIVE_TOKEN_KEY);
  updateDriveStatusUi();
  showToast('Đã ngắt kết nối Google Drive trên trình duyệt này.');
}

async function gdriveFetchJson(url, options = {}) {
  if (!hasValidDriveToken()) {
    throw new Error('Phiên Google Drive chưa kết nối hoặc đã hết hạn. Hãy bấm "Kết nối Google Drive".');
  }
  const headers = {
    Authorization: 'Bearer ' + driveAuth.accessToken,
    ...(options.headers || {})
  };
  const res = await fetch(url, { ...options, headers });
  const text = await res.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch (_) {}
  if (!res.ok) {
    const msg = (data && data.error && data.error.message) || ('Google Drive HTTP ' + res.status);
    throw new Error(msg);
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
        if (isAudio && mime !== 'application/vnd.google-apps.folder') {
          files.push(f);
        }
      }
    }
    pageToken = (data && data.nextPageToken) || '';
  } while (pageToken);
  return files;
}

// ===================== DATA LOAD & ALBUM AGGREGATION =====================
async function refreshAll() {
  if (!session) return;
  try {
    const [sourcesData, tracksData] = await Promise.all([
      supaFetch('/rest/v1/saved_sources?deleted_at=is.null&order=updated_at.desc&limit=1000', { headers: authHeaders() }),
      supaFetch('/rest/v1/tracks?deleted_at=is.null&order=album.asc,title.asc&limit=5000', { headers: authHeaders() })
    ]);
    savedSources = Array.isArray(sourcesData) ? sourcesData : [];
    allTracks = Array.isArray(tracksData) ? tracksData : [];
    rebuildAlbums();
    renderAllViews();
  } catch (e) {
    if (String(e.message).includes('JWT') || String(e.message).includes('401')) {
      showToast('Phiên đăng nhập hết hạn, vui lòng đăng nhập lại.', true);
      signOut();
    } else {
      showToast('Lỗi tải thư viện từ Supabase: ' + e.message, true);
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
  const usedTrackGroups = new Set();

  for (const src of savedSources) {
    if (src.source_type === 'local_folder') continue;
    const srcTracks = tracksBySource.get(src.id) || [];
    usedTrackGroups.add(src.id);
    const isPersonalWritable = isPersonalDriveWritableSource(src);
    const artwork = srcTracks.find((t) => t.artwork_url)?.artwork_url || null;
    list.push({
      id: src.id,
      name: src.display_name || 'Album chưa đặt tên',
      source: src,
      remoteId: src.remote_id || null,
      remotePath: src.remote_path || '',
      streamUrl: src.stream_url || null,
      isPersonalDrive: isPersonalWritable,
      tracks: srcTracks,
      trackCount: srcTracks.length,
      artworkUrl: artwork
    });
  }

  // Also include orphan album groups that exist in tracks table without a saved_source row
  for (const [key, tList] of tracksBySource.entries()) {
    if (usedTrackGroups.has(key)) continue;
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
      artworkUrl: tList.find((t) => t.artwork_url)?.artwork_url || null
    });
  }

  list.sort((a, b) => a.name.localeCompare(b.name, 'vi', { sensitivity: 'base' }));
  albums = list;
}

function renderAllViews() {
  $('badgeAlbumCount').textContent = String(albums.length);
  const threshold = Number($('smallThresholdSelect').value || 2);
  const smallCount = albums.filter((a) => a.isPersonalDrive && a.trackCount <= threshold).length;
  $('badgeSmallCount').textContent = String(smallCount);
  $('lyricsReadyTrackCount').textContent = String(allTracks.length);

  const personalCount = albums.filter((a) => a.isPersonalDrive).length;
  $('syncStatsBox').innerHTML =
    `Đã đồng bộ <b>${savedSources.length}</b> nguồn (<b>${personalCount}</b> thư mục Google Drive cá nhân có quyền ghi) và <b>${allTracks.length}</b> bài hát từ Supabase.<br>` +
    `Nếu số bài hát còn ít, hãy bấm <b>"Đồng bộ &amp; Dọn sạch thư viện (Reconcile)"</b> trên Điện thoại (v2.2.0+) để đẩy toàn bộ chỉ mục lên Web Hub.`;

  renderLibraryView();
  renderMergeView();
  if (openAlbumId) {
    const stillExists = albums.some((a) => a.id === openAlbumId);
    if (stillExists) renderAlbumDetail(openAlbumId);
    else closeAlbumDetail();
  }
}

// ===================== VIEW NAVIGATION =====================
function switchView(view) {
  activeView = view;
  const titles = {
    library: 'Thư viện Album',
    merge: 'Quản lý & Gom Album nhỏ',
    lyrics: 'Lyrics Studio',
    settings: 'Cài đặt & Đồng bộ'
  };
  $('topbarTitle').textContent = titles[view] || 'Music-C Studio';
  ['library', 'merge', 'lyrics', 'settings'].forEach((v) => {
    $('view' + v.charAt(0).toUpperCase() + v.slice(1)).classList.toggle('hidden', v !== view);
  });
  document.querySelectorAll('.nav-btn').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.view === view);
  });
}

// ===================== VIEW 1: LIBRARY & ALBUM DETAIL =====================
function renderLibraryView() {
  const q = ($('librarySearchInput').value || '').trim().toLowerCase();
  const filter = $('libraryFilterSelect').value || 'all';

  const filtered = albums.filter((alb) => {
    if (filter === 'personal_drive' && !alb.isPersonalDrive) return false;
    if (filter === 'shared' && alb.isPersonalDrive) return false;
    if (filter === 'has_tracks' && alb.trackCount === 0) return false;
    if (!q) return true;
    if (alb.name.toLowerCase().includes(q) || alb.remotePath.toLowerCase().includes(q)) return true;
    return alb.tracks.some((t) =>
      String(t.title || '').toLowerCase().includes(q) ||
      String(t.artist || '').toLowerCase().includes(q)
    );
  });

  $('librarySummaryLabel').textContent = `Hiển thị ${filtered.length} / ${albums.length} Album • ${allTracks.length} bài`;

  const grid = $('albumGrid');
  if (filtered.length === 0) {
    grid.innerHTML = `<div class="card" style="grid-column: 1 / -1;"><div class="sub">Không tìm thấy Album phù hợp. Hãy kiểm tra bộ lọc hoặc bấm "Đồng bộ &amp; Dọn sạch thư viện (Reconcile)" trên app v2.2.0.</div></div>`;
    return;
  }

  grid.innerHTML = filtered.map((alb) => {
    const coverHtml = alb.artworkUrl
      ? `<img src="${escapeHtml(alb.artworkUrl)}" alt="" loading="lazy" />`
      : `<span>${alb.isPersonalDrive ? '💿' : '🌐'}</span>`;
    const badge = alb.isPersonalDrive
      ? '<span class="pill">Drive cá nhân</span>'
      : '<span class="pill warn">Chỉ đọc / Share</span>';
    return `
      <div class="album-card" data-album-id="${escapeHtml(alb.id)}">
        <div class="album-cover">
          ${coverHtml}
          <button class="album-play-fab" data-play-album="${escapeHtml(alb.id)}" title="Phát Album">▶</button>
        </div>
        <div class="album-name" title="${escapeHtml(alb.name)}">${escapeHtml(alb.name)}</div>
        <div class="album-meta">
          ${badge}
          <span>${alb.trackCount} bài</span>
        </div>
      </div>
    `;
  }).join('');
}

async function openAlbumDetail(albumId) {
  openAlbumId = albumId;
  const alb = albums.find((a) => a.id === albumId);
  if (!alb) return closeAlbumDetail();

  $('albumDetailCard').classList.remove('hidden');
  $('albumGrid').classList.add('hidden');
  renderAlbumDetail(albumId);

  // If personal Drive album has 0 indexed tracks in Supabase yet, live-scan from Drive when connected
  if (alb.trackCount === 0 && alb.isPersonalDrive && alb.remoteId && hasValidDriveToken()) {
    await liveScanAlbumFromDrive(alb);
  }
}

function closeAlbumDetail() {
  openAlbumId = null;
  $('albumDetailCard').classList.add('hidden');
  $('albumGrid').classList.remove('hidden');
}

function renderAlbumDetail(albumId) {
  const alb = albums.find((a) => a.id === albumId);
  if (!alb) return;
  $('detailAlbumTitle').textContent = alb.name;
  $('detailAlbumSub').textContent =
    `${alb.trackCount} bài hát • ${alb.isPersonalDrive ? 'Google Drive cá nhân (Có quyền ghi)' : 'Nguồn chia sẻ / Chỉ đọc'}` +
    (alb.remotePath ? ` • ${alb.remotePath}` : '');
  $('btnScanDetailDrive').classList.toggle('hidden', !(alb.isPersonalDrive && alb.remoteId));

  const container = $('detailTracksList');
  if (alb.tracks.length === 0) {
    container.innerHTML = `<div class="sub" style="padding: 12px 0;">
      Album này chưa có chỉ mục bài hát trên Supabase.
      ${alb.isPersonalDrive
        ? (hasValidDriveToken() ? 'Bấm <b>"↻ Quét lại từ Drive"</b> để nạp danh sách bài ngay.' : 'Hãy <b>Kết nối Google Drive</b> ở thanh bên trái để quét &amp; phát trực tiếp.')
        : 'Hãy bấm Reconcile trên Điện thoại v2.2.0 để đồng bộ danh sách bài hát.'}
    </div>`;
    return;
  }

  const currentTrackId = queueIndex >= 0 && queue[queueIndex] ? queue[queueIndex].id : null;
  container.innerHTML = alb.tracks.map((t, idx) => {
    const isPlaying = currentTrackId && currentTrackId === t.id;
    const fmt = detectFormatBadge(t.mime_type, t.title || t.remote_file_id);
    return `
      <div class="track-row ${isPlaying ? 'playing' : ''}" data-track-index="${idx}">
        <div style="text-align: center; color: var(--muted); font-size: 12px;">${isPlaying ? '▶' : (idx + 1)}</div>
        <div class="track-title" title="${escapeHtml(t.title)}">${escapeHtml(t.title)}</div>
        <div class="track-artist col-artist" title="${escapeHtml(t.artist)}">${escapeHtml(t.artist || 'Nghệ sĩ chưa rõ')}</div>
        <div class="col-format"><span class="pill muted">${fmt}</span></div>
        <div style="text-align: right; font-size: 12px; color: var(--muted);">${formatDurationMs(t.duration_ms)}</div>
      </div>
    `;
  }).join('');
}

async function liveScanAlbumFromDrive(alb) {
  if (!hasValidDriveToken()) {
    return showToast('Hãy kết nối Google Drive trước để quét thư mục này.', true);
  }
  const btn = $('btnScanDetailDrive');
  btn.disabled = true;
  btn.textContent = '⏳ Đang quét Drive...';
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
      updated_at: nowIso,
      deleted_at: null
    }));
    alb.tracks = mapped;
    alb.trackCount = mapped.length;
    renderAlbumDetail(alb.id);
    showToast(`Đã quét trực tiếp ${mapped.length} bài từ Google Drive!`);
  } catch (e) {
    showToast('Quét Drive thất bại: ' + e.message, true);
  } finally {
    btn.disabled = false;
    btn.textContent = '↻ Quét lại từ Drive';
  }
}

// ===================== WEB MUSIC PLAYER =====================
function playAlbumList(tracksList, startIndex = 0) {
  if (!tracksList || tracksList.length === 0) {
    return showToast('Album chưa có bài hát nào để phát.', true);
  }
  queue = tracksList.slice();
  queueIndex = Math.max(0, Math.min(startIndex, queue.length - 1));
  loadAndPlayCurrentTrack();
}

async function loadAndPlayCurrentTrack() {
  const track = queue[queueIndex];
  if (!track) return;

  $('playerTitle').textContent = track.title || 'Không rõ tên bài';
  $('playerSub').textContent = `${track.artist || 'Nghệ sĩ chưa rõ'} • ${track.album || ''}`;
  const fmt = detectFormatBadge(track.mime_type, track.title || track.remote_file_id);
  $('playerFormatPill').textContent = fmt;
  $('playerFormatPill').classList.remove('hidden');
  $('playerThumb').innerHTML = track.artwork_url
    ? `<img src="${escapeHtml(track.artwork_url)}" alt="" />`
    : '🎵';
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
      if (!fileId) throw new Error('Không tìm thấy File ID Google Drive hợp lệ.');
      if (!hasValidDriveToken()) {
        throw new Error('Hãy bấm "Kết nối Google Drive" ở thanh bên trái để phát nhạc từ Drive cá nhân.');
      }
      $('btnPlayPause').textContent = '⏳';
      const streamUrl = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
      const res = await fetch(streamUrl, {
        headers: { Authorization: 'Bearer ' + driveAuth.accessToken }
      });
      if (!res.ok) {
        throw new Error('Không tải được luồng nhạc từ Google Drive (HTTP ' + res.status + ').');
      }
      const blob = await res.blob();
      activeObjectUrl = URL.createObjectURL(blob);
      audioEl.src = activeObjectUrl;
    } else if (/^https?:\/\//i.test(rawRemote)) {
      audioEl.src = rawRemote;
    } else {
      throw new Error(`Định dạng nguồn "${track.provider}" chưa hỗ trợ phát trực tiếp trên trình duyệt.`);
    }

    await audioEl.play();
    $('btnPlayPause').textContent = '⏸';
  } catch (e) {
    $('btnPlayPause').textContent = '▶';
    showToast('Không thể phát bài "' + (track.title || '') + '": ' + e.message, true);
  }
}

function togglePlayPause() {
  if (!audioEl.src) {
    if (queue.length > 0 && queueIndex >= 0) return loadAndPlayCurrentTrack();
    return;
  }
  if (audioEl.paused) {
    audioEl.play().catch((e) => showToast('Lỗi phát nhạc: ' + e.message, true));
  } else {
    audioEl.pause();
  }
}

function playNextTrack() {
  if (queue.length === 0) return;
  if (isShuffle && queue.length > 1) {
    let nextIdx = queueIndex;
    while (nextIdx === queueIndex) {
      nextIdx = Math.floor(Math.random() * queue.length);
    }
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
  if (audioEl.currentTime > 3) {
    audioEl.currentTime = 0;
    return;
  }
  queueIndex = queueIndex > 0 ? queueIndex - 1 : queue.length - 1;
  loadAndPlayCurrentTrack();
}

// ===================== VIEW 2: MERGE SMALL ALBUMS =====================
function getFilteredMergeAlbums() {
  const threshold = Number($('smallThresholdSelect').value || 2);
  const q = ($('mergeSearchInput').value || '').trim().toLowerCase();
  return albums.filter((alb) => {
    if (alb.trackCount > threshold) return false;
    if (q && !alb.name.toLowerCase().includes(q) && !alb.remotePath.toLowerCase().includes(q)) return false;
    return true;
  });
}

function renderMergeView() {
  const list = getFilteredMergeAlbums();
  const hasReadOnly = list.some((a) => !a.isPersonalDrive);
  $('mergeReadOnlyWarning').classList.toggle('hidden', !hasReadOnly);

  // Drop selected IDs that are no longer valid
  const validIds = new Set(albums.filter((a) => a.isPersonalDrive).map((a) => a.id));
  for (const id of Array.from(mergeSelectedIds)) {
    if (!validIds.has(id)) mergeSelectedIds.delete(id);
  }
  updateMergeSelectionButtons();

  const container = $('mergeAlbumList');
  if (list.length === 0) {
    container.innerHTML = `<div class="card"><div class="sub">Không có Album nào có ≤ ${$('smallThresholdSelect').value} bài phù hợp bộ lọc.</div></div>`;
    return;
  }

  container.innerHTML = list.map((alb) => {
    const checked = mergeSelectedIds.has(alb.id) ? 'checked' : '';
    const disabled = alb.isPersonalDrive ? '' : 'disabled';
    const roClass = alb.isPersonalDrive ? '' : 'readonly';
    const badge = alb.isPersonalDrive
      ? '<span class="pill">Drive cá nhân • Ghi được</span>'
      : '<span class="pill warn">Chỉ đọc • Cần chép về Drive cá nhân</span>';
    return `
      <div class="merge-item ${roClass}">
        <input type="checkbox" class="merge-checkbox" data-merge-id="${escapeHtml(alb.id)}" ${checked} ${disabled} />
        <div class="merge-item-main">
          <div style="font-weight: 600; font-size: 14px;">${escapeHtml(alb.name)}</div>
          <div class="sub">${badge} • <b>${alb.trackCount} bài</b> ${alb.remotePath ? '• ' + escapeHtml(alb.remotePath) : ''}</div>
        </div>
        <button class="secondary" style="padding: 6px 10px; font-size: 12px;" data-preview-album="${escapeHtml(alb.id)}">Xem bài</button>
      </div>
    `;
  }).join('');
}

function updateMergeSelectionButtons() {
  const count = mergeSelectedIds.size;
  $('mergeSelectedCount').textContent = String(count);
  $('btnOpenMergeModal').disabled = count < 1 || isMerging;
}

function openMergeModal() {
  if (!hasValidDriveToken()) {
    showToast('Vui lòng kết nối Google Drive trước khi gom Album!', true);
    switchView('settings');
    return;
  }
  const selectedAlbums = albums.filter((a) => mergeSelectedIds.has(a.id) && a.isPersonalDrive);
  if (selectedAlbums.length === 0) return;

  const totalIndexedTracks = selectedAlbums.reduce((sum, a) => sum + a.trackCount, 0);
  $('mergeModalSummary').innerHTML =
    `Đã chọn <b>${selectedAlbums.length}</b> thư mục Album trên Google Drive cá nhân (ước tính <b>${totalIndexedTracks}</b> bài đã chỉ mục — khi chạy sẽ quét thực tế toàn bộ file nhạc trong từng thư mục).`;

  // Populate destination dropdown with all personal Drive folders NOT in the selected set (or allow merging into one of them)
  const destCandidates = albums.filter((a) => a.isPersonalDrive && a.remoteId);
  const selectEl = $('mergeDestExistingSelect');
  selectEl.innerHTML = destCandidates.map((a) => {
    const tag = mergeSelectedIds.has(a.id) ? ' (đang chọn — sẽ giữ lại làm đích)' : '';
    return `<option value="${escapeHtml(a.id)}">${escapeHtml(a.name)} (${a.trackCount} bài)${tag}</option>`;
  }).join('');

  $('mergeProgressWrap').classList.add('hidden');
  $('mergeLogBox').innerHTML = '';
  $('mergeProgressFill').style.width = '0%';
  $('mergeProgressPct').textContent = '0%';
  $('btnExecuteMerge').disabled = false;
  $('mergeModal').classList.remove('hidden');
}

function closeMergeModal() {
  if (isMerging) return;
  $('mergeModal').classList.add('hidden');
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

async function executeMergeAlbums() {
  if (isMerging) return;
  if (!hasValidDriveToken()) {
    return showToast('Phiên Google Drive đã hết hạn. Hãy kết nối lại.', true);
  }

  const mode = $('mergeTargetMode').value;
  let destFolderId = '';
  let destFolderName = '';
  let destSourceId = null;
  let destRemotePath = '';

  const selectedAll = albums.filter((a) => mergeSelectedIds.has(a.id) && a.isPersonalDrive && a.remoteId);
  if (selectedAll.length === 0) return;

  if (mode === 'existing') {
    const pickedId = $('mergeDestExistingSelect').value;
    const picked = albums.find((a) => a.id === pickedId);
    if (!picked || !picked.remoteId) {
      return showToast('Vui lòng chọn 1 Album đích hợp lệ.', true);
    }
    destFolderId = picked.remoteId;
    destFolderName = picked.name;
    destSourceId = picked.id;
    destRemotePath = picked.remotePath || ('Google Drive / ' + destFolderName);
  } else {
    destFolderName = $('mergeNewFolderName').value.trim();
    if (!destFolderName) {
      return showToast('Vui lòng nhập tên thư mục Album lớn mới.', true);
    }
  }

  // Exclude destination itself if the user picked one of the selected albums as destination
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
    // 1. Create new destination folder on Drive if needed
    if (mode === 'new') {
      setMergeProgress(5, 'Đang tạo thư mục đích trên Google Drive...');
      const parentId = $('mergeNewParentId').value.trim();
      const body = {
        name: destFolderName,
        mimeType: 'application/vnd.google-apps.folder'
      };
      if (parentId) body.parents = [parentId];
      const created = await gdriveFetchJson(
        'https://www.googleapis.com/drive/v3/files?fields=id,name&supportsAllDrives=true',
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(body)
        }
      );
      destFolderId = created.id;
      destSourceId = makeUuid();
      destRemotePath = 'Google Drive / ' + destFolderName;
      appendMergeLog(`✓ Đã tạo thư mục đích "${destFolderName}" (ID: ${destFolderId})`);
    }

    // 2. Inspect destination existing filenames for collision handling
    setMergeProgress(12, 'Đang kiểm tra danh sách file tại thư mục đích...');
    const existingDestFiles = await listDriveFolderFiles(destFolderId, false);
    const existingNamesLower = new Set(existingDestFiles.map((f) => String(f.name || '').toLowerCase()));

    // 3. Scan all source folders first so we know exact total file count for % progress
    const sourcePlans = [];
    let totalFilesToMove = 0;
    for (let i = 0; i < sourcesToMerge.length; i++) {
      const srcAlb = sourcesToMerge[i];
      setMergeProgress(12 + (i / sourcesToMerge.length) * 15, `Đang quét thư mục "${srcAlb.name}"...`);
      const audioFiles = await listDriveFolderFiles(srcAlb.remoteId, true);
      sourcePlans.push({ album: srcAlb, files: audioFiles });
      totalFilesToMove += audioFiles.length;
      appendMergeLog(`📂 "${srcAlb.name}": tìm thấy ${audioFiles.length} file nhạc.`);
    }

    // 4. Move files instantaneously via addParents + removeParents
    let movedGlobal = 0;
    const movedFileIds = [];
    const trashedSourceIds = [];

    for (const plan of sourcePlans) {
      const srcAlb = plan.album;
      let srcFailed = 0;
      for (const file of plan.files) {
        const { finalName, renamed } = resolveUniqueFileName(file.name, existingNamesLower);
        const moveUrl = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(file.id)}` +
          `?addParents=${encodeURIComponent(destFolderId)}` +
          `&removeParents=${encodeURIComponent(srcAlb.remoteId)}` +
          `&supportsAllDrives=true&fields=id,name,parents`;
        try {
          await gdriveFetchJson(moveUrl, {
            method: 'PATCH',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(renamed ? { name: finalName } : {})
          });
          movedGlobal++;
          movedFileIds.push(file.id);
          const pct = totalFilesToMove > 0 ? (28 + (movedGlobal / totalFilesToMove) * 56) : 84;
          setMergeProgress(pct, `Đang chuyển (${movedGlobal}/${totalFilesToMove}): ${finalName}`);
          if (renamed) {
            appendMergeLog(`  ↪ Trùng tên: "${file.name}" → "${finalName}"`);
          }
        } catch (err) {
          srcFailed++;
          appendMergeLog(`  ✗ Lỗi chuyển "${file.name}": ${err.message}`);
        }
      }

      // 5. After 100% files moved, trash empty child folder on Drive
      if (srcFailed === 0) {
        try {
          const remaining = await listDriveFolderFiles(srcAlb.remoteId, false);
          if (remaining.length === 0) {
            await gdriveFetchJson(
              `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(srcAlb.remoteId)}?supportsAllDrives=true`,
              {
                method: 'PATCH',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ trashed: true })
              }
            );
            appendMergeLog(`🗑️ Đã đưa thư mục rỗng "${srcAlb.name}" vào Thùng rác Google Drive.`);
          } else {
            appendMergeLog(`ℹ️ Giữ lại thư mục "${srcAlb.name}" trên Drive vì còn ${remaining.length} file khác (ảnh/text...).`);
          }
          trashedSourceIds.push(srcAlb.id);
        } catch (err) {
          appendMergeLog(`⚠️ Không đưa được "${srcAlb.name}" vào thùng rác: ${err.message}`);
        }
      } else {
        appendMergeLog(`⚠️ Bỏ qua xóa thư mục "${srcAlb.name}" do còn ${srcFailed} file lỗi.`);
      }
    }

    // 6. Sync cleanly to Supabase: soft-delete old child saved_sources, upsert 1 destination saved_source, update tracks
    setMergeProgress(88, 'Đang cập nhật cơ sở dữ liệu Supabase cho Điện thoại & TV...');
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

    // Repoint moved tracks in Supabase `tracks` table so Web Hub & Phone/TV stay clean immediately
    if (trashedSourceIds.length > 0) {
      for (const oldId of trashedSourceIds) {
        await supaFetch('/rest/v1/tracks?saved_source_id=eq.' + encodeURIComponent(oldId) + '&deleted_at=is.null', {
          method: 'PATCH',
          headers: authHeaders(),
          body: JSON.stringify({
            saved_source_id: destSourceId,
            album: destFolderName,
            updated_at: nowIso
          })
        });
      }
    }

    setMergeProgress(100, 'Hoàn tất gom Album!');
    appendMergeLog(`✅ XONG! Đã gom ${movedGlobal} bài từ ${trashedSourceIds.length} Album nhỏ vào "${destFolderName}".`);
    appendMergeLog('📱 Mở Điện thoại / Android TV bấm "Đồng bộ ngay" để tự cập nhật Album mới & xóa Album cũ.');

    mergeSelectedIds.clear();
    await refreshAll();
    showToast(`Gom thành công ${movedGlobal} bài vào "${destFolderName}"!`);
  } catch (e) {
    appendMergeLog('❌ Lỗi nghiêm trọng: ' + e.message);
    showToast('Gom Album thất bại: ' + e.message, true);
  } finally {
    isMerging = false;
    $('btnCancelMerge').disabled = false;
    $('btnExecuteMerge').disabled = false;
  }
}

// ===================== EVENT BINDINGS & BOOT =====================
function bindEvents() {
  $('btnSignIn').addEventListener('click', signIn);
  $('loginPassword').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') signIn();
  });
  $('btnSignOut').addEventListener('click', signOut);
  $('btnRefreshAll').addEventListener('click', () => refreshAll().then(() => showToast('Đã đồng bộ lại dữ liệu từ Supabase.')));
  $('btnSettingsRefresh').addEventListener('click', () => refreshAll().then(() => showToast('Đã tải lại từ Supabase.')));

  document.querySelectorAll('.nav-btn').forEach((btn) => {
    btn.addEventListener('click', () => switchView(btn.dataset.view));
  });

  // Drive OAuth controls
  $('btnConnectDriveSidebar').addEventListener('click', connectGoogleDrive);
  $('btnConnectDriveSettings').addEventListener('click', connectGoogleDrive);
  $('btnDisconnectDrive').addEventListener('click', disconnectGoogleDrive);
  $('btnSaveGoogleClientId').addEventListener('click', () => {
    const val = $('googleWebClientIdInput').value.trim();
    localStorage.setItem(STORAGE_GDRIVE_CLIENT_ID, val);
    showToast(val ? 'Đã lưu Google Web OAuth Client ID.' : 'Đã xóa Client ID.');
  });
  $('btnApplyManualDriveToken').addEventListener('click', applyManualDriveToken);

  // Library controls
  $('librarySearchInput').addEventListener('input', renderLibraryView);
  $('libraryFilterSelect').addEventListener('change', renderLibraryView);
  $('btnCloseAlbumDetail').addEventListener('click', closeAlbumDetail);
  $('btnPlayDetailAlbum').addEventListener('click', () => {
    const alb = albums.find((a) => a.id === openAlbumId);
    if (alb) playAlbumList(alb.tracks, 0);
  });
  $('btnScanDetailDrive').addEventListener('click', () => {
    const alb = albums.find((a) => a.id === openAlbumId);
    if (alb) liveScanAlbumFromDrive(alb);
  });

  $('albumGrid').addEventListener('click', (e) => {
    const playBtn = e.target.closest('[data-play-album]');
    if (playBtn) {
      e.stopPropagation();
      const alb = albums.find((a) => a.id === playBtn.dataset.playAlbum);
      if (alb) {
        if (alb.tracks.length > 0) playAlbumList(alb.tracks, 0);
        else openAlbumDetail(alb.id);
      }
      return;
    }
    const card = e.target.closest('.album-card');
    if (card && card.dataset.albumId) {
      openAlbumDetail(card.dataset.albumId);
    }
  });

  $('detailTracksList').addEventListener('click', (e) => {
    const row = e.target.closest('.track-row');
    if (!row) return;
    const alb = albums.find((a) => a.id === openAlbumId);
    const idx = Number(row.dataset.trackIndex || 0);
    if (alb) playAlbumList(alb.tracks, idx);
  });

  // Merge controls
  $('smallThresholdSelect').addEventListener('change', () => {
    renderMergeView();
    const threshold = Number($('smallThresholdSelect').value || 2);
    $('badgeSmallCount').textContent = String(albums.filter((a) => a.isPersonalDrive && a.trackCount <= threshold).length);
  });
  $('mergeSearchInput').addEventListener('input', renderMergeView);
  $('btnMergeSelectAll').addEventListener('click', () => {
    getFilteredMergeAlbums().filter((a) => a.isPersonalDrive).forEach((a) => mergeSelectedIds.add(a.id));
    renderMergeView();
  });
  $('btnMergeClearAll').addEventListener('click', () => {
    mergeSelectedIds.clear();
    renderMergeView();
  });
  $('mergeAlbumList').addEventListener('change', (e) => {
    const cb = e.target.closest('.merge-checkbox');
    if (!cb) return;
    const id = cb.dataset.mergeId;
    if (cb.checked) mergeSelectedIds.add(id);
    else mergeSelectedIds.delete(id);
    updateMergeSelectionButtons();
  });
  $('mergeAlbumList').addEventListener('click', (e) => {
    const previewBtn = e.target.closest('[data-preview-album]');
    if (previewBtn) {
      switchView('library');
      openAlbumDetail(previewBtn.dataset.previewAlbum);
    }
  });

  $('btnOpenMergeModal').addEventListener('click', openMergeModal);
  $('btnCloseMergeModal').addEventListener('click', closeMergeModal);
  $('btnCancelMerge').addEventListener('click', closeMergeModal);
  $('mergeTargetMode').addEventListener('change', () => {
    const isNew = $('mergeTargetMode').value === 'new';
    $('mergeExistingBox').classList.toggle('hidden', isNew);
    $('mergeNewBox').classList.toggle('hidden', !isNew);
  });
  $('btnExecuteMerge').addEventListener('click', executeMergeAlbums);

  // Player controls
  $('btnPlayPause').addEventListener('click', togglePlayPause);
  $('btnNext').addEventListener('click', playNextTrack);
  $('btnPrev').addEventListener('click', playPrevTrack);
  $('btnShuffle').addEventListener('click', () => {
    isShuffle = !isShuffle;
    $('btnShuffle').classList.toggle('active', isShuffle);
  });
  $('btnRepeat').addEventListener('click', () => {
    repeatMode = repeatMode === 'off' ? 'all' : repeatMode === 'all' ? 'one' : 'off';
    $('btnRepeat').classList.toggle('active', repeatMode !== 'off');
    $('btnRepeat').textContent = repeatMode === 'one' ? '🔂' : '🔁';
  });

  audioEl.volume = lastVolume;
  $('volumeSlider').addEventListener('input', (e) => {
    const v = Number(e.target.value);
    audioEl.volume = v;
    audioEl.muted = v === 0;
    if (v > 0) lastVolume = v;
    $('btnMute').textContent = v === 0 ? '🔇' : '🔊';
  });
  $('btnMute').addEventListener('click', () => {
    audioEl.muted = !audioEl.muted;
    $('btnMute').textContent = audioEl.muted ? '🔇' : '🔊';
    $('volumeSlider').value = audioEl.muted ? '0' : String(lastVolume);
  });

  $('seekSlider').addEventListener('input', () => {
    isSeeking = true;
    if (Number.isFinite(audioEl.duration) && audioEl.duration > 0) {
      const target = (Number($('seekSlider').value) / 1000) * audioEl.duration;
      $('timeCurrent').textContent = formatTime(target);
    }
  });
  $('seekSlider').addEventListener('change', () => {
    if (Number.isFinite(audioEl.duration) && audioEl.duration > 0) {
      audioEl.currentTime = (Number($('seekSlider').value) / 1000) * audioEl.duration;
    }
    isSeeking = false;
  });

  audioEl.addEventListener('timeupdate', () => {
    if (isSeeking || !Number.isFinite(audioEl.duration) || audioEl.duration <= 0) return;
    $('timeCurrent').textContent = formatTime(audioEl.currentTime);
    $('timeTotal').textContent = formatTime(audioEl.duration);
    $('seekSlider').value = String(Math.round((audioEl.currentTime / audioEl.duration) * 1000));
  });
  audioEl.addEventListener('play', () => {
    $('btnPlayPause').textContent = '⏸';
  });
  audioEl.addEventListener('pause', () => {
    $('btnPlayPause').textContent = '▶';
  });
  audioEl.addEventListener('ended', () => {
    if (repeatMode === 'one') {
      audioEl.currentTime = 0;
      audioEl.play().catch(() => {});
    } else {
      playNextTrack();
    }
  });

  // Keyboard shortcut: Space to play/pause when not typing
  document.addEventListener('keydown', (e) => {
    if (e.code !== 'Space') return;
    const tag = (document.activeElement && document.activeElement.tagName || '').toLowerCase();
    if (tag === 'input' || tag === 'textarea' || tag === 'select' || tag === 'button') return;
    if (!session) return;
    e.preventDefault();
    togglePlayPause();
  });

  // PWA install prompt
  window.addEventListener('beforeinstallprompt', (e) => {
    e.preventDefault();
    deferredPwaPrompt = e;
    $('btnInstallPwa').classList.remove('hidden');
  });
  $('btnInstallPwa').addEventListener('click', async () => {
    if (!deferredPwaPrompt) return;
    deferredPwaPrompt.prompt();
    const res = await deferredPwaPrompt.userChoice;
    if (res && res.outcome === 'accepted') {
      $('btnInstallPwa').classList.add('hidden');
      showToast('Đang cài đặt Music-C Studio lên máy tính!');
    }
    deferredPwaPrompt = null;
  });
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
