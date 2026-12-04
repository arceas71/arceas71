/**
 * Spotify Twins backend: Google Apps Script + a Google Sheet. Full setup: ../README.md
 *
 * Security model
 *  - Anyone can call this URL, so every input is validated and nothing is trusted.
 *  - The browser keeps a random secret. Only its SHA-256 hash is stored, so entries can't be
 *    edited or deleted by anyone else, and the hash is never sent back to anybody.
 *  - Song titles are never stored, only opaque hashed song keys.
 *  - Writes are rate limited, the sheet size is capped, entries expire after TTL_DAYS.
 *  - Kill switch: run pauseSignups() from the editor. Hide a row by typing x in column H.
 */

var SHEET_NAME = 'twins';
var COLS = 8;                  // owner, key, rank, name, country, link, ts, hidden
var MAX_ROWS = 20000;          // hard cap on stored rows
var MAX_SONGS = 5;
var TTL_DAYS = 90;             // entries older than this are ignored (and purged by purgeExpired)
var OWNER_COOLDOWN_S = 5;      // min seconds between saves from one secret
var GLOBAL_SAVES_PER_MIN = 30; // all users together
var CACHE_TTL_S = 120;         // per-song cache; hand edits in the sheet show up within this time
var MAX_TWINS = 100;
var MAX_BODY = 2000;
var COUNTRIES = ('AD AE AF AG AI AL AM AO AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BW BY BZ ' +
  'CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR ' +
  'GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GT GU GW GY HK HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP ' +
  'KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS ' +
  'MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS ' +
  'RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TG TH TJ TK TL TM TN TO TR TT TV TW TZ ' +
  'UA UG US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW').split(' ');

// Same rules as the web page: control, zero-width and bidi characters and angle brackets are removed.
// (Numeric ranges on purpose: invisible characters are easy to mangle in source code.)
var BAD_RANGES = [[0, 31], [60, 60], [62, 62], [127, 159], [0x200b, 0x200f], [0x2028, 0x202e], [0x2060, 0x206f], [0xfeff, 0xfeff]];
var BAD_NAME = /:\/\/|www\.|\.com|[@\\\/]/i;
var SPOTIFY_ID = /^[A-Za-z0-9._-]{2,30}$/;

/* ---------- entry points ---------- */

function doGet() {
  return out({ ok: true, app: 'spotify-twins', v: 2 });
}

function doPost(e) {
  try {
    var raw = e && e.postData && e.postData.contents;
    if (typeof raw !== 'string' || raw.length > MAX_BODY) throw fail('bad', 'Bad request.');
    var req;
    try { req = JSON.parse(raw); } catch (x) { throw fail('bad', 'Bad request.'); }
    if (!req || typeof req !== 'object' || Array.isArray(req)) throw fail('bad', 'Bad request.');
    if (req.a === 'match') return out(match(req));
    if (req.a === 'save') return out(save(req));
    if (req.a === 'del') return out(del(req));
    if (req.a === 'ping') return out({ ok: true, v: 2 });
    throw fail('bad', 'Bad request.');
  } catch (err) {
    if (err && err.twin) return out({ ok: false, e: err.code, m: err.msg });
    console.error(err && err.stack || err);
    return out({ ok: false, e: 'internal', m: 'Something went wrong. Please try again.' });
  }
}

function out(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}

function fail(code, msg) {
  return { twin: true, code: code, msg: msg };
}

/* ---------- validation ---------- */

function parseKeys(v) {
  if (!Array.isArray(v) || v.length < 1 || v.length > MAX_SONGS) throw fail('bad', 'Pick between 1 and ' + MAX_SONGS + ' songs.');
  var seen = {};
  var keys = [];
  for (var i = 0; i < v.length; i++) {
    var k = v[i];
    if (typeof k !== 'string' || !/^[a-f0-9]{32}$/.test(k) || seen[k]) throw fail('bad', 'Bad song.');
    seen[k] = true;
    keys.push(k);
  }
  return keys;
}

function sha256hex(str) {
  var bytes = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, str, Utilities.Charset.UTF_8);
  var hex = '';
  for (var i = 0; i < bytes.length; i++) {
    var b = bytes[i] < 0 ? bytes[i] + 256 : bytes[i];   // Apps Script returns signed bytes
    hex += (b < 16 ? '0' : '') + b.toString(16);
  }
  return hex;
}

function parseOwner(secret) {
  if (typeof secret !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(secret)) throw fail('bad', 'Bad request.');
  var full = sha256hex(secret);
  return { full: 'o' + full, short: full.slice(0, 32) };
}

function stripBad(str) {
  var res = '';
  for (var i = 0; i < str.length; i++) {
    var c = str.charCodeAt(i);
    var bad = false;
    for (var j = 0; j < BAD_RANGES.length; j++) if (c >= BAD_RANGES[j][0] && c <= BAD_RANGES[j][1]) { bad = true; break; }
    if (!bad) res += str.charAt(i);
  }
  return res;
}

function parseName(v) {
  if (typeof v !== 'string') throw fail('bad', 'Enter a name.');
  var s = stripBad(v).replace(/\s+/g, ' ').trim().replace(/^[=+\-@\s]+/, '');
  var len = Array.from(s).length;
  if (len < 2 || len > 30) throw fail('bad', 'Use 2 to 30 characters for your name.');
  if (BAD_NAME.test(s)) throw fail('bad', 'No links or @ in names, please.');
  return s;
}

function parseCountry(v) {
  if (typeof v !== 'string' || COUNTRIES.indexOf(v) === -1) throw fail('bad', 'Pick a country.');
  return v;
}

/* ---------- sheet helpers ---------- */

function setup() {
  ensureSheet();
  console.log('Ready. Now deploy as a web app (see README).');
}

function ensureSheet() {
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  var sh = ss.getSheetByName(SHEET_NAME);
  if (!sh) {
    sh = ss.insertSheet(SHEET_NAME);
    sh.getRange('A:H').setNumberFormat('@');   // plain text: nothing is ever read as a formula or a number
    sh.getRange(1, 1, 1, COLS).setValues([['owner', 'key', 'rank', 'name', 'country', 'link', 'ts', 'hidden (type x to hide)']]);
    sh.setFrozenRows(1);
  }
  return sh;
}

function liveCount(sh) {
  var last = sh.getLastRow();
  if (last < 2) return { last: last, owners: [], blanks: [], used: 0 };
  var col = sh.getRange(2, 1, last - 1, 1).getValues();
  var owners = new Array(col.length);
  var blanks = [];
  var used = 0;
  for (var i = 0; i < col.length; i++) {
    var v = String(col[i][0]);
    owners[i] = v;
    if (v === '') blanks.push(i + 2); else used++;
  }
  return { last: last, owners: owners, blanks: blanks, used: used };
}

function rowsOf(info, ownerFull) {
  var rows = [];
  for (var i = 0; i < info.owners.length; i++) if (info.owners[i] === ownerFull) rows.push(i + 2);
  return rows;
}

// CacheService limits values to 100 KB of bytes, not characters.
function byteLen(str) {
  return encodeURIComponent(str).replace(/%[0-9A-F]{2}/g, 'x').length;
}

function bucketKey(k) {
  return 'b2:' + k;
}

function invalidate(keys) {
  if (!keys.length) return;
  CacheService.getScriptCache().removeAll(keys.map(bucketKey));
}

/* ---------- reading ---------- */

function loadBuckets(keys) {
  var cache = CacheService.getScriptCache();
  var cached = cache.getAll(keys.map(bucketKey));
  var buckets = {};
  var missing = [];
  keys.forEach(function (k) {
    var hit = cached[bucketKey(k)];
    var parsed = null;
    if (hit) { try { parsed = JSON.parse(hit); } catch (x) { parsed = null; } }
    if (parsed) buckets[k] = parsed; else missing.push(k);
  });
  if (!missing.length) return buckets;

  var want = {};
  missing.forEach(function (k) { want['k' + k] = []; });
  var sh = ensureSheet();
  var last = sh.getLastRow();
  var cutoff = Date.now() - TTL_DAYS * 86400000;
  if (last >= 2) {
    var rows = sh.getRange(2, 1, last - 1, COLS).getValues();
    for (var i = 0; i < rows.length; i++) {
      var r = rows[i];
      var bucket = want[String(r[1])];
      if (!bucket || String(r[7]) !== '') continue;
      var ts = Number(r[6]);
      var rank = Number(r[2]);
      if (!(ts > cutoff) || !(rank >= 1 && rank <= MAX_SONGS)) continue;
      bucket.push([String(r[0]).slice(1, 33), rank, String(r[3]), String(r[4]), Number(r[5]) === 1 ? 1 : 0, ts]);
    }
  }
  var toCache = {};
  missing.forEach(function (k) {
    var list = want['k' + k];
    list.sort(function (a, b) { return b[5] - a[5]; });
    var json = JSON.stringify(list);
    while (byteLen(json) > 90000 && list.length > 1) {
      list = list.slice(0, Math.floor(list.length * 0.8));
      json = JSON.stringify(list);
    }
    buckets[k] = list;
    toCache[bucketKey(k)] = json;
  });
  try { cache.putAll(toCache, CACHE_TTL_S); } catch (x) { console.warn('cache put failed'); }
  return buckets;
}

function match(req) {
  var keys = parseKeys(req.k);
  var me = req.s === undefined ? null : parseOwner(req.s);
  var cc = req.cc === undefined ? null : parseCountry(req.cc);
  var buckets = loadBuckets(keys);
  var byOwner = {};
  var listed = false;
  keys.forEach(function (k, i) {
    var list = buckets[k] || [];
    for (var j = 0; j < list.length; j++) {
      var row = list[j];
      if (me && row[0] === me.short) { listed = true; continue; }
      if (cc && row[3] !== cc) continue;
      var t = byOwner[row[0]];
      if (!t) t = byOwner[row[0]] = { n: row[2], c: row[3], l: row[4], t: row[5], m: [], pts: 0 };
      t.m.push([i, row[1]]);
      t.pts += 0.7 + 0.3 * (1 - Math.abs((i + 1) - row[1]) / (MAX_SONGS - 1));
      if (row[5] > t.t) t.t = row[5];
    }
  });
  var twins = Object.keys(byOwner).map(function (o) {
    var t = byOwner[o];
    return { n: t.n, c: t.c, l: t.l, t: t.t, m: t.m, p: Math.min(100, Math.round(100 * t.pts / keys.length)) };
  });
  twins.sort(function (a, b) { return b.p - a.p || b.m.length - a.m.length || b.t - a.t; });
  var res = { ok: true, total: twins.length, twins: twins.slice(0, MAX_TWINS) };
  if (me) res.listed = listed;
  return res;
}

/* ---------- writing ---------- */

function isPaused() {
  return PropertiesService.getScriptProperties().getProperty('PAUSED') === '1';
}

function takeLock() {
  var lock = LockService.getScriptLock();
  try { lock.waitLock(8000); } catch (x) { throw fail('busy', 'Busy right now. Please try again in a moment.'); }
  return lock;
}

function rateLimit(owner) {
  var cache = CacheService.getScriptCache();
  if (cache.get('r:' + owner.short)) throw fail('limit', 'Slow down a little and try again in a few seconds.');
  var bucket = 'g:' + Math.floor(Date.now() / 60000);
  var n = Number(cache.get(bucket) || 0);
  if (n >= GLOBAL_SAVES_PER_MIN) throw fail('busy', 'Lots of people are joining right now. Try again in a minute.');
  cache.put(bucket, String(n + 1), 120);
  cache.put('r:' + owner.short, '1', OWNER_COOLDOWN_S);
}

function writeRow(sh, row, values) {
  sh.getRange(row, 1, 1, COLS).setValues([values]);
}

function save(req) {
  var owner = parseOwner(req.s);
  var keys = parseKeys(req.k);
  var name = parseName(req.n);
  var cc = parseCountry(req.c);
  var link = (req.l === 1 || req.l === true) && SPOTIFY_ID.test(name) ? 1 : 0;
  if (isPaused()) throw fail('paused', 'New entries are paused right now. You can still look people up.');

  var lock = takeLock();
  try {
    rateLimit(owner);
    var sh = ensureSheet();
    var info = liveCount(sh);
    var mine = rowsOf(info, owner.full);
    if (info.used - mine.length + keys.length > MAX_ROWS) throw fail('full', 'The twins list is full right now.');

    var oldKeys = mine.map(function (row) { return String(sh.getRange(row, 2).getValue()).slice(1); });
    var slots = mine.slice(0, keys.length);
    var free = info.blanks.filter(function (row) { return mine.indexOf(row) === -1; });
    var next = info.last + 1;
    while (slots.length < keys.length) slots.push(free.length ? free.shift() : next++);

    var now = Date.now();
    keys.forEach(function (k, i) {
      writeRow(sh, slots[i], [owner.full, 'k' + k, String(i + 1), name, cc, String(link), String(now), '']);
    });
    mine.slice(keys.length).forEach(function (row) { sh.getRange(row, 1, 1, COLS).clearContent(); });
    invalidate(keys.concat(oldKeys));
  } finally {
    lock.releaseLock();
  }
  return { ok: true };
}

function del(req) {
  var owner = parseOwner(req.s);
  var lock = takeLock();
  var removed = 0;
  try {
    var sh = ensureSheet();
    var mine = rowsOf(liveCount(sh), owner.full);
    var oldKeys = mine.map(function (row) { return String(sh.getRange(row, 2).getValue()).slice(1); });
    mine.forEach(function (row) { sh.getRange(row, 1, 1, COLS).clearContent(); });
    invalidate(oldKeys);
    removed = mine.length;
  } finally {
    lock.releaseLock();
  }
  return { ok: true, removed: removed };
}

/* ---------- owner tools: run these from the editor (Run button) ---------- */

function pauseSignups() { PropertiesService.getScriptProperties().setProperty('PAUSED', '1'); }
function resumeSignups() { PropertiesService.getScriptProperties().deleteProperty('PAUSED'); }

// Optional: add a daily time-driven trigger for this (Triggers > Add trigger).
function purgeExpired() {
  var lock = takeLock();
  try {
    var sh = ensureSheet();
    var last = sh.getLastRow();
    if (last < 2) return;
    var cutoff = Date.now() - TTL_DAYS * 86400000;
    var ts = sh.getRange(2, 7, last - 1, 1).getValues();
    for (var i = 0; i < ts.length; i++) {
      if (String(ts[i][0]) !== '' && Number(ts[i][0]) < cutoff) sh.getRange(i + 2, 1, 1, COLS).clearContent();
    }
  } finally {
    lock.releaseLock();
  }
}
