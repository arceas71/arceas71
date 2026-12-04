# Spotify Twins

Add your top songs (like your Wrapped top 5) and see everyone who has the same ones, closest match first.
Static page on GitHub Pages, data in a Google Sheet through a small Apps Script. No accounts, no cookies, no trackers.

> **This page is vibe coded.** It was built fast with AI and tested with mocks, not by a security professional.
> Real devs: issues and pull requests are very welcome. See "Help wanted" below.

## Files

| File | What it does |
| --- | --- |
| `index.html`, `style.css`, `app.js` | The page. No dependencies. |
| `config.js` | The only file you edit: paste your Apps Script URL here. |
| `apps-script/Code.gs` | The backend (paste into the Sheet's Apps Script editor). |
| `apps-script/appsscript.json` | Manifest: limits the script to this one spreadsheet. |
| `tests/` | Mocks of Apps Script and iTunes plus the test suites (see `tests/README.md`). |

## Setup (about 5 minutes)

1. Make a new Google Sheet (sheets.new). Name it anything.
2. **Extensions > Apps Script**. Delete the sample code and paste in `apps-script/Code.gs`.
3. Gear icon (Project Settings) > tick **Show "appsscript.json" manifest file in editor**. Open `appsscript.json` and paste in `apps-script/appsscript.json`.
4. Pick the function `setup` in the toolbar and press **Run**. Allow access (it is your own script; "Advanced > Go to project" is expected).
5. **Deploy > New deployment > Web app**. Execute as **Me**, who has access **Anyone**. Deploy, then copy the URL that ends in `/exec`.
6. Paste it into `config.js` (`API_URL`), commit, done.

After changing `Code.gs` later: **Deploy > Manage deployments > edit > New version** (the URL stays the same).

## How the matching works

- You add up to 5 songs in order. Songs come from Apple's iTunes Search API (no key needed).
- Each song becomes a hash of its normalised title and first artist, so "Song (Remastered)" and "Song" match.
- The server returns people who share songs with you. Match % = shared songs, with a bonus when the ranks are close. A tick means the same rank.
- The page refreshes every 15 s while the tab is visible, for about 10 minutes, then waits for a tap (this keeps within Apps Script quotas).

## Security design

- **Strict CSP** (`script-src 'self'`, no inline script or style, `connect-src` limited to iTunes and Google Apps Script, `form-action 'none'`). No third-party scripts at all.
- **No `innerHTML`.** Everything from the network or storage is rendered with `textContent`. Server responses are re-validated in the browser before display.
- **Secrets stay private.** Your browser makes a random 256-bit secret. The server stores only its SHA-256, never returns it, and uses it to decide who may update or delete an entry. Nobody else can edit or remove your entry.
- **Minimal data.** Only name, country, ranked song hashes and a timestamp. No song titles, no IPs, no emails. Entries expire after 90 days.
- **Server-side validation of everything:** body size, key formats, name rules (no links, `@`, control or bidi characters, leading formula characters), country allow-list, 1-5 unique songs.
- **Abuse limits:** 5 s cooldown per entry, 30 saves per minute overall, 20,000 row cap, a pause switch, and a hide column.
- **Sheet safety:** text-formatted columns and prefixed ids, so nothing is ever read as a formula or number. The script is limited to this one spreadsheet (`spreadsheets.currentonly`).
- **Anti-framing:** the page refuses to run inside an iframe.
- `Referrer-Policy: no-referrer`, links open with `noopener noreferrer`, Spotify profile links are built only from a strict `[A-Za-z0-9._-]` username.

## Running it as the owner

- **Hide someone:** type `x` in column H of the `twins` tab (or delete the row). It disappears within 2 minutes (cache).
- **Emergency stop for new entries:** run `pauseSignups` in the Apps Script editor. `resumeSignups` turns it back on. Lookups keep working.
- **Clean up old rows:** add a daily trigger for `purgeExpired` (Triggers > Add trigger).
- **Someone lost their device:** their entry expires on its own, or delete the row.

## Known limits (please read)

- Apps Script cannot see IP addresses, so there is **no per-person rate limit**. A determined spammer can fill the global limits and annoy real users. Bad rows can be hidden by hand.
- The Apps Script URL is public by design and cannot be restricted to this website. Anyone can call it.
- Names are **not verified**. Anyone can type any name, including someone else's Spotify username.
- Everything you enter is public. Anyone can look up who has a given song.
- Apps Script has daily quotas. A very popular page will hit them.
- Tested only against mocks of Apps Script and iTunes (`tests/`), in headless Chromium. It has not been run against the live services or load tested, so expect a small surprise or two on the first real deployment.

## Help wanted

- A bot check (e.g. Cloudflare Turnstile, verified in the script) and per-IP limits through a small proxy.
- A real security review of `Code.gs` and `app.js`.
- Accessibility pass with real screen readers, and translations.
- Running the tests in CI, and testing against the live Apps Script and iTunes.
- Moving off Apps Script to something with real-time updates.

Not affiliated with Spotify. Song search by Apple's iTunes Search API.
