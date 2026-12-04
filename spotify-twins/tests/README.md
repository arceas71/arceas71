# Tests

Everything runs offline against mocks: `gas_server.js` executes the real `apps-script/Code.gs` inside Node
with fake Sheet, Cache, Lock and Properties services (including Apps Script's signed-byte digests and the
100 KB cache limit), and the site test drives the real page in headless Chromium with iTunes and the
Apps Script URL intercepted.

Needs: Node 18+, Python 3.9+, and `pip install playwright` then `playwright install chromium`
(or set `CHROME_PATH` to an existing Chrome).

    python3 tests/test_backend.py   # API: validation, ownership, rate limits, caching, expiry, moderation
    python3 tests/test_site.py      # UI: CSP, keyboard, a11y, matching, hostile server data, screenshots

Screenshots land in a temp folder (or `TWINS_OUT=/some/dir`). Ports 8797 and 8801 must be free.

Not covered: the real Apps Script runtime, the real iTunes API, real browsers other than Chromium, load.
