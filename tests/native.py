#!/usr/bin/env python3
"""The native apps' shared core against the real web nursery.

A "native phone" (native/core, on a desktop JVM with a real WebRTC stack) joins the web nursery running in Chromium, through a
local PeerJS server. It proves the protocol, media, care sync and security rules match. It is not a test of an iPhone or
Android device: no phone operating system is involved.

    python3 tests/native.py [group ...]        groups: pair, control, care, loss, attack
"""
import asyncio, json, os, pathlib, re, shutil, sys, tempfile, time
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

    def __init__(self, dir=None, infra=None):
        """infra: (lullo-config.json text, the site's origin) to use Lullo's own services instead of the test PeerJS server."""
        self.dir = dir or tempfile.mkdtemp(prefix="lullo-native-")
        self.infra = infra
        self.err = []

    async def start(self):
        env = {k: v for k, v in os.environ.items() if k not in ("_JAVA_OPTIONS",)}
        self.p = await asyncio.create_subprocess_exec("java", "-Xmx400m", "-cp", CP.read_text(), "app.lullo.core.ProbeKt", self.dir, *(["", *self.infra] if self.infra else [SIGNAL]),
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
    check("Audio only never reads as frozen video", not st["frozen"] and st["word"] == "Quiet", st["warnings"])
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
    check("malformed messages change nothing", r and st["word"] == "Quiet" and st["link"] == "CONNECTED" and clean(p), p.err[:5])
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


GROUPS = {"pair": g_pair, "control": g_control, "care": g_care, "loss": g_loss, "attack": g_attack}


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
