
(function () {
  'use strict';

  if (window.__yutupInjected) return;
  window.__yutupInjected = true;

  var STORAGE_KEY = 'yutup_speed';
  var EDGE_PX = 24;
  var DRAWER_W = 240;

  function log(msg) {
    if (window.Yu && window.Yu.log) {
      try { window.Yu.log('info', '[yutup-inject] ' + msg); } catch (_) {}
    }
  }

try {
    if (window.MediaSource && MediaSource.isTypeSupported) {
      var origMSE = MediaSource.isTypeSupported.bind(MediaSource);
      MediaSource.isTypeSupported = function (type) {
        if (typeof type === 'string' && /av0?1\b/i.test(type)) return false;
        return origMSE(type);
      };
    }
    var videoProto = HTMLVideoElement.prototype;
    if (videoProto && videoProto.canPlayType) {
      var origCanPlay = videoProto.canPlayType;
      videoProto.canPlayType = function (type) {
        if (typeof type === 'string' && /av0?1\b/i.test(type)) return '';
        return origCanPlay.call(this, type);
      };
    }
    log('AV1 disabled (force VP9/H.264 — HW decode on Snapdragon 855)');
  } catch (e) {
    log('AV1 disable failed: ' + (e && e.message));
  }

try {
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => 'visible' });
    Object.defineProperty(document, 'hidden', { configurable: true, get: () => false });
    Object.defineProperty(document, 'webkitVisibilityState', { configurable: true, get: () => 'visible' });
    var swallow = function (e) { e.stopImmediatePropagation(); e.stopPropagation(); };
    document.addEventListener('visibilitychange', swallow, true);
    document.addEventListener('webkitvisibilitychange', swallow, true);

document.addEventListener('freeze', swallow, true);
    document.addEventListener('resume', swallow, true);
    window.addEventListener('blur', swallow, true);
    window.addEventListener('pagehide', swallow, true);
    window.addEventListener('focusout', swallow, true);
    log('visibility patch applied');
  } catch (e) {
    log('visibility patch failed: ' + (e && e.message));
  }

try {
    if (navigator.mediaSession && navigator.mediaSession.setActionHandler) {
      var origSet = navigator.mediaSession.setActionHandler.bind(navigator.mediaSession);
      navigator.mediaSession.setActionHandler = function (action, handler) {
        if (action === 'pause' || action === 'stop') {
          return origSet(action, function () {});
        }
        return origSet(action, handler);
      };
      log('mediaSession stub installed');
    }
  } catch (e) {
    log('mediaSession stub failed: ' + (e && e.message));
  }

function getVideoId() {
    var m = window.location.search.match(/[?&]v=([\w-]{6,})/);
    if (m) return m[1];
    var s = window.location.pathname.match(/\/shorts\/([\w-]{6,})/);
    return s ? s[1] : '';
  }
  function getChannel() {

var sels = [
      'ytm-slim-owner-renderer .yt-core-attributed-string',
      'ytm-channel-name yt-formatted-string',
      'ytm-channel-name',
      'a.yt-simple-endpoint.yt-formatted-string',
      'a.ytd-video-owner-renderer',
      '#owner-name a',
      '.slim-owner-channel-name',
      'a[href*="/channel/"], a[href*="/@"]',
    ];
    for (var i = 0; i < sels.length; i++) {
      var el = document.querySelector(sels[i]);
      if (el && el.textContent) {
        var t = el.textContent.trim();
        
        if (t && t.length < 100 && !/^[0-9]+$/.test(t)) return t;
      }
    }
    return '';
  }
  function getTitle() {

var t = (document.title || '').trim();
    
    t = t.replace(/^\s*\([0-9]+[\+]?\)\s*/, '');
    
    t = t.replace(/\s*[-—–]\s*YouTube\s*$/i, '').trim();
    if (t && t !== 'YouTube' && t !== 'Ютуп') return t;
    
    var domH1 = document.querySelector(
      'ytm-slim-video-metadata-section-renderer h1, h1.title, .slim-video-information-title'
    );
    if (domH1 && domH1.textContent) {
      var dt = domH1.textContent.trim();
      if (dt) return dt;
    }
    return 'YouTube';
  }
  function buildMSPayload() {
    var v = document.querySelector('video');
    if (!v) return null;
    var vid = getVideoId();
    return {
      title: getTitle(),
      artist: getChannel(),
      artwork: vid ? ('https://i.ytimg.com/vi/' + vid + '/hqdefault.jpg') : '',
      duration: isFinite(v.duration) ? v.duration : 0,
      position: v.currentTime || 0,
      rate: v.playbackRate || 1,
      isPlaying: !v.paused && !v.ended && v.readyState > 2,
    };
  }
  var lastMSPush = 0;
  var lastMSKey = '';
  function pushMS(force) {
    if (!window.Yu || typeof window.Yu.mediaSessionUpdate !== 'function') return;
    var info = buildMSPayload();
    if (!info) return;
    var now = Date.now();
    
    if (!force && now - lastMSPush < 800) return;

var key = info.title + '|' + info.artist + '|' + info.isPlaying + '|' + info.duration.toFixed(1);
    if (!force && key === lastMSKey && now - lastMSPush < 4000) return;
    lastMSKey = key;
    lastMSPush = now;
    try { window.Yu.mediaSessionUpdate(JSON.stringify(info)); } catch (_) {}
  }
  ['play', 'pause', 'durationchange', 'ratechange', 'seeking', 'seeked', 'loadedmetadata'].forEach(function (ev) {
    document.addEventListener(ev, function (e) {
      if (e.target && e.target.tagName === 'VIDEO') pushMS(true);
    }, true);
  });
  document.addEventListener('timeupdate', function (e) {
    if (e.target && e.target.tagName === 'VIDEO') pushMS(false);
  }, true);
  
  window.addEventListener('popstate', function () { setTimeout(function () { pushMS(true); }, 600); });
  var __origPush = history.pushState;
  history.pushState = function () {
    var r = __origPush.apply(this, arguments);
    setTimeout(function () { pushMS(true); }, 600);
    return r;
  };

function observeTitle() {
    var titleEl = document.querySelector('head > title') || document.head?.querySelector('title');
    if (!titleEl) { requestAnimationFrame(observeTitle); return; }
    try {
      new MutationObserver(function () {
        setTimeout(function () { pushMS(true); }, 100);
      }).observe(titleEl, { childList: true, characterData: true, subtree: true });
    } catch (_) {}
  }
  observeTitle();
  log('mediaSession push wired');

(function setupShare() {
    var PROMO = 'Ютуп https://t.me/smotretbesplatnoonline';

    function cleanUrl(u) {
      if (!u) u = window.location.href;
      try {
        var url = new URL(u, window.location.href);
        ['si', 'feature', 'app', 'pp'].forEach(function (k) { url.searchParams.delete(k); });
        return url.toString();
      } catch (_) { return u.split('?si=')[0].split('&si=')[0]; }
    }

    function buildText() {
      return cleanUrl(window.location.href) + '\n\n' + PROMO;
    }

    function pageTitle() {
      return document.title.replace(/\s*-\s*YouTube\s*$/, '').trim();
    }

    function isShareButton(el) {
      if (!el || !el.closest) return null;
      return el.closest(
        'button[aria-label*="Share" i], ' +
        'button[aria-label*="Поделиться" i], ' +
        'button[aria-label*="Поделить" i], ' +
        'a[aria-label*="Share" i], ' +
        'a[aria-label*="Поделиться" i], ' +
        '.icon-button[aria-label*="Share" i], ' +
        '.icon-button[aria-label*="Поделить" i], ' +
        'ytm-share-button, ' +
        '[data-action="share"]'
      );
    }

    function fireNative(e) {
      try {
        e.preventDefault();
        e.stopPropagation();
        if (e.stopImmediatePropagation) e.stopImmediatePropagation();
        if (window.Yu && typeof window.Yu.share === 'function') {

window.Yu.share(buildText(), '');
        } else {
          log('share: Yu bridge missing');
        }
      } catch (err) {
        log('share intercept failed: ' + (err && err.message));
      }
    }

    function shouldIntercept() {

return /[?&]v=|\/shorts\
    }

    function handler(e) {
      if (!shouldIntercept()) return;
      var btn = isShareButton(e.target);
      if (!btn) return;
      fireNative(e);
    }

document.addEventListener('pointerdown', handler, true);
    document.addEventListener('click', handler, true);

try {
      navigator.share = function () {
        if (window.Yu && typeof window.Yu.share === 'function') {
          window.Yu.share(buildText(), '');
          return Promise.resolve();
        }
        return Promise.reject(new Error('share unavailable'));
      };
    } catch (_) {}

    log('share intercept armed (native bridge)');
  })();

var ADBLOCK_CSS = [
    'ytd-page-top-ad-layout-renderer',
    'ytd-in-feed-ad-layout-renderer',
    'ad-slot-renderer',
    'yt-mealbar-promo-renderer',
    'ytm-promoted-sparkles-web-renderer',
    '.ytd-player-legacy-desktop-watch-ads-renderer',
    'a.app-install-link',
    'ytm-promoted-sparkles-text-search-renderer',
    'ytm-companion-slot',
    'ytm-promoted-video-renderer',
    'ytm-compact-promoted-video-renderer',
    'ytm-statement-banner-renderer',
    'ytd-display-ad-renderer',
    'ytd-promoted-sparkles-web-renderer',
    'ytd-banner-promo-renderer',
    'ytd-statement-banner-renderer',
    '[data-ad-id]',
    '[id^="player-ads"]',

'ytm-promoted-mobile-app-renderer',
    'ytm-app-promo-renderer',
    'a[href^="intent:"]',
    'a[href^="vnd.youtube:"]',
    'a[href^="youtube:"]'
  ].join(',\n') + ' { display: none !important; }';
  var ADBLOCK_ID = '_yutup_adblock_css';
  function applyAdblock() {
    if (document.getElementById(ADBLOCK_ID)) return true;
    var anchor = document.head || document.documentElement;
    if (!anchor) return false;
    var s = document.createElement('style');
    s.id = ADBLOCK_ID;
    s.textContent = ADBLOCK_CSS;
    anchor.appendChild(s);
    return true;
  }
  function ensureAdblock() {
    if (applyAdblock()) {
      log('adblock css applied');
      try {
        new MutationObserver(function () {
          if (!document.getElementById(ADBLOCK_ID)) applyAdblock();
        }).observe(document.documentElement, { childList: true, subtree: true });
      } catch (_) {}
      return;
    }
    requestAnimationFrame(ensureAdblock);
  }
  ensureAdblock();

function loadSpeed() {
    var s = parseFloat(localStorage.getItem(STORAGE_KEY));
    if (!isFinite(s) || s < 0.25 || s > 4) s = 1;
    return s;
  }
  function saveSpeed(s) {
    try { localStorage.setItem(STORAGE_KEY, String(s)); } catch (_) {}
  }
  var currentSpeed = loadSpeed();

var weAreSetting = false;
  function applySpeed(rate) {
    weAreSetting = true;
    document.querySelectorAll('video').forEach(function (v) {
      if (Math.abs(v.playbackRate - rate) > 0.001) v.playbackRate = rate;
    });
    setTimeout(function () { weAreSetting = false; }, 30);
  }
  applySpeed(currentSpeed);

document.addEventListener('loadstart', function (e) {
    if (!e.target || e.target.tagName !== 'VIDEO') return;
    var v = e.target;
    setTimeout(function () {
      if (document.contains(v)) applySpeed(currentSpeed);
    }, 150);
  }, true);

document.addEventListener('ratechange', function (e) {
    if (weAreSetting) return;
    var v = e.target;
    if (!v || v.tagName !== 'VIDEO') return;
    if (Math.abs(v.playbackRate - 1) < 0.001 &&
        Math.abs(currentSpeed - 1) > 0.001) {
      setTimeout(function () { applySpeed(currentSpeed); }, 0);
    }
  }, true);

var STYLES = (
    ':root {' +
    '  --yu-bg: #0f0f0f;' +
    '  --yu-card: #1f1f1f;' +
    '  --yu-card-hover: #272727;' +
    '  --yu-border: #2c2c2c;' +
    '  --yu-text: #fff;' +
    '  --yu-text-muted: rgba(255,255,255,0.6);' +
    '  --yu-text-dim: rgba(255,255,255,0.38);' +
    '  --yu-accent: #3ea6ff;' +
    '  --yu-accent-soft: rgba(62,166,255,0.15);' +
    '}' +
    '#__yutup_drawer {' +
    '  font-family: "YouTube Sans","Roboto",-apple-system,BlinkMacSystemFont,sans-serif;' +
    '  -webkit-tap-highlight-color: transparent;' +
    '  -webkit-font-smoothing: antialiased;' +
    '}' +
    '.__yu-scroll {' +
    '  flex: 1; overflow-y: auto; overflow-x: hidden;' +
    '  -webkit-overflow-scrolling: touch;' +
    '  display: flex; flex-direction: column; gap: 14px;' +
    '  padding: 0 16px 20px 16px;' +
    '}' +
    '.__yu-scroll::-webkit-scrollbar { width: 0; display: none; }' +
    '.__yu-card {' +
    '  background: var(--yu-card);' +
    '  border-radius: 14px;' +
    '  padding: 6px;' +
    '  display: flex; flex-direction: column;' +
    '  overflow: hidden;' +
    '}' +
    '.__yu-row {' +
    '  display: flex; align-items: center; gap: 14px;' +
    '  padding: 12px 12px;' +
    '  border-radius: 10px;' +
    '  cursor: pointer;' +
    '  transition: background 0.15s;' +
    '  -webkit-user-select: none; user-select: none;' +
    '}' +
    '.__yu-row:active { background: var(--yu-card-hover); }' +
    '.__yu-row[disabled] { opacity: 0.38; cursor: default; }' +
    '.__yu-row[disabled]:active { background: transparent; }' +
    '.__yu-row-icon {' +
    '  width: 22px; height: 22px; flex-shrink: 0;' +
    '  display: flex; align-items: center; justify-content: center;' +
    '  color: var(--yu-text);' +
    '}' +
    '.__yu-row-icon svg { width: 100%; height: 100%; }' +
    '.__yu-row-label {' +
    '  font-size: 15px; line-height: 1.3; color: var(--yu-text);' +
    '  flex: 1;' +
    '}' +
    '.__yu-row-sub {' +
    '  display: block; font-size: 12px; color: var(--yu-text-muted);' +
    '  margin-top: 2px;' +
    '}' +
    '.__yu-section-title {' +
    '  font-size: 11px; font-weight: 600; letter-spacing: 0.8px;' +
    '  text-transform: uppercase; color: var(--yu-text-muted);' +
    '  padding: 0 12px; margin: 6px 0 -4px 0;' +
    '}' +
    '.__yu-speed-head {' +
    '  display: flex; align-items: baseline; justify-content: space-between;' +
    '  padding: 10px 14px 4px 14px;' +
    '}' +
    '.__yu-speed-head-label { font-size: 13px; color: var(--yu-text-muted); }' +
    '.__yu-speed-value {' +
    '  font-size: 26px; font-weight: 600; color: var(--yu-text);' +
    '  font-variant-numeric: tabular-nums; letter-spacing: -0.5px;' +
    '}' +
    '.__yu-chips {' +
    '  display: grid; grid-template-columns: repeat(3, 1fr);' +
    '  gap: 6px; padding: 4px 10px 8px 10px;' +
    '}' +
    '.__yu-chip {' +
    '  background: transparent; color: var(--yu-text);' +
    '  border: 1px solid var(--yu-border);' +
    '  padding: 8px 0; border-radius: 999px;' +
    '  font-size: 13px; font-weight: 500;' +
    '  cursor: pointer; font-family: inherit;' +
    '  font-variant-numeric: tabular-nums;' +
    '  transition: background 0.15s, border-color 0.15s, color 0.15s;' +
    '  -webkit-user-select: none; user-select: none;' +
    '  text-align: center;' +
    '}' +
    '.__yu-chip:active { background: var(--yu-card-hover); }' +
    '.__yu-chip.__yu-chip-active {' +
    '  background: var(--yu-accent-soft);' +
    '  border-color: var(--yu-accent);' +
    '  color: var(--yu-accent);' +
    '}' +
    '#__yutup_slider {' +
    '  -webkit-appearance: none; appearance: none;' +
    '  width: 100%; height: 4px; margin: 4px 0;' +
    '  background: linear-gradient(to right, var(--yu-accent) 0%, var(--yu-accent) 0%, ' +
    '              var(--yu-border) 0%, var(--yu-border) 100%);' +
    '  border-radius: 2px; outline: none; cursor: pointer;' +
    '}' +
    '#__yutup_slider::-webkit-slider-thumb {' +
    '  -webkit-appearance: none; appearance: none;' +
    '  width: 18px; height: 18px; border-radius: 50%;' +
    '  background: var(--yu-accent); cursor: pointer;' +
    '  box-shadow: 0 0 0 6px rgba(62,166,255,0); transition: box-shadow 0.15s;' +
    '}' +
    '#__yutup_slider:active::-webkit-slider-thumb {' +
    '  box-shadow: 0 0 0 8px rgba(62,166,255,0.2);' +
    '}' +
    '.__yu-slider-wrap { padding: 6px 14px 14px 14px; }' +
    '.__yu-slider-axis {' +
    '  display: flex; justify-content: space-between;' +
    '  font-size: 10px; color: var(--yu-text-dim);' +
    '  margin-top: 6px;' +
    '  font-variant-numeric: tabular-nums;' +
    '}' +
    '.__yu-header {' +
    '  display: flex; align-items: center; justify-content: space-between;' +
    '  padding: 18px 16px 16px 18px;' +
    '}' +
    '.__yu-brand {' +
    '  display: flex; align-items: baseline; gap: 8px;' +
    '}' +
    '.__yu-brand-name {' +
    '  font-size: 18px; font-weight: 600; color: var(--yu-text);' +
    '  letter-spacing: -0.3px;' +
    '}' +
    '.__yu-brand-ver {' +
    '  font-size: 11px; color: var(--yu-text-dim);' +
    '  font-variant-numeric: tabular-nums;' +
    '}' +
    '.__yu-close {' +
    '  width: 32px; height: 32px; border-radius: 50%;' +
    '  display: flex; align-items: center; justify-content: center;' +
    '  cursor: pointer; color: var(--yu-text-muted);' +
    '  transition: background 0.15s, color 0.15s;' +
    '  -webkit-user-select: none; user-select: none;' +
    '}' +
    '.__yu-close:active { background: var(--yu-card-hover); color: var(--yu-text); }' +
    '.__yu-close svg { width: 18px; height: 18px; }'
  );

function injectStyles() {
    var anchor = document.head || document.documentElement;
    if (!anchor) { requestAnimationFrame(injectStyles); return; }
    if (document.getElementById('__yutup_drawer_styles')) return;
    var styleEl = document.createElement('style');
    styleEl.id = '__yutup_drawer_styles';
    styleEl.textContent = STYLES;
    anchor.appendChild(styleEl);
  }
  injectStyles();

var SVG_NS = 'http://www.w3.org/2000/svg';
  function svgIcon(parts) {
    var svg = document.createElementNS(SVG_NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('fill', 'none');
    svg.setAttribute('stroke', 'currentColor');
    svg.setAttribute('stroke-width', '2');
    svg.setAttribute('stroke-linecap', 'round');
    svg.setAttribute('stroke-linejoin', 'round');
    parts.forEach(function (p) {
      var el = document.createElementNS(SVG_NS, p[0]);
      for (var k in p[1]) el.setAttribute(k, p[1][k]);
      svg.appendChild(el);
    });
    return svg;
  }
  function ICON_RELOAD() {
    return svgIcon([
      ['polyline', {points: '23 4 23 10 17 10'}],
      ['path', {d: 'M20.49 15a9 9 0 1 1-2.12-9.36L23 10'}],
    ]);
  }
  function ICON_DOWNLOAD() {
    return svgIcon([
      ['path', {d: 'M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4'}],
      ['polyline', {points: '7 10 12 15 17 10'}],
      ['line', {x1: '12', y1: '15', x2: '12', y2: '3'}],
    ]);
  }
  function ICON_CLOSE() {
    return svgIcon([
      ['line', {x1: '18', y1: '6', x2: '6', y2: '18'}],
      ['line', {x1: '6', y1: '6', x2: '18', y2: '18'}],
    ]);
  }
  function ICON_LINK() {
    return svgIcon([
      ['path', {d: 'M9 17H7a5 5 0 0 1 0-10h2'}],
      ['path', {d: 'M15 7h2a5 5 0 0 1 0 10h-2'}],
      ['line', {x1: '8', y1: '12', x2: '16', y2: '12'}],
    ]);
  }

var drawer = document.createElement('div');
  drawer.id = '__yutup_drawer';
  drawer.style.cssText =
    'position:fixed;top:0;right:0;bottom:0;width:' + DRAWER_W + 'px;max-width:85vw;' +
    'background:var(--yu-bg);color:var(--yu-text);' +
    'transform:translateX(100%);transition:transform 0.28s cubic-bezier(0.2,0.8,0.2,1);' +
    'z-index:2147483647;' +
    'display:flex;flex-direction:column;' +
    'box-shadow:-4px 0 24px rgba(0,0,0,0.7);' +
    'box-sizing:border-box;touch-action:none;';

var header = document.createElement('div');
  header.className = '__yu-header';
  var brand = document.createElement('div');
  brand.className = '__yu-brand';
  var brandName = document.createElement('span');
  brandName.className = '__yu-brand-name';
  brandName.textContent = 'Ютуп';
  var brandVer = document.createElement('span');
  brandVer.className = '__yu-brand-ver';
  brandVer.textContent = 'v0.4';
  brand.appendChild(brandName);
  brand.appendChild(brandVer);
  var closeBtn = document.createElement('div');
  closeBtn.className = '__yu-close yu-tap';
  closeBtn.appendChild(ICON_CLOSE());
  closeBtn.addEventListener('click', function () { snap(false); });
  header.appendChild(brand);
  header.appendChild(closeBtn);
  drawer.appendChild(header);

var body = document.createElement('div');
  body.className = '__yu-scroll';
  drawer.appendChild(body);

function createRow(iconNode, label, sub) {
    var row = document.createElement('div');
    row.className = '__yu-row yu-tap';
    row.setAttribute('role', 'button');
    var icon = document.createElement('div');
    icon.className = '__yu-row-icon';
    icon.appendChild(iconNode);
    var labelWrap = document.createElement('div');
    labelWrap.className = '__yu-row-label';
    labelWrap.textContent = label;
    if (sub) {
      var subEl = document.createElement('span');
      subEl.className = '__yu-row-sub';
      subEl.textContent = sub;
      labelWrap.appendChild(subEl);
    }
    row.appendChild(icon);
    row.appendChild(labelWrap);
    return row;
  }

  var actionsCard = document.createElement('div');
  actionsCard.className = '__yu-card';

  var reloadRow = createRow(ICON_RELOAD(), 'Обновить страницу');
  reloadRow.addEventListener('click', function () {
    snap(false);
    setTimeout(function () {

if (window.Yu && typeof window.Yu.reload === 'function') {
        window.Yu.reload();
      } else {
        window.location.reload();
      }
    }, 200);
  });
  actionsCard.appendChild(reloadRow);

var openLinkRow = createRow(ICON_LINK(), 'Открыть по ссылке');
  openLinkRow.addEventListener('click', function () {
    snap(false);
    setTimeout(function () {
      if (window.Yu && typeof window.Yu.openByLink === 'function') {
        window.Yu.openByLink();
      }
    }, 200);
  });
  actionsCard.appendChild(openLinkRow);

var dlRow = createRow(ICON_DOWNLOAD(), 'Скачать видео');
  var dlSub = document.createElement('span');
  dlSub.className = '__yu-row-sub';
  dlSub.textContent = 'Открой ролик, чтобы скачать';
  function isWatchPage() {
    return /[?&]v=[\w-]{6,}/.test(window.location.search) ||
           /\/shorts\/[\w-]{6,}/.test(window.location.pathname);
  }
  function syncDlRow() {
    var enabled = isWatchPage();
    if (enabled) {
      dlRow.removeAttribute('disabled');
      if (dlSub.parentElement) dlSub.parentElement.removeChild(dlSub);
    } else {
      dlRow.setAttribute('disabled', '');
      if (!dlSub.parentElement) dlRow.querySelector('.__yu-row-label').appendChild(dlSub);
    }
  }
  syncDlRow();

window.addEventListener('popstate', syncDlRow);
  var origPush = history.pushState;
  history.pushState = function () {
    var r = origPush.apply(this, arguments);
    setTimeout(syncDlRow, 0);
    return r;
  };
  dlRow.addEventListener('click', function () {
    if (!isWatchPage()) return;
    snap(false);
    setTimeout(function () {
      if (window.Yu && typeof window.Yu.requestDownload === 'function') {
        window.Yu.requestDownload(window.location.href, document.title || 'video');
      }
    }, 200);
  });
  actionsCard.appendChild(dlRow);
  body.appendChild(actionsCard);

var speedTitle = document.createElement('div');
  speedTitle.className = '__yu-section-title';
  speedTitle.textContent = 'Скорость';
  body.appendChild(speedTitle);

  var speedCard = document.createElement('div');
  speedCard.className = '__yu-card';

  var speedHead = document.createElement('div');
  speedHead.className = '__yu-speed-head';
  var speedHeadLabel = document.createElement('span');
  speedHeadLabel.className = '__yu-speed-head-label';
  speedHeadLabel.textContent = 'Текущая';
  var speedValue = document.createElement('span');
  speedValue.className = '__yu-speed-value';
  speedValue.textContent = currentSpeed.toFixed(2) + '×';
  speedHead.appendChild(speedHeadLabel);
  speedHead.appendChild(speedValue);
  speedCard.appendChild(speedHead);

var PRESETS = [0.5, 0.75, 1, 1.25, 1.5, 2];
  var chipsRow = document.createElement('div');
  chipsRow.className = '__yu-chips';
  var chips = PRESETS.map(function (preset) {
    var chip = document.createElement('button');
    chip.className = '__yu-chip yu-tap';
    chip.type = 'button';
    chip.textContent = (preset === 1 ? '1×' : preset + '×');
    chip.dataset.preset = String(preset);
    chip.addEventListener('click', function () {
      setSpeed(preset);
    });
    chipsRow.appendChild(chip);
    return chip;
  });
  speedCard.appendChild(chipsRow);

  var sliderWrap = document.createElement('div');
  sliderWrap.className = '__yu-slider-wrap';

var SPEED_MIN = 0.25, SPEED_MAX = 4;
  var LOG_MIN = Math.log(SPEED_MIN);
  var LOG_MAX = Math.log(SPEED_MAX);
  var LOG_RANGE = LOG_MAX - LOG_MIN;
  var SLIDER_STEPS = 1000;
  function speedToSlider(speed) {
    return Math.round((Math.log(speed) - LOG_MIN) / LOG_RANGE * SLIDER_STEPS);
  }
  function sliderToSpeed(raw) {
    var s = Math.exp(raw / SLIDER_STEPS * LOG_RANGE + LOG_MIN);
    
    return Math.round(s * 20) / 20;
  }

  var slider = document.createElement('input');
  slider.id = '__yutup_slider';
  slider.className = 'yu-tap';
  slider.type = 'range';
  slider.min = '0';
  slider.max = String(SLIDER_STEPS);
  slider.step = '1';
  slider.value = String(speedToSlider(currentSpeed));
  slider.addEventListener('input', function () {
    setSpeed(sliderToSpeed(parseFloat(slider.value)), { fromSlider: true });
  });
  sliderWrap.appendChild(slider);

  var axis = document.createElement('div');
  axis.className = '__yu-slider-axis';
  
  ['0.25×', '0.5×', '1×', '2×', '4×'].forEach(function (label) {
    var span = document.createElement('span');
    span.textContent = label;
    axis.appendChild(span);
  });
  sliderWrap.appendChild(axis);
  speedCard.appendChild(sliderWrap);

  body.appendChild(speedCard);

function setSpeed(v, opts) {
    opts = opts || {};
    v = Math.max(SPEED_MIN, Math.min(SPEED_MAX, v));
    currentSpeed = v;
    speedValue.textContent = v.toFixed(2) + '×';
    if (!opts.fromSlider) slider.value = String(speedToSlider(v));
    syncChips(v);
    syncSliderFill(v);
    applySpeed(v);
    saveSpeed(v);
  }
  function syncChips(v) {
    chips.forEach(function (chip) {
      var preset = parseFloat(chip.dataset.preset);
      var active = Math.abs(preset - v) < 0.001;
      chip.classList.toggle('__yu-chip-active', active);
    });
  }
  function syncSliderFill(v) {

var pct = (Math.log(v) - LOG_MIN) / LOG_RANGE * 100;
    slider.style.background = 'linear-gradient(to right, var(--yu-accent) 0%, ' +
      'var(--yu-accent) ' + pct + '%, var(--yu-border) ' + pct + '%, var(--yu-border) 100%)';
  }
  syncChips(currentSpeed);
  syncSliderFill(currentSpeed);

var drawerOpen = false;
  var dragMode = null;
  var dragStartX = 0;
  var dragStartY = 0;
  var dragLatestX = 0;

  function setDrawerTransform(translatePx) {
    drawer.style.transition = 'none';
    drawer.style.transform = 'translateX(' + Math.max(0, translatePx) + 'px)';
  }
  function snap(open) {
    drawerOpen = open;
    drawer.style.transition = 'transform 0.25s cubic-bezier(0.2,0.8,0.2,1)';
    drawer.style.transform = open ? 'translateX(0)' : 'translateX(100%)';
  }

  document.addEventListener('touchstart', function (e) {
    if (e.touches.length !== 1) return;
    var t = e.touches[0];
    if (drawerOpen) {
      if (drawer.contains(t.target)) {

var onInteractive = t.target.closest && t.target.closest('.yu-tap');
        if (!onInteractive) {
          dragMode = 'closing';
          dragStartX = t.clientX;
          dragStartY = t.clientY;
          dragLatestX = t.clientX;
        }
      }
    } else {
      if (window.innerWidth - t.clientX < EDGE_PX) {
        dragMode = 'opening';
        dragStartX = t.clientX;
        dragStartY = t.clientY;
        dragLatestX = t.clientX;
      }
    }
  }, true);

  document.addEventListener('touchmove', function (e) {
    if (!dragMode) return;
    var t = e.touches[0];
    var dx = t.clientX - dragStartX;
    var dy = t.clientY - dragStartY;
    dragLatestX = t.clientX;

    if (Math.abs(dy) > Math.abs(dx) + 8) {
      snap(drawerOpen);
      dragMode = null;
      return;
    }

    if (dragMode === 'opening') {
      var pulled = Math.max(0, Math.min(DRAWER_W, -dx));
      setDrawerTransform(DRAWER_W - pulled);
      e.stopPropagation();
      try { e.preventDefault(); } catch (_) {}
    } else if (dragMode === 'closing') {
      var pushed = Math.max(0, dx);
      setDrawerTransform(pushed);
      e.stopPropagation();
      try { e.preventDefault(); } catch (_) {}
    }
  }, { capture: true, passive: false });

  document.addEventListener('touchend', function (e) {
    if (!dragMode) return;
    var dx = dragLatestX - dragStartX;
    var threshold = DRAWER_W / 3;
    if (dragMode === 'opening') snap(-dx > threshold);
    else if (dragMode === 'closing') snap(dx < threshold);
    dragMode = null;
  }, true);

  document.addEventListener('touchcancel', function () {
    if (dragMode) { snap(drawerOpen); dragMode = null; }
  }, true);

function mount() {
    if (document.body) {
      document.body.appendChild(drawer);
      log('inject.js loaded (drawer mounted, speed=' + currentSpeed + ')');
    } else {
      requestAnimationFrame(mount);
    }
  }
  mount();
})();
