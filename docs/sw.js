// Music-C Studio PWA Service Worker (v2.2.2)
// 1. Network-first App Shell caching with normalized ?v= cache keys.
// 2. Range-streaming proxy for Google Drive audio (./gdrive-stream/<fileId>)
//    keeping the OAuth Bearer token strictly in SW RAM, forwarding Range headers,
//    supporting 401 silent refresh via page MessageChannel and 429/503 exponential backoff.

const CACHE_NAME = 'music-c-studio-v2.2.2-r11';
const APP_SHELL = [
  './studio.html',
  './studio.css',
  './studio.js',
  './manifest.json',
  './ic_cloudpulse_512.png'
];

const STREAM_PATH_RE = /\/gdrive-stream\/([a-zA-Z0-9_-]{10,})$/;

// Strictly in-memory token store (never persisted to CacheStorage or IndexedDB)
let driveAccessToken = '';
let driveTokenExpiresAtMs = 0;

function hasUsableMemoryToken() {
  if (!driveAccessToken) return false;
  if (!driveTokenExpiresAtMs) return true;
  return Date.now() < driveTokenExpiresAtMs - 15000;
}

function normalizeStaticCacheUrl(requestUrl) {
  const u = new URL(requestUrl);
  u.searchParams.delete('v');
  return u.toString();
}

function sleep(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal && signal.aborted) {
      return reject(new DOMException('Aborted', 'AbortError'));
    }
    const timer = setTimeout(resolve, ms);
    if (signal) {
      signal.addEventListener('abort', () => {
        clearTimeout(timer);
        reject(new DOMException('Aborted', 'AbortError'));
      }, { once: true });
    }
  });
}

function parseRetryAfterMs(headerVal) {
  if (!headerVal) return 0;
  const secs = Number(headerVal);
  if (Number.isFinite(secs) && secs > 0) {
    return Math.min(10000, Math.round(secs * 1000));
  }
  const dateMs = Date.parse(headerVal);
  if (Number.isFinite(dateMs)) {
    const diff = dateMs - Date.now();
    if (diff > 0) return Math.min(10000, diff);
  }
  return 0;
}

async function requestDriveTokenFromClient(clientId, forceRefresh) {
  try {
    let targetClient = null;
    if (clientId) {
      targetClient = await self.clients.get(clientId);
    }
    if (!targetClient) {
      const list = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
      targetClient = list.find((c) => c.visibilityState === 'visible') || list[0] || null;
    }
    if (!targetClient) return '';

    return await new Promise((resolve) => {
      const channel = new MessageChannel();
      let settled = false;
      const done = (tok) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        resolve(tok || '');
      };
      const timer = setTimeout(() => done(''), 15000);
      channel.port1.onmessage = (ev) => {
        const d = ev.data || {};
        if (d.token) {
          driveAccessToken = String(d.token);
          driveTokenExpiresAtMs = Number(d.expiresAtMs || 0);
          done(driveAccessToken);
        } else {
          if (forceRefresh) {
            driveAccessToken = '';
            driveTokenExpiresAtMs = 0;
          }
          done('');
        }
      };
      targetClient.postMessage(
        { type: 'REQUEST_DRIVE_TOKEN', forceRefresh: Boolean(forceRefresh) },
        [channel.port2]
      );
    });
  } catch (_) {
    return '';
  }
}

async function proxyDriveStream(request, fileId, clientId) {
  let token = hasUsableMemoryToken() ? driveAccessToken : '';
  if (!token) {
    token = await requestDriveTokenFromClient(clientId, false);
  }
  if (!token) {
    return new Response(JSON.stringify({ error: 'Google Drive token unavailable' }), {
      status: 401,
      headers: {
        'Content-Type': 'application/json; charset=utf-8',
        'Cache-Control': 'no-store'
      }
    });
  }

  const upstreamUrl = `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
  const rangeHeader = request.headers.get('Range');
  const ifRangeHeader = request.headers.get('If-Range');
  const signal = request.signal;

  let refreshedOnce = false;
  const maxRetries = 3;

  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    const upstreamHeaders = new Headers();
    upstreamHeaders.set('Authorization', 'Bearer ' + token);
    if (rangeHeader) upstreamHeaders.set('Range', rangeHeader);
    if (ifRangeHeader) upstreamHeaders.set('If-Range', ifRangeHeader);

    let upstreamRes;
    try {
      upstreamRes = await fetch(upstreamUrl, {
        method: 'GET',
        headers: upstreamHeaders,
        mode: 'cors',
        credentials: 'omit',
        cache: 'no-store',
        signal
      });
    } catch (err) {
      if (err && err.name === 'AbortError') {
        return new Response(null, { status: 499 });
      }
      if (attempt < maxRetries) {
        await sleep(Math.min(8000, 500 * Math.pow(2, attempt)) + Math.random() * 250, signal);
        continue;
      }
      return new Response('Upstream network error', {
        status: 502,
        headers: { 'Cache-Control': 'no-store' }
      });
    }

    if (upstreamRes.status === 401 && !refreshedOnce) {
      refreshedOnce = true;
      const newToken = await requestDriveTokenFromClient(clientId, true);
      if (newToken) {
        token = newToken;
        attempt--; // do not consume backoff retry slot for auth refresh
        continue;
      }
    }

    if ((upstreamRes.status === 429 || upstreamRes.status === 503 || upstreamRes.status === 500 || upstreamRes.status === 502) && attempt < maxRetries) {
      const retryAfter = parseRetryAfterMs(upstreamRes.headers.get('Retry-After'));
      const backoff = retryAfter || (Math.min(8000, 500 * Math.pow(2, attempt)) + Math.random() * 250);
      await sleep(backoff, signal);
      continue;
    }

    const responseHeaders = new Headers();
    const passThrough = [
      'Content-Type',
      'Content-Length',
      'Content-Range',
      'Accept-Ranges',
      'ETag',
      'Last-Modified'
    ];
    for (const h of passThrough) {
      const val = upstreamRes.headers.get(h);
      if (val) responseHeaders.set(h, val);
    }
    const requestedMime = new URL(request.url).searchParams.get('mime') || '';
    const upstreamCt = (responseHeaders.get('Content-Type') || '').toLowerCase();
    if ((!upstreamCt || upstreamCt.startsWith('application/octet-stream')) && /^audio\/[a-z0-9.+-]+$/i.test(requestedMime)) {
      responseHeaders.set('Content-Type', requestedMime);
    }
    if (!responseHeaders.has('Accept-Ranges')) {
      responseHeaders.set('Accept-Ranges', 'bytes');
    }
    responseHeaders.set('Cache-Control', 'no-store');

    return new Response(upstreamRes.body, {
      status: upstreamRes.status,
      statusText: upstreamRes.statusText,
      headers: responseHeaders
    });
  }

  return new Response('Upstream retries exhausted', {
    status: 503,
    headers: { 'Cache-Control': 'no-store' }
  });
}

self.addEventListener('install', (event) => {
  self.skipWaiting();
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(APP_SHELL)).catch(() => {})
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('message', (event) => {
  const data = event.data || {};
  const replyPort = event.ports && event.ports[0];

  if (data.type === 'SET_DRIVE_TOKEN') {
    driveAccessToken = String(data.token || '');
    driveTokenExpiresAtMs = Number(data.expiresAtMs || 0);
    if (replyPort) replyPort.postMessage({ ok: true });
    return;
  }

  if (data.type === 'CLEAR_DRIVE_TOKEN') {
    driveAccessToken = '';
    driveTokenExpiresAtMs = 0;
    if (replyPort) replyPort.postMessage({ ok: true });
    return;
  }

  if (data.type === 'GET_DRIVE_TOKEN_STATUS') {
    if (replyPort) replyPort.postMessage({ hasToken: hasUsableMemoryToken() });
    return;
  }

  if (data.type === 'SKIP_WAITING') {
    self.skipWaiting();
  }
});

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);
  if (event.request.method !== 'GET' || url.origin !== self.location.origin) {
    return;
  }

  const streamMatch = url.pathname.match(STREAM_PATH_RE);
  if (streamMatch) {
    event.respondWith(proxyDriveStream(event.request, streamMatch[1], event.clientId));
    return;
  }

  const normalizedKey = normalizeStaticCacheUrl(event.request.url);
  event.respondWith(
    fetch(event.request)
      .then((response) => {
        if (response && response.status === 200 && response.type === 'basic') {
          const clone = response.clone();
          caches.open(CACHE_NAME)
            .then((cache) => cache.put(normalizedKey, clone))
            .catch(() => {});
        }
        return response;
      })
      .catch(() =>
        caches.open(CACHE_NAME).then((cache) =>
          cache.match(normalizedKey).then((hit) => hit || cache.match(event.request, { ignoreSearch: true }))
        )
      )
  );
});
