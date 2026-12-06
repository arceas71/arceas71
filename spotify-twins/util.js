/* Audio Twin Finder: shared helpers. No dependencies, no network, no innerHTML anywhere:
   everything that comes from the network or from storage is rendered with textContent only. */
(function () {
  'use strict';

  /* ---------- refuse to run inside a frame (clickjacking) ---------- */
  if (window.top !== window.self) {
    document.body.textContent = '';
    const out = document.createElement('a');
    out.href = location.href; out.target = '_top'; out.rel = 'noopener';
    out.textContent = 'Open Audio Twin Finder in its own tab';
    document.body.appendChild(out);
    window.TWU = null;   // the other scripts see this and stop
    return;
  }

  const U = {};
  window.TWU = U;
  const ch = (n) => String.fromCharCode(n);   // keeps every source file plain ASCII

  U.$ = (id) => document.getElementById(id);
  U.el = function (tag, cls, text) {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  };
  U.reduceMotion = () => !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);
  U.wide = () => !!(window.matchMedia && window.matchMedia('(min-width: 980px)').matches);
  U.G = { tick: ch(0x2713), cross: ch(0xd7), up: ch(0x2191), down: ch(0x2193), dot: ' ' + ch(0xb7) + ' ', ell: ch(0x2026), arrows: ch(0x21c4) };
  U.TTL_DAYS = 45;   // same as the server

  /* ---------- countries and star signs ---------- */
  U.COUNTRIES = ('AD AE AF AG AI AL AM AO AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BW BY BZ ' +
    'CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR ' +
    'GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GT GU GW GY HK HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP ' +
    'KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS ' +
    'MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS ' +
    'RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TG TH TJ TK TL TM TN TO TR TT TV TW TZ ' +
    'UA UG US UY UZ VA VC VE VG VI VN VU WF WS XK YE YT ZA ZM ZW').split(' ');
  U.SIGNS = 'aries taurus gemini cancer leo virgo libra scorpio sagittarius capricorn aquarius pisces'.split(' ');
  U.signLabel = (s) => {
    const i = U.SIGNS.indexOf(s);
    return i < 0 ? '' : ch(0x2648 + i) + ch(0xfe0e) + ' ' + s.charAt(0).toUpperCase() + s.slice(1);
  };

  let regionNames = null;
  try { regionNames = new Intl.DisplayNames(['en'], { type: 'region' }); } catch (e) { regionNames = null; }
  U.countryName = (cc) => { try { return (regionNames && regionNames.of(cc)) || cc; } catch (e) { return cc; } };
  U.flag = (cc) => (/^[A-Z]{2}$/.test(cc) ? String.fromCodePoint(127397 + cc.charCodeAt(0), 127397 + cc.charCodeAt(1)) : '');
  U.guessCountry = () => {
    let guess = '';
    (navigator.languages || [navigator.language || '']).some((l) => {
      const r = (String(l).split('-')[1] || '').toUpperCase();
      if (U.COUNTRIES.indexOf(r) >= 0) { guess = r; return true; }
      return false;
    });
    return guess;
  };

  /* ---------- text cleaning (the server does the same, never trust either side alone) ---------- */
  // Control, zero-width and bidi characters and angle brackets. Numeric ranges on purpose.
  const BAD_RANGES = [[0, 31], [60, 60], [62, 62], [127, 159], [0x200b, 0x200f], [0x2028, 0x202e], [0x2060, 0x206f], [0xfeff, 0xfeff]];
  U.stripBad = (str) => {
    let res = '';
    for (let i = 0; i < str.length; i++) {
      const c = str.charCodeAt(i);
      let bad = false;
      for (let j = 0; j < BAD_RANGES.length; j++) if (c >= BAD_RANGES[j][0] && c <= BAD_RANGES[j][1]) { bad = true; break; }
      if (!bad) res += str.charAt(i);
    }
    return res;
  };
  U.cleanText = (s, max) => Array.from(U.stripBad(String(s == null ? '' : s)).replace(/\s+/g, ' ').trim()).slice(0, max).join('');
  const BAD_TEXT = /:\/\/|www\.|\.com|[\\\/]/i;
  const len = (s) => Array.from(s).length;

  U.cityProblem = (s) => {
    if (len(s) < 2 || len(s) > 40 || BAD_TEXT.test(s) || s.indexOf('@') !== -1) return 'Check the city (2 to 40 characters, no links).';
    return '';
  };
  U.cleanContact = (s) => U.cleanText(s, 60).replace(/^[=+\-\s]+/, '');
  U.contactProblem = (s) => {
    if (len(s) < 3 || len(s) > 40) return 'Your contact should be 3 to 40 characters, like @yourname.';
    if (BAD_TEXT.test(s)) return 'No links in the contact, just a handle like @yourname.';
    return '';
  };
  // '' means "not given" (returns 0), a whole number from 18 to 99 is fine, anything else is null (invalid)
  U.parseAge = (s) => {
    const t = String(s == null ? '' : s).trim();
    if (!t) return 0;
    if (!/^\d{2}$/.test(t)) return null;
    const n = Number(t);
    return n >= 18 && n <= 99 ? n : null;
  };

  /* ---------- songs: identity and hashing ---------- */
  const DIACRITICS = new RegExp('[' + ch(0x300) + '-' + ch(0x36f) + ']', 'g');
  function norm(s) {
    let x = String(s || '').toLowerCase().normalize('NFKD').replace(DIACRITICS, '');
    x = x.replace(/\(.*?\)|\[.*?\]/g, ' ');       // (feat. X)  [Remastered]
    x = x.replace(/\s-\s.*$/, ' ');                // " - Remastered 2011"
    x = x.replace(/\s(?:feat|ft)\.?\s.*$/, ' ');   // "Song feat. X"
    return x.replace(/[^\p{L}\p{N}]+/gu, '').slice(0, 60);
  }
  const firstArtist = (a) => String(a || '').split(/,|&|\sx\s|\sfeat\.?\s|\sft\.?\s/i)[0];
  U.songId = (t, a) => {
    const nt = norm(t) || String(t).toLowerCase().trim().slice(0, 60);
    const na = norm(firstArtist(a)) || String(a).toLowerCase().trim().slice(0, 60);
    return nt + '|' + na;
  };
  const ART_RE = /^https:\/\/[a-z0-9-]+\.mzstatic\.com\/[\w\/.@%+-]+$/i;
  U.cleanSong = (o) => {
    if (!o || typeof o !== 'object') return null;
    const t = U.cleanText(o.t, 120), a = U.cleanText(o.a, 120);
    if (!t || !a) return null;
    const art = typeof o.art === 'string' && ART_RE.test(o.art) && o.art.length < 300 ? o.art : '';
    return { t, a, art, id: U.songId(t, a) };
  };

  /* ---------- crypto ---------- */
  U.sha256hex = async (str) => {
    const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(str));
    return Array.from(new Uint8Array(buf), (b) => b.toString(16).padStart(2, '0')).join('');
  };
  U.songKey = async (song) => (await U.sha256hex(song.id)).slice(0, 32);
  U.newSecret = () => {
    const b = crypto.getRandomValues(new Uint8Array(32));
    return btoa(String.fromCharCode.apply(null, b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  };

  /* ---------- clipboard and sharing ---------- */
  U.copyText = async (text) => {
    try { await navigator.clipboard.writeText(text); return true; } catch (e) { /* fall through */ }
    try {
      const ta = U.el('textarea', 'sr');
      ta.value = text; ta.setAttribute('readonly', ''); ta.setAttribute('aria-hidden', 'true');
      document.body.appendChild(ta); ta.select();
      const ok = document.execCommand('copy');
      document.body.removeChild(ta);
      return !!ok;
    } catch (e) { return false; }
  };
})();
