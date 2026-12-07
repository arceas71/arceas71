# Tests

Everything runs offline against mocks:

- `gas_server.js` runs the **real** `apps-script/Code.gs` inside Node with fake Sheet, Cache, Lock and Properties
  services (including Apps Script's signed-byte digests, the 100 KB cache limit and a controllable clock) and serves it over HTTP.
- The browser tests drive the **real page** in headless Chromium. Calls to the Apps Script URL are forwarded to that mock
  server, and Apple's search (a JSONP script) and the album art are answered by the test itself.
- `common.py` holds the shared helpers: servers, routes, seeding other people through the API, small page helpers.

Needs Node 18+, Python 3.9+ and `pip install playwright` then `playwright install chromium`
(or set `CHROME_PATH` to an existing Chrome).

    python3 tests/test_backend.py     # API: validation, ownership, matching (one-way and two-way), confirm flow, limits, expiry, moderation
    python3 tests/test_site.py        # one person's whole journey: form, song pickers, matches, confirm, polling, reload, remove
    python3 tests/test_site_edge.py   # hostile server data, bad storage, outages, setup mistakes, song search isolation, framing
    python3 tests/test_site_view.py   # phone and desktop layouts, keyboard, accessibility, contrast, reduced motion, screenshots

Each prints `PASS` / `FAIL` lines and ends with `ALL PASSED` (exit code 0) or the list of failures.
Screenshots land in a temp folder, or `TWINS_OUT=/some/dir`. Ports 8797 and 8798 (backend) and 8801 (site) must be free.

Not covered: the real Apps Script runtime, the real iTunes API, browsers other than Chromium, load.
