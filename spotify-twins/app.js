/* Spotify Twins front end. No dependencies, and no innerHTML anywhere:
   everything from the network or storage is rendered with textContent only. */
(function () {
  'use strict';

  /* ---------- refuse to run inside a frame (clickjacking) ---------- */
  if (window.top !== window.self) {
    document.body.textContent = '';
    const out = document.createElement('a');
    out.href = location.href; out.target = '_top'; out.rel = 'noopener';
    out.textContent = 'Open Spotify Twins in its own tab';
    document.body.appendChild(out);
    return;
  }

  /* ---------- config ---------- */
  const CFG = window.TWINS_CONFIG || {};
  const API_URL = String(CFG.API_URL || '');
  const API_OK = /^https:\/\/script\.google\.com\/(?:a\/macros\/[\w.-]+\/|macros\/)s\/[\w-]+\/exec$/.test(API_URL);
  const POLL_MS = Math.max(500, Number(CFG.POLL_MS) || 15000);   // quota friendly on purpose
  const POLL_MAX = Number(CFG.POLL_MAX) || 40;                   // ~10 minutes, then wait for a tap
  const MAX_SONGS = 5;
  const STORE_KEY = 'twins.v2';
  const COUNTRIES = ('AD AE AF AG AI AL AM AO AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BW BY BZ ' +
    'CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR ' +
    'GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GT GU GW GY HK HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP ' +
    'KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS ' +
    'MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS ' +
    'RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TG TH TJ TK TL TM TN TO TR TT TV TW TZ ' +
    'UA UG US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW').split(' ');
  const G = { up: String.fromCharCode(0x2191), down: String.fromCharCode(0x2193), x: String.fromCharCode(0xd7) };

  /* ---------- small helpers ---------- */
  const $ = (id) => document.getElementById(id);
  function el(tag, cls, text) {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }
  const reduceMotion = () => window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const wide = () => window.matchMedia && window.matchMedia('(min-width: 980px)').matches;

  // Control, zero-width and bidi characters and angle brackets. Numeric ranges on purpose.
  const BAD_RANGES = [[0, 31], [60, 60], [62, 62], [127, 159], [0x200b, 0x200f], [0x2028, 0x202e], [0x2060, 0x206f], [0xfeff, 0xfeff]];
  function stripBad(str) {
    let res = '';
    for (let i = 0; i < str.length; i++) {
      const c = str.charCodeAt(i);
      let bad = false;
      for (let j = 0; j < BAD_RANGES.length; j++) if (c >= BAD_RANGES[j][0] && c <= BAD_RANGES[j][1]) { bad = true; break; }
      if (!bad) res += str.charAt(i);
    }
    return res;
  }
  const cleanText = (s, max) => stripBad(String(s == null ? '' : s)).replace(/\s+/g, ' ').trim().slice(0, max);
  const cleanName = (s) => stripBad(String(s == null ? '' : s)).replace(/\s+/g, ' ').trim().replace(/^[=+\-@\s]+/, '');
  const NAME_BAD = /:\/\/|www\.|\.com|[@\\\/]/i;
  const SPOTIFY_ID = /^[A-Za-z0-9._-]{2,30}$/;
  function nameProblem(n) {
    const len = Array.from(n).length;
    if (len < 2 || len > 30) return 'Use 2 to 30 characters for your name.';
    if (NAME_BAD.test(n)) return 'No links or @ in names, please.';
    return '';
  }

  let regionNames = null;
  try { regionNames = new Intl.DisplayNames(['en'], { type: 'region' }); } catch (e) { regionNames = null; }
  function countryName(cc) { try { return (regionNames && regionNames.of(cc)) || cc; } catch (e) { return cc; } }
  function flag(cc) {
    if (!/^[A-Z]{2}$/.test(cc)) return '';
    return String.fromCodePoint(127397 + cc.charCodeAt(0), 127397 + cc.charCodeAt(1));
  }
  function ago(ts) {
    if (!ts) return '';
    const s = Math.max(1, Math.round((Date.now() - ts) / 1000));
    if (s < 60) return 'just now';
    if (s < 3600) return Math.floor(s / 60) + 'm ago';
    if (s < 86400) return Math.floor(s / 3600) + 'h ago';
    return Math.floor(s / 86400) + 'd ago';
  }

  /* ---------- songs: identity, hashing, sanitising ---------- */
  const DIACRITICS = new RegExp('[' + String.fromCharCode(0x300) + '-' + String.fromCharCode(0x36f) + ']', 'g');
  function norm(s) {
    let x = String(s || '').toLowerCase().normalize('NFKD').replace(DIACRITICS, '');
    x = x.replace(/\(.*?\)|\[.*?\]/g, ' ');       // (feat. X)  [Remastered]
    x = x.replace(/\s-\s.*$/, ' ');                // " - Remastered 2011"
    x = x.replace(/\s(?:feat|ft)\.?\s.*$/, ' ');   // "Song feat. X"
    return x.replace(/[^\p{L}\p{N}]+/gu, '').slice(0, 60);
  }
  const firstArtist = (a) => String(a || '').split(/,|&|\sx\s|\sfeat\.?\s|\sft\.?\s/i)[0];
  function songId(t, a) {
    const nt = norm(t) || String(t).toLowerCase().trim().slice(0, 60);
    const na = norm(firstArtist(a)) || String(a).toLowerCase().trim().slice(0, 60);
    return nt + '|' + na;
  }
  const ART_RE = /^https:\/\/[a-z0-9-]+\.mzstatic\.com\/[\w\/.@%+-]+$/i;
  function cleanSong(o) {
    if (!o || typeof o !== 'object') return null;
    const t = cleanText(o.t, 120), a = cleanText(o.a, 120);
    if (!t || !a) return null;
    const art = typeof o.art === 'string' && ART_RE.test(o.art) && o.art.length < 300 ? o.art : '';
    return { t, a, art, id: songId(t, a) };
  }

  async function sha256hex(str) {
    const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(str));
    return Array.from(new Uint8Array(buf), (b) => b.toString(16).padStart(2, '0')).join('');
  }
  async function keyOf(song) { return (await sha256hex(song.id)).slice(0, 32); }
  function newSecret() {
    const b = crypto.getRandomValues(new Uint8Array(32));
    return btoa(String.fromCharCode.apply(null, b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }

  /* ---------- storage (this device only) ---------- */
  function loadSaved() {
    try {
      const o = JSON.parse(localStorage.getItem(STORE_KEY) || 'null');
      if (!o || typeof o !== 'object') return null;
      if (typeof o.secret !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(o.secret)) return null;
      const name = cleanName(o.name);
      if (nameProblem(name)) return null;
      const songs = (Array.isArray(o.songs) ? o.songs : []).slice(0, MAX_SONGS).map(cleanSong).filter(Boolean);
      if (!songs.length) return null;
      return { secret: o.secret, name, cc: COUNTRIES.indexOf(o.cc) >= 0 ? o.cc : '', link: !!o.link && SPOTIFY_ID.test(name), songs };
    } catch (e) { return null; }
  }
  function storeSaved(o) { try { localStorage.setItem(STORE_KEY, JSON.stringify(o)); } catch (e) { /* private mode: fine */ } }
  function clearSaved() { try { localStorage.removeItem(STORE_KEY); } catch (e) { /* ignore */ } }

  /* ---------- API (Google Apps Script, POST as text/plain so there is no CORS preflight) ---------- */
  class AppError extends Error { constructor(code, msg) { super(msg); this.code = code; } }
  async function api(body) {
    if (!API_OK) throw new AppError('setup', 'Setup needed: add your Apps Script URL to config.js (see the README).');
    const ctl = new AbortController();
    const timer = setTimeout(() => ctl.abort(), 20000);
    let j;
    try {
      const res = await fetch(API_URL, {
        method: 'POST', body: JSON.stringify(body), headers: { 'Content-Type': 'text/plain;charset=utf-8' },
        credentials: 'omit', referrerPolicy: 'no-referrer', cache: 'no-store', signal: ctl.signal
      });
      j = await res.json();
    } catch (e) {
      throw new AppError('net', navigator.onLine === false ? "You're offline." : "Couldn't reach the server. Try again.");
    } finally { clearTimeout(timer); }
    if (!j || typeof j !== 'object') throw new AppError('net', 'The server sent something unexpected.');
    if (j.ok !== true) throw new AppError(typeof j.e === 'string' ? j.e.slice(0, 20) : 'server', typeof j.m === 'string' ? j.m.slice(0, 140) : 'Something went wrong.');
    return j;
  }
  // Never trust the response: rebuild each twin from validated fields only.
  function cleanTwins(list, n) {
    const out = [];
    if (!Array.isArray(list)) return out;
    list.slice(0, 100).forEach((t) => {
      if (!t || typeof t !== 'object') return;
      const name = cleanName(t.n);
      if (!name || Array.from(name).length > 30) return;
      const m = [];
      if (Array.isArray(t.m)) t.m.slice(0, MAX_SONGS).forEach((p) => {
        if (Array.isArray(p) && Number.isInteger(p[0]) && p[0] >= 0 && p[0] < n && Number.isInteger(p[1]) && p[1] >= 1 && p[1] <= MAX_SONGS) m.push([p[0], p[1]]);
      });
      if (!m.length) return;
      const ts = Number(t.t);
      out.push({
        name, c: COUNTRIES.indexOf(t.c) >= 0 ? t.c : '', link: t.l === 1 && SPOTIFY_ID.test(name), m,
        p: Math.max(0, Math.min(100, Math.round(Number(t.p) || 0))), t: isFinite(ts) ? ts : 0
      });
    });
    return out;
  }

  /* ---------- elements and state ---------- */
  const form = $('f'), nameWrap = $('nameWrap'), nameInput = $('name'), linkBox = $('link'), ccSel = $('cc'),
    songInput = $('song'), sugsEl = $('sugs'), songsEl = $('mysongs'), hintEl = $('songHint'), msgEl = $('msg'),
    goBtn = $('go'), mineEl = $('mine'), mineText = $('mineText'), removeBtn = $('removeMe'),
    emptyEl = $('empty'), resultsEl = $('results'), setupEl = $('setup');
  const state = { mode: 'join', songs: [], saved: loadSaved(), result: null, filter: 'all', busy: false };

  function say(text, kind) { msgEl.textContent = text || ''; msgEl.className = 'msg' + (kind ? ' ' + kind : ''); }

  (function fillCountries() {
    const ph = el('option', null, 'Select country');
    ph.value = ''; ph.disabled = true; ph.selected = true;
    ccSel.appendChild(ph);
    COUNTRIES.map((cc) => ({ cc, n: countryName(cc) })).sort((a, b) => a.n.localeCompare(b.n)).forEach((o) => {
      const op = el('option', null, flag(o.cc) + '  ' + o.n);
      op.value = o.cc;
      ccSel.appendChild(op);
    });
    let guess = '';
    (navigator.languages || [navigator.language || '']).some((l) => {
      const r = (String(l).split('-')[1] || '').toUpperCase();
      if (COUNTRIES.indexOf(r) >= 0) { guess = r; return true; }
      return false;
    });
    ccSel.value = (state.saved && state.saved.cc) || guess;
  })();

  /* ---------- the song list ---------- */
  function artImg(url) {
    const i = el('img', 'art');
    i.alt = ''; i.width = 46; i.height = 46;
    if (url) i.src = url;
    return i;
  }
  function songMeta(s) {
    const m = el('div', 'meta');
    m.appendChild(el('div', 't', s.t));
    m.appendChild(el('div', 'a', s.a));
    return m;
  }
  function iconBtn(glyph, label, disabled, onClick, i, dir) {
    const b = el('button', 'ib', glyph);
    b.type = 'button'; b.disabled = disabled;
    b.setAttribute('aria-label', label);
    b.dataset.i = String(i); b.dataset.dir = dir;
    b.addEventListener('click', onClick);
    return b;
  }
  function renderSongs(focus, fresh) {
    songsEl.textContent = '';
    state.songs.forEach((s, i) => {
      const li = el('li', 'song' + (i === fresh ? ' fresh' : ''));
      li.appendChild(el('span', 'rk', String(i + 1)));
      li.appendChild(artImg(s.art));
      li.appendChild(songMeta(s));
      const ctl = el('div', 'ctl');
      ctl.appendChild(iconBtn(G.up, 'Move ' + s.t + ' up', i === 0, () => moveSong(i, -1), i, 'up'));
      ctl.appendChild(iconBtn(G.down, 'Move ' + s.t + ' down', i === state.songs.length - 1, () => moveSong(i, 1), i, 'down'));
      ctl.appendChild(iconBtn(G.x, 'Remove ' + s.t, false, () => removeSong(i), i, 'rm'));
      li.appendChild(ctl);
      songsEl.appendChild(li);
    });
    const full = state.songs.length >= MAX_SONGS;
    songInput.disabled = full;
    songInput.placeholder = full ? 'That is your top ' + MAX_SONGS : 'Search a song or artist';
    hintEl.textContent = state.songs.length + ' / ' + MAX_SONGS + ' songs' + (state.songs.length > 1 ? ' - use the arrows to reorder' : '');
    if (focus) {
      const sel = '[data-i="' + focus.i + '"]';
      const b = songsEl.querySelector(sel + '[data-dir="' + focus.dir + '"]:not(:disabled)') || songsEl.querySelector(sel + ':not(:disabled)');
      if (b) b.focus();
    }
  }
  function moveSong(i, d) {
    const j = i + d;
    if (j < 0 || j >= state.songs.length) return;
    const tmp = state.songs[i]; state.songs[i] = state.songs[j]; state.songs[j] = tmp;
    renderSongs({ i: j, dir: d < 0 ? 'up' : 'down' });
  }
  function removeSong(i) {
    state.songs.splice(i, 1);
    renderSongs();
    if (!songInput.disabled) songInput.focus();
  }
  function addSong(s) {
    if (state.songs.length >= MAX_SONGS) return;
    if (state.songs.some((x) => x.id === s.id)) { songInput.value = ''; closeSugs(); say('You already added that one.', 'err'); return; }
    state.songs.push(s);
    songInput.value = '';
    closeSugs();
    say('Added ' + s.t, 'ok');
    renderSongs(null, state.songs.length - 1);
    if (state.songs.length < MAX_SONGS) songInput.focus();
  }

  /* ---------- song search (iTunes Search API) ---------- */
  const searchCache = new Map();
  let sugList = [], sugActive = -1, searchSeq = 0, searchCtl = null, debounceT = 0, pending = false;

  function toSongs(json) {
    const seen = new Set(), out = [];
    (json && Array.isArray(json.results) ? json.results : []).forEach((r) => {
      if (out.length >= 6 || !r || typeof r.trackName !== 'string' || typeof r.artistName !== 'string') return;
      const s = cleanSong({ t: r.trackName, a: r.artistName, art: String(r.artworkUrl100 || '').replace('100x100bb', '200x200bb') });
      if (!s || seen.has(s.id)) return;
      seen.add(s.id); out.push(s);
    });
    return out;
  }
  async function itunes(term, country, signal) {
    const url = 'https://itunes.apple.com/search?media=music&entity=song&limit=12&country=' + country + '&term=' + encodeURIComponent(term);
    const res = await fetch(url, { signal, credentials: 'omit', referrerPolicy: 'no-referrer' });
    if (!res.ok) throw new Error('search ' + res.status);
    return toSongs(await res.json());
  }
  async function searchSongs(term, signal) {
    const key = term.toLowerCase();
    if (searchCache.has(key)) return searchCache.get(key);
    let list = await itunes(term, 'US', signal);   // one storefront for everyone keeps titles identical, so matches line up
    const cc = ccSel.value;
    if (!list.length && cc && cc !== 'US') list = await itunes(term, cc, signal);   // songs that only exist locally
    if (searchCache.size > 40) searchCache.delete(searchCache.keys().next().value);
    searchCache.set(key, list);
    return list;
  }

  function closeSugs() {
    clearTimeout(debounceT); searchSeq++; pending = false;   // late results must not reopen the list
    if (searchCtl) searchCtl.abort();
    sugsEl.hidden = true; sugsEl.textContent = '';
    sugList = []; sugActive = -1;
    songInput.setAttribute('aria-expanded', 'false');
    songInput.removeAttribute('aria-activedescendant');
  }
  function sugStatus(text) {
    sugList = []; sugActive = -1;
    sugsEl.textContent = '';
    const li = el('li', 'opt', text);
    li.setAttribute('role', 'option'); li.setAttribute('aria-disabled', 'true'); li.setAttribute('aria-selected', 'false');
    sugsEl.appendChild(li);
    sugsEl.hidden = false;
    songInput.setAttribute('aria-expanded', 'true');
  }
  function showSugs(list) {
    if (!list.length) { sugStatus('No songs found'); return; }
    sugList = list; sugActive = -1;
    sugsEl.textContent = '';
    list.forEach((s, i) => {
      const li = el('li', 'opt');
      li.id = 'opt-' + i;
      li.setAttribute('role', 'option'); li.setAttribute('aria-selected', 'false');
      li.appendChild(artImg(s.art));
      li.appendChild(songMeta(s));
      li.addEventListener('mousedown', (e) => { e.preventDefault(); addSong(s); });
      sugsEl.appendChild(li);
    });
    sugsEl.hidden = false;
    songInput.setAttribute('aria-expanded', 'true');
    if (sugsEl.scrollIntoView) sugsEl.scrollIntoView({ block: 'nearest', behavior: reduceMotion() ? 'auto' : 'smooth' });   // keep it visible on phones
  }
  function setActive(i) {
    sugActive = i;
    sugsEl.querySelectorAll('.opt').forEach((o, k) => o.setAttribute('aria-selected', k === i ? 'true' : 'false'));
    if (i >= 0) {
      songInput.setAttribute('aria-activedescendant', 'opt-' + i);
      const o = $('opt-' + i);
      if (o && o.scrollIntoView) o.scrollIntoView({ block: 'nearest' });
    } else songInput.removeAttribute('aria-activedescendant');
  }

  sugsEl.addEventListener('mousedown', (e) => e.preventDefault());   // keep focus in the box (scrollbar clicks too)
  songInput.addEventListener('blur', closeSugs);
  songInput.addEventListener('input', () => {
    clearTimeout(debounceT);
    const q = cleanText(songInput.value, 80);
    if (q.length < 2) { closeSugs(); return; }
    pending = true;
    debounceT = setTimeout(async () => {
      const seq = ++searchSeq;
      if (searchCtl) searchCtl.abort();
      const ctl = searchCtl = new AbortController();
      const timeout = setTimeout(() => ctl.abort(), 8000);
      sugStatus('Searching...');
      try {
        const list = await searchSongs(q, ctl.signal);
        if (seq === searchSeq) { pending = false; showSugs(list); }
      } catch (e) {
        if (seq !== searchSeq) return;   // superseded or closed
        pending = false;
        sugStatus("Search isn't reachable right now. Try again in a moment.");
      } finally { clearTimeout(timeout); }
    }, 350);
  });
  songInput.addEventListener('keydown', (e) => {
    const open = !sugsEl.hidden && sugList.length > 0;
    if (e.key === 'Enter' && pending) { e.preventDefault(); return; }   // results for the latest text are still loading
    if (e.key === 'ArrowDown' && open) { e.preventDefault(); setActive((sugActive + 1) % sugList.length); }
    else if (e.key === 'ArrowUp' && open) { e.preventDefault(); setActive(sugActive <= 0 ? sugList.length - 1 : sugActive - 1); }
    else if (e.key === 'Enter') {
      if (open) { e.preventDefault(); addSong(sugList[sugActive >= 0 ? sugActive : 0]); }
      else if (cleanText(songInput.value, 80)) e.preventDefault();   // half-typed search must never submit the form
    } else if (e.key === 'Escape' && !sugsEl.hidden) { e.preventDefault(); closeSugs(); }
  });

  /* ---------- results card ---------- */
  const DOT = ' ' + String.fromCharCode(0xb7) + ' ';
  const TICK = String.fromCharCode(0x2713) + ' ';
  let R = null, sig = '', pollTimer = 0, pollCount = 0, failCount = 0, matchSeq = 0, reqSeq = 0, inflight = false, lastOk = 0;

  function buildShell() {
    resultsEl.textContent = '';
    const root = el('section', 'panel hero');
    root.tabIndex = -1;
    root.setAttribute('aria-label', 'Your twins');
    const top = el('div', 'hero-top');
    const left = el('div');
    const big = el('p', 'big', '-');
    const label = el('p', 'bigl');
    label.setAttribute('aria-live', 'polite');
    const pulse = el('span', 'pulse');
    const labelText = el('span', null, 'Finding twins...');
    label.appendChild(pulse); label.appendChild(labelText);
    left.appendChild(big); left.appendChild(label);
    const tools = el('div', 'tools');
    const refresh = el('button', 'btn ghost', 'Refresh');
    const share = el('button', 'btn ghost', 'Share');
    refresh.type = 'button'; share.type = 'button';
    tools.appendChild(refresh); tools.appendChild(share);
    top.appendChild(left); top.appendChild(tools);
    const chips = el('div', 'chips');
    const chipAll = el('button', 'chip', 'All');
    const chipCc = el('button', 'chip', '');
    chipAll.type = 'button'; chipCc.type = 'button';
    chips.appendChild(chipAll); chips.appendChild(chipCc);
    const list = el('ol', 'list');
    const legend = el('p', 'legend', 'Match % counts shared songs and how close your ranks are. A tick means you both put it at the same rank.');
    legend.hidden = true;
    const status = el('p', 'status');
    root.appendChild(top); root.appendChild(chips); root.appendChild(list); root.appendChild(legend); root.appendChild(status);
    resultsEl.appendChild(root);
    chipAll.addEventListener('click', () => setFilter('all'));
    chipCc.addEventListener('click', () => setFilter('country'));
    refresh.addEventListener('click', () => { failCount = 0; startPolling(); refreshNow(false); });
    share.addEventListener('click', shareLink);
    R = { root, big, labelText, pulse, list, legend, status, chipAll, chipCc, refresh };
  }
  function paintChips() {
    if (!R || !state.q) return;
    R.chipAll.setAttribute('aria-pressed', String(state.filter === 'all'));
    R.chipCc.setAttribute('aria-pressed', String(state.filter === 'country'));
    R.chipCc.textContent = flag(state.q.cc) + ' ' + countryName(state.q.cc);
  }
  function paintStatus(text) {
    if (!R) return;
    if (text) { R.status.textContent = text; return; }
    const when = lastOk ? new Date(lastOk).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' }) : '';
    R.status.textContent = (when ? 'Updated ' + when + '. ' : '') + (pollTimer ? 'Refreshing automatically.' : 'Auto-refresh is paused, press Refresh.');
  }
  function showSkeleton() {
    R.list.textContent = '';
    sig = '';
    for (let i = 0; i < 3; i++) R.list.appendChild(el('li', 'skel'));
  }
  function twinRow(t, i, songs) {
    const li = el('li', 'tw' + (i === 0 ? ' best' : ''));
    li.appendChild(el('div', 'av', Array.from(t.name)[0] || '?'));
    const who = el('div', 'who');
    const nm = el('div', 'name');
    if (t.link) {
      const a = el('a', null, t.name);
      a.href = 'https://open.spotify.com/user/' + encodeURIComponent(t.name);
      a.target = '_blank'; a.rel = 'noopener noreferrer nofollow';
      nm.appendChild(a);
    } else nm.appendChild(el('span', null, t.name));
    if (i === 0) nm.appendChild(el('span', 'badge', 'Closest'));
    who.appendChild(nm);
    who.appendChild(el('div', 'sub', (flag(t.c) + ' ' + (t.c ? countryName(t.c) : '')).trim() + (t.t ? DOT + ago(t.t) : '')));
    const shared = el('div', 'shared');
    t.m.slice().sort((a, b) => a[0] - b[0]).forEach((p) => {
      const s = songs[p[0]];
      if (!s) return;
      const same = p[1] === p[0] + 1;
      const pill = el('span', 'pill' + (same ? ' same' : ''), (same ? TICK : '') + s.t);
      pill.title = same ? 'Both have this at #' + p[1] : 'Your #' + (p[0] + 1) + ', their #' + p[1];
      shared.appendChild(pill);
    });
    who.appendChild(shared);
    li.appendChild(who);
    if (songs.length > 1) li.appendChild(el('span', 'pct', t.p + '%'));
    return li;
  }
  function emptyNote(q) {
    if (state.filter === 'country') return 'No twins from ' + countryName(q.cc) + ' yet. Try "All".';
    if (q.own) return "You're the first with these songs. Share this page and your twins will show up here.";
    return 'Nobody has these songs yet. Switch to "Add me" to be the first.';
  }
  function paintResults() {
    const q = state.q, r = state.result;
    if (!q || !r) return;
    if (!R) buildShell();
    emptyEl.hidden = true; resultsEl.hidden = false;
    paintChips();
    const count = String(r.total);
    if (R.big.textContent !== count) R.big.textContent = count;
    const label = (r.total === 1 ? 'twin' : 'twins') + (state.filter === 'country' ? ' in ' + countryName(q.cc) : ' found');
    if (R.labelText.textContent !== label) R.labelText.textContent = label;
    const next = state.filter + '|' + q.songs.map((s) => s.id).join(',') + '|' + JSON.stringify(r.twins);
    if (next !== sig) {
      sig = next;
      R.list.textContent = '';
      if (!r.twins.length) R.list.appendChild(el('li', 'note', emptyNote(q)));
      r.twins.forEach((t, i) => R.list.appendChild(twinRow(t, i, q.songs)));
    }
    R.legend.hidden = !(r.twins.length && q.songs.length > 1);
    paintStatus();
    renderMine();
  }

  /* ---------- fetching and polling ---------- */
  async function fetchMatch() {
    const q = state.q;
    const body = { a: 'match', k: q.keys };
    if (q.secret) body.s = q.secret;
    if (state.filter === 'country') body.cc = q.cc;
    const j = await api(body);
    return { total: Number.isInteger(j.total) ? j.total : 0, twins: cleanTwins(j.twins, q.songs.length), listed: j.listed };
  }
  async function refreshNow(silent) {
    if (!state.q) return false;
    const seq = matchSeq, my = ++reqSeq;
    inflight = true;
    if (R && !silent) R.refresh.disabled = true;
    try {
      const data = await fetchMatch();
      if (seq !== matchSeq || my !== reqSeq) return true;
      state.result = data; failCount = 0; lastOk = Date.now();
      paintResults();
      return true;
    } catch (e) {
      if (seq !== matchSeq || my !== reqSeq) return false;
      failCount++;
      if (failCount >= 3) stopPolling();
      paintStatus((e && e.message ? e.message : "Couldn't refresh.") + (failCount >= 3 ? ' Press Refresh to try again.' : ' Retrying...'));
      return false;
    } finally {
      if (my === reqSeq) inflight = false;
      if (R) R.refresh.disabled = false;
    }
  }
  function startPolling() {
    stopPolling();
    pollCount = 0;
    pollTimer = setInterval(() => {
      if (document.hidden || inflight || !state.q) return;
      if (++pollCount > POLL_MAX) { stopPolling(); paintStatus(); return; }
      refreshNow(true);
    }, POLL_MS);
    if (R) R.pulse.classList.remove('off');
  }
  function stopPolling() {
    clearInterval(pollTimer); pollTimer = 0;
    if (R) R.pulse.classList.add('off');
  }
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && state.q && Date.now() - lastOk > POLL_MS && failCount < 3) refreshNow(true);
  });
  window.addEventListener('online', () => { if (state.q) { failCount = 0; startPolling(); refreshNow(true); } });

  async function runMatch(q, focus) {
    const seq = ++matchSeq;
    state.q = q; state.filter = 'all'; state.result = null; sig = '';
    if (!R) buildShell();
    emptyEl.hidden = true; resultsEl.hidden = false;
    R.big.textContent = '-'; R.labelText.textContent = 'Finding twins...';
    paintChips(); showSkeleton(); paintStatus(' ');
    try {
      const data = await fetchMatch();
      if (seq !== matchSeq) return;
      state.result = data; failCount = 0; lastOk = Date.now();
      startPolling();
      paintResults();
      if (focus) {
        R.root.focus({ preventScroll: true });
        if (!wide()) R.root.scrollIntoView({ behavior: reduceMotion() ? 'auto' : 'smooth', block: 'start' });
      }
    } catch (e) {
      if (seq === matchSeq) { state.q = null; resultsEl.hidden = true; emptyEl.hidden = false; stopPolling(); }
      throw e;
    }
  }
  async function setFilter(f) {
    if (!state.q || state.filter === f) return;
    const prev = state.filter;
    state.filter = f;
    paintChips(); showSkeleton();
    const ok = await refreshNow(false);
    if (!ok && state.filter === f) { state.filter = prev; sig = ''; paintChips(); paintResults(); }
  }
  async function shareLink() {
    const url = location.href.split('#')[0].split('?')[0];
    const text = 'Find your Spotify twin ' + String.fromCodePoint(0x1f3a7);
    try {
      if (navigator.share) { await navigator.share({ title: 'Spotify Twins', text, url }); return; }
    } catch (e) { if (e && e.name === 'AbortError') return; }
    try { await navigator.clipboard.writeText(url); paintStatus('Link copied.'); }
    catch (e) { paintStatus(url); }
  }

  /* ---------- "you are listed" strip ---------- */
  let removeArmed = false, removeT = 0;
  function renderMine() {
    const s = state.saved;
    mineEl.hidden = !s;
    if (!s) return;
    mineText.textContent = '';
    mineText.appendChild(document.createTextNode("You're listed as "));
    mineText.appendChild(el('b', null, s.name));
    mineText.appendChild(document.createTextNode(' ' + flag(s.cc)));
    if (state.q && state.q.own && state.result && state.result.listed === false) {
      mineText.appendChild(document.createTextNode('. Your entry has expired, press Update to add yourself again.'));
    }
  }
  function resetRemove() { clearTimeout(removeT); removeArmed = false; removeBtn.textContent = 'Remove me'; }
  removeBtn.addEventListener('click', async () => {
    if (!state.saved || state.busy) return;
    if (!removeArmed) {
      removeArmed = true; removeBtn.textContent = 'Tap again to confirm';
      clearTimeout(removeT); removeT = setTimeout(resetRemove, 4000);
      return;
    }
    resetRemove();
    setBusy(true);
    try {
      await api({ a: 'del', s: state.saved.secret });
      clearSaved(); state.saved = null;
      matchSeq++; stopPolling(); state.q = null; state.result = null;
      resultsEl.hidden = true; emptyEl.hidden = false;
      renderMine(); say('Removed. You are no longer listed.', 'ok');
    } catch (e) { say(e.message || 'Could not remove you.', 'err'); }
    finally { setBusy(false); }
  });

  /* ---------- form ---------- */
  const goLabel = () => (state.mode === 'look' ? 'Look up twins' : state.saved ? 'Update & find twins' : 'Find my twins');
  function setBusy(b) {
    state.busy = b;
    goBtn.disabled = b; removeBtn.disabled = b;
    goBtn.textContent = b ? 'Working...' : goLabel();
  }
  form.querySelectorAll('input[name="mode"]').forEach((r) => r.addEventListener('change', () => {
    state.mode = r.value === 'look' ? 'look' : 'join';
    nameWrap.hidden = state.mode === 'look';
    $('songLabelText').textContent = state.mode === 'look' ? 'Songs to look up' : 'Your top songs';
    $('songLabelHint').textContent = state.mode === 'look' ? 'up to 5' : 'up to 5, favourite first';
    goBtn.textContent = goLabel();
    say('');
  }));

  form.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    if (state.busy) return;
    const look = state.mode === 'look';
    const cc = ccSel.value;
    if (!state.songs.length) {
      say(cleanText(songInput.value, 80) ? 'Pick a song from the suggestions first.' : 'Add at least one song.', 'err');
      songInput.focus(); return;
    }
    if (COUNTRIES.indexOf(cc) < 0) { say('Pick your country.', 'err'); ccSel.focus(); return; }
    let name = '';
    if (!look) {
      name = cleanName(nameInput.value);
      const problem = nameProblem(name);
      if (problem) { say(problem, 'err'); nameInput.focus(); return; }
      if (linkBox.checked && !SPOTIFY_ID.test(name)) {
        say('Spotify usernames only use letters, numbers, dots, dashes and underscores.', 'err'); nameInput.focus(); return;
      }
    }
    setBusy(true); say('');
    try {
      if (!(window.crypto && crypto.subtle)) throw new AppError('crypto', 'This page needs HTTPS to work.');
      const songs = state.songs.slice();
      const keys = await Promise.all(songs.map(keyOf));
      let secret = state.saved ? state.saved.secret : null;
      if (!look) {
        secret = secret || newSecret();
        await api({ a: 'save', s: secret, n: name, c: cc, l: linkBox.checked ? 1 : 0, k: keys });
        state.saved = { secret, name, cc, link: linkBox.checked, songs };
        storeSaved(state.saved);
        renderMine();
      }
      await runMatch({ keys, songs, secret, cc, own: !look }, true);
    } catch (e) {
      say((e && e.message) || 'Something went wrong.', 'err');
    } finally { setBusy(false); }
  });

  /* ---------- start ---------- */
  if (!API_OK) setupEl.hidden = false;
  if (state.saved) {
    nameInput.value = state.saved.name;
    linkBox.checked = state.saved.link;
    state.songs = state.saved.songs.slice();
  }
  renderSongs(); renderMine(); goBtn.textContent = goLabel();
  if (state.saved) {
    (async () => {
      const s = state.saved;
      try {
        const keys = await Promise.all(s.songs.map(keyOf));
        await runMatch({ keys, songs: s.songs.slice(), secret: s.secret, cc: COUNTRIES.indexOf(s.cc) >= 0 ? s.cc : (ccSel.value || 'US'), own: true }, false);
      } catch (e) { say((e && e.message) || 'Could not load your twins.', 'err'); }
    })();
  }
})();
