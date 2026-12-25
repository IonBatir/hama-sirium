#!/usr/bin/env python3
"""Minimal AirPlay 1 (RAOP) sender for testing the bridge with known audio.

    python3 android/tools/airplay_sender.py HOST PORT [--seconds 15] [--silence] [--volume -20]

Sends an unencrypted, uncompressed-ALAC sine tone (or digital silence) with track details and
cover art. Do not point it at a bridge that serves the real speaker unless sound is fine.
"""
import argparse, math, select, socket, struct, time

ap = argparse.ArgumentParser()
ap.add_argument("host"); ap.add_argument("port", type=int)
ap.add_argument("--seconds", type=float, default=15); ap.add_argument("--silence", action="store_true")
ap.add_argument("--volume", type=float); ap.add_argument("--jpeg")
o = ap.parse_args()

N, RATE, LAT = 352, 44100, 11025 * 2
rtsp = socket.create_connection((o.host, o.port), 5); me = rtsp.getsockname()[0]
udp = [socket.socket(socket.AF_INET, socket.SOCK_DGRAM) for _ in range(3)]
for u in udp: u.bind((me, 0))
audio, ctrl, timing = udp
url, seq_no = f"rtsp://{me}/12345", 0

def req(method, body=b"", uri=url, **h):
    global seq_no; seq_no += 1
    h = {"CSeq": seq_no, "User-Agent": "iTunes/7.6.2 (test)", "DACP-ID": "0123456789ABCDEF", "Active-Remote": "123456", **{k.replace("_", "-"): v for k, v in h.items()}}
    if body: h["Content-Length"] = len(body)
    rtsp.sendall((f"{method} {uri} RTSP/1.0\r\n" + "".join(f"{k}: {v}\r\n" for k, v in h.items()) + "\r\n").encode() + body)
    r = b""
    while b"\r\n\r\n" not in r:
        d = rtsp.recv(4096)
        if not d: raise SystemExit(f"{method}: connection closed")
        r += d
    line = r.split(b"\r\n")[0].decode(); print(f"{method:14} {line}")
    assert " 200 " in line, r
    return {k.strip().lower(): v.strip() for k, _, v in (l.partition(":") for l in r.decode().split("\r\n")[1:])}

def ntp():
    t = time.time() + 2208988800; return struct.pack(">II", int(t), int(t % 1 * 2**32))

def alac(pcm_be):  # "escape" frame: stereo, not compressed
    bits = 23 + len(pcm_be) * 8 + 3; pad = -bits % 8
    head = (1 << 20) | 1  # 3 bits channel tag = 1, ..., last bit = not compressed
    return ((((head << len(pcm_be) * 8) | int.from_bytes(pcm_be, "big")) << 3 | 7) << pad).to_bytes((bits + pad) // 8, "big")

def tag(code, b): return code + struct.pack(">I", len(b)) + b

req("OPTIONS", uri="*")
sdp = f"v=0\r\no=iTunes 12345 0 IN IP4 {me}\r\ns=iTunes\r\nc=IN IP4 {o.host}\r\nt=0 0\r\nm=audio 0 RTP/AVP 96\r\na=rtpmap:96 AppleLossless\r\na=fmtp:96 {N} 0 16 40 10 14 2 255 0 0 {RATE}\r\n"
req("ANNOUNCE", sdp.encode(), Content_Type="application/sdp")
r = req("SETUP", Transport=f"RTP/AVP/UDP;unicast;interleaved=0-1;mode=record;control_port={ctrl.getsockname()[1]};timing_port={timing.getsockname()[1]}")
ports = dict(p.split("=") for p in r["transport"].split(";") if "=" in p)
A, C = (o.host, int(ports["server_port"])), (o.host, int(ports["control_port"]))
seq, rtp = 100, 1000
req("RECORD", Session="DEADBEEF", Range="npt=0-", RTP_Info=f"seq={seq};rtptime={rtp}")
if o.volume is not None: req("SET_PARAMETER", f"volume: {o.volume:.6f}\r\n".encode(), Content_Type="text/parameters")
info = f"rtptime={rtp}"
req("SET_PARAMETER", tag(b"mlit", tag(b"minm", "Test tone – ünï\u00e7ode".encode()) + tag(b"asar", b"Fake Artist") + tag(b"asal", b"Test Album")), Content_Type="application/x-dmap-tagged", RTP_Info=info)
if o.jpeg: req("SET_PARAMETER", open(o.jpeg, "rb").read(), Content_Type="image/jpeg", RTP_Info=info)

start, sent, history, resent, last_sync = time.time(), 0, {}, 0, 0
total = int(o.seconds * RATE / N)
while sent < total:
    now = time.time()
    if now - last_sync > 1:
        cur = rtp + sent * N
        ctrl.sendto(struct.pack(">BBHI", 0x90 if not last_sync else 0x80, 0xd4, 7, max(cur - LAT, 0)) + ntp() + struct.pack(">I", cur), C); last_sync = now
    while sent < total and sent * N / RATE < now - start + 0.25:
        pcm = b"\0" * (N * 4) if o.silence else b"".join(struct.pack(">hh", *(int(8000 * math.sin(2 * math.pi * 441 * (sent * N + i) / RATE)),) * 2) for i in range(N))
        p = struct.pack(">BBHII", 0x80, 0xe0 if sent == 0 else 0x60, (seq + sent) & 0xffff, rtp + sent * N, 0x1234) + alac(pcm)
        history[(seq + sent) & 0xffff] = p; audio.sendto(p, A); sent += 1
    for s in select.select([ctrl, timing], [], [], 0.005)[0]:
        d, a = s.recvfrom(2048)
        if s is timing and d[1] & 0x7f == 0x52: timing.sendto(b"\x80\xd3\x00\x07\0\0\0\0" + d[24:32] + ntp() + ntp(), a)
        elif s is ctrl and d[1] & 0x7f == 0x55:
            first, n = struct.unpack(">HH", d[4:8])
            for k in range(first, first + n):
                if k in history: ctrl.sendto(b"\x80\xd6\x00\x01" + history[k], C); resent += 1
print(f"sent {sent} packets, resent {resent}")
time.sleep(0.5)
req("FLUSH", RTP_Info=f"seq={seq+sent};rtptime={rtp+sent*N}"); req("TEARDOWN")
