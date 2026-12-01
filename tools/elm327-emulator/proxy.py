#!/usr/bin/env python3
"""Fault proxy between an app and the ELM327 emulator: rewrites or delays answers for UI checks.

The emulator's 'car' scenario only has normal values. This proxy sits in front of it and changes
complete answers (everything up to the ELM327 prompt '>') before they reach the app:

    hot    coolant 01 05 → 120 °C (temperature warning)
    weak   control module voltage 01 42 → 11.5 V and RPM 01 0C → 0 (battery warning, engine off)
    dtc    stored DTCs 03: "no codes" → P0171 and P0302 (M272 hints, explanations)
    slow   every answer 0.7 s late (or slow=<seconds>; loading states, poll timing)
    atf    transmission 21 30 (ADR-001/008) → recorded answer of 21.11.2026 (D, gear 2→3) with ATF 125 °C
           (or atf=<°C>), as ISO-TP frames with or without CAN headers like the app's ATH setting; the emulator
           itself answers NO DATA
    c350   Mode 01 → recorded answers of the C350 (log 19.11.2026, obdcore/src/test/resources), in recorded order
           per connection, with both ECUs (7E8 engine, 7E9 gearbox, sometimes the gearbox first) as the car sent
           them; shown with or without CAN headers like the app's ATH setting. Only the 14 PIDs in that log
           (0C 10 06 08 0D 44 07 09 03 04 45 05 42 1F); everything else, the support bitmaps 01 00/20/40 included,
           still comes from the emulator (no real bitmaps of the car are on record)

Modes can be combined: hot,slow. The app connects to the proxy port instead of 35000.
With --log FILE every request of the app is appended to FILE, one per line with a Unix time in front (the UI tests
check with it that blocked commands never reached the adapter and that the gearbox is polled every ~2 s).

    python3 tools/elm327-emulator/proxy.py hot                       # listens on 192.168.178.50:35010
    python3 tools/elm327-emulator/proxy.py weak,slow=1.5 --listen 0.0.0.0:35010 --upstream 127.0.0.1:35000

Standard library only. Read-only like the apps: requests pass through unchanged.
"""
import argparse
import csv
import os
import re
import socket
import sys
import threading
import time

PROMPT = b">"


HEX = re.compile(r"[0-9A-F]+")


def _payload_start(h):
    """Index of the first data byte in a hex line: after an 11-bit (7E8 + PCI) or 29-bit (18DAF1xx + PCI) header."""
    if len(h) % 2 == 1 and h[0] == "7":
        return 5
    if h.startswith("18DA") and len(h) > 10:
        return 10
    return 0


def _set_bytes(fix):
    """Line rewrite: fix(data_hex) returns new data hex of the same length, or None to keep the line."""
    def apply(line):
        h = line.replace(" ", "")
        if not h or not HEX.fullmatch(h):
            return line
        start = _payload_start(h)
        new = fix(h[start:])
        if new is None:
            return line
        new = h[:start] + new
        # Same length: put the hex digits back into the original layout (spaces on or off).
        it = iter(new)
        return "".join(next(it) if c != " " else c for c in line)
    return apply


def _hot(d):  # coolant A0 - 40 = 120 °C
    return d[:4] + "A0" + d[6:] if d.startswith("4105") and len(d) >= 6 else None


def _weak(d):
    if d.startswith("4142") and len(d) >= 8:
        return d[:4] + "2CEC" + d[8:]  # 0x2CEC / 1000 = 11.5 V
    if d.startswith("410C") and len(d) >= 8:
        return d[:4] + "0000" + d[8:]  # 0 rpm
    return None


def _dtc(line):
    """Stored DTCs: an empty answer (43 00, maybe padded) becomes P0171 and P0302; the PCI byte follows the length."""
    h = line.replace(" ", "")
    if not h or not HEX.fullmatch(h):
        return line
    start = _payload_start(h)
    d = h[start:]
    if not (d.startswith("4300") and set(d[4:]) <= {"0"}):
        return line
    data = "430201710302"
    parts = []
    if start:  # CAN id (29 bit in pairs), then the PCI byte with the new length
        can_id = h[:start - 2]
        parts = [can_id] if len(can_id) == 3 else [can_id[k:k + 2] for k in range(0, len(can_id), 2)]
        parts.append("%02X" % (len(data) // 2))
    parts += [data[k:k + 2] for k in range(0, len(data), 2)]
    return (" " if " " in line else "").join(parts)


REWRITES = {"hot": _set_bytes(_hot), "weak": _set_bytes(_weak), "dtc": _dtc}


# Answer 61 30 of the drive on 21.11.2026: selector [9] = 07 (D), gear [12] = 32 (upper nibble = target 3, lower = engaged 2), ATF [13] = value − 50
ATF_RECORDED = bytes.fromhex("6130015600 2D03C801070102 32700 0A300A2027B03810090".replace(" ", ""))


def atf_answer(celsius, headers):
    """ISO-TP frames of the recorded 61 30 answer with ATF set to celsius, as the ELM327 shows them."""
    data = bytearray(ATF_RECORDED)
    data[13] = int(round(celsius)) + 50
    chunks = [bytes(data[:6])] + [bytes(data[i:i + 7]) for i in range(6, len(data), 7)]
    lines = []
    for n, chunk in enumerate(chunks):
        if n == 0:
            pci, payload = "10 %02X" % len(data), chunk
        else:
            pci, payload = "%X" % (0x20 + n % 16), chunk.ljust(7, b"\x00")
        hexes = " ".join("%02X" % b for b in payload)
        lines.append(f"7E9 {pci} {hexes}" if headers else (f"{n:X}: " if n else "0: ") + hexes)
    if not headers:
        lines.insert(0, "%03X" % len(data))
    return ("\r".join(lines) + "\r\r>").encode("latin1")


C350_LOG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "obdcore", "src", "test", "resources",
                        "c350_log_20261119.csv")
C350_FRAME = re.compile(r"^(7E[89A-F])([0-9A-F]{2})([0-9A-F]+)$")


def load_c350(path=C350_LOG):
    """PID → recorded answers in log order; each answer is a list of (ECU, data hex) as the car sent them."""
    answers = {}
    with open(path, encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f, delimiter=";"):
            frames = []
            for part in (row.get("raw") or "").split():
                m = C350_FRAME.match(part)
                if not m:
                    frames = []
                    break
                length = int(m.group(2), 16)
                data = m.group(3)
                if not 1 <= length <= 7 or len(data) < 2 * length:
                    frames = []
                    break
                frames.append((m.group(1), data[:2 * length]))
            if frames:
                answers.setdefault(row["pid"].upper(), []).append(frames)
    return answers


def c350_answer(frames, headers):
    """One recorded answer as the ELM327 shows it (spaces on, like the emulator)."""
    lines = []
    for ecu, data in frames:
        hexes = " ".join(data[k:k + 2] for k in range(0, len(data), 2))
        lines.append(f"{ecu} {len(data) // 2:02X} {hexes}" if headers else hexes)
    return ("\r".join(lines) + "\r\r>").encode("latin1")


class Modes:
    def __init__(self, rewrites, delay, atf, c350=None):
        self.rewrites, self.delay, self.atf, self.c350 = rewrites, delay, atf, c350

    def active(self):
        return bool(self.rewrites or self.delay or self.atf is not None or self.c350)


def parse_modes(text):
    rewrites, delay, atf, c350 = [], 0.0, None, None
    for mode in filter(None, (m.strip() for m in text.split(","))):
        name, _, value = mode.partition("=")
        if name == "slow":
            delay = float(value) if value else 0.7
        elif name == "atf":
            atf = float(value) if value else 125.0
        elif name == "c350" and not value:
            c350 = load_c350()
        elif name in REWRITES and not value:
            rewrites.append(REWRITES[name])
        else:
            raise argparse.ArgumentTypeError(f"unknown mode '{mode}' (hot, weak, dtc, slow[=s], atf[=°C], c350)")
    modes = Modes(rewrites, delay, atf, c350)
    if not modes.active():
        raise argparse.ArgumentTypeError("no mode given")
    return modes


class Requests:
    """Per connection: the app's last request and its ATH setting, fed from the client side before forwarding."""

    def __init__(self, log=None):
        self.log, self.buf, self.last, self.headers = log, b"", "", False
        self.replayed = {}   # c350: next recorded answer per PID on this connection

    def feed(self, data):
        self.buf += data
        *lines, self.buf = self.buf.split(b"\r")
        for line in lines:
            text = line.decode("latin1").strip()
            if not text:
                continue
            if self.log:
                self.log.write(text)
            cmd = text.replace(" ", "").upper()
            self.last = cmd
            if cmd in ("ATH0", "ATH1"):
                self.headers = cmd == "ATH1"
            elif cmd in ("ATZ", "ATD"):
                self.headers = False


def rewrite(answer, rewrites):
    """Applies every rewrite to each line of one answer; line ends and the prompt stay as they are."""
    if not rewrites:
        return answer
    parts = re.split(r"([\r\n>]+)", answer.decode("latin1"))
    for f in rewrites:
        parts = [p if k % 2 else f(p) for k, p in enumerate(parts)]
    return "".join(parts).encode("latin1")


def address(text):
    host, _, port = text.rpartition(":")
    return host, int(port)


class RequestLog:
    """Appends each request line to a file as "<unix time> <request>"; thread-safe, flushed per line."""

    def __init__(self, path):
        self.lock = threading.Lock()
        self.file = open(path, "a", encoding="latin1") if path else None

    def write(self, text):
        if not self.file:
            return
        with self.lock:
            self.file.write(f"{time.time():.3f} {text}\n")
            self.file.flush()


def pipe(src, dst, modes=None, requests=None, track=False):
    """Copies src → dst. Client side (track): feeds the requests before forwarding them. Emulator side with active
    modes: forwards whole answers (up to and including the prompt), rewritten or delayed."""
    buf = b""
    try:
        while True:
            data = src.recv(4096)
            if not data:
                break
            if track:
                requests.feed(data)
            if modes is None or not modes.active():
                dst.sendall(data)
                continue
            buf += data
            while PROMPT in buf:
                end = buf.index(PROMPT) + 1
                answer, buf = buf[:end], buf[end:]
                if modes.delay:
                    time.sleep(modes.delay)
                pid = requests.last[2:] if len(requests.last) == 4 and requests.last.startswith("01") else None
                if modes.atf is not None and requests.last == "2130":
                    dst.sendall(atf_answer(modes.atf, requests.headers))
                elif modes.c350 and pid in modes.c350 and pid != "00":
                    recorded = modes.c350[pid]
                    n = requests.replayed.get(pid, 0)
                    requests.replayed[pid] = n + 1
                    dst.sendall(c350_answer(recorded[n % len(recorded)], requests.headers))
                else:
                    dst.sendall(rewrite(answer, modes.rewrites))
    except OSError:
        pass
    finally:
        # shutdown before close: close() alone does not wake the other thread blocked in recv() on the same socket,
        # the connection stayed open and kept the single-client emulator busy after the app had disconnected.
        for s in (src, dst):
            try:
                s.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
            try:
                s.close()
            except OSError:
                pass


def main():
    p = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    p.add_argument("modes", type=parse_modes, help="hot, weak, dtc, slow[=seconds], atf[=°C], c350; comma-separated")
    p.add_argument("--listen", type=address, default=("192.168.178.50", 35010), help="host:port for the app")
    p.add_argument("--upstream", type=address, default=("192.168.178.50", 35000), help="ELM327 emulator host:port")
    p.add_argument("--log", help="append every request of the app to this file")
    a = p.parse_args()
    modes = a.modes
    log = RequestLog(a.log)
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(a.listen)
    srv.listen(4)
    print(f"proxy {a.listen[0]}:{a.listen[1]} → {a.upstream[0]}:{a.upstream[1]}", file=sys.stderr, flush=True)
    while True:
        client, peer = srv.accept()
        try:
            upstream = socket.create_connection(a.upstream, 3)
            upstream.settimeout(None)  # 3 s only for connecting; an idle app or a slow phase must not end the session
        except OSError as e:
            print(f"upstream unreachable: {e}", file=sys.stderr, flush=True)
            client.close()
            continue
        print(f"client {peer[0]}:{peer[1]}", file=sys.stderr, flush=True)
        requests = Requests(log)
        threading.Thread(target=pipe, args=(client, upstream), kwargs={"requests": requests, "track": True},
                         daemon=True).start()
        threading.Thread(target=pipe, args=(upstream, client), kwargs={"modes": modes, "requests": requests},
                         daemon=True).start()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
