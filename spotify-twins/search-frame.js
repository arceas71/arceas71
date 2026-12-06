/* Audio Twin Finder: song search helper. Runs ONLY inside the hidden frame that songs.js creates.

   Why a frame: Apple's iTunes Search API is meant to be used from other websites through JSONP (a <script> that
   calls a function), because browsers block a plain fetch to it. JSONP means running Apple's JavaScript. So that
   code runs here, in a frame with sandbox="allow-scripts" and NO allow-same-origin: this document gets an opaque
   origin, so it cannot read the page that embeds it, its storage or its cookies, and the page's own strict CSP
   never has to allow any outside script.

   The only things this file does: take { t:'q', id, term, store } from its parent, ask Apple, and post back plain
   strings. The parent treats everything it receives from here as untrusted anyway. */
(function () {
  'use strict';
  if (window.parent === window) return;          // opened on its own: do nothing

  var STORE = /^[A-Z]{2}$/;
  function str(v, max) { return typeof v === 'string' ? v.slice(0, max) : ''; }

  function plain(json) {
    var out = [], rs = json && Array.isArray(json.results) ? json.results : [];
    for (var i = 0; i < rs.length && out.length < 12; i++) {
      var r = rs[i];
      if (r && typeof r.trackName === 'string' && typeof r.artistName === 'string') {
        out.push({ trackName: str(r.trackName, 200), artistName: str(r.artistName, 200), artworkUrl100: str(r.artworkUrl100, 300) });
      }
    }
    return out;
  }

  window.addEventListener('message', function (ev) {
    if (ev.source !== window.parent) return;      // only our parent may ask
    var d = ev.data;
    if (!d || d.t !== 'q' || !Number.isInteger(d.id) || d.id < 1 || d.id > 1e9) return;
    if (typeof d.term !== 'string' || !STORE.test(d.store)) return;

    var id = d.id, name = 'cb' + id, done = false, timer = 0, s = document.createElement('script');
    function finish(list) {
      if (done) return;
      done = true; clearTimeout(timer);
      try { delete window[name]; } catch (e) { window[name] = undefined; }
      if (s.parentNode) s.parentNode.removeChild(s);
      window.parent.postMessage({ t: 'r', id: id, list: list }, '*');   // '*' is the only option for an opaque origin; the payload is plain strings
    }
    window[name] = function (json) { finish(plain(json)); };
    s.onerror = function () { finish(null); };
    timer = setTimeout(function () { finish(null); }, 8000);
    s.referrerPolicy = 'no-referrer';
    s.src = 'https://itunes.apple.com/search?media=music&entity=song&limit=12&country=' + d.store +
      '&term=' + encodeURIComponent(d.term.slice(0, 80)) + '&callback=' + name;
    document.head.appendChild(s);
  });
})();
