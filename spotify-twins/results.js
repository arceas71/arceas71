/* Audio Twin Finder: the list of possible twins.
   Every card is built from validated codes with textContent. Nothing from the server is ever parsed as HTML. */
(function () {
  'use strict';
  const U = window.TWU;
  if (!U) return;
  const { el, G } = U;

  const TIER = { strong: 'Strong match', good: 'Good match', possible: 'Possible match' };
  const STATE = { new: '', sent: 'Waiting for them', incoming: 'They said yes', mutual: 'Matched' };
  // "a" = your card describes them, "b" = their card describes you. Spotify twins are not always mutual, so one is enough.
  const WHY = {
    city_a: "Their city is on your card",
    city_b: "Your city is on their card",
    gift_a: "Your gift song is one of their top songs",
    gift_b: "Their gift song is one of your top songs",
    age_a: "Their age is on your card",
    age_b: "Your age is on their card",
    agec_a: "Their age is within a year of your card",
    agec_b: "Your age is within a year of their card",
    sign_a: "Their star sign is on your card",
    sign_b: "Your star sign is on their card"
  };
  const BAD = {
    city_a: "Their city isn't the one on your card",
    city_b: "Your city isn't the one on their card",
    age_a: "Their age isn't the one on your card",
    age_b: "Your age isn't the one on their card",
    sign_a: "Their star sign isn't the one on your card",
    sign_b: "Your star sign isn't the one on their card"
  };
  // when a clue fits (or fails) in both directions it takes one line, not two
  const KINDS = [
    { k: 'city', both: 'Both cities match', none: 'Neither city matches' },
    { k: 'gift', both: 'Both gift songs match' },
    { k: 'age', both: 'Both ages match', none: 'Neither age matches' },
    { k: 'sign', both: 'Both star signs match', none: 'Neither star sign matches' }
  ];

  // o: { list, onConfirm(pid), onDismiss(pid), onError(err), fallback() }   (the handlers return promises)
  function create(o) {
    const ui = { confirming: '', armed: '', busy: '', copied: '' };
    let last = [], sig = '', armT = 0, copyT = 0;

    function btn(text, cls, act, pid, click, disabled) {
      const b = el('button', 'btn ' + cls + ' sm', text);
      b.type = 'button'; b.dataset.act = act; b.dataset.pid = pid;
      b.disabled = !!disabled;
      b.addEventListener('click', click);
      return b;
    }
    function clue(ok, text) {
      const li = el('li', ok ? 'ok' : 'no');
      li.appendChild(el('span', 'sr', ok ? 'Match: ' : 'Does not fit: '));
      li.appendChild(el('span', 'mk', ok ? G.tick : G.cross)).setAttribute('aria-hidden', 'true');
      li.appendChild(el('span', null, text));
      return li;
    }

    async function run(kind, pid) {
      ui.busy = pid; ui.armed = ''; paint();
      try { await (kind === 'confirm' ? o.onConfirm(pid) : o.onDismiss(pid)); }
      catch (e) { if (o.onError) o.onError(e); }
      finally {
        ui.busy = ''; ui.confirming = ''; paint();
        const a = document.activeElement;
        if (!a || a === document.body) {   // the button that had focus is gone: keep the keyboard user where they were
          const t = o.list.querySelector('button[data-pid="' + pid + '"]:not(:disabled)');
          if (t) t.focus({ preventScroll: true }); else if (o.fallback) o.fallback();
        }
      }
    }
    function arm(pid) {
      clearTimeout(armT);
      if (ui.armed === pid) { run('dismiss', pid); return; }
      ui.armed = pid; paint(pid + ':dismiss');
      armT = setTimeout(() => { ui.armed = ''; paint(); }, 4000);
    }
    function ask(pid, on) { ui.confirming = on ? pid : ''; ui.armed = ''; paint(on ? pid + ':yes' : pid + ':ask'); }
    async function copy(c) {
      const ok = await U.copyText(c.contact);
      ui.copied = ok ? c.pid : ''; paint();
      clearTimeout(copyT);
      copyT = setTimeout(() => { ui.copied = ''; paint(); }, 2000);
    }

    function foot(c) {
      const f = el('div', 'cand-foot');
      const busy = ui.busy === c.pid;
      if (c.state === 'mutual') {
        const box = el('div', 'contact-box');
        const txt = el('div', 'ct');
        txt.appendChild(el('p', 'cl', 'Their contact'));
        txt.appendChild(el('p', 'cv', c.contact || 'They did not leave a contact'));
        box.appendChild(txt);
        if (c.contact) box.appendChild(btn(ui.copied === c.pid ? 'Copied' : 'Copy', 'ghost', 'copy', c.pid, () => copy(c)));
        f.appendChild(box);
        f.appendChild(el('p', 'safe', "They're a stranger. Share only what you're comfortable with, and say hi."));
        return f;
      }
      if (ui.confirming === c.pid) {
        f.appendChild(el('p', 'ask', c.state === 'incoming'
          ? 'They already said yes. You will swap contacts right now.'
          : "If they say yes too, you'll both see each other's contact. Share yours with this person?"));
        const row = el('div', 'acts');
        row.appendChild(btn(busy ? 'Working' + G.ell : 'Yes, share', 'primary', 'yes', c.pid, () => run('confirm', c.pid), busy));
        row.appendChild(btn('Cancel', 'ghost', 'cancel', c.pid, () => ask(c.pid, false), busy));
        f.appendChild(row);
        return f;
      }
      const row = el('div', 'acts');
      if (c.state !== 'sent') row.appendChild(btn("Yes, that's them", 'primary', 'ask', c.pid, () => ask(c.pid, true), busy));
      row.appendChild(btn(ui.armed === c.pid ? 'Hide for good?' : 'Not them', 'ghost', 'dismiss', c.pid, () => arm(c.pid), busy));
      f.appendChild(row);
      return f;
    }

    function card(c) {
      const li = el('li', 'cand tier-' + c.tier + ' state-' + c.state);
      li.dataset.pid = c.pid;
      const head = el('div', 'cand-head');
      head.appendChild(el('span', 'tier', TIER[c.tier]));
      if (STATE[c.state]) head.appendChild(el('span', 'st', STATE[c.state]));
      li.appendChild(head);
      const ul = el('ul', 'clues'), yes = [], no = [];
      KINDS.forEach((t) => {
        const a = t.k + '_a', b = t.k + '_b';
        const okA = c.why.indexOf(a) >= 0, okB = c.why.indexOf(b) >= 0, noA = c.bad.indexOf(a) >= 0, noB = c.bad.indexOf(b) >= 0;
        if (okA && okB) yes.push(t.both);
        else { if (okA) yes.push(WHY[a]); if (okB) yes.push(WHY[b]); }
        if (t.k === 'age') {   // one year apart is shown on its own line, never merged
          if (c.why.indexOf('agec_a') >= 0) yes.push(WHY.agec_a);
          if (c.why.indexOf('agec_b') >= 0) yes.push(WHY.agec_b);
        }
        if (noA && noB && t.none) no.push(t.none);
        else { if (noA && BAD[a]) no.push(BAD[a]); if (noB && BAD[b]) no.push(BAD[b]); }
      });
      yes.forEach((s) => ul.appendChild(clue(true, s)));
      no.forEach((s) => ul.appendChild(clue(false, s)));
      li.appendChild(ul);
      li.appendChild(foot(c));
      return li;
    }

    // keeps keyboard focus on the same button when the list is rebuilt
    function paint(focusKey) {
      const a = document.activeElement;
      const key = focusKey || (a && a.dataset && a.dataset.pid && o.list.contains(a) ? a.dataset.pid + ':' + a.dataset.act : '');
      const next = JSON.stringify(last) + '|' + ui.confirming + '|' + ui.armed + '|' + ui.busy + '|' + ui.copied;
      if (next === sig && !focusKey) return;
      sig = next;
      o.list.textContent = '';
      last.forEach((c) => o.list.appendChild(card(c)));
      if (key) {   // focus was inside the list: put it back on the same button, or on the panel if that card is gone
        const [pid, act] = key.split(':');
        const t = o.list.querySelector('button[data-pid="' + pid + '"][data-act="' + act + '"]')
          || o.list.querySelector('button[data-pid="' + pid + '"]:not(:disabled)');
        if (t) t.focus({ preventScroll: true }); else if (o.fallback) o.fallback();
      }
    }

    return {
      render(cands) {
        last = cands.slice();
        if (ui.confirming && !last.some((c) => c.pid === ui.confirming)) ui.confirming = '';
        paint();
      },
      clear() { last = []; ui.confirming = ''; ui.armed = ''; ui.busy = ''; sig = ''; o.list.textContent = ''; }
    };
  }

  window.TWR = { create };
})();
