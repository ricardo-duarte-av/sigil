#!/usr/bin/env python3
"""
A tiny Nostr test client for exercising Sigil from the outside: a separate identity that can
publish a profile and DM inbox, send NIP-17 private messages, mention someone, like a note, and
read the private messages sent back to it.

It's an independent implementation (BIP-340, NIP-44 v2, NIP-59, NIP-17) using only `cryptography`
and `websockets`, so a message that round-trips between it and Sigil checks both sides.

The test identity's secret key lives in ~/.config/sigil-test-client/key (never in the repo).

    tools/nostr-test-client.py whoami
    tools/nostr-test-client.py setup "Sigil test bot"         # profile, relay list, DM inbox
    tools/nostr-test-client.py dm npub1... "hello from the CLI"
    tools/nostr-test-client.py inbox                          # read DMs sent to the test identity
    tools/nostr-test-client.py mention npub1... "a note that tags you"
    tools/nostr-test-client.py like note1...|<hex id> npub1...
    tools/nostr-test-client.py selftest                       # offline crypto checks

Add --relay wss://... (repeatable) to choose relays; by default it uses the public starters plus,
for messages, the recipient's own inbox relays (kind 10050, else NIP-65 read relays).
"""

import argparse
import asyncio
import base64
import hashlib
import hmac
import json
import os
import secrets
import sys
import time
from pathlib import Path

from cryptography.hazmat.primitives.ciphers import Cipher, algorithms

import websockets

STARTERS = ["wss://relay.damus.io", "wss://nos.lol", "wss://relay.primal.net"]
INDEXERS = ["wss://purplepag.es", "wss://relay.damus.io", "wss://nos.lol", "wss://relay.primal.net"]
KEY_FILE = Path(os.environ.get("XDG_CONFIG_HOME", Path.home() / ".config")) / "sigil-test-client" / "key"

# ---------------------------------------------------------------- secp256k1 / BIP-340

P = 0xFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F
N = 0xFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141
G = (
    0x79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798,
    0x483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8,
)


def point_add(a, b):
    if a is None:
        return b
    if b is None:
        return a
    if a[0] == b[0] and a[1] != b[1]:
        return None
    if a == b:
        lam = 3 * a[0] * a[0] * pow(2 * a[1], P - 2, P) % P
    else:
        lam = (b[1] - a[1]) * pow(b[0] - a[0], P - 2, P) % P
    x = (lam * lam - a[0] - b[0]) % P
    return x, (lam * (a[0] - x) - a[1]) % P


def point_mul(point, k):
    result = None
    while k:
        if k & 1:
            result = point_add(result, point)
        point = point_add(point, point)
        k >>= 1
    return result


def lift_x(x):
    if x >= P:
        raise ValueError("x out of range")
    y_sq = (pow(x, 3, P) + 7) % P
    y = pow(y_sq, (P + 1) // 4, P)
    if pow(y, 2, P) != y_sq:
        raise ValueError("not on the curve")
    return x, y if y % 2 == 0 else P - y


def tagged_hash(tag, data):
    t = hashlib.sha256(tag.encode()).digest()
    return hashlib.sha256(t + t + data).digest()


def pubkey_of(sec: bytes) -> bytes:
    return point_mul(G, int.from_bytes(sec, "big"))[0].to_bytes(32, "big")


def schnorr_sign(msg: bytes, sec: bytes) -> bytes:
    d0 = int.from_bytes(sec, "big")
    pt = point_mul(G, d0)
    d = d0 if pt[1] % 2 == 0 else N - d0
    t = (d ^ int.from_bytes(tagged_hash("BIP0340/aux", secrets.token_bytes(32)), "big")).to_bytes(32, "big")
    px = pt[0].to_bytes(32, "big")
    k0 = int.from_bytes(tagged_hash("BIP0340/nonce", t + px + msg), "big") % N
    r = point_mul(G, k0)
    k = k0 if r[1] % 2 == 0 else N - k0
    rx = r[0].to_bytes(32, "big")
    e = int.from_bytes(tagged_hash("BIP0340/challenge", rx + px + msg), "big") % N
    return rx + ((k + e * d) % N).to_bytes(32, "big")


def schnorr_verify(msg: bytes, pub: bytes, sig: bytes) -> bool:
    try:
        pt = lift_x(int.from_bytes(pub, "big"))
    except ValueError:
        return False
    r = int.from_bytes(sig[:32], "big")
    s = int.from_bytes(sig[32:], "big")
    if r >= P or s >= N:
        return False
    e = int.from_bytes(tagged_hash("BIP0340/challenge", sig[:32] + pub + msg), "big") % N
    rr = point_add(point_mul(G, s), point_mul(pt, N - e))
    return rr is not None and rr[1] % 2 == 0 and rr[0] == r


# ---------------------------------------------------------------- bech32 (NIP-19)

CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"


def _polymod(values):
    gen = [0x3B6A57B2, 0x26508E6D, 0x1EA119FA, 0x3D4233DD, 0x2A1462B3]
    chk = 1
    for v in values:
        top = chk >> 25
        chk = (chk & 0x1FFFFFF) << 5 ^ v
        for i in range(5):
            chk ^= gen[i] if (top >> i) & 1 else 0
    return chk


def _hrp_expand(hrp):
    return [ord(c) >> 5 for c in hrp] + [0] + [ord(c) & 31 for c in hrp]


def _convert(data, frm, to, pad=True):
    acc = bits = 0
    out = []
    for value in data:
        acc = (acc << frm) | value
        bits += frm
        while bits >= to:
            bits -= to
            out.append((acc >> bits) & ((1 << to) - 1))
    if pad and bits:
        out.append((acc << (to - bits)) & ((1 << to) - 1))
    return out


def bech32_encode(hrp, data: bytes):
    five = _convert(data, 8, 5)
    poly = _polymod(_hrp_expand(hrp) + five + [0] * 6) ^ 1
    return hrp + "1" + "".join(CHARSET[d] for d in five + [(poly >> 5 * (5 - i)) & 31 for i in range(6)])


def bech32_decode(text):
    text = text.lower().removeprefix("nostr:")
    hrp, _, rest = text.rpartition("1")
    data = [CHARSET.index(c) for c in rest]
    if _polymod(_hrp_expand(hrp) + data) != 1:
        raise ValueError("bad bech32 checksum")
    return hrp, bytes(_convert(data[:-6], 5, 8, pad=False))


def tlv_special(data: bytes) -> bytes:
    """The type-0 (special) entry of a TLV (nprofile, nevent)."""
    i = 0
    while i + 2 <= len(data):
        t, length = data[i], data[i + 1]
        if t == 0:
            return data[i + 2 : i + 2 + length]
        i += 2 + length
    raise ValueError("no key in TLV")


def to_hex_key(text: str, kinds=("npub", "nprofile")) -> str:
    text = text.strip()
    if len(text) == 64:
        bytes.fromhex(text)
        return text.lower()
    hrp, data = bech32_decode(text)
    if hrp not in kinds:
        raise ValueError(f"expected {'/'.join(kinds)}, got {hrp}")
    return (data if hrp in ("npub", "note", "nsec") else tlv_special(data)).hex()


# ---------------------------------------------------------------- NIP-44 v2

def conversation_key(sec: bytes, pub_hex: str) -> bytes:
    shared = point_mul(lift_x(int.from_bytes(bytes.fromhex(pub_hex), "big")), int.from_bytes(sec, "big"))
    return hmac.new(b"nip44-v2", shared[0].to_bytes(32, "big"), hashlib.sha256).digest()


def _hkdf_expand(prk, info, length):
    out, block, i = b"", b"", 1
    while len(out) < length:
        block = hmac.new(prk, block + info + bytes([i]), hashlib.sha256).digest()
        out += block
        i += 1
    return out[:length]


def _padded_len(n):
    if n <= 32:
        return 32
    next_power = 1 << (n - 1).bit_length()
    chunk = 32 if next_power <= 256 else next_power // 8
    return chunk * ((n - 1) // chunk + 1)


def _chacha(key, nonce12, data):
    return Cipher(algorithms.ChaCha20(key, b"\0\0\0\0" + nonce12), mode=None).encryptor().update(data)


def nip44_encrypt(plaintext: str, conv: bytes, nonce: bytes = None) -> str:
    nonce = nonce or secrets.token_bytes(32)
    keys = _hkdf_expand(conv, nonce, 76)
    raw = plaintext.encode()
    if not 1 <= len(raw) <= 65535:
        raise ValueError("plaintext length out of range")
    padded = len(raw).to_bytes(2, "big") + raw + b"\0" * (_padded_len(len(raw)) - len(raw))
    ct = _chacha(keys[:32], keys[32:44], padded)
    mac = hmac.new(keys[44:], nonce + ct, hashlib.sha256).digest()
    return base64.b64encode(b"\x02" + nonce + ct + mac).decode()


def nip44_decrypt(payload: str, conv: bytes) -> str:
    data = base64.b64decode(payload)
    if data[0] != 2:
        raise ValueError("unknown NIP-44 version")
    nonce, ct, mac = data[1:33], data[33:-32], data[-32:]
    keys = _hkdf_expand(conv, nonce, 76)
    if not hmac.compare_digest(mac, hmac.new(keys[44:], nonce + ct, hashlib.sha256).digest()):
        raise ValueError("bad MAC")
    padded = _chacha(keys[:32], keys[32:44], ct)
    n = int.from_bytes(padded[:2], "big")
    return padded[2 : 2 + n].decode()


# ---------------------------------------------------------------- events, NIP-59 / NIP-17

def event_id(ev) -> str:
    serial = json.dumps(
        [0, ev["pubkey"], ev["created_at"], ev["kind"], ev["tags"], ev["content"]],
        separators=(",", ":"),
        ensure_ascii=False,
    )
    return hashlib.sha256(serial.encode()).hexdigest()


def sign_event(sec: bytes, kind: int, content: str, tags=(), created_at=None):
    ev = {
        "pubkey": pubkey_of(sec).hex(),
        "created_at": int(created_at if created_at is not None else time.time()),
        "kind": kind,
        "tags": [list(t) for t in tags],
        "content": content,
    }
    ev["id"] = event_id(ev)
    ev["sig"] = schnorr_sign(bytes.fromhex(ev["id"]), sec).hex()
    return ev


def verify_event(ev) -> bool:
    return event_id(ev) == ev["id"] and schnorr_verify(
        bytes.fromhex(ev["id"]), bytes.fromhex(ev["pubkey"]), bytes.fromhex(ev["sig"])
    )


def _backdated():
    return int(time.time()) - secrets.randbelow(2 * 24 * 3600)


def gift_wrap(rumor, sender_sec: bytes, recipient: str):
    seal = sign_event(
        sender_sec, 13, nip44_encrypt(json.dumps(rumor, ensure_ascii=False), conversation_key(sender_sec, recipient)),
        created_at=_backdated(),
    )
    eph = secrets.token_bytes(32)
    return sign_event(
        eph, 1059, nip44_encrypt(json.dumps(seal), conversation_key(eph, recipient)), [["p", recipient]],
        created_at=_backdated(),
    )


def private_message(sender_sec: bytes, recipients, text):
    """A kind-14 rumor wrapped once per recipient and once for the sender."""
    me = pubkey_of(sender_sec).hex()
    rumor = {"pubkey": me, "created_at": int(time.time()), "kind": 14, "tags": [["p", r] for r in recipients],
             "content": text}
    rumor["id"] = event_id(rumor)
    return rumor, {r: gift_wrap(rumor, sender_sec, r) for r in list(recipients) + [me]}


def unwrap(wrap, sec: bytes):
    seal = json.loads(nip44_decrypt(wrap["content"], conversation_key(sec, wrap["pubkey"])))
    if seal.get("kind") != 13 or not verify_event(seal):
        raise ValueError("bad seal")
    rumor = json.loads(nip44_decrypt(seal["content"], conversation_key(sec, seal["pubkey"])))
    if rumor.get("pubkey") != seal["pubkey"]:
        raise ValueError("rumor author isn't the sealer (impersonation)")
    return rumor


# ---------------------------------------------------------------- relays

async def _publish_one(url, ev, sec=None):
    """Sends [ev]; a relay's AUTH challenge is answered (with [sec]) only if it refuses with auth-required."""
    try:
        async with websockets.connect(url, open_timeout=8) as ws:
            await ws.send(json.dumps(["EVENT", ev]))
            challenge, retried = None, False
            while True:
                msg = json.loads(await asyncio.wait_for(ws.recv(), 8))
                if msg[0] == "AUTH":
                    challenge = msg[1]
                elif msg[0] == "OK" and msg[1] == ev["id"]:
                    note = msg[3] if len(msg) > 3 else ""
                    if not msg[2] and note.startswith("auth-required") and sec and challenge and not retried:
                        auth = sign_event(sec, 22242, "", [["relay", url], ["challenge", challenge]])
                        await ws.send(json.dumps(["AUTH", auth]))
                        await ws.send(json.dumps(["EVENT", ev]))
                        retried = True
                        continue
                    return url, msg[2], note
    except Exception as e:  # noqa: BLE001 - report every relay's outcome
        return url, False, str(e)


async def publish(relays, ev, sec=None):
    results = await asyncio.gather(*(_publish_one(u, ev, sec) for u in dict.fromkeys(relays)))
    for url, ok, note in results:
        print(f"  {'✓' if ok else '✗'} {url} {note}")
    return any(ok for _, ok, _ in results)


async def _fetch_one(url, filt, out, sec):
    """REQ [filt] at [url]; with [sec], answers NIP-42 AUTH and retries once if the relay asks."""
    try:
        async with websockets.connect(url, open_timeout=8) as ws:
            await ws.send(json.dumps(["REQ", "q", filt]))
            challenge, retried = None, False
            while True:
                msg = json.loads(await asyncio.wait_for(ws.recv(), 8))
                if msg[0] == "AUTH":
                    challenge = msg[1]
                elif msg[0] == "EVENT":
                    out[msg[2]["id"]] = msg[2]
                elif msg[0] == "EOSE":
                    return
                elif msg[0] == "CLOSED":
                    if sec is None or challenge is None or retried or "auth-required" not in msg[2]:
                        print(f"  {url}: {msg[2]}", file=sys.stderr)
                        return
                    auth = sign_event(sec, 22242, "", [["relay", url], ["challenge", challenge]])
                    await ws.send(json.dumps(["AUTH", auth]))
                    await ws.send(json.dumps(["REQ", "q", filt]))
                    retried = True
    except Exception:  # noqa: BLE001 - a dead relay just contributes nothing
        return


async def fetch(relays, filt, sec=None):
    out = {}
    await asyncio.gather(*(_fetch_one(u, filt, out, sec) for u in dict.fromkeys(relays)))
    return [ev for ev in out.values() if verify_event(ev)]


async def inbox_relays(pubkey):
    """Where to deliver DMs to [pubkey]: its kind-10050 list, else its NIP-65 read relays."""
    lists = await fetch(INDEXERS, {"kinds": [10050, 10002], "authors": [pubkey]})
    newest = {}
    for ev in lists:
        if ev["kind"] not in newest or ev["created_at"] > newest[ev["kind"]]["created_at"]:
            newest[ev["kind"]] = ev
    if 10050 in newest:
        return [t[1] for t in newest[10050]["tags"] if len(t) > 1 and t[0] == "relay"], "inbox (10050)"
    if 10002 in newest:
        relays = [t[1] for t in newest[10002]["tags"] if len(t) > 1 and t[0] == "r" and (len(t) == 2 or t[2] == "read")]
        return relays, "read relays (10002, no 10050)"
    return [], "nothing published"


# ---------------------------------------------------------------- commands

def load_key(create=True) -> bytes:
    if KEY_FILE.exists():
        return bytes.fromhex(KEY_FILE.read_text().strip())
    if not create:
        sys.exit("no test identity yet: run `whoami` first")
    KEY_FILE.parent.mkdir(parents=True, exist_ok=True)
    sec = secrets.token_bytes(32)
    KEY_FILE.write_text(sec.hex())
    KEY_FILE.chmod(0o600)
    return sec


def cmd_whoami(args):
    sec = load_key()
    pub = pubkey_of(sec)
    print("npub:", bech32_encode("npub", pub))
    print("hex: ", pub.hex())
    print("key file:", KEY_FILE)


def cmd_setup(args):
    sec = load_key()
    relays = args.relay or STARTERS
    tags = [["r", r] for r in relays]
    for kind, content, t in (
        (0, json.dumps({"name": args.name, "about": "Test identity for exercising the Sigil Nostr client."}), []),
        (10002, "", tags),
        (10050, "", [["relay", r] for r in relays]),
    ):
        print(f"kind {kind}:")
        asyncio.run(publish(relays + INDEXERS, sign_event(sec, kind, content, t)))


def cmd_dm(args):
    sec = load_key()
    to = to_hex_key(args.npub)
    theirs, source = asyncio.run(inbox_relays(to))
    print(f"recipient's relays: {source} {theirs}")
    rumor, wraps = private_message(sec, [to], args.text)
    mine = args.relay or STARTERS
    print("to recipient:")
    # --relay given: those plus the recipient's own; otherwise the recipient's, else the starters.
    targets = args.relay + theirs if args.relay else (theirs or STARTERS)
    ok = asyncio.run(publish(targets, wraps[to], sec))
    print("own copy:")
    asyncio.run(publish(mine, wraps[pubkey_of(sec).hex()], sec))
    print("sent" if ok else "NOT delivered to any of the recipient's relays", "- message id", rumor["id"])


def cmd_inbox(args):
    sec = load_key(create=False)
    me = pubkey_of(sec).hex()
    wraps = asyncio.run(fetch(args.relay or STARTERS, {"kinds": [1059], "#p": [me], "limit": 100}, sec=sec))
    rows = []
    for wrap in wraps:
        try:
            rows.append(unwrap(wrap, sec))
        except Exception as e:  # noqa: BLE001 - show what failed and keep going
            print("  could not open", wrap["id"][:12], "-", e)
    for rumor in sorted(rows, key=lambda r: r["created_at"]):
        who = "me" if rumor["pubkey"] == me else bech32_encode("npub", bytes.fromhex(rumor["pubkey"]))[:20] + "…"
        when = time.strftime("%Y-%m-%d %H:%M", time.localtime(rumor["created_at"]))
        print(f"[{when}] {who}: {rumor['content']}")
    print(f"{len(rows)} message(s) from {len(wraps)} gift wrap(s)")


def cmd_mention(args):
    sec = load_key()
    to = to_hex_key(args.npub)
    text = f"{args.text} nostr:{bech32_encode('npub', bytes.fromhex(to))}"
    theirs, _ = asyncio.run(inbox_relays(to))
    asyncio.run(publish((args.relay or STARTERS) + theirs, sign_event(sec, 1, text, [["p", to]])))


def cmd_like(args):
    sec = load_key()
    note = to_hex_key(args.note, kinds=("note", "nevent"))
    author = to_hex_key(args.npub)
    theirs, _ = asyncio.run(inbox_relays(author))
    ev = sign_event(sec, 7, "+", [["e", note], ["p", author], ["k", "1"]])
    asyncio.run(publish((args.relay or STARTERS) + theirs, ev))


def cmd_selftest(args):
    # NIP-44 v2 published vector: sec1 = 1, sec2 = 2, nonce = 1, plaintext "a".
    sec1, sec2 = (1).to_bytes(32, "big"), (2).to_bytes(32, "big")
    conv = conversation_key(sec1, pubkey_of(sec2).hex())
    assert conv.hex() == "c41c775356fd92eadc63ff5a0dc1da211b268cbea22316767095b2871ea1412d", conv.hex()
    payload = nip44_encrypt("a", conv, nonce=(1).to_bytes(32, "big"))
    expected = ("AgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABee0G5VSK0/9YypIObAtDKfYEAjD35uVkHyB0F4DwrcNaCXlC"
                "WZKaArsGrY6M9wnuTMxWfp1RTN9Xga8no+kF5Vsb")
    assert payload == expected, payload
    assert nip44_decrypt(payload, conv) == "a"
    alice, bob = secrets.token_bytes(32), secrets.token_bytes(32)
    ev = sign_event(alice, 1, "hi")
    assert verify_event(ev)
    rumor, wraps = private_message(alice, [pubkey_of(bob).hex()], "hello bob ✓")
    assert unwrap(wraps[pubkey_of(bob).hex()], bob)["content"] == "hello bob ✓"
    assert unwrap(wraps[pubkey_of(alice).hex()], alice)["id"] == rumor["id"]
    npub = bech32_encode("npub", pubkey_of(bob))
    assert to_hex_key(npub) == pubkey_of(bob).hex()
    print("selftest ok: NIP-44 vector, BIP-340 sign/verify, NIP-17 round trip, bech32")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--relay", action="append", help="relay to use (repeatable)")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("whoami").set_defaults(run=cmd_whoami)
    p = sub.add_parser("setup")
    p.add_argument("name")
    p.set_defaults(run=cmd_setup)
    p = sub.add_parser("dm")
    p.add_argument("npub")
    p.add_argument("text")
    p.set_defaults(run=cmd_dm)
    sub.add_parser("inbox").set_defaults(run=cmd_inbox)
    p = sub.add_parser("mention")
    p.add_argument("npub")
    p.add_argument("text")
    p.set_defaults(run=cmd_mention)
    p = sub.add_parser("like")
    p.add_argument("note")
    p.add_argument("npub")
    p.set_defaults(run=cmd_like)
    sub.add_parser("selftest").set_defaults(run=cmd_selftest)
    args = parser.parse_args()
    args.run(args)


if __name__ == "__main__":
    main()
