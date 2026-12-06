/* Audio Twin Finder: song picker (search by Apple's iTunes Search API through a sandboxed frame, or add by hand).
   makePicker() builds a small self-contained widget inside a mount element. */
(function () {
  'use strict';
  const U = window.TWU;
  if (!U) return;
  const { el, G } = U;

  /* ---------- iTunes Search ---------- */
  const searchCache = new Map();

  function toSongs(json) {
    const seen = new Set(), out = [];
    (json && Array.isArray(json.results) ? json.results : []).forEach((r) => {
      if (out.length >= 6 || !r || typeof r.trackName !== 'string' || typeof r.artistName !== 'string') return;
      const s = U.cleanSong({ t: r.trackName, a: r.artistName, art: String(r.artworkUrl100 || '').replace('100x100bb', '200x200bb') });
      if (!s || seen.has(s.id)) return;
      seen.add(s.id); out.push(s);
    });
    return out;
  }

  /* Apple's search is read through a hidden, sandboxed frame (search-frame.html) that runs Apple's JSONP script,
     so this page's CSP never has to allow outside scripts and a plain fetch (which browsers block) is not needed.
     Everything that comes back is treated as untrusted: only our own frame may answer, and every field is re-checked. */
  let frame = null, frameLoaded = false, sendQueue = [], msgId = 0;
  const waiting = new Map();   // id -> finish(error, songs)

  function post(m) { if (frameLoaded && frame.contentWindow) frame.contentWindow.postMessage(m, '*'); else sendQueue.push(m); }
  function ensureFrame() {
    if (frame) return;
    frame = el('iframe', 'sr');
    frame.setAttribute('sandbox', 'allow-scripts');         // no allow-same-origin: the frame cannot touch this page
    frame.setAttribute('referrerpolicy', 'no-referrer');
    frame.setAttribute('aria-hidden', 'true');
    frame.tabIndex = -1; frame.title = 'Song search helper';
    frame.addEventListener('load', () => { frameLoaded = true; const q = sendQueue; sendQueue = []; q.forEach(post); });
    frame.src = 'search-frame.html';
    document.body.appendChild(frame);
  }
  window.addEventListener('message', (ev) => {
    if (!frame || ev.source !== frame.contentWindow) return;   // anyone can post a message to a page; only our frame counts
    const d = ev.data;
    if (!d || typeof d !== 'object' || d.t !== 'r' || !Number.isInteger(d.id)) return;
    const finish = waiting.get(d.id);
    if (!finish) return;
    if (!Array.isArray(d.list)) finish(new Error('search failed'));
    else finish(null, toSongs({ results: d.list.slice(0, 12) }));
  });
  function abortError() { const e = new Error('aborted'); e.name = 'AbortError'; return e; }

  function itunes(term, country, signal) {
    return new Promise((resolve, reject) => {
      if (signal && signal.aborted) { reject(abortError()); return; }
      ensureFrame();
      const id = ++msgId;
      let timer = 0;
      const finish = (err, list) => {
        if (!waiting.delete(id)) return;
        clearTimeout(timer);
        if (signal) signal.removeEventListener('abort', onAbort);
        if (err) reject(err); else resolve(list);
      };
      const onAbort = () => finish(abortError());
      waiting.set(id, finish);
      timer = setTimeout(() => finish(new Error('search timed out')), 9000);
      if (signal) signal.addEventListener('abort', onAbort, { once: true });
      post({ t: 'q', id, term, store: country });
    });
  }
  async function searchSongs(term, country, signal) {
    const key = term.toLowerCase() + '|' + country;
    if (searchCache.has(key)) return searchCache.get(key);
    let list = await itunes(term, 'US', signal);   // one storefront for everyone keeps titles identical, so matches line up
    if (!list.length && /^[A-Z]{2}$/.test(country) && country !== 'US') {
      try { list = await itunes(term, country, signal); } catch (e) { if (signal && signal.aborted) throw e; }   // songs that only exist locally
    }
    if (searchCache.size > 40) searchCache.delete(searchCache.keys().next().value);
    searchCache.set(key, list);
    return list;
  }

  /* ---------- the widget ---------- */
  let uid = 0;

  // o: { mount, inputId, max, ranked, placeholder, hint(n, max), getCountry(), onNote(text, kind), onChange() }
  // ranked: show rank numbers and up/down arrows (order matters). Otherwise it is just a set of songs.
  function makePicker(o) {
    const max = o.max || 1;
    const ranked = !!o.ranked;
    const id = o.inputId || ('song' + (++uid));
    const songs = [];
    let sugList = [], sugActive = -1, searchSeq = 0, searchCtl = null, debounceT = 0, pending = false;
    const note = (t, k) => { if (o.onNote) o.onNote(t, k); };

    const root = o.mount;
    root.classList.add('picker');
    root.textContent = '';
    const listEl = el('ol', 'songs');
    const searchBox = el('div', 'search');
    const input = el('input');
    input.type = 'text'; input.id = id; input.maxLength = 80; input.autocomplete = 'off';
    input.setAttribute('autocapitalize', 'off'); input.spellcheck = false;
    input.setAttribute('role', 'combobox'); input.setAttribute('aria-expanded', 'false');
    input.setAttribute('aria-controls', id + '-list'); input.setAttribute('aria-autocomplete', 'list');
    input.setAttribute('aria-describedby', id + '-hint');
    const sugsEl = el('ul', 'sugs');
    sugsEl.id = id + '-list'; sugsEl.hidden = true;
    sugsEl.setAttribute('role', 'listbox'); sugsEl.setAttribute('aria-label', 'Song suggestions');
    searchBox.appendChild(input); searchBox.appendChild(sugsEl);
    const hintEl = el('p', 'hint'); hintEl.id = id + '-hint';
    const toggle = el('button', 'linkbtn', "Can't find it? Add it by hand");
    toggle.type = 'button'; toggle.setAttribute('aria-expanded', 'false'); toggle.setAttribute('aria-controls', id + '-manual');
    const manual = el('div', 'manual'); manual.id = id + '-manual'; manual.hidden = true;
    const mtLabel = el('label', 'mini', 'Song title'); mtLabel.htmlFor = id + '-mt';
    const mt = el('input'); mt.type = 'text'; mt.id = id + '-mt'; mt.maxLength = 120; mt.autocomplete = 'off';
    const maLabel = el('label', 'mini', 'Artist'); maLabel.htmlFor = id + '-ma';
    const ma = el('input'); ma.type = 'text'; ma.id = id + '-ma'; ma.maxLength = 120; ma.autocomplete = 'off';
    const row = el('div', 'row');
    const addBtn = el('button', 'btn ghost', 'Add song'); addBtn.type = 'button';
    const cancelBtn = el('button', 'linkbtn', 'Cancel'); cancelBtn.type = 'button';
    row.appendChild(addBtn); row.appendChild(cancelBtn);
    [mtLabel, mt, maLabel, ma, row].forEach((n) => manual.appendChild(n));
    [listEl, searchBox, hintEl, toggle, manual].forEach((n) => root.appendChild(n));

    /* ----- chosen songs ----- */
    function artImg(url) {
      const i = el('img', 'art');
      i.alt = ''; i.width = 46; i.height = 46;
      if (url) i.src = url;
      return i;
    }
    function meta(s) {
      const m = el('div', 'meta');
      m.appendChild(el('div', 't', s.t));
      m.appendChild(el('div', 'a', s.a));
      return m;
    }
    function iconBtn(glyph, label, disabled, click, i, dir) {
      const b = el('button', 'ib', glyph);
      b.type = 'button'; b.disabled = disabled;
      b.setAttribute('aria-label', label);
      b.dataset.i = String(i); b.dataset.dir = dir;
      b.addEventListener('click', click);
      return b;
    }
    function render(focus, fresh) {
      listEl.textContent = '';
      songs.forEach((s, i) => {
        const li = el('li', 'song' + (i === fresh ? ' fresh' : ''));
        if (ranked) li.appendChild(el('span', 'rk', String(i + 1)));
        li.appendChild(artImg(s.art));
        li.appendChild(meta(s));
        const ctl = el('div', 'ctl');
        if (ranked) {
          ctl.appendChild(iconBtn(G.up, 'Move ' + s.t + ' up', i === 0, () => move(i, -1), i, 'up'));
          ctl.appendChild(iconBtn(G.down, 'Move ' + s.t + ' down', i === songs.length - 1, () => move(i, 1), i, 'down'));
        }
        ctl.appendChild(iconBtn(G.cross, 'Remove ' + s.t, false, () => remove(i), i, 'rm'));
        li.appendChild(ctl);
        listEl.appendChild(li);
      });
      const full = songs.length >= max;
      input.disabled = full;
      input.placeholder = full ? (max > 1 ? 'That is your top ' + max : 'Song added') : (o.placeholder || 'Search a song or artist');
      toggle.hidden = full;
      if (full) openManual(false);
      hintEl.textContent = o.hint ? o.hint(songs.length, max) : '';
      if (focus) {
        const sel = '[data-i="' + focus.i + '"]';
        const b = listEl.querySelector(sel + '[data-dir="' + focus.dir + '"]:not(:disabled)') || listEl.querySelector(sel + ':not(:disabled)');
        if (b) b.focus();
      }
    }
    function changed() { if (o.onChange) o.onChange(); }
    function move(i, d) {
      const j = i + d;
      if (j < 0 || j >= songs.length) return;
      const tmp = songs[i]; songs[i] = songs[j]; songs[j] = tmp;
      render({ i: j, dir: d < 0 ? 'up' : 'down' }); changed();
    }
    function remove(i) {
      songs.splice(i, 1);
      render(); changed();
      if (!input.disabled) input.focus();
    }
    function add(s) {
      if (songs.length >= max) return false;
      if (songs.some((x) => x.id === s.id)) { input.value = ''; closeSugs(); note('You already added that one.', 'err'); return false; }
      songs.push(s);
      input.value = '';
      closeSugs();
      note('Added ' + s.t, 'ok');
      render(null, songs.length - 1); changed();
      if (songs.length < max) input.focus();
      return true;
    }

    /* ----- suggestions ----- */
    function closeSugs() {
      clearTimeout(debounceT); searchSeq++; pending = false;   // late results must not reopen the list
      if (searchCtl) searchCtl.abort();
      sugsEl.hidden = true; sugsEl.textContent = '';
      sugList = []; sugActive = -1;
      input.setAttribute('aria-expanded', 'false');
      input.removeAttribute('aria-activedescendant');
    }
    function sugStatus(text) {
      sugList = []; sugActive = -1;
      sugsEl.textContent = '';
      const li = el('li', 'opt', text);
      li.setAttribute('role', 'option'); li.setAttribute('aria-disabled', 'true'); li.setAttribute('aria-selected', 'false');
      sugsEl.appendChild(li);
      sugsEl.hidden = false;
      input.setAttribute('aria-expanded', 'true');
    }
    function showSugs(list) {
      if (!list.length) { sugStatus('No songs found. You can add it by hand below.'); return; }
      sugList = list; sugActive = -1;
      sugsEl.textContent = '';
      list.forEach((s, i) => {
        const li = el('li', 'opt');
        li.id = id + '-opt-' + i;
        li.setAttribute('role', 'option'); li.setAttribute('aria-selected', 'false');
        li.appendChild(artImg(s.art));
        li.appendChild(meta(s));
        li.addEventListener('mousedown', (e) => { e.preventDefault(); add(s); });
        sugsEl.appendChild(li);
      });
      sugsEl.hidden = false;
      input.setAttribute('aria-expanded', 'true');
      if (sugsEl.scrollIntoView) sugsEl.scrollIntoView({ block: 'nearest', behavior: U.reduceMotion() ? 'auto' : 'smooth' });   // keep it visible on phones
    }
    function setActive(i) {
      sugActive = i;
      sugsEl.querySelectorAll('.opt').forEach((n, k) => n.setAttribute('aria-selected', k === i ? 'true' : 'false'));
      if (i >= 0) {
        input.setAttribute('aria-activedescendant', id + '-opt-' + i);
        const n = document.getElementById(id + '-opt-' + i);
        if (n && n.scrollIntoView) n.scrollIntoView({ block: 'nearest' });
      } else input.removeAttribute('aria-activedescendant');
    }

    sugsEl.addEventListener('mousedown', (e) => e.preventDefault());   // keep focus in the box (scrollbar clicks too)
    input.addEventListener('blur', closeSugs);
    input.addEventListener('input', () => {
      clearTimeout(debounceT);
      const q = U.cleanText(input.value, 80);
      if (q.length < 2) { closeSugs(); return; }
      pending = true;
      debounceT = setTimeout(async () => {
        const seq = ++searchSeq;
        if (searchCtl) searchCtl.abort();
        const ctl = searchCtl = new AbortController();
        const timeout = setTimeout(() => ctl.abort(), 8000);
        sugStatus('Searching' + G.ell);
        try {
          const list = await searchSongs(q, o.getCountry ? o.getCountry() : '', ctl.signal);
          if (seq === searchSeq) { pending = false; showSugs(list); }
        } catch (e) {
          if (seq !== searchSeq) return;   // superseded or closed
          pending = false;
          sugStatus("Search isn't reachable right now. You can add the song by hand below.");
        } finally { clearTimeout(timeout); }
      }, 350);
    });
    input.addEventListener('keydown', (e) => {
      const open = !sugsEl.hidden && sugList.length > 0;
      if (e.key === 'Enter' && pending) { e.preventDefault(); return; }   // results for the latest text are still loading
      if (e.key === 'ArrowDown' && open) { e.preventDefault(); setActive((sugActive + 1) % sugList.length); }
      else if (e.key === 'ArrowUp' && open) { e.preventDefault(); setActive(sugActive <= 0 ? sugList.length - 1 : sugActive - 1); }
      else if (e.key === 'Enter') {
        if (open) { e.preventDefault(); add(sugList[sugActive >= 0 ? sugActive : 0]); }
        else if (U.cleanText(input.value, 80)) e.preventDefault();   // a half-typed search must never submit the form
      } else if (e.key === 'Escape' && !sugsEl.hidden) { e.preventDefault(); closeSugs(); }
    });

    /* ----- add by hand ----- */
    function openManual(open) {
      manual.hidden = !open;
      toggle.setAttribute('aria-expanded', open ? 'true' : 'false');
      if (open) { closeSugs(); mt.focus(); }
    }
    function addManual() {
      const s = U.cleanSong({ t: mt.value, a: ma.value, art: '' });
      if (!s) { note('Add both a title and an artist.', 'err'); (U.cleanText(mt.value, 120) ? ma : mt).focus(); return; }
      if (add(s)) { mt.value = ''; ma.value = ''; openManual(false); }
    }
    // A mouse press would blur the search box, close the list and shift this link away before the click lands.
    toggle.addEventListener('mousedown', (e) => e.preventDefault());
    toggle.addEventListener('click', () => openManual(manual.hidden));
    cancelBtn.addEventListener('click', () => { openManual(false); toggle.focus(); });
    addBtn.addEventListener('click', addManual);
    mt.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); ma.focus(); } else if (e.key === 'Escape') { e.preventDefault(); openManual(false); toggle.focus(); } });
    ma.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); addManual(); } else if (e.key === 'Escape') { e.preventDefault(); openManual(false); toggle.focus(); } });

    render();
    return {
      get: () => songs.slice(),
      set: (list) => { songs.length = 0; (list || []).slice(0, max).forEach((s) => { const c = U.cleanSong(s); if (c && !songs.some((x) => x.id === c.id)) songs.push(c); }); render(); },
      clear: () => { songs.length = 0; render(); },
      focus: () => { if (!input.disabled) input.focus(); else { const b = listEl.querySelector('button'); if (b) b.focus(); } },
      input
    };
  }

  window.TWS = { makePicker };
})();
