#!/usr/bin/env python3
"""A silent stand-in for the SIRIUM1000ABT, for testing the app without the real speaker.

Speaks LUCI on TCP 7777 and UPnP MediaRenderer on 38400. Streams it is told to play are
downloaded and measured, never played.

    python3 android/tools/fake_speaker.py [--save stream.wav] [--drop-every SECONDS]

Then add this computer's address as the speaker in the app.
"""
import argparse, json, re, socket, struct, sys, threading, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from xml.sax.saxutils import escape, unescape

ap = argparse.ArgumentParser()
ap.add_argument("--save"); ap.add_argument("--drop-every", type=float, default=0)
ap.add_argument("--luci-port", type=int, default=7777); ap.add_argument("--upnp-port", type=int, default=38400)
opt = ap.parse_args()

T0 = time.time()
def log(*a): print(f"{time.time()-T0:7.2f}", *a, flush=True)


class Speaker:
    lock = threading.RLock()
    volume, muted, source, play_state = 30, False, 0, 4
    name, tone, channel = "Fake Speaker", "1", "SETSTEREO"
    title = artist = album = uri = ""
    transport = "NO_MEDIA_PRESENT"
    started = 0.0
    gen = 0
    clients = []

S = Speaker()

def frame(mid, text, status=0):
    d = text.encode()
    return struct.pack(">HBHBHH", 0, 2, mid, status, 0, len(d)) + d  # speaker -> client is big-endian

def push(mid, text, status=0):
    with S.lock: cs = list(S.clients)
    for c in cs:
        try: c.sendall(frame(mid, text, status))
        except OSError: pass

def now_playing():
    return json.dumps({"CMD ID": 3, "Window CONTENTS": {
        "TrackName": S.title or "null", "Artist": S.artist or "null", "Album": S.album or "null", "Genre": "null",
        "CoverArtUrl": "null", "PlayUrl": S.uri or "null", "Current Source": S.source, "PlayState": S.play_state,
        "TotalTime": 0, "Seek": False, "Prev": False, "Next": False}})

def push_playback():
    push(50, str(S.source)); push(51, str(S.play_state)); push(42, now_playing())

def luci_client(c, addr):
    log("LUCI connect", addr[0])
    with S.lock: S.clients.append(c)
    buf = b""
    try:
        while True:
            d = c.recv(4096)
            if not d: break
            buf += d
            while len(buf) >= 10:
                _, typ, mid, _, _, n = struct.unpack("<HBHBHH", buf[:10])
                if len(buf) < 10 + n: break
                text, buf = buf[10:10+n].decode(errors="replace"), buf[10+n:]
                handle(c, typ, mid, text)
    except OSError: pass
    with S.lock: S.clients.remove(c) if c in S.clients else None
    log("LUCI disconnect", addr[0])

def handle(c, typ, mid, text):
    log("LUCI rx", {1: "GET", 2: "SET"}.get(typ, typ), mid, repr(text))
    r = lambda t, st=0: c.sendall(frame(mid, t, st))
    if mid in (65, 69): log("!!! DANGEROUS firmware command received")
    elif mid == 208: r("Model:1000ABT" if text == "READ_Model" else "")
    elif mid == 64:
        if typ == 2: S.volume = int(text); push(64, str(S.volume))
        else: r(str(S.volume))
    elif mid == 218:
        S.muted = {"MUTEON": True, "MUTEOFFF": False}.get(text, not S.muted); push(218, "MUTEON" if S.muted else "MUTEOFF")
    elif mid == 50: r(str(S.source))
    elif mid == 51: r(str(S.play_state))
    elif mid == 41: c.sendall(frame(42, now_playing()))
    elif mid == 151: r("-55,-52")
    elif mid == 107: r("Old scene name")
    elif mid == 90 and typ == 1: r(S.name)
    elif mid == 90 and typ == 2: S.name = text; push(90, text)
    elif mid == 247:
        if typ == 2: S.tone = text
        r(S.tone)
    elif mid == 106: S.channel = text; log("channel", text)
    elif mid == 40:
        if text == "PAUSE": set_transport("PAUSED_PLAYBACK")
        elif text in ("PLAY", "RESUME"): set_transport("PLAYING")
        elif text == "STOP": set_transport("STOPPED")
    elif mid in (49, 145, 209, 231): r("", 2)

def set_transport(t):
    S.transport = t
    S.play_state = {"PLAYING": 0, "STOPPED": 1, "PAUSED_PLAYBACK": 2}.get(t, 4)
    if t == "STOPPED": S.gen += 1; S.source = 0
    log("transport", t); push_playback()

def fetch(uri, gen):
    try:
        req = urllib.request.Request(uri, headers={"User-Agent": "FakeSpeaker"})
        with urllib.request.urlopen(req, timeout=20) as r:
            log("stream open", r.status, dict(r.headers))
            total, nonzero, t, first = 0, 0, time.time(), None
            out = open(opt.save, "wb") if opt.save else None
            while gen == S.gen:
                d = r.read1(65536)
                if not d: break
                if first is None: first = time.time(); log("first bytes", d[:44])
                total += len(d); nonzero += len(d) - d.count(0)
                if out: out.write(d)
                if time.time() - t > 2: t = time.time(); log(f"stream {total} bytes, {total/(t-first+.01)/1000:.0f} kB/s, nonzero {nonzero}")
            if out: out.close()
            log("stream end", total)
    except Exception as e: log("stream error", repr(e))
    if gen == S.gen: push(54, "dmrplayback_complete"); set_transport("STOPPED")

DESC = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><device>
<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>{n}</friendlyName><manufacturer>LibreWireless</manufacturer>
<modelName>LibreWireless</modelName><modelNumber>1.0</modelNumber><UDN>uuid:fa4e0000-1dd2-11b2-b05a-000000000001</UDN><serviceList>{s}</serviceList></device></root>"""
SVC = "".join(f"<service><serviceType>urn:schemas-upnp-org:service:{x}:1</serviceType><serviceId>urn:upnp-org:serviceId:{x}</serviceId><SCPDURL>/{x}.xml</SCPDURL><controlURL>/{x}</controlURL><eventSubURL>/{x}/eventSub</eventSubURL></service>" for x in ("RenderingControl", "AVTransport", "ConnectionManager"))

class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def out(self, body, code=200, **h):
        b = body.encode(); self.send_response(code)
        for k, v in {"Content-Type": "text/xml", "Content-Length": len(b), **h}.items(): self.send_header(k, str(v))
        self.end_headers(); self.wfile.write(b)
    def do_GET(self): self.out(DESC.format(n=escape(S.name), s=SVC)) if self.path == "/description.xml" else self.out("", 404)
    def do_SUBSCRIBE(self): self.out("", SID="uuid:sub-1", TIMEOUT="Second-1800")
    def do_UNSUBSCRIBE(self): self.out("")
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0))).decode(errors="replace")
        svc, act = re.search(r'service:(\w+):1#(\w+)', self.headers.get("SOAPACTION", "")).groups()
        arg = lambda k: (lambda m: unescape(m[1], {"&quot;": '"', "&apos;": "'"}) if m else "")(re.search(rf"<{k}[^>]*>(.*?)</{k}>", body, re.S))
        res = ""
        if not act.startswith("Get"): log("UPnP", act)
        if act == "SetAVTransportURI":
            S.uri, md = arg("CurrentURI"), arg("CurrentURIMetaData"); S.gen += 1
            S.title = unescape((re.search(r"<dc:title>(.*?)<", md) or [0, ""])[1]); S.artist = unescape((re.search(r"<upnp:artist[^>]*>(.*?)<", md) or [0, ""])[1])
            log("  uri", re.sub(r"[A-Za-z0-9_-]{20,}", "<token>", S.uri), "|", S.title, "|", S.artist)
        elif act == "Play":
            fresh = S.transport not in ("PAUSED_PLAYBACK",); S.source = 2; S.started = time.time(); set_transport("PLAYING")
            if fresh: threading.Thread(target=fetch, args=(S.uri, S.gen), daemon=True).start()
        elif act == "Stop": set_transport("STOPPED")
        elif act == "Pause": set_transport("PAUSED_PLAYBACK")
        elif act == "GetTransportInfo": res = f"<CurrentTransportState>{S.transport}</CurrentTransportState><CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed>"
        elif act == "GetPositionInfo":
            t = int(time.time() - S.started) if S.transport == "PLAYING" else 0
            res = f"<Track>1</Track><TrackDuration>00:00:00</TrackDuration><TrackURI>{escape(S.uri)}</TrackURI><RelTime>{t//3600:02}:{t//60%60:02}:{t%60:02}</RelTime>"
        elif act == "GetVolume": res = f"<CurrentVolume>{S.volume}</CurrentVolume>"
        elif act == "SetVolume": S.volume = int(arg("DesiredVolume")); log("  volume", S.volume); push(64, str(S.volume))
        self.out(f'<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:{act}Response xmlns:u="urn:schemas-upnp-org:service:{svc}:1">{res}</u:{act}Response></s:Body></s:Envelope>')

def stdin_commands():
    """Type 'volume 40', 'drop' or 'quit' to act like the speaker's own buttons."""
    for line in sys.stdin:
        w = line.split()
        if w[:1] == ["volume"]: S.volume = int(w[1]); push(64, w[1])
        elif w[:1] == ["drop"]: drop()
        elif w[:1] == ["quit"]: break

def discovery():
    """Answers the app's search (LSSDP, UDP 1800)."""
    u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); u.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEPORT, 1)
    u.bind(("", 1800)); u.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, socket.inet_aton("239.255.255.250") + bytes(4))
    while True:
        d, a = u.recvfrom(2048)
        if d.startswith(b"M-SEARCH"):
            u.sendto(f"HTTP/1.1 200 OK\r\nUSN: uuid:fake-speaker\r\nDeviceName: {S.name}\r\nPORT: {opt.luci_port}\r\nSPEAKERTYPE: 0\r\nFWVERSION: fake-1\r\n\r\n".encode(), a)

def drop():
    log("dropping LUCI clients")
    with S.lock:
        for c in S.clients:
            try: c.shutdown(socket.SHUT_RDWR)
            except OSError: pass

ThreadingHTTPServer.allow_reuse_address = True
threading.Thread(target=ThreadingHTTPServer(("0.0.0.0", opt.upnp_port), H).serve_forever, daemon=True).start()
threading.Thread(target=stdin_commands, daemon=True).start()
threading.Thread(target=discovery, daemon=True).start()
if opt.drop_every:
    threading.Thread(target=lambda: [(time.sleep(opt.drop_every), drop()) for _ in iter(int, 1)], daemon=True).start()
srv = socket.create_server(("0.0.0.0", opt.luci_port), reuse_port=False)
log("fake speaker ready")
while True:
    c, a = srv.accept(); c.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    threading.Thread(target=luci_client, args=(c, a), daemon=True).start()
