/* Audio Twin Finder: the form, the saved entry, polling. No dependencies.
   Load order: config.js, util.js, api.js, songs.js, results.js, app.js */
(function () {
  'use strict';
  const U = window.TWU, API = window.TWAPI, S = window.TWS, R = window.TWR;
  if (!U || !API || !S || !R) return;
  const { $, el, G } = U;

  const STORE_KEY = 'audiotwin.v1';
  const MAX_TOPS = 5;
  const f = {
    twCc: $('twCc'), twCity: $('twCity'), twAge: $('twAge'), twSign: $('twSign'),
    myCc: $('myCc'), myCity: $('myCity'), myAge: $('myAge'), mySign: $('mySign'),
    contact: $('contact'), adult: $('adult')
  };
  const form = $('f'), msgEl = $('msg'), goBtn = $('go'), layout = $('main');
  const emptyEl = $('empty'), resultsEl = $('results'), bigEl = $('big'), bigText = $('bigText'), pulse = $('pulse'),
    refreshBtn = $('refresh'), inviteBtn = $('invite'), noticeEl = $('notice'), candsEl = $('cands'), legendEl = $('legend'),
    statusEl = $('status'), mineText = $('mineText'), removeBtn = $('removeMe');

  const state = { saved: null, me: null, cands: [], total: 0, v: '', loaded: false, busy: false, serverNow: 0, serverNowAt: 0 };
  function say(text, kind) { msgEl.textContent = text || ''; msgEl.className = 'msg' + (kind ? ' ' + kind : ''); }

  /* ---------- the saved entry (this browser only) ---------- */
  function loadSaved() {
    try {
      const o = JSON.parse(localStorage.getItem(STORE_KEY) || 'null');
      if (!o || typeof o !== 'object' || typeof o.secret !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(o.secret)) return null;
      const side = (s) => {
        if (!s || typeof s !== 'object') return null;
        const city = U.cleanText(s.city, 40), age = Number(s.age);
        if (U.COUNTRIES.indexOf(s.c) < 0 || U.cityProblem(city)) return null;
        return { c: s.c, city, age: Number.isInteger(age) && age >= 18 && age <= 99 ? age : 0, sign: U.SIGNS.indexOf(s.sign) >= 0 ? s.sign : '' };
      };
      const my = side(o.my), tw = side(o.tw), contact = U.cleanContact(o.contact);
      if (!my || !tw || my.c === tw.c || U.contactProblem(contact)) return null;
      return {
        secret: o.secret, my, tw, contact, gift: U.cleanSong(o.gift),
        tops: (Array.isArray(o.tops) ? o.tops : []).slice(0, MAX_TOPS).map(U.cleanSong).filter(Boolean)
      };
    } catch (e) { return null; }
  }
  function storeSaved(o) { try { localStorage.setItem(STORE_KEY, JSON.stringify(o)); } catch (e) { /* private mode: fine */ } }
  function clearSaved() { try { localStorage.removeItem(STORE_KEY); } catch (e) { /* ignore */ } }

  /* ---------- selects, pickers ---------- */
  function fillCountry(sel) {
    const ph = el('option', null, 'Select country');
    ph.value = ''; ph.disabled = true; ph.selected = true;
    sel.appendChild(ph);
    U.COUNTRIES.map((cc) => ({ cc, n: U.countryName(cc) })).sort((a, b) => a.n.localeCompare(b.n)).forEach((o) => {
      const op = el('option', null, U.flag(o.cc) + '  ' + o.n);
      op.value = o.cc;
      sel.appendChild(op);
    });
  }
  function fillSign(sel) {
    const none = el('option', null, 'Not shown');
    none.value = '';
    sel.appendChild(none);
    U.SIGNS.forEach((s) => { const op = el('option', null, U.signLabel(s)); op.value = s; sel.appendChild(op); });
  }
  // Your twin is always in another country, so the one you picked on the other side is greyed out.
  function syncCountries() {
    [[f.twCc, f.myCc], [f.myCc, f.twCc]].forEach((p) => {
      Array.from(p[1].options).forEach((o) => { o.disabled = o.value === '' || o.value === p[0].value; });
    });
  }
  fillCountry(f.twCc); fillCountry(f.myCc); fillSign(f.twSign); fillSign(f.mySign);
  f.myCc.value = U.guessCountry();
  syncCountries();
  f.twCc.addEventListener('change', syncCountries);
  f.myCc.addEventListener('change', syncCountries);

  const gift = S.makePicker({
    mount: $('giftMount'), inputId: 'giftSearch', max: 1, ranked: false, placeholder: 'Search the gift song',
    hint: (n) => (n ? '' : 'Helps a lot: it came from your twin\'s top songs.'),
    getCountry: () => f.myCc.value, onNote: say
  });
  const tops = S.makePicker({
    mount: $('topMount'), inputId: 'topSearch', max: MAX_TOPS, ranked: false, placeholder: 'Search a song or artist',
    hint: (n, max) => n + ' / ' + max + ' songs. Your twin\'s gift came from this list.',
    getCountry: () => f.myCc.value, onNote: say
  });

  function fillForm(s) {
    f.twCc.value = s.tw.c; f.twCity.value = s.tw.city; f.twAge.value = s.tw.age ? String(s.tw.age) : ''; f.twSign.value = s.tw.sign;
    f.myCc.value = s.my.c; f.myCity.value = s.my.city; f.myAge.value = s.my.age ? String(s.my.age) : ''; f.mySign.value = s.my.sign;
    f.contact.value = s.contact; f.adult.checked = true;
    gift.set(s.gift ? [s.gift] : []); tops.set(s.tops);
    syncCountries();
  }

  /* ---------- validation ---------- */
  function clearInvalid(e) { e.target.removeAttribute('aria-invalid'); e.target.classList.remove('bad'); }
  Object.keys(f).forEach((k) => { f[k].addEventListener('input', clearInvalid); f[k].addEventListener('change', clearInvalid); });
  [f.twAge, f.myAge].forEach((i) => i.addEventListener('input', () => { i.value = i.value.replace(/\D/g, ''); }));

  // returns { value } or { error, field }
  function collect() {
    const tw = { c: f.twCc.value, city: U.cleanText(f.twCity.value, 40), age: U.parseAge(f.twAge.value), sign: f.twSign.value };
    const my = { c: f.myCc.value, city: U.cleanText(f.myCity.value, 40), age: U.parseAge(f.myAge.value), sign: f.mySign.value };
    const contact = U.cleanContact(f.contact.value);
    const checks = [
      [f.twCc, U.COUNTRIES.indexOf(tw.c) < 0, "Pick your twin's country."],
      [f.twCity, U.cityProblem(tw.city), U.cityProblem(tw.city)],
      [f.twAge, tw.age === null, 'Ages are 18 to 99. Leave it empty if the card does not show one.'],
      [f.myCc, U.COUNTRIES.indexOf(my.c) < 0, 'Pick your country.'],
      [f.myCc, my.c === tw.c, 'Your twin is always in another country.'],
      [f.myCity, U.cityProblem(my.city), U.cityProblem(my.city)],
      [f.myAge, my.age === null, 'Ages are 18 to 99. Leave it empty to skip.'],
      [f.contact, U.contactProblem(contact), U.contactProblem(contact)],
      [f.adult, !f.adult.checked, 'This is for people 18 and over.']
    ];
    for (const c of checks) if (c[1]) return { error: c[2], field: c[0] };
    return { value: { tw, my, contact, gift: gift.get()[0] || null, tops: tops.get() } };
  }
  async function entryOf(v) {
    const side = (s) => { const o = { c: s.c, city: s.city }; if (s.age) o.age = s.age; if (s.sign) o.sign = s.sign; return o; };
    const e = { adult: true, my: side(v.my), tw: side(v.tw), contact: v.contact };
    if (v.gift) e.g = await U.songKey(v.gift);
    if (v.tops.length) e.t = await Promise.all(v.tops.map(U.songKey));
    return e;
  }

  /* ---------- the results panel ---------- */
  const list = R.create({
    list: candsEl,
    onConfirm: async (pid) => {
      const r = await API.act('confirm', state.saved.secret, pid);
      state.cands = state.cands.map((c) => (c.pid === pid ? Object.assign({}, c, { state: r.state === 'mutual' ? 'mutual' : 'sent', contact: r.contact || c.contact }) : c));
      pollCount = 0; paintResults(); refresh({ force: true });
    },
    onDismiss: async (pid) => {
      await API.act('dismiss', state.saved.secret, pid);
      state.cands = state.cands.filter((c) => c.pid !== pid); state.total = Math.max(state.cands.length, state.total - 1);
      pollCount = 0; paintResults(); refresh({ force: true });
    },
    onError: (e) => {
      const text = (e && e.message) || 'Something went wrong.';
      setStatus(text, 'err');
      // the match vanished: reload the list, then put the explanation back (a refresh clears the status line)
      if (e && e.code === 'gone') refresh({ force: true }).then(() => setStatus(text, 'err'));
    },
    fallback: () => resultsEl.focus({ preventScroll: true })
  });

  function setStatus(text, kind) { statusEl.textContent = text || ''; statusEl.className = 'status' + (kind ? ' ' + kind : ''); }
  let lastOk = 0;
  function checkedText() {
    if (!lastOk) return '';
    return 'Checked ' + new Date(lastOk).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  }

  function paintResults() {
    const has = !!state.saved;
    emptyEl.hidden = has; resultsEl.hidden = !has;
    layout.classList.toggle('has-entry', has);
    goBtn.textContent = state.busy ? 'Working' + G.ell : (has ? 'Update and look again' : 'Find my twin');
    if (!has) return;
    const n = state.cands.length;
    let big = '-', label = 'Looking for your twin' + G.ell, notice = '';
    if (state.loaded && !state.me) {
      label = 'You are not listed';
      notice = 'Your entry expired or was removed. Press "Update and look again" to add it again.';
    } else if (state.loaded && !n) {
      big = '0'; label = 'No matches yet';
      notice = "Your twin has to add their card too, and Spotify gives no way to tell them. Share this page where Wrapped fans hang out. We keep checking while this page is open.";
    } else if (state.loaded) {
      big = String(state.total);
      label = (state.total === 1 ? 'possible twin' : 'possible twins') + (state.cands.some((c) => c.tier === 'strong') ? ', including a strong match' : '');
      if (state.total > n) notice = 'Showing the best ' + n + ' of ' + state.total + '. Add age, star sign and the gift song to narrow it down.';
    }
    bigEl.textContent = big; bigText.textContent = label;
    noticeEl.textContent = notice; noticeEl.hidden = !notice;
    legendEl.hidden = !n;
    list.render(state.cands);
    if (statusEl.className.indexOf('err') < 0) setStatus(checkedText());
    mineText.textContent = '';
    if (state.me && state.me.ts) {
      // the server's clock (plus the time since we heard it), so a wrong phone clock cannot skew the countdown
      const now = state.serverNow ? state.serverNow + (Date.now() - state.serverNowAt) : Date.now();
      const days = Math.max(0, Math.min(U.TTL_DAYS, Math.ceil((state.me.ts + U.TTL_DAYS * 86400000 - now) / 86400000)));
      mineText.textContent = "You're listed. Your entry expires in " + days + (days === 1 ? ' day' : ' days') + ' unless you update it.';
    } else if (state.me) mineText.textContent = "You're listed.";
  }

  /* ---------- fetching and polling ---------- */
  let pollTimer = 0, pollCount = 0, inflight = false, reqSeq = 0, failCount = 0;
  async function refresh(opts) {
    opts = opts || {};
    if (!state.saved) return false;
    const seq = ++reqSeq;
    inflight = true;
    refreshBtn.disabled = true;
    try {
      const r = await API.status(state.saved.secret, opts.force ? '' : state.v);
      if (seq !== reqSeq) return false;
      failCount = 0; lastOk = Date.now();
      if (!r.same) {
        state.me = r.me; state.cands = r.cands; state.total = r.total;
        if (r.now) { state.serverNow = r.now; state.serverNowAt = Date.now(); }
      }
      state.v = r.v; state.loaded = true;
      setStatus('');
      paintResults();
      return true;
    } catch (e) {
      if (seq !== reqSeq) return false;
      failCount++;
      setStatus((e && e.message) || "Couldn't check.", 'err');
      if (failCount >= 3) stopPolling();
      return false;
    } finally {
      if (seq === reqSeq) { inflight = false; refreshBtn.disabled = false; }
    }
  }
  function startPolling() {
    stopPolling(); pollCount = 0;
    pollTimer = setInterval(() => {
      if (document.hidden || inflight || state.busy || !state.saved) return;
      if (++pollCount > API.POLL_MAX) { stopPolling(); setStatus('Paused to save battery. Tap Refresh to check again.'); return; }
      refresh({});
    }, API.POLL_MS);
    pulse.classList.remove('off');
  }
  function stopPolling() { clearInterval(pollTimer); pollTimer = 0; pulse.classList.add('off'); }
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && state.saved && pollTimer && !inflight && Date.now() - lastOk > API.POLL_MS) refresh({});
  });
  window.addEventListener('online', () => { if (state.saved) { failCount = 0; startPolling(); refresh({}); } });
  refreshBtn.addEventListener('click', () => { failCount = 0; setStatus(''); startPolling(); refresh({ force: true }); });

  /* ---------- submit ---------- */
  function setBusy(b) { state.busy = b; goBtn.disabled = b; removeBtn.disabled = b; paintResults(); }

  // On a phone the results sit above the form. On a wide screen they sit beside it as a sticky column,
  // which the page footer pushes up when you submit from the very bottom, so scroll back until it fits.
  function showResults() {
    const behavior = U.reduceMotion() ? 'auto' : 'smooth';
    if (!U.wide()) { resultsEl.scrollIntoView({ behavior, block: 'start' }); return; }
    const side = $('side');
    side.scrollTop = 0;
    const limit = window.scrollY + layout.getBoundingClientRect().bottom - side.getBoundingClientRect().height - 32;
    if (window.scrollY > limit) window.scrollTo({ top: Math.max(0, limit), behavior });
  }

  form.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    if (state.busy) return;
    const c = collect();
    if (c.error) {
      say(c.error, 'err');
      c.field.setAttribute('aria-invalid', 'true'); c.field.classList.add('bad');
      c.field.focus();
      return;
    }
    setBusy(true); say('');
    try {
      if (!(window.crypto && crypto.subtle)) throw new API.AppError('crypto', 'This page needs HTTPS to work.');
      const v = c.value;
      const secret = state.saved ? state.saved.secret : U.newSecret();
      await API.save(secret, await entryOf(v));
      state.saved = { secret, my: v.my, tw: v.tw, contact: v.contact, gift: v.gift, tops: v.tops };
      storeSaved(state.saved);
      state.v = ''; state.loaded = false; state.me = null; state.cands = []; state.total = 0;
      setStatus(''); list.clear();
      say('Saved. Checking for your twin' + G.ell, 'ok');
      startPolling();
      paintResults();
      await refresh({ force: true });
      say('');
      resultsEl.focus({ preventScroll: true });
      showResults();
    } catch (e) {
      say((e && e.message) || 'Something went wrong.', 'err');
    } finally { setBusy(false); }
  });

  /* ---------- share, remove ---------- */
  inviteBtn.addEventListener('click', async () => {
    const url = location.href.split('#')[0].split('?')[0];
    const text = 'Did Spotify pair you with an Audio Twin? Add your card here and we can find each other:';
    try {
      if (navigator.share) { await navigator.share({ title: 'Audio Twin Finder', text, url }); return; }
    } catch (e) { if (e && e.name === 'AbortError') return; }
    const ok = await U.copyText(text + ' ' + url);
    setStatus(ok ? 'Copied. Post it anywhere Wrapped fans hang out.' : url);
  });

  let armed = false, armT = 0;
  function resetRemove() { clearTimeout(armT); armed = false; removeBtn.textContent = 'Remove my entry'; }
  removeBtn.addEventListener('click', async () => {
    if (!state.saved || state.busy) return;
    if (!armed) {
      armed = true; removeBtn.textContent = 'Tap again to confirm';
      clearTimeout(armT); armT = setTimeout(resetRemove, 4000);
      return;
    }
    resetRemove();
    setBusy(true);
    try {
      await API.del(state.saved.secret);
      clearSaved(); state.saved = null; state.me = null; state.cands = []; state.total = 0; state.loaded = false;
      reqSeq++; stopPolling(); list.clear(); setStatus('');
      say('Removed. You are no longer listed.', 'ok');
    } catch (e) { setStatus((e && e.message) || 'Could not remove your entry.', 'err'); }
    finally {
      setBusy(false);
      if (!state.saved) goBtn.focus({ preventScroll: true });   // the button that had focus is hidden now
    }
  });

  /* ---------- start ---------- */
  if (!API.ok) $('setup').hidden = false;
  state.saved = loadSaved();
  if (state.saved) {
    fillForm(state.saved);
    startPolling();
    refresh({ force: true });
  }
  paintResults();
  if (API.ok) {
    API.stats().then((n) => {
      if (n >= 10) { const j = $('joined'); j.textContent = n + ' people have added their card.'; j.hidden = false; }
    }).catch(() => { /* optional */ });
  }
})();
