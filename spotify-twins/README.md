# Audio Twin Finder

Spotify Wrapped pairs you with an **Audio Twin**, a stranger in another country, and then gives you no way to say hi.
This page fixes that. You type what your card says about your twin, add the same facts about yourself, and if your
twin is here too, you match. You swap contacts only when **both** of you say yes.

> **This page is vibe coded.** It was built fast with AI, so it probably has bugs and holes.
> Real devs, please help: issues and pull requests are very welcome (see [Help wanted](#help-wanted)).

Static page on GitHub Pages, data in a private Google Sheet behind a small Apps Script. No accounts, no cookies, no trackers.
Unofficial: not affiliated with or endorsed by Spotify.

## How it works

Spotify's card tells you things about your twin: their **city** (the nearest one), **age**, **star sign**, and a **gift song**
from their top songs. It also shows when they listen and when they joined, which this page does not use.

- You enter your twin's details (step 1) and your own (step 2).
- **Twins are not always mutual.** Spotify has said a twin is picked for each listener on their own, so your twin may have a
  different twin. So you do not both have to enter each other. Two entries match when **either** person's card describes the other:
  the card's country is the other person's country, then the page counts clues (city, age, star sign, and the gift song being one
  of the other person's top songs). If both cards fit each other, that is just extra proof.
- A match needs a city or a song, or age and star sign together. Age and star sign that clearly disagree remove a match.
  Matches are shown as **Strong**, **Good** or **Possible**, with a tick for every clue that fits and a cross for a clue that does not.
  Nobody's raw details are ever shown.
- Press **Yes, that's them**. If they press it too, both of you see each other's contact (an Instagram or Discord handle, say).
  **Not them** hides that person for good, on both sides.

Cities are compared loosely (accents, `Bengaluru`/`Bangalore`, `Osaka`/`Osaka-shi`, small typos), and a city that does not
match is only a soft miss, because the card shows the nearest city and small towns differ. Ages one year apart count as close.
Adding age, star sign and your top songs makes false matches much less likely.

## Files

| File | What it is |
|---|---|
| `index.html`, `style.css` | The page (strict CSP, no inline script or style). |
| `util.js`, `api.js`, `songs.js`, `results.js`, `app.js` | Plain scripts, no build step, no dependencies. `api.js` is the only file that talks to the backend. |
| `search-frame.html`, `search-frame.js` | Hidden sandboxed helper for song search (see Security). |
| `config.js` | The one thing you edit: your Apps Script URL. |
| `apps-script/Code.gs`, `appsscript.json` | The backend. Paste into a Google Sheet's Apps Script project. |
| `tests/` | Mocks of Apps Script and iTunes plus the test suites (see `tests/README.md`). |

## Setup (about 5 minutes)

1. **Make the Sheet.** Create a new Google Sheet. Open **Extensions > Apps Script**.
2. **Paste the backend.** Replace the contents of `Code.gs` with `apps-script/Code.gs`. In **Project Settings** tick
   *Show "appsscript.json" manifest file*, then replace that file with `apps-script/appsscript.json`.
   It asks for one permission only: this spreadsheet (`spreadsheets.currentonly`).
3. **Create the tab.** Choose the function `setup` and press Run. Approve the permission. A tab called `twins` appears.
4. **Deploy.** **Deploy > New deployment > Web app**. *Execute as:* **Me**. *Who has access:* **Anyone**. Copy the URL that ends in `/exec`.
5. **Connect the page.** Paste that URL into `config.js`, commit, and push.
6. **Publish.** In the repo's **Settings > Pages**, deploy from the `main` branch. The page is then at
   `https://<you>.github.io/<repo>/spotify-twins/`.

After you change `Code.gs` later, use **Deploy > Manage deployments > Edit > New version** so the URL stays the same.

### Running it

- **Hide a row:** type `x` in column **D** of that row (it drops out of matching immediately).
- **Pause new entries:** run `pauseSignups` in the editor. `resumeSignups` turns them back on.
- **Tidy up:** `purgeExpired` clears entries older than 45 days. Add a daily time trigger for it if you like.
- **Limits** (edit the constants at the top of `Code.gs`): 3000 entries, 45 day lifetime, 5 s between saves per person,
  20 saves a minute for everyone, 40 confirm/not-them taps per person per 6 hours.

## Privacy

- What people type is saved in **your** private Google Sheet. You (the owner) can read it. Nobody else can.
- Other people only ever see *which clues matched*. A contact is shown only after both sides confirm.
- Entries expire after 45 days. **Remove my entry** deletes yours at once.
- The browser keeps a random secret key in local storage. The server stores only its SHA-256, so even the sheet owner
  cannot act as someone. Clearing browser data means losing access to your entry (it just expires).
- Song names are hashed in the browser before they are sent. The sheet holds hashes, not titles.
- Searching for a song sends what you type to **Apple's iTunes Search API**. Nothing else goes to Apple.
- The page is for **18+**. Everyone confirms that before saving.

## Security

Anyone can call the Apps Script URL, so nothing the browser says is trusted.

- **Strict CSP** (meta tag): `default-src 'none'`, `script-src 'self'`, `style-src 'self'`, `connect-src` only Google Apps Script,
  `frame-src 'self'`, `form-action 'none'`, `base-uri 'none'`. No inline script or style, no third-party scripts.
- **No `innerHTML` anywhere.** Everything from the network or from storage is shown with `textContent`.
  Server replies are rebuilt from validated fields (ids, tiers and clue codes come from fixed lists).
- **Song search is isolated.** Apple's documented cross-site method is JSONP (a script that calls a function), which means running
  Apple's JavaScript. It runs in a hidden frame with `sandbox="allow-scripts"` (no `allow-same-origin`): an opaque origin that cannot
  read the page, its storage or its cookies. Only that frame's messages are accepted, and every field is checked again.
- **Server side:** strict validation of every field, control/bidi/zero-width characters and `<` `>` stripped, links refused in
  cities and contacts, leading `=` `+` `-` stripped (no spreadsheet formula injection), text-formatted columns, body size cap,
  row cap, per-person and global rate limits, a lock around writes, a pause switch, entries expire.
- **Secrets:** the 256-bit secret never leaves the browser except to authenticate; only its hash is stored; public ids are a
  separate hash, so a leaked id cannot be used to act as someone.
- **Other:** `Referrer-Policy: no-referrer`, requests sent with `credentials: 'omit'` and no CORS preflight (`text/plain` body),
  a script that refuses to run inside someone else's frame, outbound links use `rel="noopener noreferrer"`.

## Known limits (please read)

- Apps Script cannot see IP addresses, so there is **no per-person rate limit**. A determined spammer can use up the global
  limits and annoy real users. Bad rows can be hidden by hand (column D).
- The Apps Script URL is public by design and cannot be restricted to this website.
- Matching can be probed. Someone who adds fake entries can learn whether anyone with certain details (country, city, age, star sign)
  is listed, one guess at a time, within the rate limits above. Nobody's contact or raw entry is ever returned.
- Nothing is verified. Anyone can type any details or any contact handle. The match is a good guess from what people type,
  not proof. Strangers are strangers: share only what you are comfortable with.
- Matching only works if your twin also uses this page, and Spotify gives no way to tell them. Bigger twin finders exist with far
  more users, so a new page starts empty: share it.
- Because Spotify's twins may not be mutual, a match can be one-way: your card describes them, but their card describes someone else.
- GitHub Pages cannot send HTTP headers, so the CSP is a meta tag (no `frame-ancestors`). A script handles framing instead.
- Apps Script has daily quotas. A very popular page will hit them. The page polls every 30 seconds while open and stops after
  about 20 minutes.
- **Tested only against mocks** of Apps Script and iTunes (`tests/`), in headless Chromium. It has not been run against the live
  services or under load, so expect a small surprise or two on the first real deployment. Song search uses Apple's documented JSONP
  method, but that was not tried live; if it is ever blocked, "Add it by hand" still works.
- The code avoids features newer than Chrome 109 (the last Chrome for Windows 7), but it was only tested in a recent headless Chromium. Other browsers were not tested.

## Tests

```
python3 tests/test_backend.py      # the API: validation, ownership, matching, limits, expiry
python3 tests/test_site.py         # one person's whole journey in the real page
python3 tests/test_site_edge.py    # hostile data, outages, setup mistakes, framing, song search isolation
python3 tests/test_site_view.py    # layouts, accessibility, contrast, reduced motion, screenshots
```

Needs Node 18+, Python 3.9+ and Playwright with Chromium. See `tests/README.md`.

## Help wanted

- A bot check (for example Cloudflare Turnstile verified in the script) and per-IP limits through a small proxy.
- A real security review of `Code.gs`, `app.js`, `songs.js` and the sandboxed search frame.
- Trying it against the live Apps Script and the live iTunes API, and other browsers.
- Using the card's listening time and join date as extra clues (the page does not ask for them, to keep the form short).
- Screen reader testing, translations, and the Audio Twin card wording in other languages.
- Running the tests in CI.
- Moving off Apps Script to something with real-time updates.
