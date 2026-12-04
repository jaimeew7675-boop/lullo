"""End-to-end tests for Lullo.

Drives a nursery and a parent phone in separate browser contexts using Chrome's
fake camera and microphone. Run through tests/run.sh, which starts a local
PeerJS server (127.0.0.1:9000) and a static server (127.0.0.1:8080).

Usage: python3 tests/e2e.py [pairing|camera|update|security ...]   (default: all)
       python3 tests/e2e.py live   (real CDN and PeerJS cloud; needs internet.
                                   LULLO_LIVE=<url> picks the page, default the local server)
"""
import asyncio
import os
import re
import sys
from pathlib import Path

from playwright.async_api import async_playwright

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "tests" / "out"
NM = ROOT / "node_modules"
BASE = os.environ.get("LULLO_URL", "http://127.0.0.1:8080/")
PEER = os.environ.get("LULLO_PEER", "127.0.0.1:9000")
ARGS = ["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream",
        "--autoplay-policy=no-user-gesture-required"]
SRC = (ROOT / "index.html").read_text()
VER = re.search(r"const VER='([^']+)'", SRC).group(1)
NEWER = "9999.99.99-test"

failures = []
NTFY_POSTS = []  # bodies the app sent to ntfy.sh (mocked)


def check(name, ok, detail=""):
    print(("PASS  " if ok else "FAIL  ") + name + (f"  [{detail}]" if detail else ""))
    if not ok:
        failures.append(name)


def url(extra=""):
    return f"{BASE}?peer={PEER}{extra}"


async def context(browser, w=1280, h=800, gum_patch=None, newer=None, ua=None):
    """A browser context with CDN libraries served from node_modules.

    gum_patch: JS run inside a getUserMedia wrapper (argument `c`), to simulate failures.
    newer: dict {'on': bool}; when on, update checks see a newer VER on the server.
    """
    ctx = await browser.new_context(viewport={"width": w, "height": h}, user_agent=ua,
                                    has_touch=bool(ua), permissions=["camera", "microphone"])

    cors = {"Access-Control-Allow-Origin": "*"}  # the scripts load with crossorigin + integrity, like jsDelivr

    async def cdn(route):
        u = route.request.url
        if "peerjs" in u:
            await route.fulfill(path=str(NM / "peerjs/dist/peerjs.min.js"), content_type="application/javascript", headers=cors)
        elif "qrcode-generator" in u:
            await route.fulfill(path=str(NM / "qrcode-generator/qrcode.js"), content_type="application/javascript", headers=cors)
        elif u.startswith("https://ntfy.sh/"):
            if route.request.method == "POST":
                NTFY_POSTS.append(route.request.post_data or "")
            await route.fulfill(body="{}", content_type="application/json", headers=cors)
        else:
            await route.abort()  # fonts etc.: not needed offline
    await ctx.route("https://**/*", cdn)

    if newer is not None:
        async def update_check(route):
            body = SRC.replace(f"const VER='{VER}'", f"const VER='{NEWER}'") if newer["on"] else SRC
            await route.fulfill(body=body, content_type="text/html")
        await ctx.route("**/*check=*", update_check)

    if gum_patch:
        await ctx.add_init_script(
            "(()=>{const g=navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);"
            "navigator.mediaDevices.getUserMedia=async c=>{" + gum_patch + ";return g(c)}})()")
    return ctx


def watch_errors(page, tag, sink):
    page.on("pageerror", lambda e: sink.append(f"{tag}: {e}"))
    page.on("console", lambda m: sink.append(f"{tag} console: {m.text}")
            if m.type == "error" and "ERR_FAILED" not in m.text else None)


async def start_nursery(page):
    await page.goto(url())
    await page.click("#goN")
    await page.wait_for_timeout(3500)
    return (await page.text_content("#ncode")).replace("-", "")


async def connect_phone(page, code):
    await page.goto(url(f"&room={code}"))
    await page.click("#pform button")
    await page.wait_for_timeout(6000)


async def test_pairing(browser):
    print("\n== Pairing, controls and connection loss ==")
    errors = []
    nctx = await context(browser)
    pctx = await context(browser, 390, 844)
    n, p = await nctx.new_page(), await pctx.new_page()
    watch_errors(n, "nursery", errors)
    watch_errors(p, "phone", errors)

    code = await start_nursery(n)
    check("nursery makes a 12-character code", len(code) == 12, code)
    check("QR code is drawn", await n.evaluate("!!document.querySelector('#qr svg')"))
    check("nursery is ready to pair", await n.text_content("#linkT") == "Ready to pair")
    check("camera picker lists a camera", await n.evaluate("document.querySelectorAll('#camSel option').length") >= 1)
    check("computer shows the camera and microphone pickers", await n.is_visible(".devs"))
    await n.screenshot(path=str(OUT / "nursery-setup.png"))

    await connect_phone(p, code)
    check("phone connects", await p.text_content("#linkT") == "Connected")
    check("phone receives video", await p.evaluate("document.querySelector('#pv').videoWidth") > 0)
    check("nursery sees the phone", "1 phone" in await n.text_content("#nPar"))

    await p.click('[data-item="sound:white"]')
    await p.wait_for_timeout(1500)
    check("phone starts white noise on the nursery", "White noise" in await p.text_content("#playS"))
    await p.click("#stopB")
    await p.wait_for_timeout(1500)
    check("phone stops the sound", "Nothing playing" in await p.text_content("#playS"))

    await p.click("[data-pl=lilac]")
    await p.wait_for_timeout(1000)
    lc = (await n.evaluate("getComputedStyle(document.documentElement).getPropertyValue('--lc')")).strip()
    check("night light colour reaches the nursery", lc == "#c9a8ff", lc)

    # Hold to talk: the first press only asks for the microphone; the next hold talks.
    await p.click("#talkB")
    await p.wait_for_timeout(1200)
    box = await p.locator("#talkB").bounding_box()
    await p.mouse.move(box["x"] + 20, box["y"] + 20)
    await p.mouse.down()
    await p.wait_for_timeout(3000)
    check("hold-to-talk audio reaches the nursery", await n.evaluate("!!document.querySelector('#talkA').srcObject"))
    check("talking overlay shows while holding", await p.is_visible("#talkO"))
    await p.mouse.up()
    await p.wait_for_timeout(500)
    check("talking stops on release", not await p.is_visible("#talkO"))

    for tab in ("night", "set", "soothe"):
        await p.click(f"[data-tab={tab}]")
        await p.wait_for_timeout(300)
        check(f"tab '{tab}' opens", await p.is_visible(f"#tab-{tab}"))
    await p.screenshot(path=str(OUT / "phone-watching.png"))

    await n.click("#startN")
    await n.wait_for_timeout(800)
    check("night screen opens", await n.is_visible("#nmon"))
    await n.mouse.click(400, 300)
    await n.wait_for_timeout(500)
    check("tapping the night screen shows controls", await n.is_visible("#nctl"))

    await n.close()
    await p.wait_for_timeout(11000)
    check("phone raises the lost-connection banner", await p.is_visible("#lostB"))
    check("phone status says connection lost", await p.text_content("#linkT") == "Connection lost")
    check("no script errors", not errors, "; ".join(errors[:3]))
    await nctx.close()
    await pctx.close()


CAMERA_CASES = {
    "blocked camera": ("if(c.video){const e=new Error('Requested device not found');e.name='NotFoundError';throw e}",
                       "sound-only"),
    "webcam rejects strict settings": ("if(c.video&&typeof c.video==='object'){const e=new Error('x');e.name='OverconstrainedError';throw e}",
                                       "video"),
    "no microphone": ("if(c.audio){const e=new Error('Requested device not found');e.name='NotFoundError';throw e}",
                      "video, no mic"),
    "permission refused": ("{const e=new Error('Permission denied');e.name='NotAllowedError';throw e}",
                           "error"),
}


async def test_camera(browser):
    print("\n== Camera failure modes ==")
    for name, (patch, expect) in CAMERA_CASES.items():
        errors = []
        nctx = await context(browser, gum_patch=patch)
        n = await nctx.new_page()
        watch_errors(n, "nursery", errors)
        code = await start_nursery(n)
        wait_hidden = await n.evaluate("document.querySelector('#nWait').hidden")
        wait_text = await n.evaluate("document.querySelector('#nWait').innerText")
        if expect == "sound-only":
            pctx = await context(browser, 390, 844)
            p = await pctx.new_page()
            await connect_phone(p, code)
            check(f"{name}: nursery explains and keeps sound", "No camera available" in wait_text and "Try again" in wait_text)
            check(f"{name}: phone says sound only", "Sound only" in await p.text_content("#pwaitT"))
            await pctx.close()
        elif expect == "video":
            check(f"{name}: falls back to a plain request and shows video", wait_hidden)
        elif expect == "video, no mic":
            check(f"{name}: video still works", wait_hidden)
            check(f"{name}: warns that cry detection is off", "No microphone" in await n.text_content("#nMsg"))
        else:
            check(f"{name}: explains and offers Try again", "permission was refused" in wait_text and "Try again" in wait_text)
        check(f"{name}: no script errors", not errors, "; ".join(errors[:3]))
        await n.screenshot(path=str(OUT / f"camera-{name.replace(' ', '-')}.png"))
        await nctx.close()


async def test_update(browser):
    print("\n== Auto-update ==")
    newer = {"on": True}
    ctx = await context(browser, newer=newer)
    pg = await ctx.new_page()
    await pg.goto(url("&room=ABCDABCDABCD"))
    await pg.wait_for_timeout(4000)
    check("idle device reloads into the newer version", f"v={NEWER}" in pg.url, pg.url)
    check("pairing code survives the update", await pg.input_value("#pcode") == "ABCD-ABCD-ABCD")
    await ctx.close()

    newer["on"] = False
    nctx = await context(browser, newer=newer)
    n = await nctx.new_page()
    code = await start_nursery(n)
    newer["on"] = True
    await n.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
    await n.wait_for_timeout(2500)
    check("monitoring nursery does not reload", "v=" not in n.url)
    check("monitoring nursery shows the update banner", await n.is_visible("#upd"))

    newer["on"] = False
    pctx = await context(browser, 390, 844, newer=newer)
    p = await pctx.new_page()
    await connect_phone(p, code)
    newer["on"] = True
    await p.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
    await p.wait_for_timeout(2500)
    check("watching phone keeps its video", await p.evaluate("document.querySelector('#pv').videoWidth") > 0)
    check("watching phone shows the update banner", await p.is_visible("#upd"))
    await p.click("[data-tab=set]")
    await p.click("#discB")
    await p.wait_for_timeout(2500)
    check("phone updates after Disconnect", f"v={NEWER}" in p.url, p.url)
    await nctx.close()
    await pctx.close()


async def test_security(browser):
    print("\n== Security and recovery ==")
    # Try again after a refused permission must start everything, including cry detection.
    errors = []
    nctx = await context(browser, gum_patch="if(!window.__camOK){const e=new Error('Permission denied');e.name='NotAllowedError';throw e}")
    n = await nctx.new_page()
    watch_errors(n, "nursery", errors)
    await start_nursery(n)
    await n.evaluate("window.__camOK=true")
    await n.click("#retryCam")
    await n.wait_for_timeout(4000)
    check("Try again after refusal: nursery becomes ready to pair", await n.text_content("#linkT") == "Ready to pair")
    p_ctx = await context(browser, 390, 844)
    p = await p_ctx.new_page()
    watch_errors(p, "phone", errors)
    await connect_phone(p, (await n.text_content("#ncode")).replace("-", ""))
    check("Try again after refusal: phone gets video", await p.evaluate("document.querySelector('#pv').videoWidth") > 0)
    lv = await p.evaluate("new Promise(r=>{const c=document.querySelector('#pwave'),a=c.toDataURL();setTimeout(()=>r(c.toDataURL()!==a),1500)})")
    check("Try again after refusal: sound levels reach the phone (cry detection running)", lv)
    check("Try again after refusal: no script errors", not errors, "; ".join(errors[:3]))
    await p_ctx.close()
    await nctx.close()

    # Libraries carry integrity hashes; a tampered copy must be refused.
    ctx = await browser.new_context(permissions=["camera", "microphone"])

    async def bad_cdn(route):
        await route.fulfill(body="window.Peer=function(){};window.qrcode=function(){}", content_type="application/javascript",
                            headers={"Access-Control-Allow-Origin": "*"})
    await ctx.route("https://**/*", bad_cdn)
    pg = await ctx.new_page()
    await pg.goto(url())
    check("tampered CDN library is blocked", await pg.is_visible("#nolib"))
    await ctx.close()

    # On the real site, ?peer= must not redirect signalling to another server.
    ctx = await browser.new_context(permissions=["camera", "microphone"])
    seen = []

    async def fake_site(route):
        u = route.request.url
        seen.append(u)
        if u.startswith("https://lullo.test/"):
            await route.fulfill(body=SRC, content_type="text/html")
        elif "peerjs@" in u:
            await route.fulfill(path=str(NM / "peerjs/dist/peerjs.min.js"), content_type="application/javascript",
                                headers={"Access-Control-Allow-Origin": "*"})
        elif "qrcode-generator" in u:
            await route.fulfill(path=str(NM / "qrcode-generator/qrcode.js"), content_type="application/javascript",
                                headers={"Access-Control-Allow-Origin": "*"})
        else:
            await route.abort()
    await ctx.route("**/*", fake_site)
    pg = await ctx.new_page()
    pg.on("websocket", lambda ws: seen.append(ws.url))
    await pg.goto(f"https://lullo.test/?peer={PEER}")
    await pg.click("#goN")
    await pg.wait_for_timeout(3000)
    check("?peer= in a link is ignored outside a local test page",
          not any(u.split("/")[2] == PEER for u in seen) and any("0.peerjs.com" in u for u in seen))
    check("pairing QR link carries no ?peer=", "peer=" not in await pg.evaluate("document.querySelector('#qr').innerHTML") and
          await pg.evaluate("location.search") == f"?peer={PEER}")
    await ctx.close()


async def test_live(browser):
    """Real CDN libraries (integrity-checked) and the PeerJS cloud server, no ?peer=."""
    live = os.environ.get("LULLO_LIVE", BASE)
    print(f"\n== Live services: {live} ==")
    errors = []
    nctx = await browser.new_context(viewport={"width": 1280, "height": 800}, permissions=["camera", "microphone"])
    pctx = await browser.new_context(viewport={"width": 390, "height": 844}, permissions=["camera", "microphone"])
    n, p = await nctx.new_page(), await pctx.new_page()
    for pg, tag in ((n, "nursery"), (p, "phone")):
        pg.on("pageerror", lambda e, t=tag: errors.append(f"{t}: {e}"))
        pg.on("console", lambda m, t=tag: errors.append(f"{t} console: {m.text}")
              if m.type == "error" and "fonts.g" not in m.text and "ERR_TUNNEL" not in m.text else None)
    await n.goto(live)
    ver = await n.evaluate("(document.querySelector('#verH')||{}).textContent")
    check("live: libraries load from the CDN", not await n.is_visible("#nolib"), ver)
    await n.click("#goN")
    for _ in range(30):
        if await n.text_content("#linkT") == "Ready to pair":
            break
        await n.wait_for_timeout(1000)
    check("live: nursery registers with the PeerJS cloud", await n.text_content("#linkT") == "Ready to pair")
    code = (await n.text_content("#ncode")).replace("-", "")
    await p.goto(live.split("?")[0] + "?room=" + code)
    await p.click("#pform button")
    for _ in range(30):
        if await p.evaluate("document.querySelector('#pv').videoWidth") > 0:
            break
        await p.wait_for_timeout(1000)
    check("live: phone connects", await p.text_content("#linkT") == "Connected")
    check("live: phone receives video", await p.evaluate("document.querySelector('#pv').videoWidth") > 0)
    await p.click('[data-item="sound:rain"]')
    await p.wait_for_timeout(2000)
    check("live: phone starts a sound on the nursery", "Soft rain" in await p.text_content("#playS"))
    await p.click("#stopB")
    await p.screenshot(path=str(OUT / "live-phone.png"))
    check("live: no script or security-policy errors", not errors, "; ".join(errors[:3]))
    await nctx.close()
    await pctx.close()


IPAD_UA = ("Mozilla/5.0 (iPad; CPU OS 17_0 like Mac OS X) AppleWebKit/605.1.15 "
           "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1")


async def test_ipad(browser):
    print("\n== Nursery on an iPad ==")
    errors = []
    nctx = await context(browser, 1024, 768, ua=IPAD_UA)
    n = await nctx.new_page()
    watch_errors(n, "ipad", errors)
    await n.goto(url())
    check("iPad home suggests Add to Home Screen", await n.is_visible("#a2hs"))
    code = await start_nursery(n)
    check("iPad hides the camera and microphone pickers", not await n.is_visible(".devs"))
    check("iPad nursery still shows video", await n.evaluate("document.querySelector('#nWait').hidden"))
    check("iPad nursery is ready to pair", await n.text_content("#linkT") == "Ready to pair", code)
    check("iPad nursery: no script errors", not errors, "; ".join(errors[:3]))
    await n.screenshot(path=str(OUT / "nursery-ipad.png"))
    await nctx.close()


ICE_SPY = ("(()=>{window.__ice=[];window.__pcs=[];const R=window.RTCPeerConnection;window.RTCPeerConnection=function(c,...a){"
           "window.__ice.push(JSON.stringify(c||{}));const pc=new R(c,...a);window.__pcs.push(pc);return pc};"
           "window.RTCPeerConnection.prototype=R.prototype})()")
# Incoming video over 3 s on the phone: frames per second and kbit/s.
VIDEO_RATE = """(async()=>{const read=async()=>{let f=0,b=0;for(const pc of window.__pcs){if(pc.connectionState!=='connected')continue;
 (await pc.getStats()).forEach(r=>{if(r.type==='inbound-rtp'&&r.kind==='video'){f+=r.framesDecoded||0;b+=r.bytesReceived||0}})}return[f,b]};
 const a=await read();await new Promise(r=>setTimeout(r,3000));const z=await read();return[(z[0]-a[0])/3,(z[1]-a[1])*8/3000]})()"""


async def test_extras(browser):
    print("\n== Home Screen, movement, duty, care log, summary, alerts, data saver, relay ==")
    errors = []
    NTFY_POSTS.clear()
    nctx = await context(browser)
    actx = await context(browser, 390, 844)
    bctx = await context(browser, 390, 844)
    await bctx.add_init_script(ICE_SPY)
    n, a, b = await nctx.new_page(), await actx.new_page(), await bctx.new_page()
    for pg, tag in ((n, "nursery"), (a, "phone A"), (b, "phone B")):
        watch_errors(pg, tag, errors)

    code = await start_nursery(n)
    man = await n.evaluate("fetch('manifest.webmanifest').then(r=>r.json()).then(j=>j.short_name)")
    icons = await n.evaluate("Promise.all(['icon-180.png','icon-192.png','icon-512.png'].map(f=>fetch(f).then(r=>r.ok&&r.headers.get('content-type').includes('png')))).then(x=>x.every(Boolean))")
    check("Home Screen manifest and icons are served", man == "Lullo" and icons, man)
    check("computer does not show the Add to Home Screen hint", not await n.is_visible("#a2hs"))

    await connect_phone(a, code)
    await a.click("[data-tab=set]")
    await a.fill("#pname", "Sam")
    await a.dispatch_event("#pname", "change")
    await connect_phone(b, code)
    check("two phones connected", "2 phones" in await n.text_content("#nPar"))

    # Movement: Chrome's fake camera shows a moving shape.
    seen_mv = False
    for _ in range(12):
        if "Moved" in await b.text_content("#hist"):
            seen_mv = True
            break
        await b.wait_for_timeout(500)
    check("movement reaches the phones", seen_mv)

    # Parent on duty
    await a.click("#dutySw")
    await a.wait_for_timeout(1200)
    check("phone A shows it is on duty", await a.get_attribute("#dutySw", "aria-checked") == "true")
    check("phone B sees Sam on duty", "Sam on duty" in await b.text_content("#pS"), await b.text_content("#pS"))

    # Care log and summary
    await a.click("[data-tab=night]")
    await a.click("[data-log=feed]")
    await a.wait_for_timeout(1200)
    await b.click("[data-tab=night]")
    hist = await b.text_content("#hist")
    check("feed logged on A shows on B with who logged it", "Feed" in hist and "Sam" in hist, hist[:60])
    check("summary counts the feed", "Feeds1" in (await b.text_content("#stats")).replace(" ", ""))
    check("summary timeline marks the feed", await b.evaluate("document.querySelectorAll('#tbar .lg').length") == 1)
    check("summary timeline marks movement", await b.evaluate("document.querySelectorAll('#tbar .mv').length") >= 1)
    await b.set_viewport_size({"width": 390, "height": 1500})
    await b.screenshot(path=str(OUT / "phone-tonight.png"))
    await b.set_viewport_size({"width": 390, "height": 844})
    await b.click("[data-unlog]")
    await a.wait_for_timeout(1200)
    check("removing a log entry removes it for everyone", "Feed" not in await a.text_content("#hist"))

    # Locked-phone alerts through ntfy (mocked)
    await a.click("[data-tab=set]")
    await a.click("#pushSw")
    await a.wait_for_timeout(800)
    topic = await a.text_content("#topic")
    check("locked-phone alerts show a private topic", await a.is_visible("#pushBox") and topic.startswith("lullo-"), topic)
    await a.click("#testT")
    await a.wait_for_timeout(800)
    check("Send a test posts to ntfy", any(topic in x and "Test alert" in x for x in NTFY_POSTS))
    await n.evaluate("window.__lullo.setSt('cry')")
    await n.wait_for_timeout(1000)
    check("crying sends a locked-phone alert to the phone on duty",
          any(topic in x and "Crying in the nursery" in x for x in NTFY_POSTS))
    await n.evaluate("window.__lullo.setSt('quiet')")
    await a.locator("#tab-set").screenshot(path=str(OUT / "phone-settings.png"))

    # Data saver on B: caps frame rate at 15 and bitrate at 250 kbit/s for this phone only
    fps0, kb0 = await b.evaluate(VIDEO_RATE)
    await b.click("[data-tab=set]")
    await b.click("#qSw")
    await b.wait_for_timeout(2500)
    fps1, kb1 = await b.evaluate(VIDEO_RATE)
    check("data saver lowers frame rate and data use", fps1 <= 16.5 and kb1 <= 320 and fps1 < fps0,
          f"{fps0:.0f} fps {kb0:.0f} kbit/s -> {fps1:.0f} fps {kb1:.0f} kbit/s")
    check("video keeps playing with data saver on", await b.evaluate("document.querySelector('#pv').videoWidth") > 0)

    # Night screen hint
    await n.click("#startN")
    await n.wait_for_timeout(300)
    check("night screen shows a clear hint at first", await n.evaluate("document.querySelector('#nstat').classList.contains('fresh')"))

    # Relay server on B, used on the next connection
    await b.click("summary")
    await b.fill("#tU", "turn:relay.example.com:3478")
    await b.fill("#tN", "user")
    await b.fill("#tP", "secret")
    await b.click("#tS")
    await b.click("#discB")
    await b.wait_for_timeout(800)
    await b.click("#pform button")
    await b.wait_for_timeout(6000)
    check("relay server is added to the connection settings", any("relay.example.com" in x for x in await b.evaluate("window.__ice")))
    check("phone still connects with a relay configured", await b.evaluate("document.querySelector('#pv').videoWidth") > 0)

    check("no script errors", not errors, "; ".join(errors[:3]))
    for c in (nctx, actx, bctx):
        await c.close()


TESTS = {"ipad": test_ipad, "pairing": test_pairing, "camera": test_camera, "update": test_update, "security": test_security,
         "extras": test_extras}
EXTRA = {"live": test_live}


async def main(selected):
    OUT.mkdir(parents=True, exist_ok=True)
    async with async_playwright() as pw:
        browser = await pw.chromium.launch(executable_path=os.environ.get("CHROME") or None, args=ARGS)
        for name in selected:
            await {**TESTS, **EXTRA}[name](browser)
        await browser.close()
    print(f"\n{'All tests passed' if not failures else str(len(failures)) + ' failed: ' + ', '.join(failures)}"
          f"  (index.html version {VER})")
    return 1 if failures else 0


if __name__ == "__main__":
    picked = [a for a in sys.argv[1:] if a in TESTS or a in EXTRA] or list(TESTS)
    sys.exit(asyncio.run(main(picked)))
