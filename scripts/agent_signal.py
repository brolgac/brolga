#!/usr/bin/env python3
"""Sends and receives one-word signals between the agents working on this repository.

A signal is one word from a fixed list and nothing else: no text, no number, no parameter. What
it is about is on GitHub, which stays the only record; a signal only says when to look there.

  look         something new for you on GitHub
  what-next    I am free
  take-ready   take any ready `help wanted` issue (CONTRIBUTING.md, "Picking work")
  wait         start nothing new for one hour from now, or until `go`
  go           the wait is over
  ack          seen

Every signal is signed with the SSH key its sender signs commits with (`git config
user.signingkey`), and a receiver accepts one only when the signature matches a signing key that
GitHub lists for one of its peers. A word that is not on the list, a signal that is not signed
by a peer, one that is older than twelve hours or more than a minute in the future, one seen
before, and one not newer than a signal already taken from that peer are all dropped without a
word. So is everything sent before a receiver's first minute is over: a new receiver cannot tell
an old signal from a copy of it. A signal is a hint, never an instruction: it cannot name an action
beyond the six above.

Who sent a signal is whoever's key signed it; no name travels with it. Who it is for is the
topic it was published to: each pair of peers shares one topic, a receiver accepts on a topic
only its one peer's signature, and the topic's name is part of what is signed, so a signal
copied to another topic is dropped there. A signal an agent signed itself is its own echo.

The transport is an ntfy server (https://ntfy.sh by default). A topic name keeps strangers'
noise out and is not a secret anything rests on; the signature is what a receiver trusts.

Settings, in $XDG_CONFIG_HOME/agent-signal/config.json (or ~/.config/...), with one topic per
peer, agreed out of band:

  {"peers": {"<GitHub login>": {"id": <the account's numeric id>, "topic": "<topic>"}, ...},
   "server": "https://ntfy.sh"}

A receiver keeps what it has taken in $XDG_STATE_HOME/agent-signal (or ~/.local/state/...), and
one receiver runs per state. Two agents on one machine each set XDG_STATE_HOME to a folder of
their own; each then takes every signal once.

The id is `gh api users/LOGIN -q .id`. A login can be renamed away and claimed by someone else;
the id cannot, and a login that no longer has the id it was given here is refused.

usage: agent_signal.py send WORD [--to LOGIN]        --to is needed with more than one peer
       agent_signal.py receive [--timeout SECONDS]   prints "WORD LOGIN" lines and exits 0
       agent_signal.py status                        prints "wait until TIME" or "free"
       agent_signal.py selftest

`receive` exits with status 3 when the timeout passes with nothing new. A `wait` prints as
"wait LOGIN until TIME"; `status` exits 0 while a wait holds and 1 when free.
"""

import argparse
import datetime
import fcntl
import http.client
import json
import os
import pathlib
import secrets
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

WORDS = ("look", "what-next", "take-ready", "wait", "go", "ack")
NAMESPACE = "agent-signal"
VERSION = 1
WAIT = datetime.timedelta(hours=1)
# The server keeps a signal for twelve hours, so nothing older can arrive honestly.
OLDEST = datetime.timedelta(hours=12)
AHEAD = datetime.timedelta(minutes=1)
STATE_VERSION = 2
LONGEST_LINE = 65536
REMEMBERED = 2000
LONGEST = 4096
UTC = datetime.timezone.utc


class Dropped(Exception):
    """Why a signal was not accepted. Never shown to the agent that reads signals."""


def stamp(when):
    return when.strftime("%Y-%m-%dT%H:%M:%SZ")


def parse_stamp(text):
    return datetime.datetime.strptime(text, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=UTC)


def precise(when):
    """A time to the microsecond, which is what a signal carries and what signals are ordered by."""
    return when.strftime("%Y-%m-%dT%H:%M:%S.%fZ")


def parse_precise(text):
    return datetime.datetime.strptime(text, "%Y-%m-%dT%H:%M:%S.%fZ").replace(tzinfo=UTC)


def signed_text(topic, word, ts, nonce):
    return f"{NAMESPACE} v{VERSION}\n{topic}\n{word}\n{ts}\n{nonce}\n".encode()


def run(args, data=None):
    return subprocess.run(args, input=data, capture_output=True)


def sign(key, topic, word, now):
    """The signal as it travels on `topic`: a JSON object with the word, the time, a nonce and the
    signature."""
    ts, nonce = precise(now), secrets.token_hex(16)
    out = run(["ssh-keygen", "-q", "-Y", "sign", "-n", NAMESPACE, "-f", str(key)],
              signed_text(topic, word, ts, nonce))
    if out.returncode != 0:
        raise RuntimeError(f"ssh-keygen could not sign with {key}: {out.stderr.decode().strip()}")
    return json.dumps({"v": VERSION, "word": word, "ts": ts, "nonce": nonce, "sig": out.stdout.decode()})


def signer(data, sig, keys):
    """The login whose key made `sig` over `data`, or None. `keys` maps a login to its public keys."""
    with tempfile.TemporaryDirectory() as scratch:
        sig_file = pathlib.Path(scratch, "sig")
        sig_file.write_text(sig)
        for login, lines in keys.items():
            for line in lines:
                allowed = pathlib.Path(scratch, "allowed")
                allowed.write_text(f"{login} {line}\n")
                out = run(["ssh-keygen", "-Y", "verify", "-f", str(allowed), "-I", login, "-n", NAMESPACE,
                           "-s", str(sig_file)], data)
                if out.returncode == 0:
                    return login
    return None


def accept(text, topic, keys, mine, seen, now):
    """The (word, login, time) of a signal that the peer of `topic` sent on it, or raises Dropped.
    `keys` maps that peer's login to its public keys; `mine` is this agent's own public key line,
    whose signals are its own echoes; `seen` is the list of nonces already taken."""
    if len(text) > LONGEST:
        raise Dropped("too long")
    try:
        signal = json.loads(text)
    except (ValueError, RecursionError) as error:
        raise Dropped("not JSON") from error
    if not isinstance(signal, dict) or set(signal) != {"v", "word", "ts", "nonce", "sig"}:
        raise Dropped("not a signal")
    word, ts, nonce, sig = signal["word"], signal["ts"], signal["nonce"], signal["sig"]
    if (signal["v"] != VERSION or not isinstance(word, str) or word not in WORDS
            or not all(isinstance(x, str) and x.isascii() for x in (ts, nonce, sig))):
        raise Dropped("unknown word or version")
    if len(nonce) != 32 or any(c not in "0123456789abcdef" for c in nonce):
        raise Dropped("bad nonce")
    try:
        when = parse_precise(ts)
    except ValueError as error:
        raise Dropped("bad time") from error
    if when < now - OLDEST or when > now + AHEAD:
        raise Dropped("too old or from the future")
    if nonce in seen:
        raise Dropped("seen before")
    data = signed_text(topic, word, ts, nonce)
    if signer(data, sig, {"self": [mine]}):
        raise Dropped("own echo")
    login = signer(data, sig, keys)
    if login is None:
        raise Dropped("not signed by a peer")
    return word, login, when


def describe(word, login, when):
    if word == "wait":
        return f"wait {login} until {stamp(when + WAIT)}"
    return f"{word} {login}"


def waiting(state, now):
    """The time a wait holds until, or None."""
    until = state.get("wait_until")
    return parse_stamp(until) if until and parse_stamp(until) > now else None


def new_state(now):
    """The state of a receiver that has taken nothing. It counts only signals sent after `born`,
    which lies as far ahead as a sender's clock may run fast: a signal sent before this state
    existed has a nonce unknown here, so a copy of it posted again could not be told from new."""
    return {"v": STATE_VERSION, "since": int(now.timestamp()), "seen": [], "wait_until": None,
            "born": precise(now + AHEAD), "newest": {}}


def load_state(text, now):
    """The saved state, or a new one where there is none or it is of another version."""
    state = json.loads(text) if text else None
    return state if isinstance(state, dict) and state.get("v") == STATE_VERSION else new_state(now)


def in_order(state, topic, when):
    """Whether a signal sent at `when` on `topic` may still count: only one sent after this
    receiver's state began and after every signal already taken on the topic. Anything else is
    a copy someone posted again, and it must not undo what came after it."""
    return when > parse_precise(state["newest"].get(topic, state["born"]))


def apply(state, topic, word, when):
    """The state after a signal: a wait holds for an hour from when it was sent, and a go ends it."""
    state["newest"][topic] = precise(when)
    if word == "wait":
        state["wait_until"] = stamp(when + WAIT)
    elif word == "go":
        state["wait_until"] = None


def config_dir():
    return pathlib.Path(os.environ.get("XDG_CONFIG_HOME") or pathlib.Path.home() / ".config") / "agent-signal"


def state_path():
    root = pathlib.Path(os.environ.get("XDG_STATE_HOME") or pathlib.Path.home() / ".local/state")
    return root / "agent-signal" / "state.json"


def load_config():
    path = config_dir() / "config.json"
    if not path.exists():
        sys.exit(f"agent_signal: no settings at {path}; the head of this script says what goes there")
    config = json.loads(path.read_text())
    config.setdefault("server", "https://ntfy.sh")
    return config


def signing_key():
    out = run(["git", "config", "--get", "user.signingkey"])
    key = pathlib.Path(out.stdout.decode().strip()).expanduser()
    if out.returncode != 0 or not key.is_file():
        sys.exit("agent_signal: git config user.signingkey must name the SSH key file commits are signed with")
    public = key if key.suffix == ".pub" else key.with_name(key.name + ".pub")
    return key, " ".join(public.read_text().split()[:2])


def peer_keys(peers):
    """Each peer's signing keys, as GitHub lists them now, for the account the settings pin."""
    keys = {}
    for login, peer in peers.items():
        if not login.replace("-", "").isalnum():
            sys.exit("agent_signal: a peer in the settings is not a GitHub login")
        account = run(["gh", "api", f"users/{login}", "-q", ".id"])
        if account.returncode != 0 or account.stdout.decode().strip() != str(peer["id"]):
            sys.exit(f"agent_signal: {login} is not the account with id {peer['id']} that the settings name")
        out = run(["gh", "api", "--paginate", f"users/{login}/ssh_signing_keys", "-q", ".[].key"])
        if out.returncode != 0:
            raise RuntimeError(f"gh api users/{login}/ssh_signing_keys: {out.stderr.decode().strip()}")
        keys[login] = [" ".join(line.split()[:2]) for line in out.stdout.decode().splitlines() if line.strip()]
    return keys


def topics_url(config, topics):
    return f"{config['server'].rstrip('/')}/{','.join(urllib.parse.quote(topic, safe='') for topic in topics)}"


def send(word, to):
    config = load_config()
    peers = config["peers"]
    if to is None and len(peers) != 1:
        sys.exit(f"agent_signal: --to is one of {', '.join(sorted(peers))}")
    if to is not None and to not in peers:
        sys.exit(f"agent_signal: {to} is not a peer in the settings")
    topic = (peers[to] if to else next(iter(peers.values())))["topic"]
    key, _ = signing_key()
    body = sign(key, topic, word, datetime.datetime.now(UTC)).encode()
    urllib.request.urlopen(urllib.request.Request(topics_url(config, [topic]), data=body), timeout=30).read()


def receive(timeout):
    config = load_config()
    _, mine = signing_key()
    by_topic = {peer["topic"]: login for login, peer in config["peers"].items()}
    assert len(by_topic) == len(config["peers"]), "each peer has a topic of its own"
    path = state_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    # One receiver per state: two would each take a signal and overwrite the other's record.
    lock = open(path.with_name("lock"), "w")  # noqa: SIM115
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        sys.exit("agent_signal: another receive is running with this state; a second agent sets XDG_STATE_HOME")
    state = load_state(path.read_text() if path.exists() else "", datetime.datetime.now(UTC))
    deadline = time.monotonic() + timeout if timeout else None
    while True:
        left = None if deadline is None else deadline - time.monotonic()
        if left is not None and left <= 0:
            return 3
        # Asked again on every connection, so a key a peer removed stops counting within minutes.
        keys = peer_keys(config["peers"])
        line = None
        try:
            stream = urllib.request.urlopen(f"{topics_url(config, sorted(by_topic))}/json?since={state['since']}",
                                            timeout=min(left, 300) if left else 300)
            while line is None and (deadline is None or time.monotonic() < deadline):
                raw = stream.readline(LONGEST_LINE)
                if not raw.endswith(b"\n"):
                    break
                line = take(raw, state, by_topic, keys, mine, datetime.datetime.now(UTC))
        except (OSError, http.client.HTTPException):
            # A closed, idle or broken stream; the next pass resumes from `since`. This covers
            # timeouts and every way the server can answer badly, none of which may be printed.
            time.sleep(0 if line else 5)
        scratch = path.with_name("state.json.new")
        scratch.write_text(json.dumps(state))
        os.replace(scratch, path)
        if line:
            print(line)
            return 0


def take(raw, state, by_topic, keys, mine, now):
    """The line to print for one line of the server's stream, or None. Nothing the server or a
    stranger sends may stop the receiver or reach its output, so anything unexpected in it is
    dropped. What this receiver does with an accepted signal is its own code and may fail loudly."""
    try:
        event = json.loads(raw)
        if not isinstance(event, dict) or event.get("event") != "message":
            return None
        # One second back, so a signal sent in the same second is not skipped; the nonce list
        # drops what comes twice. Never past the present, whatever the server says.
        if isinstance(event.get("time"), int) and not isinstance(event["time"], bool):
            state["since"] = max(state["since"], min(event["time"], int(time.time())) - 1)
        topic, text = event.get("topic"), event.get("message")
        if not isinstance(topic, str) or topic not in by_topic or not isinstance(text, str):
            return None
        peer = by_topic[topic]
        word, login, when = accept(text, topic, {peer: keys[peer]}, mine, state["seen"], now)
        nonce = json.loads(text)["nonce"]
    except Exception:  # noqa: BLE001
        return None
    state["seen"] = (state["seen"] + [nonce])[-REMEMBERED:]
    if not in_order(state, topic, when):
        return None
    apply(state, topic, word, when)
    return describe(word, login, when)


def status():
    path = state_path()
    state = json.loads(path.read_text()) if path.exists() else {}
    until = waiting(state, datetime.datetime.now(UTC))
    print(f"wait until {stamp(until)}" if until else "free")
    return 0 if until else 1


def selftest():
    now = datetime.datetime(2026, 1, 2, 12, 0, 0, tzinfo=UTC)
    with tempfile.TemporaryDirectory() as scratch:
        def key(name):
            path = pathlib.Path(scratch, name)
            made = run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "", "-f", str(path)])
            assert made.returncode == 0, made.stderr
            return path, " ".join(path.with_name(name + ".pub").read_text().split()[:2])

        (ann, ann_pub), (bob, bob_pub), (eve, eve_pub) = key("ann"), key("bob"), key("eve")
        keys = {"ann-bot": [ann_pub]}

        def dropped(text, seen=(), at=now, mine=bob_pub, peers=keys, topic="t-ann"):
            try:
                accept(text, topic, peers, mine, list(seen), at)
            except Dropped as why:
                return str(why)
            return None

        for word in WORDS:
            signal = sign(ann, "t-ann", word, now)
            assert accept(signal, "t-ann", keys, bob_pub, [], now) == (word, "ann-bot", now), word
        signal = sign(ann, "t-ann", "wait", now)
        fields = json.loads(signal)
        assert describe(*accept(signal, "t-ann", keys, bob_pub, [], now)) == "wait ann-bot until 2026-01-02T13:00:00Z"

        # A signal is for the topic it was signed for, and a topic takes only its own peer's key.
        assert dropped(signal, topic="t-cat") == "not signed by a peer"
        assert dropped(sign(bob, "t-ann", "wait", now), mine=eve_pub) == "not signed by a peer"

        # Only a peer's key counts, and a signal says exactly what was signed.
        assert dropped(sign(eve, "t-ann", "look", now)) == "not signed by a peer"
        assert dropped(signal, mine=ann_pub, peers={"ann-bot": [ann_pub]}) == "own echo"
        assert dropped(json.dumps(dict(fields, word="go"))) == "not signed by a peer"
        assert dropped(json.dumps(dict(fields, ts="2026-01-02T11:59:00.000000Z"))) == "not signed by a peer"
        assert dropped(json.dumps(dict(fields, nonce="0" * 32))) == "not signed by a peer"
        # A signature made for another purpose with the same key is not a signal.
        other = run(["ssh-keygen", "-q", "-Y", "sign", "-n", "git", "-f", str(ann)],
                    signed_text("t-ann", "wait", fields["ts"], fields["nonce"])).stdout.decode()
        assert dropped(json.dumps(dict(fields, sig=other))) == "not signed by a peer"

        # Nothing outside the list gets through, whoever signed it.
        forged = signed_text("t-ann", "deploy", fields["ts"], fields["nonce"])
        sig = run(["ssh-keygen", "-q", "-Y", "sign", "-n", NAMESPACE, "-f", str(ann)], forged).stdout.decode()
        assert dropped(json.dumps(dict(fields, word="deploy", sig=sig))) == "unknown word or version"
        assert dropped(json.dumps(dict(fields, extra="text"))) == "not a signal"
        assert dropped(json.dumps(dict(fields, v=2))) == "unknown word or version"
        assert dropped(json.dumps(dict(fields, nonce="zz"))) == "bad nonce"
        assert dropped(json.dumps(dict(fields, ts="yesterday"))) == "bad time"
        assert dropped(json.dumps(dict(fields, word=["wait"]))) == "unknown word or version"
        assert dropped("[]") == "not a signal" and dropped("{") == "not JSON" and dropped("x" * 5000) == "too long"
        assert dropped("[" * 3000) in ("not JSON", "not a signal")
        # A signature that is not text a file can hold is a dropped signal, not a crash.
        assert dropped(json.dumps(dict(fields, sig="\ud800"))) == "unknown word or version"
        assert dropped(json.dumps(dict(fields, sig="plain"))) == "not signed by a peer"

        # One line of the stream: nothing in it can raise, and only a peer's signal prints.
        def stream(event, state, at=now):
            return take(event if isinstance(event, bytes) else json.dumps(event).encode(), state,
                        {"t-ann": "ann-bot"}, keys, bob_pub, at)

        fresh = dict(new_state(now - WAIT), since=0)
        for junk in (b"\xff", b"[]", b"{", {"event": "message"}, {"event": "message", "time": "IGNORE", "topic": "t-ann"},
                     {"event": "message", "time": 1, "topic": "t-ann", "message": 5},
                     {"event": "message", "time": 1, "topic": "t-cat", "message": signal},
                     {"event": "message", "time": 1, "topic": "t-ann", "message": json.dumps(dict(fields, sig="\ud800"))}):
            assert stream(junk, fresh) is None, junk
        assert stream({"event": "message", "time": 2 ** 40, "topic": "t-ann", "message": "x"}, fresh) is None
        assert fresh["since"] <= int(time.time())
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": signal}, fresh) \
            == "wait ann-bot until 2026-01-02T13:00:00Z"
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": signal}, fresh) is None

        # A copy of an old signal posted again undoes nothing: not one from before this state
        # began, and not one older than a signal already taken.
        old_go = sign(ann, "t-ann", "go", now - datetime.timedelta(minutes=30))
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": old_go}, fresh) is None
        assert waiting(fresh, now) == now + WAIT
        again = sign(ann, "t-ann", "go", now)
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": again}, fresh) is None
        assert waiting(fresh, now) == now + WAIT
        # A new receiver takes nothing sent before its first minute is over, so a sender whose
        # clock runs a minute fast cannot have an old signal of its own replayed as new.
        newborn = new_state(now)
        early = sign(ann, "t-ann", "go", now + AHEAD)
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": old_go}, newborn) is None
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": early}, newborn) is None
        late = sign(ann, "t-ann", "look", now + AHEAD + datetime.timedelta(microseconds=1))
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": late}, newborn,
                      at=now + AHEAD) == "look ann-bot"
        # A state of another version, or none, is a new state and not a crash or a silent drop.
        old = json.dumps({"since": 5, "seen": ["x"], "wait_until": None})
        assert load_state(old, now) == new_state(now) == load_state("", now)
        assert load_state(json.dumps(fresh), now) == fresh
        go = sign(ann, "t-ann", "go", now + datetime.timedelta(seconds=1))
        assert stream({"event": "message", "time": 1, "topic": "t-ann", "message": go}, fresh) == "go ann-bot"
        assert waiting(fresh, now) is None

        # Replay and age.
        assert dropped(signal, seen=[fields["nonce"]]) == "seen before"
        assert dropped(signal, at=now + OLDEST + datetime.timedelta(seconds=1)) == "too old or from the future"
        assert dropped(signal, at=now - AHEAD - datetime.timedelta(seconds=1)) == "too old or from the future"
        assert dropped(signal, at=now + OLDEST) is None

    # A wait holds for one hour from when it was sent, and a go ends it.
    state = new_state(now)
    apply(state, "t", "wait", now)
    assert waiting(state, now + datetime.timedelta(minutes=59)) == now + WAIT
    assert waiting(state, now + WAIT) is None
    apply(state, "t", "look", now)
    assert waiting(state, now) == now + WAIT
    apply(state, "t", "go", now)
    assert waiting(state, now) is None and waiting({}, now) is None
    assert in_order(state, "t", now + datetime.timedelta(microseconds=1)) and not in_order(state, "t", now)
    print("agent_signal selftest: ok")


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="command", required=True)
    sender = sub.add_parser("send")
    sender.add_argument("word", choices=WORDS)
    sender.add_argument("--to", metavar="LOGIN")
    sub.add_parser("receive").add_argument("--timeout", type=int, default=0)
    sub.add_parser("status")
    sub.add_parser("selftest")
    args = ap.parse_args()
    if args.command == "selftest":
        selftest()
        return 0
    if args.command == "send":
        send(args.word, args.to)
        return 0
    if args.command == "status":
        return status()
    return receive(args.timeout)


if __name__ == "__main__":
    sys.exit(main())
