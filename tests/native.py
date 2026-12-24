#!/usr/bin/env python3
"""The native apps' shared core against the real web nursery.

A "native phone" (native/core, on a desktop JVM with a real WebRTC stack) joins the web nursery running in Chromium, through a
local PeerJS server. It proves the protocol, media, care sync and security rules match. It is not a test of an iPhone or
Android device: no phone operating system is involved.

    python3 tests/native.py [group ...]        groups: pair, control, care, loss, attack (native phone, web nursery)
                                                   nweb, ncare, nnative, nattack (native nursery)
"""
import asyncio, base64, json, os, pathlib, re, shutil, sys, tempfile, time
from playwright.async_api import async_playwright

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tests"))
import e2e  # noqa: E402  the same helpers the web tests use
from e2e import context, start_nursery, invite_link, wait_for, watch_errors, confirm_ok, connect_phone, url  # noqa: E402

CP = ROOT / "native" / "core" / "build" / "probe.cp"
SIGNAL = "ws://127.0.0.1:9000/"
RES = []


def check(name, ok, extra=""):
    RES.append((name, bool(ok)))
    print(("PASS " if ok else "FAIL ") + name + (f"   [{extra}]" if extra and not ok else ""))


class Phone:
    """One native phone process; its key and pairing live in `dir`, so a restart is a real app restart."""

    ROLE = []

    def __init__(self, dir=None, infra=None):
        """infra: (lullo-config.json text, the site's origin) to use Lullo's own services instead of the test PeerJS server."""
        self.dir = dir or tempfile.mkdtemp(prefix="lullo-native-")
        self.infra = infra
        self.err = []

    async def start(self):
        env = {k: v for k, v in os.environ.items() if k not in ("_JAVA_OPTIONS",)}
        env.setdefault("LULLO_SITE", url())
        self.p = await asyncio.create_subprocess_exec("java", "-Xmx400m", "-cp", CP.read_text(), "app.lullo.core.ProbeKt", self.dir, *(["", *self.infra] if self.infra else [SIGNAL]), *self.ROLE,
                                                      stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE, env=env, limit=1 << 24)
        self.t = asyncio.create_task(self._errs())
        return self

    async def _errs(self):
        async for l in self.p.stderr:
            s = l.decode(errors="replace").rstrip()
            if not s.startswith("Picked up"):
                self.err.append(s)

    async def do(self, c, **kw):
        self.p.stdin.write((json.dumps({"c": c, **kw}) + "\n").encode())
        await self.p.stdin.drain()
        while True:
            l = await asyncio.wait_for(self.p.stdout.readline(), 20)
            if not l:
                raise RuntimeError("the native phone stopped: " + " | ".join(self.err[-12:]))
            try:
                return json.loads(l)
            except ValueError:
                continue  # a line from the WebRTC library

    async def until(self, f, s=15):
        end = time.time() + s
        while True:
            st = await self.do("state")
            if f(st):
                return st
            if time.time() > end:
                return None
            await asyncio.sleep(.25)

    async def care(self, f, s=10):
        end = time.time() + s
        while True:
            c = await self.do("care")
            if f(c):
                return c
            if time.time() > end:
                return None
            await asyncio.sleep(.25)

    async def quit(self):
        if self.p.returncode is None:
            self.p.kill()
            await self.p.wait()


async def pair(n, role=None, phone=None):
    p = phone or await Phone().start()
    await p.do("join", link=await invite_link(n, role))
    if await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 20000):
        await n.click("#pendL [data-acc]")
    st = await p.until(lambda s: s["link"] == "CONNECTED")
    return p, st


async def nursery(browser, errors):
    c = await context(browser)
    n = await c.new_page()
    watch_errors(n, "nursery", errors)
    return n, await start_nursery(n)


async def says(n, st):
    """The phone's word is the nursery's real state. Chrome's test microphone beeps, and on a slow computer that can count as fussing."""
    return st["word"] == {"quiet": "Quiet", "fuss": "Fussing", "cry": "Crying"}.get(await n.evaluate("__lullo.N.st"))


def clean(p):
    return not [e for e in p.err if "PROBE ERROR" in e]


async def g_pair(b):
    errors = []
    n, room = await nursery(b, errors)
    p = await Phone().start()
    check("a malformed invite link is refused", not await p.do("join", link="https://x.example/#r=abc&i=1"))
    await p.do("join", link=await invite_link(n))
    st = await p.until(lambda s: s["link"] == "WAITING", 20)
    check("a new native phone waits for Accept", st and st["word"] == "Waiting for approval" and not st["live"], st)
    check("nothing plays before approval", st and not st["playing"])
    me = st["me"] if st else ""
    await wait_for(n, "!!document.querySelector('#pendL [data-acc]')")
    shown = await n.text_content("#pendL")
    check("the nursery shows its name and the same device number the phone shows", "Native phone" in shown and me[:4] in shown and me[:4] in st["msg"], shown)
    await n.click("#pendL [data-acc]")
    st = await p.until(lambda s: s["live"] and s["word"] == "Quiet" and (s.get("fps") or 0) > 5, 20)
    check("live video decodes on the native phone after both sides verified the call", st and st["playing"], await p.do("state"))
    if st:
        print(f"      {st['w']} px wide, {st['fps']:.0f} fps, {st['kbps']:.0f} kbit/s, role {st['role']}")
    devs = await n.evaluate("JSON.parse(localStorage.getItem('lullo-devs'))")
    check("the nursery stored the native key under its own fingerprint", me in devs and len(devs[me]["pk"]) == 87)
    await p.quit()
    # an app restart: same key, no invite, no approval
    q = await Phone(p.dir).start()
    check("a restarted app remembers its nursery", await q.do("resume"))
    st = await q.until(lambda s: s["live"], 25)
    check("it reconnects by itself without a new approval", st and st["me"] == me and not await n.query_selector("#pendL [data-acc]"), await q.do("state"))
    # typed codes, as a second device
    await n.click("#newInv")
    await n.wait_for_timeout(400)
    room2, short = await n.text_content("#ncode"), await n.text_content("#ninv")
    r = await Phone().start()
    check("the typed code is accepted", await r.do("typed", room=room2, code=short))
    if await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 20000):
        await n.click("#pendL [data-acc]")
    check("a phone paired with typed codes sees live video", await r.until(lambda s: s["live"], 20), await r.do("state"))
    # remove
    await n.evaluate("id=>__lullo.removeDev(id)", me)
    st = await q.until(lambda s: s["link"] == "STOPPED")
    check("removing the phone on the nursery ends it at once and says so", st and "removed" in st["msg"] and not st["playing"], await q.do("state"))
    check("the removed phone forgot the pairing", not await q.do("resume"))
    check("no errors on the nursery page", not errors, errors[:3])
    check("no errors in the native core", clean(q) and clean(r), (q.err + r.err)[:6])
    await q.quit()
    await r.quit()


async def g_control(b):
    errors = []
    n, _ = await nursery(b, errors)
    p, st = await pair(n)
    check("paired", st, await p.do("state"))
    await p.until(lambda s: s["live"], 15)
    await p.do("alarms")
    await n.evaluate("__lullo.setSt('cry')")
    st = await p.until(lambda s: s["word"] == "Crying", 6)
    al = await p.do("alarms")
    check("crying on the nursery raises the alarm on the native phone", st and "CRY" in al, al)
    await n.evaluate("__lullo.setSt('quiet')")
    check("and clears when it is quiet again", await p.until(lambda s: s["word"] == "Quiet", 6) and "-CRY" in await p.do("alarms"))
    for m, js, name in (({"t": "snd", "k": "rain"}, "__lullo.N.play&&__lullo.N.play.k==='rain'", "plays rain"),
                        ({"t": "vol", "v": 25}, "__lullo.N.vol===25", "sets the volume"), ({"t": "timer", "v": 15}, "__lullo.N.timer===15", "sets the timer"),
                        ({"t": "light", "c": "sea", "b": 40}, "__lullo.N.light.b===40", "sets the night light"), ({"t": "sens", "v": 80}, "__lullo.N.sens===80", "sets the sensitivity"), ({"t": "auto", "v": True}, "__lullo.N.auto===true", "turns on auto-soothe"),
                        ({"t": "duty", "on": True}, "!!__lullo.N.duty", "takes duty")):
        await p.do("send", m=m)
        check("native phone " + name, await wait_for(n, js, 5000), await n.evaluate("JSON.stringify([__lullo.N.play&&__lullo.N.play.k,__lullo.N.vol,__lullo.N.timer,__lullo.N.light,__lullo.N.sens,__lullo.N.auto,__lullo.N.duty])"))
    for v in range(0, 40):
        await p.do("send", m={"t": "vol", "v": v})
    check("dragging the volume quickly still ends at the last value", await wait_for(n, "__lullo.N.vol===39", 6000), await n.evaluate("__lullo.N.vol"))
    await p.do("quality", m="low")
    st = await p.until(lambda s: s["qi"] and s["qi"]["m"] == "low", 6)
    check("Data saver is applied by the nursery for this phone", st)
    await p.do("quality", m="audio")
    await p.until(lambda s: s["qi"] and s["qi"]["m"] == "audio", 6)
    await asyncio.sleep(8)
    st = await p.do("state")
    check("Audio only never reads as frozen video", not st["frozen"] and not st["warnings"] and await says(n, st), [st["frozen"], st["word"], st["warnings"], await n.evaluate("[__lullo.N.st,__lullo.N.sens]")])
    await p.do("quality", m="auto")
    st = await p.until(lambda s: (s.get("fps") or 0) > 3 and s["live"], 20)
    check("video returns after Audio only", st, await p.do("state"))
    # talk-back: heard only while held
    heard = """async()=>{const pc=[...__lullo.N.parents.values()].map(p=>p.tcall&&p.tcall.peerConnection).filter(Boolean)[0];if(!pc)return -1;let e=0;(await pc.getStats()).forEach(s=>{if(s.type==='inbound-rtp')e=s.totalAudioEnergy||0});return e}"""
    await p.do("talk", on=True)
    await asyncio.sleep(3.5)
    a = await n.evaluate(heard)
    await asyncio.sleep(1)
    a2 = await n.evaluate(heard)
    await p.do("talk", on=False)
    await asyncio.sleep(1)
    z = await n.evaluate(heard)
    await asyncio.sleep(1.5)
    z2 = await n.evaluate(heard)
    check("talk-back reaches the nursery while held", a2 > a >= 0 and a2 > 0, (a, a2))
    check("and carries no sound after release", z2 - z < 1e-4, (z, z2))
    check("no errors", not errors and clean(p), (errors + p.err)[:4])
    await p.quit()


async def g_care(b):
    errors = []
    n, _ = await nursery(b, errors)
    p, st = await pair(n)
    c = await p.care(lambda c: c["ready"])
    check("the care diary syncs", c and c["baby"] == "a", c)
    now = int(time.time() * 1000)
    check("a bottle entered on the native phone is accepted", await p.do("put", r={"k": "bottle", "t": now, "mk": "formula", "ml": 90}))
    c = await p.care(lambda c: c["waiting"] == 0 and len(c["recs"]) == 1)
    check("the nursery stored it and gave it a revision", c and c["recs"][0].get("rev") and c["recs"][0]["by"] == "Native phone", c)
    check("a broken entry never leaves the phone", not await p.do("put", r={"k": "bottle", "t": now, "ml": 99999}) and not await p.do("put", r={"k": "epi", "t": now, "pk": "cry", "sl": "", "sc": 0, "sd": []}))
    # a web phone in the same family
    wc = await context(b, 390, 844)
    w = await wc.new_page()
    watch_errors(w, "web phone", errors)
    await connect_phone(w, n)
    check("a web phone sees the native entry", await wait_for(w, "[...__lullo.PC.recs.values()].some(r=>r.k==='bottle'&&r.ml===90)", 8000), await w.evaluate("Object.keys(__lullo.PC)"))
    await p.do("put", r={"k": "sleep", "t": now, "ca": "nap", "e": 0})
    c = await p.care(lambda c: c["waiting"] == 0 and any(r["k"] == "sleep" for r in c["recs"]))
    sid = next(r["id"] for r in c["recs"] if r["k"] == "sleep")
    await p.do("timer", id=sid, a="stop")
    c = await p.care(lambda c: c["waiting"] == 0 and any(r["id"] == sid and r["e"] > 0 for r in c["recs"]))
    check("a sleep timer started and stopped natively is finished on the nursery", c)
    await p.do("put", r={"k": "milk", "t": now, "ml": 100, "st": "fridge"})
    c = await p.care(lambda c: c["waiting"] == 0 and any(r["k"] == "milk" for r in c["recs"]))
    mid = next(r["id"] for r in c["recs"] if r["k"] == "milk")
    await p.do("milk", id=mid, a="use", ml=30)
    c = await p.care(lambda c: any(r["id"] == mid and r["lf"] == 70 and "pend" not in r for r in c["recs"]))
    check("30 ml used natively leaves 70 on the nursery", c)
    # baby profiles
    await n.evaluate("__lullo.N&&0")
    await p.do("send", m={"t": "pedit", "a": "add", "n": "Sam"})
    c = await p.care(lambda c: "Sam" in c["babies"])
    check("the native phone sees a second baby", c, await p.do("care"))
    bid = await n.evaluate("JSON.parse(localStorage.getItem('lullo-bp')).list.find(b=>b.n==='Sam').id")
    check("it can switch to that baby", await p.do("choose", id=bid))
    c = await p.care(lambda c: c["baby"] == bid and c["ready"])
    check("the other baby's history is empty here, not mixed", c and not c["recs"], c)
    await p.do("choose", id="a")
    c = await p.care(lambda c: c["baby"] == "a" and len(c["recs"]) == 3)
    check("switching back brings the first baby's three entries", c, await p.do("care"))
    # offline: entries wait and arrive once
    await n.reload()
    await asyncio.sleep(1)
    check("an entry made while disconnected is kept", await p.do("put", r={"k": "diaper", "t": now, "ty": "wet"}))
    await n.wait_for_timeout(1000)
    if await n.is_visible("#resume"):
        await n.click("#resume")
    c = await p.care(lambda c: c["waiting"] == 0 and sum(r["k"] == "diaper" for r in c["recs"]) == 1, 75)
    check("and is stored exactly once after reconnecting", c, await p.do("care"))
    # a viewer gets no care data
    v, st = await pair(n, "viewer")
    await asyncio.sleep(3)
    c = await v.do("care")
    check("a native viewer gets no care history and can't write", st and st["role"] == "viewer" and not c["recs"] and not await v.do("put", r={"k": "note", "t": now, "n": "x"}), c)
    check("no errors", not errors and clean(p) and clean(v), (errors + p.err + v.err)[:4])
    await p.quit()
    await v.quit()


async def g_loss(b):
    errors = []
    n, _ = await nursery(b, errors)
    p, st = await pair(n)
    await p.until(lambda s: s["live"], 15)
    await p.do("alarms")
    t = time.time()
    await n.goto("about:blank")
    st = await p.until(lambda s: s["lost"], 15)
    dt = time.time() - t
    al = await p.do("alarms")
    check("a vanished nursery raises the lost alarm within 10 s", st and "LOST" in al and dt < 10.5, (dt, al))
    check("and the phone says Not connected, never Quiet", st and st["word"] == "Not connected" and not st["live"], st)  # like the web app, a call that still runs stays audible but is never called live
    await asyncio.sleep(17)
    check("the lost alarm repeats", "LOST" in await p.do("alarms"))
    await n.goto(url())
    if await wait_for(n, "!document.querySelector('#resume').hidden", 8000):
        await n.click("#resume")
    st = await p.until(lambda s: s["live"] and not s["lost"], 90)
    al = await p.do("alarms")
    check("it reconnects by itself when the nursery is back", st, await p.do("state"))
    check("and the lost notification is withdrawn", "-LOST" in al, al)
    if st:
        print(f"      back {time.time() - t:.0f} s after the nursery vanished")
    # microphone lost: never Quiet
    await n.evaluate("__lullo.N.stream.getAudioTracks().forEach(t=>{t.stop();t.dispatchEvent(new Event('ended'))})")
    st = await p.until(lambda s: s["word"] == "Sound unavailable", 12)
    check("a dead nursery microphone reads Sound unavailable, not Quiet", st, await p.do("state"))
    check("no errors in the native core", clean(p), p.err[:6])
    await p.quit()


FAKE = """
async ({room,mode})=>{ // a nursery that has the address but not the key
 const b=x=>btoa(String.fromCharCode(...new Uint8Array(x))).replace(/\\+/g,'-').replace(/\\//g,'_').replace(/=+$/,'');window.got=[];
 const kp=await crypto.subtle.generateKey({name:'ECDSA',namedCurve:'P-256'},false,['sign']),pk=b(await crypto.subtle.exportKey('raw',kp.publicKey));
 const pr=new Peer('lullo-'+room.toLowerCase(),{host:'127.0.0.1',port:9000,path:'/'});window.pr=pr;
 pr.on('connection',c=>c.on('open',()=>{c.on('data',d=>window.got.push(d));if(mode==='deny')c.send({t:'deny',why:'removed'});c.send({t:'chal',v:2,n:'A'.repeat(22),pk});
  if(mode==='ok')setTimeout(()=>{c.send({t:'ok',sig:'A'.repeat(86),role:'owner',exp:0,id:'A'.repeat(16)});c.send({t:'hello',st:'quiet',since:1,on:1,events:[],moves:[],logs:[],role:'owner'})},300)}));
 await new Promise(r=>pr.on('open',r));return true}
"""


async def g_attack(b):
    errors = []
    n, room = await nursery(b, errors)
    p, st = await pair(n)
    await p.until(lambda s: s["live"], 15)
    # hostile messages from a verified nursery page: ignored, nothing crashes
    r = await n.evaluate("""()=>{const c=[...__lullo.N.parents.values()][0].conn;for(const m of [{t:'st',st:'<b>',since:1},{t:'lv',v:'x',c:1,s:1},{t:'info',x:1},{t:'__proto__'},{t:'st',st:'cry',since:1,extra:1},{t:'care',ep:'x'},[],null,5,'x',{t:'hello',events:'no'}])c.send(m);return 1}""")
    await asyncio.sleep(1.5)
    st = await p.do("state")
    check("malformed messages change nothing", r and await says(n, st) and st["link"] == "CONNECTED" and clean(p), [st["word"], st["warnings"], await n.evaluate("__lullo.N.st"), p.err[:5]])
    # someone else takes the nursery's address
    await n.goto("about:blank")
    await p.until(lambda s: s["lost"], 15)
    a = await (await context(b)).new_page()
    await a.goto(url())
    ok = False
    for _ in range(20):
        try:
            ok = await asyncio.wait_for(a.evaluate(FAKE, {"room": room, "mode": "ok"}), 6)
            break
        except Exception:
            await a.reload()
            await asyncio.sleep(2)
    check("(the impostor holds the nursery's address)", ok)
    await asyncio.sleep(26)
    got = await a.evaluate("window.got")
    st = await p.do("state")
    check("an impostor gets no signature, name or message from the native phone", not got, got[:2])
    check("the native phone keeps alarming, shows no video and stays Not connected", st["lost"] and not st["live"] and not st["playing"] and st["word"] == "Not connected" and "LOST" in await p.do("alarms"), st)
    await a.evaluate("pr.destroy()")
    await a.goto("about:blank")
    await asyncio.sleep(1)
    a = await (await context(b)).new_page()
    await a.goto(url())
    try:
        await asyncio.wait_for(a.evaluate(FAKE, {"room": room, "mode": "deny"}), 8)
    except Exception as e:
        check("(second impostor started)", False, e)
    await asyncio.sleep(16)
    check("an unproven 'removed' doesn't clear the pairing", (await p.do("state"))["lost"] and os.path.exists(os.path.join(p.dir, "pair.json")))
    await p.quit()


# ---------- the native nursery: the same core with the camera role ----------
class Nur(Phone):
    """A native nursery process with a moving test picture and a synthetic microphone."""
    ROLE = ["nursery"]

    async def take(self, w, role="owner", s=25):
        """Pairs a web page the way a parent does."""
        inv = await self.do("invite", role=role)
        await w.goto(inv["link"])
        st = await self.until(lambda x: x["asking"], s)
        if st:
            await self.do("accept", rid=st["asking"][0]["rid"])
        return st


async def nstart(dir=None):
    n = await Nur(dir).start()
    await n.do("start")
    await n.until(lambda s: s["online"], 15)
    return n


async def wphone(b, errors, tag="web phone"):
    w = await (await context(b, 390, 844)).new_page()
    watch_errors(w, tag, errors)
    return w


LIVE = "document.querySelector('#pv').videoWidth>0&&__lullo.C.auth"


async def g_nweb(b):
    errors = []
    n = await nstart()
    w = await wphone(b, errors)
    st = await n.take(w)
    check("a web phone's request appears on the native nursery with its name and device number", st and st["asking"][0]["role"] == "owner" and len(st["asking"][0]["print"]) == 9, st)
    check("the web phone sees the native nursery's live video", await wait_for(w, LIVE, 20000), await w.text_content("#pwaitT"))
    st = await n.do("state")
    check("camera and microphone are attached to exactly one confirmed call", st["sending"] == [[True, True]], st["sending"])
    fr = "async()=>{const pc=__lullo.C.vcall.peerConnection;let v=0,a=0;(await pc.getStats()).forEach(s=>{if(s.type==='inbound-rtp'){if(s.kind==='video')v=s.framesDecoded;else a=s.totalAudioEnergy||0}});return[v,a]}"
    x = await w.evaluate(fr)
    await asyncio.sleep(2)
    y = await w.evaluate(fr)
    check("video keeps moving", y[0] - x[0] > 10, (x, y))
    check("the phone says Quiet with a healthy nursery", await wait_for(w, "/Quiet/.test(document.querySelector('#pH').textContent)", 8000))
    # the microphone hears crying: the real detector, not a test hook
    await n.do("amp", v=.35)
    t = time.time()
    st = await n.until(lambda s: s["st"] == "cry", 12)
    check("the native detector recognises a loud cry-like sound", st, await n.do("state"))
    check("the web phone shows Crying", await wait_for(w, "__lullo.C.st==='cry'", 4000))
    print(f"      crying decided {time.time() - t:.1f} s after the sound began")
    # every control
    for m, f, name in (({"t": "snd", "k": "rain"}, lambda s: s["play"] == "rain" and s["synth"] and s["by"], "plays rain on the nursery"), ({"t": "vol", "v": 25}, lambda s: s["vol"] == 25, "sets the volume"), ({"t": "timer", "v": 15}, lambda s: s["timer"] == 15, "sets the timer"),
                       ({"t": "light", "c": "sea", "b": 40}, lambda s: s["light"] == 40 and s["colour"] == "sea", "sets the night light"), ({"t": "auto", "v": True}, lambda s: s["auto"], "turns on auto-soothe"), ({"t": "duty", "on": True}, lambda s: s["duty"], "takes duty"), ({"t": "flip"}, lambda s: s["flips"] == 1, "switches the camera"), ({"t": "stop"}, lambda s: not s.get("play"), "stops the sound")):
        await w.evaluate("m=>__lullo.C.conn.send(m)", m)
        check("web phone " + name, await n.until(f, 5), await n.do("state"))
        await asyncio.sleep(.6)
    await n.do("amp", v=0)
    check("auto-soothe or not, the state returns to quiet after 20 s of silence", await n.until(lambda s: s["st"] == "quiet", 40))
    # quality
    await w.evaluate("__lullo.C.conn.send({t:'qm',m:'low'})")
    st = await n.until(lambda s: s["limits"] and s["limits"][0] == [250000, 15, 2], 6)
    check("Data saver limits this phone's stream", st, await n.do("state"))
    await w.evaluate("__lullo.C.conn.send({t:'qm',m:'audio'})")
    check("Audio only detaches the camera, not the microphone", await n.until(lambda s: s["sending"] == [[False, True]], 6))
    await w.evaluate("__lullo.C.conn.send({t:'qm',m:'auto'})")
    check("and Automatic brings the picture back", await n.until(lambda s: s["sending"] == [[True, True]], 6))
    # a dead microphone is never Quiet
    await n.do("media", cam=1, mic=2)
    check("a dead microphone reaches the phone as a warning, not Quiet", await wait_for(w, "/Sound unavailable/.test(document.querySelector('#pH').textContent)", 9000) and "Microphone" in (await n.do("state"))["warning"])
    await n.do("media", cam=1, mic=1)
    # a covered camera
    flat = base64.b64encode(bytes([120]) * 48 * 27).decode()
    for _ in range(23):
        await n.do("picture", g=flat)
        await asyncio.sleep(.5)
    check("a featureless picture is reported as possibly covered, not as an alarm", (await n.do("state"))["covered"] == "flat" and await wait_for(w, "__lullo.C.ob==='flat'", 3000))
    # restart: pairing survives
    await n.do("restart")
    check("after a nursery restart the phone reconnects by itself", await wait_for(w, "__lullo.C.auth&&!__lullo.C.lost", 60000) and (await n.do("state"))["devices"], await n.do("state"))
    me = (await n.do("state"))["devices"][0]["id"]
    await n.do("remove", id=me)
    check("removing it on the nursery ends its access at once", await wait_for(w, "!__lullo.C.auth", 5000) and not (await n.do("state"))["devices"])
    check("no errors", not errors and clean(n), (errors + n.err)[:5])
    await n.quit()


async def g_ncare(b):
    errors = []
    n = await nstart()
    w = await wphone(b, errors, "owner")
    await n.take(w)
    await wait_for(w, "__lullo.C.auth", 20000)
    check("the web phone syncs an empty diary from the native nursery", await wait_for(w, "__lullo.PC.ready||__lullo.PC.synced||!!__lullo.PC.ep", 8000), await w.evaluate("Object.keys(__lullo.PC)"))
    now = int(time.time() * 1000)
    await w.evaluate("window.R=[];(()=>{const c=__lullo.C.conn;c.on('data',d=>{if(d&&['cok','cno','care','profs','nope'].includes(d.t))R.push(d)})})()")
    op = [0]

    async def ask(m, page=w):
        op[0] += 1
        o = f"TESTOP{op[0]:04d}"
        await page.evaluate("m=>__lullo.C.conn.send(m)", {**m, "op": o})
        for _ in range(40):
            r = await page.evaluate("o=>R.find(d=>d.op===o)||null", o)
            if r:
                return r
            await asyncio.sleep(.1)
        return {}

    rid = lambda i: f"RECORD{i:010d}"
    r = await ask({"t": "cput", "r": {"id": rid(1), "k": "bottle", "t": now, "mk": "formula", "ml": 90}})
    check("a bottle is accepted and saved", r.get("t") == "cok" and any(x["id"] == rid(1) and x["ml"] == 90 for x in await n.do("rows")), r)
    r = await ask({"t": "cput", "r": {"id": rid(1), "k": "bottle", "t": now, "mk": "formula", "ml": 80}, "b": 9999})
    check("an edit of an old version is refused as a conflict with the saved copy", r.get("why") == "conflict" and r["r"]["ml"] == 90, r)
    await ask({"t": "cput", "r": {"id": rid(2), "k": "sleep", "t": now, "ca": "nap", "e": 0}})
    r = await ask({"t": "cput", "r": {"id": rid(3), "k": "sleep", "t": now, "ca": "nap", "e": 0}})
    check("a second running sleep timer is refused", r.get("why") == "running", r)
    r = await ask({"t": "ctmr", "id": rid(2), "a": "stop"})
    check("a timer stops", r.get("t") == "cok" and next(x for x in await n.do("rows") if x["id"] == rid(2))["e"] > 0)
    r = await ask({"t": "cput", "r": {"id": rid(4), "k": "pump", "t": now, "sd": "B", "l": 60, "r": 50, "iv": "freezer"}})
    rows = await n.do("rows")
    milk = [x for x in rows if x["k"] == "milk"]
    check("pumped milk goes into the inventory", len(milk) == 1 and milk[0]["ml"] == 110 and milk[0]["st"] == "freezer", milk)
    mid = milk[0]["id"]
    r1, r2, r3 = await ask({"t": "cmilk", "id": mid, "a": "thaw"}), await ask({"t": "cmilk", "id": mid, "a": "move", "st": "freezer"}), await ask({"t": "cmilk", "id": mid, "a": "use", "ml": 500})
    check("milk thaws, is never refrozen and never goes negative", r1.get("t") == "cok" and r2.get("why") == "refreeze" and r3.get("why") == "amount", (r1, r2, r3))
    r = await ask({"t": "cput", "r": {"id": rid(5), "k": "epi", "t": now, "pk": "cry"}})
    check("a phone can't write a detected episode", r.get("why") == "kind", r)
    r = await ask({"t": "cput", "r": {"id": rid(6), "k": "note", "t": now + 86400000, "n": "x"}})
    check("an entry in the future is refused", r.get("why") == "time", r)
    # storage failure: refused and not shown as saved
    await n.do("disk", full=True)
    r = await ask({"t": "cput", "r": {"id": rid(7), "k": "note", "t": now, "n": "lost?"}})
    await n.do("disk", full=False)
    check("a storage failure is reported, not hidden", r.get("why") == "storage" and not any(x["id"] == rid(7) for x in await n.do("rows")), r)
    r = await ask({"t": "cput", "r": {"id": rid(7), "k": "note", "t": now, "n": "kept"}})
    check("and the same entry can be saved afterwards", r.get("t") == "cok", r)
    # second baby, and a limited parent
    await w.evaluate("__lullo.C.conn.send({t:'pedit',a:'add',n:'Sam'})")
    st = await n.until(lambda s: "Sam" in s["babies"], 5)
    check("an owner adds a second baby", st)
    p = await Phone().start()
    inv = await n.do("invite", role="parent")
    await p.do("join", link=inv["link"])
    st = await n.until(lambda s: s["asking"], 20)
    await n.do("accept", rid=st["asking"][0]["rid"])
    c = await p.care(lambda c: c["ready"] and len(c["recs"]) >= 5, 15)
    check("a native parent gets the same diary from the native nursery", c and not any("bp" in x or "aki" in x for x in c["recs"]), await p.do("care"))
    pid = (await p.do("state"))["me"]
    bid = await w.evaluate("R.filter(d=>d.t==='profs').pop().list.find(x=>x.n==='Sam').id")
    await w.evaluate("([id,b])=>__lullo.C.conn.send({t:'pacc',id,pr:[b]})", [pid, bid])
    c = await p.care(lambda c: c["babies"] == ["Sam"] and not c["recs"], 8)
    check("limited to Sam, that parent loses the other baby's entries at once", c, await p.do("care"))
    await p.do("raw", pc="x", d="{}")
    # a sound played for over ten seconds and a detected episode are recorded
    await w.evaluate("__lullo.C.conn.send({t:'snd',k:'shush'})")
    await n.do("amp", v=.35)
    await n.until(lambda s: s["st"] == "cry", 12)
    await asyncio.sleep(3)
    await n.do("amp", v=0)
    await n.until(lambda s: s["st"] == "quiet", 40)
    await w.evaluate("__lullo.C.conn.send({t:'stop'})")
    await asyncio.sleep(1)
    rows = await n.do("rows")
    ep = [x for x in rows if x["k"] == "epi"]
    check("the crying episode is recorded with the sound that played", len(ep) == 1 and ep[0]["pk"] == "cry" and ep[0].get("sd") == ["shush"] and 1500 < ep[0]["e"] - ep[0]["t"] < 12000, ep)
    check("and the soothing session with who started it", [x["s"] for x in rows if x["k"] == "sth"] == ["shush"], rows)
    r = await ask({"t": "cfb", "id": ep[0]["id"] if ep else rid(9), "o": ["held"]})
    check("feedback is kept on the episode", r.get("t") == "cok" and next(x for x in await n.do("rows") if x["k"] == "epi").get("o") == ["held"], r)
    # restart, backup, restore into a new nursery, and into the web nursery
    before = sorted(json.dumps(x, sort_keys=True) for x in await n.do("rows"))
    await n.do("restart")
    after = sorted(json.dumps(x, sort_keys=True) for x in await n.do("rows"))
    check("the diary survives an app restart unchanged", before == after and (await n.do("state"))["care"] == len(before))
    bak = await n.do("backup")
    m = await nstart()
    msg = await m.do("restore", text=bak)
    check("a backup restores on another native nursery with both babies", f"{len(before)} entries restored" in msg and "Sam" in (await m.do("state"))["babies"], msg)
    check("a broken file changes nothing", "isn’t a Lullo care backup" in await m.do("restore", text="{}"))
    wn, _ = await nursery(b, errors)
    if await wait_for(wn, "!!document.querySelector('#nResL input')", 3000):
        await wn.evaluate("()=>{const x=document.querySelector('#nursery');x.dataset.step='done'}")
        await wn.set_input_files("#nResL input", files=[{"name": "b.json", "mimeType": "application/json", "buffer": bak.encode()}])
        await confirm_ok(wn)
    check("and on a web nursery, with both babies", await wait_for(wn, f"document.querySelector('#nResT').textContent.includes('{len(before)} entries restored')&&__lullo.N.bp.list.some(x=>x.n==='Sam')", 6000), await wn.text_content("#nResT"))
    await n.do("clear")
    check("clearing the diary on the nursery clears it", (await n.do("state"))["care"] == 0)
    check("no errors", not errors and clean(n) and clean(p) and clean(m), (errors + n.err + p.err + m.err)[:5])
    for x in (n, p, m):
        await x.quit()


async def g_nnative(b):
    n = await nstart()
    p = await Phone().start()
    inv = await n.do("invite", role="parent")
    await p.do("typed", room=inv["room"], code=inv["code"])
    st = await n.until(lambda s: s["asking"], 20)
    check("a native phone asks the native nursery with typed codes", st)
    await n.do("accept", rid=st["asking"][0]["rid"])
    st = await p.until(lambda s: s["live"] and (s.get("fps") or 0) > 5 and s["word"] == "Quiet", 25)
    check("it sees live video", st, await p.do("state"))
    if st:
        print(f"      {st['w']} px wide, {st['fps']:.0f} fps, {st['kbps']:.0f} kbit/s")
    await p.do("talk", on=True)
    check("talk-back is heard on the nursery only after its call is confirmed", await n.until(lambda s: s["hearing"], 8))
    await p.do("talk", on=False)
    check("and stops on release", await n.until(lambda s: not s["hearing"], 5))
    # the phone vanishes while talking: talk-back ends by itself
    await p.do("talk", on=True)
    await n.until(lambda s: s["hearing"], 8)
    p.p.kill()
    t = time.time()
    st = await n.until(lambda s: not s["hearing"], 8)
    check("if the phone vanishes while talking, talk-back ends within 6 s", st and time.time() - t < 6, time.time() - t)
    check("and the phone is dropped", await n.until(lambda s: not s["watching"], 20))
    # the phone's alarm when a native nursery dies
    q = await Phone(p.dir).start()
    await q.do("resume")
    await q.until(lambda s: s["live"], 30)
    await q.do("alarms")
    n.p.kill()
    st = await q.until(lambda s: s["lost"], 15)
    check("a killed native nursery raises the lost alarm", st and "LOST" in await q.do("alarms"), await q.do("state"))
    m = await nstart(n.dir)
    check("and the phone returns by itself when it is started again", await q.until(lambda s: s["live"] and not s["lost"], 60), await q.do("state"))
    # access that has ended
    await m.do("removeAll")
    st = await q.until(lambda s: s["link"] == "STOPPED", 6)
    check("Remove all phones ends every session and changes the room code", st and not (await m.do("state"))["devices"] and (await m.do("state"))["room"] != inv["room"], st)
    check("no errors", clean(q) and clean(m) and clean(n), (q.err + m.err + n.err)[:5])
    await q.quit()
    await m.quit()


async def g_nattack(b):
    n = await nstart()
    room = (await n.do("state"))["room"]
    ID = "lullo-" + room.lower()

    async def bad(conn=True):
        a = await (await context(b)).new_page()
        await a.goto(e2e.BASE + "tests/attacker.html")
        await a.evaluate("atk.open('127.0.0.1',9000)")
        if conn:
            await a.evaluate("id=>atk.connect(id)", ID)
        return a

    a = await bad()
    await asyncio.sleep(2)
    t = set(await a.evaluate("atk.types()"))
    check("the room code alone gets only a challenge: no state, video or history", t <= {"chal"} and "chal" in t and await a.evaluate("atk.calls") == 0, t)
    await a.evaluate("atk.send({t:'csync',seq:0})")
    await asyncio.sleep(1)
    check("a message before authentication ends the connection", not await a.evaluate("atk.isOpen()"))
    a = await bad()
    await a.evaluate("r=>atk.auth({room:r})", room)
    d = await a.evaluate("atk.waitFor('deny')")
    check("an unknown device is refused", d and d["why"] == "unknown", d)
    a = await bad()
    inv = await n.do("invite", role="parent")
    await a.evaluate("([r,i])=>atk.auth({room:r,inv:i,badFp:true})", [room, inv["code"]])
    d = await a.evaluate("atk.waitFor('deny')")
    check("a signature for another connection is refused (relayed or replayed login)", d and d["why"] == "signature", d)
    a = await bad()
    k = await a.evaluate("atk.key().then(()=>{const c=atk.pub;return c})")
    a2 = await bad()
    await a2.evaluate("([r,i,pk])=>atk.auth({room:r,inv:i,pk})", [room, inv["code"], k])
    d = await a2.evaluate("atk.waitFor('deny')")
    check("claiming someone else's public key is refused", d and d["why"] == "signature", d)
    a = await bad()
    await a.evaluate("r=>atk.auth({room:r,inv:'WRONGCODE1'})", room)
    d = await a.evaluate("atk.waitFor('deny')")
    check("a wrong invite code is refused", d and d["why"] == "invite", d)
    # a real viewer with a modified client
    v = await bad()
    inv = await n.do("invite", role="viewer")
    await v.evaluate("([r,i])=>atk.auth({room:r,inv:i,name:'Viewer'})", [room, inv["code"]])
    st = await n.until(lambda s: s["asking"], 8)
    t = set(await v.evaluate("atk.types()"))
    check("with a valid invite it still gets nothing before Accept", st and t <= {"chal", "wait"} and await v.evaluate("atk.calls") == 0, t)
    b2 = await bad()
    await b2.evaluate("([r,i])=>atk.auth({room:r,inv:i})", [room, inv["code"]])
    d = await b2.evaluate("atk.waitFor('deny')")
    check("an invite works once", d and d["why"] == "invite", d)
    await n.do("accept", rid=st["asking"][0]["rid"])
    await v.evaluate("atk.waitFor('hello')")
    h = await v.evaluate("atk.last('hello')")
    check("a viewer gets no history", h and h["events"] == [] and h["logs"] == [] and h["moves"] == [], h)
    await asyncio.sleep(3)
    x = await v.evaluate("atk.inBytes()")
    check("no camera or microphone data is sent before the call is confirmed", x["video"] < 200 and x["audio"] < 200 and (await n.do("state"))["sending"] == [], x)
    await v.evaluate("(()=>{const[l,r]=atk.fps(atk.call);atk.send({t:'mfp',id:atk.call.connectionId,l:r,r:l})})()")
    await asyncio.sleep(1)
    st = await n.do("state")
    check("a wrong confirmation closes the call without media", st["sending"] == [] and "call fingerprint mismatch" in st["notes"], st["notes"])
    vol = st["vol"]
    for m in ({"t": "vol", "v": 99}, {"t": "csync", "seq": 0}, {"t": "devs"}, {"t": "mkinv", "role": "owner"}, {"t": "sactl", "a": "on"}, {"t": "pedit", "a": "add", "n": "X"}, {"t": "talk", "on": True}, {"t": "clearlog"}):
        await v.evaluate("m=>atk.send(m)", m)
        await asyncio.sleep(.15)
    await asyncio.sleep(1)
    st = await n.do("state")
    t = await v.evaluate("atk.log.filter(x=>x&&x.t==='nope').length")
    check("a viewer's controls, history, device and invite requests are all refused on the nursery", st["vol"] == vol and st["babies"] == ["Baby"] and t == 8 and not await v.evaluate("atk.last('care')||atk.last('devs')||atk.last('inv')"), (t, st["babies"]))
    for m in ("{t:'vol',v:'99'}", "{t:'vol',v:1,x:1}", "{t:'constructor'}", "JSON.parse('{\"t\":\"vol\",\"v\":3,\"__proto__\":{\"a\":1}}')", "{t:'name',name:'<img>'}", "{t:'name',name:'x'.repeat(5000)}", "[]", "5"):
        await v.evaluate(f"atk.send({m})")
    await asyncio.sleep(1)
    st = await n.do("state")
    check("malformed, oversized and prototype-polluting messages change nothing", st["vol"] == vol and st["devices"][0]["name"] == "Viewer" and clean(n), st["notes"][-6:])
    await v.evaluate("for(let i=0;i<400;i++)atk.send({t:'ping'})")
    await asyncio.sleep(1.5)
    st = await n.do("state")
    check("a flood ends that connection and the nursery keeps running", not await v.evaluate("atk.isOpen()") and st["online"] and "flood" in st["notes"], st["notes"][-4:])
    # junk connections can't keep a paired phone out
    js = []
    for _ in range(6):
        js.append(await bad())
    p = await Phone().start()
    inv = await n.do("invite", role="parent")
    await p.do("join", link=inv["link"])
    st = await n.until(lambda s: s["asking"], 25)
    check("junk connections can't keep a real phone out", st, await n.do("state"))
    if st:
        await n.do("reject", rid=st["asking"][0]["rid"])
        st = await p.until(lambda s: s["link"] == "STOPPED", 8)
        check("a rejected phone is told so and gets nothing", st and "didn’t accept" in st["msg"], await p.do("state"))
    # guessing invites locks out
    why = []
    for _ in range(9):
        a = await bad()
        await a.evaluate("r=>atk.auth({room:r,inv:'GUESSGUESS'})", room)
        d = await a.evaluate("atk.waitFor('deny')")
        why.append(d and d["why"])
        await a.context.close()
    check("guessing invite codes is locked out", why[-1] == "busy" and why[0] in ("invite", "busy"), why)
    check("no errors in the native core", clean(n) and clean(p), (n.err + p.err)[:5])
    await n.quit()
    await p.quit()


GROUPS = {"pair": g_pair, "control": g_control, "care": g_care, "loss": g_loss, "attack": g_attack, "nweb": g_nweb, "ncare": g_ncare, "nnative": g_nnative, "nattack": g_nattack}


async def main():
    want = sys.argv[1:] or list(GROUPS)
    async with async_playwright() as pw:
        kw = {"executable_path": os.environ["CHROME"]} if os.environ.get("CHROME") else {}
        b = await pw.chromium.launch(args=["--use-fake-ui-for-media-stream", "--use-fake-device-for-media-stream", "--autoplay-policy=no-user-gesture-required"], **kw)
        for g in want:
            print(f"\n== native: {g} ==")
            t = time.time()
            try:
                await GROUPS[g](b)
            except Exception as e:
                check(f"{g} finished", False, repr(e)[:600])
            print(f"      {time.time() - t:.0f} s")
        await b.close()
    bad = [n for n, ok in RES if not ok]
    print(f"\n{len(RES) - len(bad)} of {len(RES)} native interop checks passed")
    if bad:
        print("failed: " + "; ".join(bad))
        sys.exit(1)


if __name__ == "__main__":
    asyncio.run(main())
