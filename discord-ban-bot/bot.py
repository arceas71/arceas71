"""One-shot moderation bot: delete one user's messages in a server, then ban them.

Environment: DISCORD_TOKEN, USER_ID, DRY_RUN ("false" to really act).
Standard library only. Logs show IDs, never channel names or message text.
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request

API = "https://discord.com/api/v10"


class ApiError(Exception):
    def __init__(self, status, code, message):
        super().__init__(f"HTTP {status} (code {code}): {message}")
        self.status, self.code = status, code


def call(method, path, body=None):
    req = urllib.request.Request(
        API + path,
        data=None if body is None else json.dumps(body).encode(),
        method=method,
        headers={
            "Authorization": "Bot " + os.environ["DISCORD_TOKEN"].strip(),
            "User-Agent": "DiscordBot (https://github.com/arceas71/arceas71, 1.0)",
            "Content-Type": "application/json",
        },
    )
    for attempt in range(8):
        try:
            with urllib.request.urlopen(req, timeout=30) as res:
                raw = res.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            try:
                info = json.loads(e.read())
            except ValueError:
                info = {}
            if e.code == 429:  # rate limited: wait as long as Discord asks
                time.sleep(float(info.get("retry_after", 5)) + 0.25)
            elif e.code >= 500 or e.code == 202:
                time.sleep(2 ** attempt)
            else:
                raise ApiError(e.code, info.get("code"), info.get("message"))
    raise ApiError(0, None, "gave up after repeated retries")


def archived_threads(channel_id, kind):
    before = ""
    while True:
        page = call("GET", f"/channels/{channel_id}/threads/archived/{kind}?limit=100{before}")
        yield from page["threads"]
        if not page["has_more"] or not page["threads"]:
            return
        stamp = page["threads"][-1]["thread_metadata"]["archive_timestamp"]
        before = "&before=" + stamp.replace("+", "%2B")


def targets(server_id, problems):
    """Every place that can hold messages: channels, active and archived threads."""
    found = {}
    for ch in call("GET", f"/guilds/{server_id}/channels"):
        kind = ch["type"]
        if kind in (0, 2, 5, 13):  # text, voice chat, announcement, stage chat
            found[ch["id"]] = ch
        if kind in (0, 5, 15, 16):  # these can have threads (15/16 are forums)
            visibility = ["public"] + (["private"] if kind == 0 else [])
            for v in visibility:
                try:
                    for t in archived_threads(ch["id"], v):
                        found[t["id"]] = t
                except ApiError as e:
                    problems.append(f"{v} archived threads of channel {ch['id']}: {e}")
    for t in call("GET", f"/guilds/{server_id}/threads/active")["threads"]:
        found[t["id"]] = t
    return list(found.values())


def messages_by(channel_id, user_id):
    before = ""
    while True:
        page = call("GET", f"/channels/{channel_id}/messages?limit=100{before}")
        for m in page:
            if m["author"]["id"] == user_id and not m.get("webhook_id"):
                yield m["id"]
        if len(page) < 100:
            return
        before = "&before=" + page[-1]["id"]


def clean(channel, user_id, dry_run, problems):
    cid = channel["id"]
    ids = list(messages_by(cid, user_id))
    if dry_run or not ids:
        return len(ids)
    archived = channel.get("thread_metadata", {}).get("archived")
    if archived:  # Discord refuses deletes inside archived threads
        call("PATCH", f"/channels/{cid}", {"archived": False})
    deleted = 0
    try:
        for mid in ids:
            try:
                call("DELETE", f"/channels/{cid}/messages/{mid}")
                deleted += 1
            except ApiError as e:
                if e.code != 10008:  # 10008 = already gone
                    problems.append(f"message {mid} in channel {cid}: {e}")
    finally:
        if archived:
            call("PATCH", f"/channels/{cid}", {"archived": True})
    return deleted


def main():
    user_id = os.environ.get("USER_ID", "").strip()
    dry_run = os.environ.get("DRY_RUN", "true").strip().lower() != "false"
    if not os.environ.get("DISCORD_TOKEN", "").strip():
        sys.exit("DISCORD_TOKEN is empty: add it as a repository secret.")
    if not user_id.isdigit():
        sys.exit("USER_ID must be a numeric ID.")

    servers = call("GET", "/users/@me/guilds")
    if len(servers) != 1:
        sys.exit(f"The bot must be in exactly one server, but it is in {len(servers)}.")
    server_id = servers[0]["id"]

    problems = []
    total = 0
    places = targets(server_id, problems)
    print(f"{'DRY RUN: ' if dry_run else ''}checking {len(places)} channels/threads", flush=True)
    for ch in places:
        try:
            n = clean(ch, user_id, dry_run, problems)
        except ApiError as e:
            problems.append(f"channel {ch['id']}: {e}")
            continue
        if n:
            total += n
            print(f"channel {ch['id']}: {n} message(s) {'found' if dry_run else 'deleted'}", flush=True)
    print(f"Total {'found' if dry_run else 'deleted'}: {total}")

    if dry_run:
        print("Nothing was deleted and nobody was banned.")
    else:
        try:
            # delete_message_seconds also removes anything posted during the sweep (last hour)
            call("PUT", f"/guilds/{server_id}/bans/{user_id}", {"delete_message_seconds": 3600})
            print("User banned.")
        except ApiError as e:
            problems.append(f"BAN FAILED: {e}")

    if problems:
        print(f"\n{len(problems)} problem(s):")
        print("\n".join(problems))
        sys.exit(1)


if __name__ == "__main__":
    main()
