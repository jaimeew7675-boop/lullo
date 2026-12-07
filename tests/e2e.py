"""End-to-end tests for Lullo.

Drives a nursery and a parent phone in separate browser contexts using Chrome's
fake camera and microphone. Run through tests/run.sh, which starts a local
PeerJS server (127.0.0.1:9000) and a static server (127.0.0.1:8080).

Usage: python3 tests/e2e.py [pairing|camera|update|security ...]   (default: all)
       python3 tests/e2e.py live   (real CDN and PeerJS cloud; needs internet.
                                   LULLO_LIVE=<url> picks the page, default the local server)
"""
import asyncio
import json
import os
import re
import subprocess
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
NTFY_FAIL = {"on": False}  # make the mocked ntfy.sh refuse alerts


def check(name, ok, detail=""):
    print(("PASS  " if ok else "FAIL  ") + name + (f"  [{detail}]" if detail else ""))
    if not ok:
        failures.append(name)


def url(extra=""):
    return f"{BASE}?peer={PEER}{extra}"


async def context(browser, w=1280, h=800, gum_patch=None, newer=None, ua=None, real_ntfy=False):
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
        elif u.startswith("https://ntfy.sh/") and real_ntfy:
            await route.continue_()  # test_ntfy_live only: the real service
        elif u.startswith("https://ntfy.sh/"):
            if route.request.method == "POST":
                NTFY_POSTS.append(route.request.post_data or "")
            await route.fulfill(body="{}", content_type="application/json", headers=cors, status=500 if NTFY_FAIL["on"] else 200)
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
            if m.type == "error" and "ERR_FAILED" not in m.text and not mocked_ntfy_failure(m) else None)


def mocked_ntfy_failure(m):
    """Chrome logs the 500 that the ntfy mock returns while a test simulates an ntfy outage."""
    return "status of 500" in m.text and (m.location or {}).get("url", "").startswith("https://ntfy.sh")


async def start_nursery(page):
    """Set up the nursery: Set up nursery → Allow camera and microphone → skip the rest of the guide."""
    await page.goto(url())
    await page.click("#goN")
    await page.click("#allowCam")
    await page.wait_for_timeout(3500)
    if await page.is_visible("#nSkip"):
        await page.click("#nSkip")
    return (await page.text_content("#ncode")).replace("-", "")


async def to_soothe(page):
    """Phones open on Home since Phase 5; most tests start from Soothe, where the old app opened (viewers have no Soothe)."""
    if await page.is_visible("#nav [data-tab=soothe]"):
        await page.click("#nav [data-tab=soothe]")
        await page.wait_for_timeout(200)


async def confirm_ok(page, ms=5000):
    """Confirm Lullo's own "Are you sure?" dialog (it replaced the browser's confirm())."""
    await page.wait_for_selector("#ask[open]", timeout=ms)
    await page.click("#askOk")
    await page.wait_for_timeout(200)


async def invite_link(n, role=None):
    """The nursery's current invite link (a fresh one if needed or if a role is given)."""
    if role:
        if await n.evaluate("document.querySelector('#invRole').value") == role:
            await n.click("#newInv")  # the same role again: invites are single use, so make a new one
        else:
            await n.select_option("#invRole", role)  # makes a new invite for that role
        await n.wait_for_timeout(300)
    link = await n.evaluate("document.querySelector('#qr').dataset.link||''")
    if not link:
        await n.click("#newInv")
        await n.wait_for_timeout(300)
        link = await n.evaluate("document.querySelector('#qr').dataset.link||''")
    return link


async def wait_for(page, js, ms=10000):
    for _ in range(ms // 250):
        if await page.evaluate(js):
            return True
        await page.wait_for_timeout(250)
    return False


async def connect_phone(page, n, role=None, approve=True):
    """Pair a phone the way a parent does: open the invite link, then Accept on the nursery."""
    await page.goto(await invite_link(n, role))
    # up to 30 s: a first attempt that stalls under load is retried by the phone after 15 s (F27)
    asked = await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 30000)
    if asked and approve:
        await n.click("#pendL [data-acc]")
        ok = await wait_for(page, "document.querySelector('#pv').videoWidth>0||/Sound only/.test(document.querySelector('#pwaitT').textContent)")
        await page.wait_for_timeout(500)
        await to_soothe(page)
        if not ok:
            print("      (phone did not connect: " + await page.text_content("#linkT") + " / " + await page.text_content("#pwaitT") + ")")
    elif not asked:
        print("      (nursery never showed the request; phone: " + await page.text_content("#pwaitT") + ")")
    return asked


async def connect_typed(page, n, role=None):
    """Pair by typing the room and invite codes, as when a phone can't scan the QR code."""
    await invite_link(n, role)
    room = (await n.text_content("#ncode")).replace("-", "")
    short = (await n.text_content("#ninv")).replace("-", "")
    await page.goto(url())
    await page.click("#goP")
    await page.fill("#pcode", room)
    await page.fill("#pinv", short)
    await page.click("#pform button")
    asked = await wait_for(n, "!!document.querySelector('#pendL [data-acc]')")
    if asked:
        await n.click("#pendL [data-acc]")
        await wait_for(page, "document.querySelector('#pv').videoWidth>0")
        await page.wait_for_timeout(500)
        await to_soothe(page)
    return short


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

    link = await invite_link(n)
    check("invite link keeps the secret in the fragment", "#r=" + code in link and "&i=" in link and "room=" not in link, link[-60:])
    await p.goto(link)
    check("invite secret is removed from the address bar", "#" not in p.url and "i=" not in p.url, p.url)
    asked = await wait_for(n, "!!document.querySelector('#pendL [data-acc]')")
    check("nursery asks before a new phone can watch", asked)
    check("phone waits for approval and has no video", await p.text_content("#linkT") == "Waiting for approval" and
          await p.evaluate("document.querySelector('#pv').videoWidth") == 0, await p.text_content("#linkT"))
    await n.click("#pendL [data-acc]")
    await wait_for(p, "document.querySelector('#pv').videoWidth>0")
    check("phone connects", await p.text_content("#linkT") == "Connected", await p.text_content("#linkT"))
    check("phone receives video", await p.evaluate("document.querySelector('#pv').videoWidth") > 0)
    check("nursery sees the phone", "1 phone" in await n.text_content("#nPar"))
    await to_soothe(p)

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

    for tab in ("home", "monitor", "soothe", "care", "set"):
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
    check("the last picture is marked Not live, not shown as live", await p.is_visible("#staleO") and
          "Not live" in await p.text_content("#staleO"))
    check("phone status says it is reconnecting", await p.text_content("#linkT") == "Reconnecting")
    check("the status strip says Not connected instead of the last state", await p.text_content("#pH") == "Not connected" and
          "Status unknown since" in await p.text_content("#pS"), await p.text_content("#pH"))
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
            await connect_phone(p, n)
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
    await pg.goto(url())
    await pg.wait_for_timeout(4000)
    check("idle device reloads into the newer version", f"v={NEWER}" in pg.url, pg.url)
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
    await connect_phone(p, n)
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
    await connect_phone(p, n)
    check("Try again after refusal: phone gets video", await p.evaluate("document.querySelector('#pv').videoWidth") > 0)
    lv = await p.evaluate("new Promise(r=>{const c=document.querySelector('#pwave'),a=c.toDataURL();setTimeout(()=>r(c.toDataURL()!==a),1500)})")
    check("Try again after refusal: sound levels reach the phone (cry detection running)", lv)
    check("Try again after refusal: no script errors", not errors, "; ".join(errors[:3]))
    await p_ctx.close()
    await nctx.close()

    # Libraries carry integrity hashes; a tampered copy must be refused.
    ctx = await browser.new_context(permissions=["camera", "microphone"])

    async def bad_lib(route):
        await route.fulfill(body="window.Peer=function(){};window.qrcode=function(){}", content_type="application/javascript")
    await ctx.route("**/vendor/*.js", bad_lib)
    pg = await ctx.new_page()
    await pg.goto(url())
    check("a tampered library is blocked by its integrity hash", await pg.is_visible("#nolib"))
    await ctx.close()

    # Only the page's own hashed script runs; injected inline script is blocked by the CSP.
    ctx = await context(browser)
    pg = await ctx.new_page()
    hosts = set()
    pg.on("request", lambda r: hosts.add(r.url.split("/")[2]))
    await pg.goto(url())
    ran = await pg.evaluate("""new Promise(r=>{let v=false;document.addEventListener('securitypolicyviolation',()=>{v=true},{once:true});
      const s=document.createElement('script');s.textContent='window.__inj=1';document.body.appendChild(s);
      const d=document.createElement('div');d.innerHTML='<img src=x onerror="window.__inj2=1">';document.body.appendChild(d);
      setTimeout(()=>r([window.__inj===undefined&&window.__inj2===undefined,v]),800)})""")
    check("injected inline scripts and event handlers are blocked by the CSP", ran[0] and ran[1], str(ran))
    styled = await pg.evaluate("""(()=>{const d=document.createElement('div');d.innerHTML='<p id=__s style="display:none">x</p><style>#goN{display:none}</style>';
      document.body.appendChild(d);return [getComputedStyle(document.getElementById('__s')).display!=='none',getComputedStyle(document.querySelector('#goN')).display!=='none']})()""")
    check("injected inline styles and style elements are blocked by the CSP (no style-src 'unsafe-inline')", all(styled), str(styled))
    check("the page's own styles still apply", await pg.evaluate("getComputedStyle(document.querySelector('.mt8')).marginTop==='8px'&&['rgb(21, 17, 27)','rgb(246, 239, 230)'].includes(getComputedStyle(document.body).backgroundColor)"))
    await pg.click("#goN")
    await pg.click("#allowCam")  # pairing starts here, so the check covers the nursery's real traffic
    await pg.wait_for_timeout(2500)
    check("the app loads nothing from third-party hosts (fonts and libraries are self-hosted)",
          hosts <= {"127.0.0.1:8080", "127.0.0.1:9000"}, str(sorted(hosts)))
    await ctx.close()

    # Refuses to run inside another site's frame (clickjacking).
    ctx = await context(browser)
    pg = await ctx.new_page()

    async def evil(route):
        await route.fulfill(body=f'<iframe id=f src="{url()}" width=800 height=600></iframe>', content_type="text/html")
    await ctx.route("http://evil.test/", evil)
    await pg.goto("http://evil.test/")
    await pg.wait_for_timeout(2500)
    fr = pg.frames[1] if len(pg.frames) > 1 else None
    blank = fr is not None and await fr.evaluate("!document.querySelector('#goN')")
    check("Lullo refuses to run inside another site's frame", blank)
    await ctx.close()

    # On the real site, ?peer= must not redirect signalling to another server.
    ctx = await browser.new_context(permissions=["camera", "microphone"])
    seen = []

    async def fake_site(route):
        u = route.request.url
        seen.append(u)
        if u.startswith("https://lullo.test/vendor/"):
            await route.fulfill(path=str(ROOT / "vendor" / u.split("/")[-1]), content_type="application/javascript")
        elif u.startswith("https://lullo.test/fonts/"):
            await route.fulfill(path=str(ROOT / "fonts" / u.split("/")[-1]), content_type="font/woff2")
        elif u.startswith("https://lullo.test/"):
            await route.fulfill(body=SRC, content_type="text/html")
        else:
            await route.abort()
    await ctx.route("**/*", fake_site)
    pg = await ctx.new_page()
    pg.on("websocket", lambda ws: seen.append(ws.url))
    await pg.goto(f"https://lullo.test/?peer={PEER}")
    await pg.click("#goN")
    await pg.click("#allowCam")
    await pg.wait_for_timeout(3000)
    check("test hooks are absent on the real site", await pg.evaluate("window.__lullo===undefined"))
    check("?peer= in a link is ignored outside a local test page",
          not any(u.split("/")[2] == PEER for u in seen) and any("0.peerjs.com" in u for u in seen))
    link = await pg.evaluate("document.querySelector('#qr').dataset.link||''")
    check("pairing QR link carries no ?peer=", link.startswith("https://lullo.test/#r=") and "peer=" not in link, link[:40])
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
    check("live: libraries load and pass their integrity check", not await n.is_visible("#nolib"), ver)
    await n.click("#goN")
    await n.click("#allowCam")
    for _ in range(30):
        if await n.text_content("#linkT") == "Ready to pair":
            break
        await n.wait_for_timeout(1000)
    if await n.is_visible("#nSkip"):
        await n.click("#nSkip")
    check("live: nursery registers with the PeerJS cloud", await n.text_content("#linkT") == "Ready to pair")
    await wait_for(n, "!!document.querySelector('#qr').dataset.link")
    await p.goto(await n.evaluate("document.querySelector('#qr').dataset.link"))
    check("live: nursery asks to accept the phone", await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 30000))
    await n.click("#pendL [data-acc]")
    for _ in range(30):
        if await p.evaluate("document.querySelector('#pv').videoWidth") > 0:
            break
        await p.wait_for_timeout(1000)
    check("live: phone connects", await p.text_content("#linkT") == "Connected")
    check("live: phone receives video", await p.evaluate("document.querySelector('#pv').videoWidth") > 0)
    await to_soothe(p)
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

    await connect_phone(a, n)
    await a.click("[data-tab=set]")
    await a.fill("#pname", "Sam")
    await a.dispatch_event("#pname", "change")
    short = await connect_typed(b, n, "parent")
    check("typed invite code has 10 characters", len(short) == 10, short)
    check("a phone pairs with the typed room and invite codes", await b.evaluate("document.querySelector('#pv').videoWidth") > 0)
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
    await a.click("[data-tab=care]")
    await a.click("[data-log=feed]")
    await a.wait_for_timeout(1200)
    await b.click("[data-tab=care]")
    hist = await b.text_content("#hist")
    check("feed logged on A shows on B with who logged it", "Feed" in hist and "Sam" in hist, hist[:60])
    check("summary counts the feed", "Feeds1" in (await b.text_content("#stats")).replace(" ", ""))
    check("summary timeline marks the feed", await b.evaluate("document.querySelectorAll('#tbar .lg').length") == 1)
    check("summary timeline marks movement", await b.evaluate("document.querySelectorAll('#tbar .mv').length") >= 1)
    await b.set_viewport_size({"width": 390, "height": 1500})
    await b.screenshot(path=str(OUT / "phone-tonight.png"))
    await b.set_viewport_size({"width": 390, "height": 844})
    await b.click("[data-unlog]")
    await confirm_ok(b)
    await a.wait_for_timeout(1200)
    check("removing a log entry removes it for everyone", "Feed" not in await a.text_content("#hist"))

    # Locked-phone alerts through ntfy (mocked)
    await a.click("[data-tab=set]")
    await a.click("#pushSw")
    await a.wait_for_timeout(800)
    topic = await a.text_content("#topic")
    check("locked-phone alerts show a private topic", await a.is_visible("#pushBox") and topic.startswith("lullo-"), topic)
    await a.click("#testT")
    await a.wait_for_timeout(1200)
    check("Send a test goes through the nursery to ntfy, like a real alert", any(topic in x and "Test alert from your nursery" in x for x in NTFY_POSTS))
    check("the phone says the test was handed to ntfy and that delivery isn't confirmed",
          (await a.text_content("#pushStat")).startswith("Test handed to ntfy") and "can’t confirm" in await a.text_content("#pushStat"),
          await a.text_content("#pushStat"))
    n_tests = sum("Test alert from your nursery" in x for x in NTFY_POSTS)
    await a.click("#testT")
    await a.wait_for_timeout(1000)
    check("test alerts are rate-limited (one per 30 s per phone)", sum("Test alert from your nursery" in x for x in NTFY_POSTS) == n_tests)
    await a.reload()  # a new connection must not reset the limit
    await a.click("#resume")
    await wait_for(a, "window.__lullo.C.auth&&window.__lullo.C.vok", 30000)
    await a.evaluate("window.__lullo.C.conn.send({t:'ptest'})")
    await a.wait_for_timeout(1000)
    check("the test-alert limit holds across reconnections (kept per device)", sum("Test alert from your nursery" in x for x in NTFY_POSTS) == n_tests)
    await a.click("[data-tab=set]")
    await n.evaluate("(()=>{const N=window.__lullo.N;for(const k in N.ptAt)N.ptAt[k]-=31000})()")  # 31 s later
    await n.evaluate("window.__lullo.N.ptLog=Array(6).fill(Date.now())")  # six tests already this hour
    await a.click("#testT")
    await a.wait_for_timeout(1000)
    check("at most 6 test alerts an hour for the whole nursery", sum("Test alert from your nursery" in x for x in NTFY_POSTS) == n_tests)
    await n.evaluate("window.__lullo.N.ptLog=[]")
    await b.wait_for_timeout(1000)
    check("one phone's alert topic is never sent to another phone",
          topic not in await b.evaluate("JSON.stringify([window.__lullo.C.info,localStorage])"))
    check("one phone never sees another phone's alert status", await b.evaluate("!('at' in (window.__lullo.C.info.push||{}))"),
          await b.evaluate("JSON.stringify(window.__lullo.C.info.push)"))
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
    await n.wait_for_timeout(1000)
    check("crying sends a locked-phone alert to the phone on duty",
          any(topic in x and "Crying in the nursery" in x for x in NTFY_POSTS))
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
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
    await b.click("#tab-set summary:has-text('Relay')")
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


LN = "window.__lullo.N"


async def new_attacker(ctx):
    pg = await ctx.new_page()
    await pg.goto(BASE + "tests/attacker.html")
    host, port = PEER.split(":")
    await pg.evaluate(f"atk.open('{host}',{port})")
    return pg


async def fresh(a, nid, ser="json"):
    """New connection from the attacker page, with an empty log.

    Waits for the previous connection to close first: the nursery ignores a second connection
    from a peer id it still has open, which would make the next check depend on timing."""
    await wait_for(a, "!atk.isOpen()", 3000)
    await a.wait_for_timeout(200)
    await a.evaluate("atk.log=[]")
    ok = await a.evaluate(f"atk.connect('{nid}','{ser}')")
    await a.wait_for_timeout(300)
    return ok


async def deny_of(a):
    d = await a.evaluate("atk.waitFor('deny')")
    await a.wait_for_timeout(700)  # the nursery closes the connection after a denial
    return (d or {}).get("why")


async def test_attacks(browser):
    print("\n== Security regression: pairing, identity, permissions, validation, media binding ==")
    errors = []
    nctx = await context(browser)
    n = await nctx.new_page()
    n.on("dialog", lambda d: asyncio.ensure_future(d.accept()))
    watch_errors(n, "nursery", errors)
    code = await start_nursery(n)
    nid = "lullo-" + code.lower()
    light0 = await n.evaluate(f"JSON.stringify({LN}.light)")
    actx = await browser.new_context()
    a = await new_attacker(actx)

    # Knowing the room code is not enough
    await fresh(a, nid)
    await a.wait_for_timeout(1200)
    t = await a.evaluate("atk.types()")
    check("room code alone gets only a challenge: no history, status, levels or info",
          t[:1] == ["chal"] and not set(t) & {"hello", "info", "lv", "st", "hb", "mv", "logs"}, str(t))
    await a.evaluate("atk.send({t:'light',c:'rose',b:100})")
    await a.wait_for_timeout(1200)
    check("a command before authentication is refused and the connection closed",
          await n.evaluate(f"JSON.stringify({LN}.light)") == light0 and not await a.evaluate("atk.isOpen()"))
    check("no media call is made to an unauthenticated device", await a.evaluate("atk.calls") == 0)

    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}'}})")
    check("an unknown device without an invite is denied", await deny_of(a) == "unknown")

    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',v:1}})")
    check("a phone running the old protocol (no media hold-back) is told to update", await deny_of(a) == "update")
    check("old-version refusals don't count towards the pairing lockout", await n.evaluate(f"{LN}.fails.length") == 0,
          str(await n.evaluate(f"{LN}.fails.length")))

    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',inv:'ABCDEFGH'}})")
    check("a wrong invite code is denied", await deny_of(a) == "invite")

    await fresh(a, nid, "binary")
    await a.wait_for_timeout(1000)
    check("connections that don't use the JSON protocol are closed", not await a.evaluate("atk.isOpen()"))

    inv = await n.evaluate(f"{LN}.invites.filter(x=>!x.used).pop().short")
    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',inv:'{inv}',badFp:true}})")
    why_fp = await deny_of(a)
    check("a signature bound to another session (relay/man-in-the-middle) is rejected", why_fp == "signature", str(why_fp))
    check("a failed attempt does not use up the invite", await n.evaluate(f"{LN}.invites.some(x=>x.short==='{inv}'&&!x.used)"))

    # A valid invite only gets the device into the waiting list
    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',inv:'{inv}',name:'Stranger'}})")
    w = await a.evaluate("atk.waitFor('wait')")
    await a.wait_for_timeout(1500)
    t = await a.evaluate("atk.types()")
    check("a valid invite still needs approval: no media or history while waiting",
          bool(w) and not set(t) & {"hello", "info", "lv", "ok"} and await a.evaluate("atk.calls") == 0, str(t))
    check("the nursery shows who is asking", "Stranger" in await n.text_content("#pendL"))
    captured = await a.evaluate("JSON.stringify(atk.lastAuth)")
    await n.click("#pendL [data-rej]")
    check("rejecting a request denies the device", await deny_of(a) == "rejected")
    await fresh(a, nid)
    await a.evaluate(f"atk.send({captured})")
    check("a replayed authentication message is rejected", await deny_of(a) == "signature")
    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',inv:'{inv}'}})")
    check("an invite works only once", await deny_of(a) == "invite")

    # Expired invitation
    await n.click("#newInv")
    await n.wait_for_timeout(300)
    old = await n.evaluate(f"(()=>{{const x={LN}.invites.filter(x=>!x.used).pop();x.exp=Date.now()-1000;return x.short}})()")
    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',inv:'{old}'}})")
    check("an expired invitation is rejected", await deny_of(a) == "invite")

    # HTML in a device name never reaches the page as markup
    await n.click("#newInv")
    await n.wait_for_timeout(300)
    inv3 = await n.evaluate(f"{LN}.invites.filter(x=>!x.used&&x.exp>Date.now()).pop().short")
    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',inv:'{inv3}',name:'<img src=x onerror=window.__x=1>'}})")
    await a.wait_for_timeout(1500)
    check("a device name containing HTML is refused and never rendered",
          await n.evaluate("window.__x===undefined&&!document.querySelector('#pendL img')") and
          not await a.evaluate("atk.isOpen()"))
    await n.click("#newInv")
    await n.wait_for_timeout(300)

    # No media to an unverified endpoint: an approved device that never confirms the call's fingerprints gets nothing
    await invite_link(n, "parent")
    inv_m = await n.evaluate(f"{LN}.invites.filter(x=>!x.used&&x.exp>Date.now()).pop().short")
    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',inv:'{inv_m}',name:'Silent'}})")
    await a.evaluate("atk.waitFor('wait')")
    await n.click("#pendL [data-acc]")
    got_ok = await a.evaluate("atk.waitFor('ok',6000)")
    await wait_for(a, "!!atk.call&&atk.call.peerConnection.connectionState==='connected'", 10000)
    await a.wait_for_timeout(4000)
    before = await a.evaluate("atk.inBytes()")
    check("the nursery sends no camera or microphone data until the phone confirms the call's fingerprints",
          bool(got_ok) and before == {"video": 0, "audio": 0}, str(before))
    await a.evaluate("atk.confirmCall()")
    flowing = await wait_for(a, "atk.inBytes().then(b=>b.video>0&&b.audio>0)", 8000)
    check("media starts once the fingerprints are confirmed over the authenticated channel", flowing,
          str(await a.evaluate("atk.inBytes()")))
    await a.evaluate("atk.conn.close();atk.kp=null;atk.call=null")  # later checks need an unknown device again

    # Owner phone, then identity spoofing
    actx2 = await context(browser, 390, 844)
    pa = await actx2.new_page()
    watch_errors(pa, "owner phone", errors)
    pa.on("dialog", lambda d: asyncio.ensure_future(d.accept()))
    await connect_phone(pa, n, "owner")
    a_id = await n.evaluate(f"Object.entries({LN}.devs).find(([k,d])=>d.role==='owner')[0]")
    a_pk = await n.evaluate(f"{LN}.devs['{a_id}'].pk")
    check("first phone is paired as owner", await n.evaluate(f"{LN}.devs['{a_id}'].role") == "owner")
    await fresh(a, nid)
    await a.evaluate(f"atk.auth({{room:'{code}',pk:'{a_pk}'}})")
    check("claiming a paired phone's public key without its private key fails", await deny_of(a) == "signature")

    # Viewer: watch and listen only
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('fuss')")
    await n.wait_for_timeout(300)
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
    vctx = await context(browser, 390, 844)
    pv = await vctx.new_page()
    watch_errors(pv, "viewer", errors)
    t_join = await n.evaluate("Date.now()")
    await connect_phone(pv, n, "viewer")
    v_id = await n.evaluate(f"Object.entries({LN}.devs).find(([k,d])=>d.role==='viewer')[0]")
    check("viewer gets video", await pv.evaluate("document.querySelector('#pv').videoWidth") > 0)
    check("viewer gets no history (only live status from when it joined)",
          await pv.evaluate(f"window.__lullo.C.events.every(e=>e.t>={t_join})") and
          await pa.evaluate(f"window.__lullo.C.events.some(e=>e.t<{t_join})"))
    check("viewer has no talk or soothe controls", not await pv.is_visible("#talkB") and not await pv.is_visible("[data-tab=soothe]"))
    await pv.evaluate("window.__lullo.C.conn.send({t:'light',c:'rose',b:100})")
    await pv.evaluate("window.__lullo.C.conn.send({t:'push',topic:'lullo-aaaaaaaaaaaaaaaaaaaaaaaaaa'})")
    await pv.evaluate("window.__lullo.C.conn.send({t:'revoke',id:'" + a_id + "'})")
    tests_before = sum("Test alert" in x for x in NTFY_POSTS)
    await pv.evaluate("window.__lullo.C.conn.send({t:'ptest'})")
    await pv.wait_for_timeout(1000)
    check("viewer cannot change the nursery, register alerts or remove phones",
          await n.evaluate(f"JSON.stringify({LN}.light)") == light0 and
          not await n.evaluate(f"Object.prototype.hasOwnProperty.call({LN}.push,'{v_id}')") and
          await n.evaluate(f"!!{LN}.devs['{a_id}']"))
    check("viewer cannot trigger test alerts", sum("Test alert" in x for x in NTFY_POSTS) == tests_before)
    await pv.evaluate(f"navigator.mediaDevices.getUserMedia({{audio:true}}).then(s=>window.__tc=window.__lullo.C.peer.call('{nid}',s))")
    await pv.wait_for_timeout(2000)
    check("viewer's talk-back call is refused", await n.evaluate(
        f"window.__lullo.authed().filter(p=>p.id==='{v_id}').every(p=>!p.tcall)") and
        await n.evaluate("document.querySelector('#talkA').muted||!document.querySelector('#talkA').srcObject"))

    # Malformed messages from an authenticated phone
    vol0 = await n.evaluate(f"{LN}.vol")
    await pa.evaluate("""(()=>{const c=window.__lullo.C.conn;
      for(const m of [{t:'vol',v:'100'},{t:'vol',v:1e9},{t:'vol',v:NaN},{t:'light',c:'red',b:50},{t:'vol',v:30,x:1},{t:'snd',k:'x'.repeat(5000)},
        JSON.parse('{"t":"sens","v":50,"__proto__":{"polluted":1}}'),{t:'constructor'},{t:'__proto__'},[1,2],'hello',null])c.send(m)})()""")
    await pa.wait_for_timeout(1200)
    check("malformed, oversized and unknown messages are ignored", await n.evaluate(f"{LN}.vol") == vol0 and
          await n.evaluate(f"JSON.stringify({LN}.light)") == light0)
    check("prototype pollution through a message has no effect", await n.evaluate("({}).polluted===undefined&&Object.prototype.polluted===undefined"))
    check("a phone sending a few bad messages stays connected", await pa.evaluate("window.__lullo.C.auth"))

    # Care log times (Phase 5): "Log earlier" and Edit are checked on the nursery, and need the log permission
    await pa.wait_for_timeout(1500)
    log0 = await n.evaluate(f"JSON.stringify({LN}.log)")
    await pa.evaluate("""(()=>{const c=window.__lullo.C.conn,now=Date.now();
      for(const m of [{t:'log',k:'feed',at:now+3600e3},{t:'log',k:'feed',at:now-8*864e5},{t:'log',k:'feed',at:'1'},{t:'log',k:'feed',at:-5},
        {t:'edlog',id:'NOPE1234',k:'feed',at:now},{t:'edlog',id:'AB',k:'feed'}])c.send(m)})()""")
    await pa.wait_for_timeout(1200)
    check("a care entry dated in the future, over 7 days ago or with a bad time is refused; editing an unknown entry does nothing",
          await n.evaluate(f"JSON.stringify({LN}.log)") == log0, (await n.evaluate(f"JSON.stringify({LN}.log)"))[:120])
    await pa.wait_for_timeout(1500)
    await pa.evaluate("window.__lullo.C.conn.send({t:'log',k:'diaper',at:Date.now()-2*3600e3})")
    added = await wait_for(n, f"{LN}.log.some(x=>x.k==='diaper'&&Date.now()-x.t>7100e3&&Date.now()-x.t<7300e3)", 4000)
    check("a phone can log an entry earlier in the day (it is stored at that time)", added)
    eid = await n.evaluate(f"({LN}.log.find(x=>x.k==='diaper')||{{}}).id||''")
    await pa.evaluate(f"window.__lullo.C.conn.send({{t:'edlog',id:'{eid}',k:'feed',at:Date.now()-3600e3,by:'Mallory'}})")
    await pv.evaluate(f"window.__lullo.C.conn.send({{t:'edlog',id:'{eid}',k:'sleep',at:Date.now()-60e3}})")
    await pv.evaluate("window.__lullo.C.conn.send({t:'log',k:'sleep'})")
    await pa.wait_for_timeout(1200)
    check("an edit with an extra key is refused, and a viewer cannot add or edit care entries",
          await n.evaluate(f"(()=>{{const x={LN}.log.find(y=>y.id==='{eid}');return !!x&&x.k==='diaper'&&!{LN}.log.some(y=>y.k==='sleep')}})()"))
    await pa.evaluate(f"window.__lullo.C.conn.send({{t:'edlog',id:'{eid}',k:'feed',at:Date.now()-3600e3}})")
    edited = await wait_for(n, f"(()=>{{const x={LN}.log.find(y=>y.id==='{eid}');return !!x&&x.k==='feed'&&Math.abs(Date.now()-3600e3-x.t)<5000}})()", 4000)
    check("a parent can change a care entry's kind and time", edited)
    await pa.evaluate(f"window.__lullo.C.conn.send({{t:'unlog',id:'{eid}'}})")
    await pa.wait_for_timeout(800)

    # Rate limits
    await pa.wait_for_timeout(3000)
    await pa.evaluate("(()=>{const c=window.__lullo.C.conn;for(let i=1;i<=40;i++)c.send({t:'vol',v:i})})()")
    await pa.wait_for_timeout(1000)
    vol = await n.evaluate(f"{LN}.vol")
    check("bursts of commands are rate-limited", vol < 15, f"volume after 40 commands: {vol}")
    await pv.evaluate("(()=>{const c=window.__lullo.C.conn;for(let i=0;i<400;i++)c.send({t:'ping'})})()")
    await pv.wait_for_timeout(1500)
    check("a flooding phone is disconnected", await n.evaluate(f"{LN}.secLog.some(x=>x.what==='flood')"))
    lv0 = await pa.evaluate("document.querySelector('#pwave').toDataURL()")
    await pa.wait_for_timeout(1200)
    check("other phones keep monitoring during a flood", await pa.evaluate("window.__lullo.C.auth") and
          await pa.evaluate("document.querySelector('#pwave').toDataURL()") != lv0)

    # Media binding: a call whose fingerprints don't match the authenticated session is dropped
    await n.evaluate(f"(()=>{{const p=window.__lullo.authed().find(p=>p.id==='{a_id}');p.conn.send({{t:'mfp',id:p.call.connectionId,l:'sha-256 AA:BB',r:'sha-256 CC:DD'}})}})()")
    await wait_for(pa, "/didn’t come from your nursery/.test(document.querySelector('#pwaitT').textContent)", 4000)
    check("phone drops a video call that doesn't match the authenticated nursery", "didn’t come from your nursery" in await pa.text_content("#pwaitT"),
          await pa.text_content("#pwaitT"))
    back = await wait_for(pa, "window.__lullo.C.auth&&document.querySelector('#pv').videoWidth>0", 25000)
    check("phone reconnects and re-authenticates afterwards", back)

    # Talk-back: bound to the session, stops at 60 s
    await pa.dispatch_event("#talkB", "pointerdown")
    await pa.wait_for_timeout(2500)
    await pa.dispatch_event("#talkB", "pointerup")
    await pa.dispatch_event("#talkB", "pointerdown")
    await pa.wait_for_timeout(2000)
    talking = await n.evaluate("!document.querySelector('#talkA').muted")
    check("owner's talk-back plays in the nursery", talking)
    await n.evaluate(f"window.__lullo.authed().find(p=>p.id==='{a_id}').talkAt=Date.now()-61000")
    await n.wait_for_timeout(2200)
    check("talk-back stops after 60 s even if the button is held", await n.evaluate("document.querySelector('#talkA').muted") and
          not await pa.evaluate("window.__lullo.C.talking"))
    await pa.dispatch_event("#talkB", "pointerup")
    await pa.dispatch_event("#talkB", "pointerdown")
    await pa.wait_for_timeout(1200)
    await pa.evaluate("window.__lullo.C.conn.send({t:'mfp',id:window.__lullo.C.tcall.connectionId,l:'sha-256 AA:BB',r:'sha-256 CC:DD'})")
    await pa.wait_for_timeout(1000)
    check("a talk-back call that doesn't match the session is dropped", await n.evaluate(
        f"(()=>{{const p=window.__lullo.authed().find(p=>p.id==='{a_id}');return !p.tcall}})()"))
    await pa.dispatch_event("#talkB", "pointerup")
    # The phone's microphone stays off the call until the nursery confirms it: block the nursery's confirmation
    await n.evaluate(f"(()=>{{const p=window.__lullo.authed().find(p=>p.id==='{a_id}');const s=p.conn.send.bind(p.conn);"
                     f"p.conn.send=m=>{{if(m&&m.t==='mfp')return;return s(m)}};window.__unblock=()=>{{p.conn.send=s}}}})()")
    await pa.wait_for_timeout(1500)
    await pa.dispatch_event("#talkB", "pointerdown")
    await pa.wait_for_timeout(1200)
    await pa.dispatch_event("#talkB", "pointerup")
    await pa.dispatch_event("#talkB", "pointerdown")
    await wait_for(n, f"(()=>{{const p=window.__lullo.authed().find(p=>p.id==='{a_id}');return !!p.tcall&&p.tcall.peerConnection.connectionState==='connected'}})()", 8000)
    await pa.wait_for_timeout(3000)
    mic_bytes = await n.evaluate(f"""(async()=>{{const p=window.__lullo.authed().find(p=>p.id==='{a_id}');if(!p.tcall)return -1;let b=0;
      (await p.tcall.peerConnection.getStats()).forEach(x=>{{if(x.type==='inbound-rtp'&&x.kind==='audio')b+=x.bytesReceived||0}});return b}})()""")
    check("the phone sends no microphone audio until the nursery confirms the talk-back call",
          mic_bytes == 0 and not await pa.evaluate("window.__lullo.C.tok"), f"bytes={mic_bytes}")
    await pa.dispatch_event("#talkB", "pointerup")
    await n.evaluate("window.__unblock()")

    # Owner phone manages access remotely
    await pa.click("[data-tab=set]")
    await pa.wait_for_timeout(500)
    check("owner phone lists paired phones", await pa.is_visible("#ownCard") and "Viewer" in await pa.text_content("#pdevL"))
    await pa.select_option("#pinvRole", "parent")
    await pa.click("#pmkInv")
    await pa.wait_for_timeout(1000)
    out = await pa.text_content("#pinvOut")
    inv2 = re.search(r"Invite ([A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{2})", out)
    check("owner phone can create an invite", bool(inv2), out[:80])
    if inv2:
        await fresh(a, nid)
        await a.evaluate(f"atk.auth({{room:'{code}',inv:'{inv2.group(1).replace('-', '')}',name:'Unknown'}})")
        await a.evaluate("atk.waitFor('wait')")
        await pa.wait_for_timeout(1500)
        await pa.click("#pdevL [data-rej]")
        check("owner phone can reject a request", await deny_of(a) == "rejected")

    # Removal cuts a phone off immediately, with its alerts
    kept_pair = await pv.evaluate("localStorage.getItem('lullo-pair')")
    await n.click(f"#devL [data-rm='{v_id}']")
    await confirm_ok(n)
    await pv.wait_for_timeout(1500)
    check("removed phone is cut off at once", "removed" in await pv.text_content("#pwaitT") and
          not await n.evaluate(f"!!{LN}.devs['{v_id}']"), await pv.text_content("#pwaitT"))
    check("removed phone's video stops", await wait_for(pv, "!window.__lullo.C.auth", 3000))
    await pv.evaluate("p=>localStorage.setItem('lullo-pair',p)", kept_pair)  # as if the phone kept its pairing
    await pv.reload()
    await pv.click("#resume")
    await pv.wait_for_timeout(5000)
    check("a removed phone cannot reconnect with its old key", not await pv.evaluate("window.__lullo.C.auth") and
          not await n.evaluate(f"!!{LN}.devs['{v_id}']"), await pv.text_content("#pwaitT"))

    # Temporary access ends on time
    tctx = await context(browser, 390, 844)
    pt = await tctx.new_page()
    await connect_phone(pt, n, "temp")
    t_id = await n.evaluate(f"Object.entries({LN}.devs).find(([k,d])=>d.exp)[0]")
    hrs = await n.evaluate(f"({LN}.devs['{t_id}'].exp-Date.now())/3600000")
    check("babysitter access is time-limited", 11.9 < hrs <= 12, f"{hrs:.2f} h")
    await n.evaluate(f"{LN}.devs['{t_id}'].exp=Date.now()+1000")
    await n.wait_for_timeout(2500)
    check("temporary access is removed when it expires", not await n.evaluate(f"!!{LN}.devs['{t_id}']") and
          "removed" in await pt.text_content("#pwaitT"))

    # Too many failed attempts: lockout
    for _ in range(9):
        await fresh(a, nid)
        await a.evaluate(f"atk.auth({{room:'{code}',inv:'ZZZZZZZZ'}})")
        why = await deny_of(a)
        if why == "busy":
            break
    check("repeated bad invites lock pairing for a minute", why == "busy")

    # Unauthenticated connections: limited and timed out
    pages = [await new_attacker(actx) for _ in range(5)]
    for pg in pages:
        await pg.evaluate(f"atk.connect('{nid}')")
    await pages[0].wait_for_timeout(1500)
    open_now = [await pg.evaluate("atk.isOpen()") for pg in pages]
    check("at most 4 unauthenticated connections at a time", sum(open_now) <= 4, str(open_now))
    await fresh(a, nid)
    got_in = await a.evaluate("atk.waitFor('chal',3000)")
    check("a newcomer still gets in while junk connections fill the slots (oldest is evicted)", bool(got_in))
    await pages[0].wait_for_timeout(10000)
    check("silent unauthenticated connections are closed after 10 s",
          not any([await pg.evaluate("atk.isOpen()") for pg in pages]))

    # Remove all: every phone off, new room code
    await n.click("#revAll")
    await confirm_ok(n)
    await n.wait_for_timeout(2500)
    code2 = (await n.text_content("#ncode")).replace("-", "")
    check("Remove all phones forgets every phone and changes the room code",
          code2 != code and await n.evaluate(f"Object.keys({LN}.devs).length") == 0 and
          await wait_for(pa, "!window.__lullo.C.auth", 4000))
    check("no script errors", not errors, "; ".join(errors[:3]))
    for c in (nctx, actx, actx2, vctx, tctx):
        await c.close()


async def test_fake_nursery(browser):
    print("\n== Security regression: a fake nursery ==")
    nctx = await context(browser)
    n = await nctx.new_page()
    code = await start_nursery(n)
    nid = "lullo-" + code.lower()
    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    await connect_phone(p, n)
    await p.click("[data-tab=set]")
    await p.click("#pushSw")
    await p.wait_for_timeout(800)
    nk = await p.evaluate("JSON.parse(localStorage.getItem('lullo-pair')).nk")
    await nctx.close()  # the real nursery goes away; an impostor takes its id

    actx = await browser.new_context()
    f = await actx.new_page()
    await f.goto(BASE + "tests/attacker.html")
    host, port = PEER.split(":")
    for _ in range(20):
        try:
            await f.evaluate(f"atk.open('{host}',{port},'{nid}')")
            break
        except Exception:
            await f.wait_for_timeout(1000)
    # Variant 1: replay the real nursery's public key, but it can't sign
    got = await wait_for(f, "atk.log.some(x=>x&&x.t==='incoming')", 30000)
    await f.evaluate(f"atk.conn.send({{t:'chal',v:2,n:'AAAAAAAAAAAAAAAAAAAAAA',pk:'{nk}'}})")
    await f.wait_for_timeout(1500)
    await f.evaluate("atk.conn.send({t:'ok',sig:'A'.repeat(86),role:'owner',exp:0,id:'AAAAAAAAAAAAAAAA'})")
    await f.wait_for_timeout(1500)
    sent = await f.evaluate("atk.types()")
    check("phone reconnects to whoever has the nursery's id", got)
    check("phone refuses a nursery that can't prove its key", "couldn’t prove" in await p.text_content("#pwaitT"),
          await p.text_content("#pwaitT"))
    check("phone sends no name, alert topic or settings to a fake nursery",
          not set(sent) & {"push", "name", "q", "devs", "ping"}, str(sent))
    check("phone does not show a fake nursery's status as connected", await p.text_content("#linkT") != "Connected")
    check("an impostor can't silence the lost-connection alarm or make the phone forget its pairing",
          await p.evaluate("window.__lullo.C.lost&&!window.__lullo.C.halt") and await p.is_visible("#lostB") and
          await p.evaluate("!!localStorage.getItem('lullo-pair')&&localStorage.getItem('lullo-pair')!=='null'"))
    # Variant 1b: an impostor (or a nursery not yet updated) speaking the old protocol gets no authentication at all
    await f.evaluate("atk.log=[]")
    if await wait_for(f, "atk.log.some(x=>x&&x.t==='incoming')", 30000):
        await f.wait_for_timeout(300)
        await f.evaluate(f"atk.conn.send({{t:'chal',v:1,n:'AAAAAAAAAAAAAAAAAAAAAA',pk:'{nk}'}})")
        await f.wait_for_timeout(1500)
        check("phone sends nothing to a nursery on the old protocol and says it needs updating",
              "auth" not in await f.evaluate("atk.types()") and "older version" in await p.text_content("#pwaitT"),
              await p.text_content("#pwaitT"))
    else:
        check("phone sends nothing to a nursery on the old protocol and says it needs updating", False, "phone did not reconnect")
    await f.evaluate("atk.conn.send({t:'deny',why:'removed'})")
    await f.wait_for_timeout(1000)
    check("a deny from an unverified nursery keeps the alarm and the pairing",
          await p.evaluate("window.__lullo.C.lost&&!window.__lullo.C.halt") and
          await p.evaluate("localStorage.getItem('lullo-pair')!=='null'"))

    # Variant 2: a different key altogether
    await p.reload()
    await p.click("#resume")
    await f.evaluate("atk.log=[]")
    got = await wait_for(f, "atk.log.some(x=>x&&x.t==='incoming')", 30000)
    await f.evaluate("atk.key().then(pk=>atk.conn.send({t:'chal',v:2,n:'AAAAAAAAAAAAAAAAAAAAAA',pk}))")
    await f.wait_for_timeout(1500)
    check("phone refuses a nursery with a different key and sends nothing",
          "isn’t the nursery" in await p.text_content("#pwaitT") and await f.evaluate("atk.types()") == ["incoming"],
          await f.evaluate("JSON.stringify(atk.types())"))

    # Variant 3: a new phone types an invite; the fake nursery keeps it waiting to buy guessing time
    qctx = await context(browser, 390, 844)
    q = await qctx.new_page()
    await q.goto(url())
    await q.click("#goP")
    await q.fill("#pcode", code)
    await q.fill("#pinv", "ABCDEFGHJK")
    await f.evaluate("atk.log=[]")
    await q.click("#pform button")
    await wait_for(f, "atk.log.some(x=>x&&x.t==='incoming')", 30000)
    await f.evaluate("atk.conn.send({t:'chal',v:2,n:'AAAAAAAAAAAAAAAAAAAAAA',pk:atk.pub})")
    await wait_for(f, "atk.log.some(x=>x&&x.t==='auth')", 5000)
    await f.evaluate("atk.conn.send({t:'wait'})")
    await q.wait_for_timeout(800)
    await q.evaluate("window.__lullo.C.pendAt=Date.now()-151000")
    stopped = await wait_for(q, "/accepted this phone in time/.test(document.querySelector('#pwaitT').textContent)", 4000)
    check("a phone stops waiting for approval after 2.5 minutes", stopped and not await q.evaluate("window.__lullo.C.pend"))
    await qctx.close()
    await pctx.close()
    await actx.close()


async def test_data(browser):
    print("\n== Stored data, alerts topics, clearing and deleting ==")
    errors = []
    NTFY_POSTS.clear()
    nctx = await context(browser)
    n = await nctx.new_page()
    n.on("dialog", lambda d: asyncio.ensure_future(d.accept()))
    watch_errors(n, "nursery", errors)
    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    p.on("dialog", lambda d: asyncio.ensure_future(d.accept()))
    watch_errors(p, "phone", errors)
    logs = []
    for pg in (n, p):
        pg.on("console", lambda m: logs.append(m.text))
    # Hostile links: markup and junk in the room, invite and fragment are not run or used
    await p.goto(url())
    await p.wait_for_timeout(600)
    # the join screen has the app's own icons, so compare with a clean load: no extra images or SVG, and no inline handlers anywhere
    MEDIA = "document.querySelectorAll('#pjoin img,#pjoin svg').length"
    clean = await p.evaluate(MEDIA)
    for bad in ["&room=%3Cimg%20src%3Dx%20onerror%3Dwindow.__x%3D1%3E", "#r=%3Cscript%3Ewindow.__x=1%3C/script%3E&i=AAAA&f=x",
                "#r=ABCDABCDABCD&i=%22onmouseover%3D&f=%3Csvg%20onload%3Dwindow.__x%3D1%3E", "&room=" + "A" * 5000]:
        await p.goto(url(bad))
        await p.wait_for_timeout(600)
        safe = await p.evaluate(f"window.__x===undefined&&{MEDIA}==={clean}&&!document.querySelector('[onerror],[onload],[onmouseover]')&&!window.__lullo.C.code")
        check("a hostile link is ignored: " + bad[:28], safe)
    await p.goto(url())
    await p.evaluate("""(()=>{const J=JSON.stringify,S=(k,v)=>localStorage.setItem('lullo-'+k,J(v));
      S('sv',1);S('pcode','ABCDABCDABCD');S('pid','ABCDEFGHJKMN');S('pname','Sam');S('alert',false);S('q','low')})()""")
    await p.reload()
    check("old bearer pairing code and phone id are removed on upgrade",
          await p.evaluate("localStorage.getItem('lullo-pcode')===null&&localStorage.getItem('lullo-pid')===null"))
    check("upgrade keeps the phone's own settings (name, alert sound, data saver)",
          await p.evaluate("""(()=>{const G=k=>JSON.parse(localStorage.getItem('lullo-'+k));return G('pname')==='Sam'&&G('alert')===false&&G('q')==='low'})()"""))
    await p.evaluate("localStorage.removeItem('lullo-q');localStorage.removeItem('lullo-alert')")
    await start_nursery(n)
    check("new nursery volume starts low (40%)", await n.evaluate("window.__lullo.N.vol") == 40)
    link = await invite_link(n)
    secret = link.split("&i=")[1].split("&")[0]
    await connect_phone(p, n)
    stored = await p.evaluate("JSON.stringify(Object.fromEntries(Object.entries(localStorage)))")
    check("the phone does not store the invite secret", secret not in stored and "lullo-pair" in stored)
    hist = await p.evaluate("JSON.stringify([location.href,history.length])")
    check("no pairing secret in the address bar", secret not in hist and "#" not in p.url)
    key_ok = await p.evaluate("""new Promise(r=>{const q=indexedDB.open('lullo');q.onsuccess=()=>{const g=q.result.transaction('keys').objectStore('keys').get('device');
      g.onsuccess=()=>r(!!g.result&&g.result.priv instanceof CryptoKey&&g.result.priv.extractable===false)}})""")
    check("the phone's private key is stored non-extractable", key_ok)

    # ntfy topic: long and random, rotatable; status distinguishes hand-off from delivery
    await p.click("[data-tab=set]")
    await p.click("#pushSw")
    await p.wait_for_timeout(800)
    t1 = await p.text_content("#topic")
    check("alert topic has 26 random characters (about 129 bits)", re.fullmatch(r"lullo-[a-z0-9]{26}", t1) is not None, t1)
    await p.click("#newT")
    await confirm_ok(p)
    await p.wait_for_timeout(1000)
    t2 = await p.text_content("#topic")
    pid = await n.evaluate("Object.keys(window.__lullo.N.devs)[0]")
    check("New topic replaces the old one on the nursery", t2 != t1 and await n.evaluate(f"window.__lullo.N.push['{pid}']") == t2)
    await p.click("#dutySw")
    await n.wait_for_timeout(500)
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
    await p.wait_for_timeout(1500)
    sent = [x for x in NTFY_POSTS if "Crying" in x]
    check("crying alert goes to the new topic only, with generic text",
          sent and all(t2 in x and t1 not in x for x in sent) and all("Crying in the nursery" in x for x in sent), str(sent)[:120])
    check("phone says the alert was handed to ntfy, not that it was delivered",
          "handed to ntfy" in await p.text_content("#pushStat") and "can’t confirm" in await p.text_content("#pushStat"))
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
    # ntfy refuses: the phone is told, and the nursery retries once
    NTFY_FAIL["on"] = True
    before = len([x for x in NTFY_POSTS if "Crying" in x])
    await n.evaluate("window.__lullo.N.lastPush=0;window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
    shown = await wait_for(p, "/didn’t reach ntfy/.test(document.querySelector('#pushStat').textContent)", 5000)
    await p.wait_for_timeout(16000)
    retried = len([x for x in NTFY_POSTS if "Crying" in x]) - before
    check("a failed alert is reported on the phone (Keep this phone unlocked) and retried once", shown and retried == 2,
          f"{await p.text_content('#pushStat')} / posts={retried}")
    NTFY_FAIL["on"] = False
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")

    # Clear care history (nursery)
    await p.click("[data-tab=care]")
    await p.click("[data-log=feed]")
    await p.wait_for_timeout(800)
    t_clear = await n.evaluate("Date.now()")
    await n.click("#clrLog")
    await confirm_ok(n)
    await p.wait_for_timeout(1000)
    check("Clear care history empties the log and history on nursery and phone",
          await n.evaluate(f"window.__lullo.N.log.length===0&&window.__lullo.N.events.every(e=>e.t>={t_clear})") and
          await p.evaluate(f"window.__lullo.C.events.every(e=>e.t>={t_clear})") and "Feed" not in await p.text_content("#hist"))

    joined = "\n".join(logs)
    check("no pairing code, invite secret or alert topic is written to the console",
          secret not in joined and t1 not in joined and t2 not in joined and
          (await n.evaluate("window.__lullo.N.code")) not in joined, str(len(logs)) + " console messages")

    # Delete all data (phone, then nursery)
    await p.click("[data-tab=set]")
    await p.click("#tab-set summary:has-text('Delete data')")
    await p.click("#wipeP")
    await confirm_ok(p)
    await p.wait_for_timeout(2000)
    left = await p.evaluate("Object.keys(localStorage).filter(k=>k.startsWith('lullo-')).filter(k=>k!=='lullo-sv')")
    dbs = await p.evaluate("indexedDB.databases().then(d=>d.map(x=>x.name))")
    check("Delete all data on the phone removes its pairing, key and settings", not left and "lullo" not in dbs, str(left) + str(dbs))
    await n.click("#nursery summary:has-text('Delete data')")
    await n.click("#wipeN")
    await confirm_ok(n)
    await n.wait_for_timeout(2000)
    left = await n.evaluate("Object.keys(localStorage).filter(k=>k.startsWith('lullo-')).filter(k=>k!=='lullo-sv')")
    check("Delete all data on the nursery removes phones, history and keys", not left, str(left))
    check("no script errors", not errors, "; ".join(errors[:3]))
    await nctx.close()
    await pctx.close()


async def test_health(browser):
    print("\n== Monitoring health: microphone, camera, frozen video ==")
    nctx = await context(browser)
    n = await nctx.new_page()
    await start_nursery(n)
    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    await connect_phone(p, n)
    check("healthy nursery shows no warning", not await p.is_visible("#healthB") and await p.text_content("#linkT") == "Connected")
    # Connection details: values measured by the browser, no addresses
    await p.click("[data-tab=monitor]")
    await p.click("#diagD summary")
    ok = await wait_for(p, "/Direct, peer to peer/.test(document.querySelector('#diag').textContent)&&/frames\\/s/.test(document.querySelector('#diag').textContent)", 10000)
    dtext = await p.text_content("#diag")
    fps = re.search(r"(\d+) frames/s", dtext)
    ver = re.search(r"const VER='([^']+)'", (Path(__file__).resolve().parent.parent / "index.html").read_text()).group(1)
    check("Connection details show the measured path, resolution, frame rate, round trip and versions",
          ok and fps and int(fps.group(1)) > 0 and " ms" in dtext and dtext.count(ver) == 2, dtext[:200])
    check("Connection details show no IP addresses", not re.search(r"\d+\.\d+\.\d+\.\d+", dtext))
    # Nursery page hidden or asleep: a distinct status, not just "Degraded"
    await n.evaluate("Object.defineProperty(document,'visibilityState',{configurable:true,get:()=>'hidden'})")
    ok = await wait_for(p, "document.querySelector('#linkT').textContent==='Monitoring interrupted'", 8000)
    check("a hidden nursery page shows Monitoring interrupted", ok, await p.text_content("#linkT"))
    await n.evaluate("delete document.visibilityState")
    ok = await wait_for(p, "document.querySelector('#linkT').textContent==='Connected'", 8000)
    check("the warning clears when the nursery is back on screen", ok, await p.text_content("#linkT"))
    # Sound that stops reaching the phone (the nursery microphone itself is fine)
    await n.evaluate("window.__lullo.authed().forEach(q=>q.call.peerConnection.getTransceivers().forEach(t=>{if(t.receiver.track.kind==='audio')t.sender.replaceTrack(null)}))")
    ok = await wait_for(p, "/Can’t hear the nursery/.test(document.querySelector('#healthB').textContent)", 14000)
    check("sound that stops arriving is reported as Can’t hear the nursery, not as a quiet room", ok and
          await p.text_content("#linkT") == "Degraded", await p.text_content("#healthB"))
    await n.evaluate("window.__lullo.authed().forEach(q=>q.call.peerConnection.getTransceivers().forEach(t=>{if(t.receiver.track.kind==='audio')t.sender.replaceTrack(window.__lullo.N.stream.getAudioTracks()[0])}))")
    ok = await wait_for(p, "document.querySelector('#healthB').hidden", 10000)
    check("the warning clears when sound arrives again", ok, await p.text_content("#healthB"))
    t2ctx = await context(browser, 390, 844)
    p2 = await t2ctx.new_page()
    await connect_phone(p2, n, "parent")
    await p2.dispatch_event("#talkB", "pointerdown")
    await p2.wait_for_timeout(2500)
    await p2.dispatch_event("#talkB", "pointerup")
    await p2.dispatch_event("#talkB", "pointerdown")
    was = await wait_for(n, "!document.querySelector('#talkA').muted", 8000)
    await t2ctx.close()
    # the phone may vanish without closing the connection (as when it loses Wi-Fi); the nursery must still stop within 5 s
    stopped = await wait_for(n, "document.querySelector('#talkA').muted&&!window.__lullo.authed().some(p=>p.talk)", 5000)
    check("talk-back stops within 5 s when the talking phone disconnects, and cry detection resumes", was and stopped, f"talk started={was}")
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('fuss')")  # the last state before the mic stops must not stay on screen
    await n.evaluate("window.__lullo.N.stream.getAudioTracks().forEach(t=>t.stop())")
    ok = await wait_for(p, "document.querySelector('#pH').textContent==='Sound unavailable'", 6000)
    check("a stopped microphone shows Sound unavailable, not Quiet or a stale state", ok, await p.text_content("#pH"))
    check("the phone explains crying can't be detected", "can’t be detected" in await p.text_content("#healthB"))
    check("the phone status shows Sound unavailable", await p.text_content("#linkT") == "Sound unavailable", await p.text_content("#linkT"))
    await n.evaluate("window.__lullo.authed().forEach(p=>p.call.peerConnection.getSenders().forEach(s=>s.track&&s.track.kind==='video'&&s.replaceTrack(null)))")
    ok = await wait_for(p, "/Video frozen/.test(document.querySelector('#healthB').textContent)", 15000)
    check("frozen video is detected and the picture is marked", ok and await p.is_visible("#staleO"))
    await n.evaluate("window.__lullo.N.stream.getVideoTracks().forEach(t=>t.stop())")
    ok = await wait_for(p, "/Camera unavailable/.test(document.querySelector('#healthB').textContent)", 6000)
    check("a stopped camera is reported", ok)
    await p.screenshot(path=str(OUT / "phone-health.png"))
    await nctx.close()
    await pctx.close()


def tc(*args):
    """Traffic control on the loopback interface (needs root and iproute2 with netem)."""
    import subprocess
    pre = [] if os.geteuid() == 0 else ["sudo", "-n"]  # CI runners allow passwordless sudo
    return subprocess.run([*pre, "tc", "qdisc", *args], capture_output=True, text=True)


FRAMES = """(async()=>{const c=window.__lullo.C.vcall,pc=c&&c.peerConnection;if(!pc)return -1;let n=-1;
  (await pc.getStats()).forEach(r=>{if(r.type==='inbound-rtp'&&r.kind==='video')n=r.framesDecoded||0});return n})()"""


async def video_moving(p, ms=4000):
    a = await p.evaluate(FRAMES)
    await p.wait_for_timeout(ms)
    b = await p.evaluate(FRAMES)
    return a >= 0 and b > a


async def test_network(browser):
    print("\n== Network conditions: delay, packet loss, total outage (tc netem on loopback) ==")
    import shutil
    if not shutil.which("tc") or tc("add", "dev", "lo", "root", "netem", "delay", "1ms").returncode != 0:
        print("SKIP  needs tc (iproute2), root or passwordless sudo, and the kernel's netem module; network conditions NOT VERIFIED in this run")
        return
    tc("del", "dev", "lo", "root")
    nctx = await context(browser)
    n = await nctx.new_page()
    await start_nursery(n)
    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    await connect_phone(p, n)
    await p.click("[data-tab=monitor]")
    await p.click("#diagD summary")
    C = "window.__lullo.C"
    try:
        tc("add", "dev", "lo", "root", "netem", "delay", "150ms", "20ms", "loss", "3%")
        await p.wait_for_timeout(15000)
        m = re.search(r"Round trip(\d+) ms", await p.text_content("#diag"))
        rtt = int(m.group(1)) if m else -1
        moving = await video_moving(p)
        check("with about 300 ms round trip and 3% packet loss, monitoring continues (video live, connected)",
              moving and await p.evaluate(f"{C}.auth&&!{C}.lost"), f"link={await p.text_content('#linkT')}")
        check("the measured round trip shows the added delay", rtt >= 200, f"{rtt} ms")
        tc("change", "dev", "lo", "root", "netem", "delay", "150ms", "loss", "35%")
        warned = await wait_for(p, f"!document.querySelector('#healthB').hidden||{C}.lost", 40000)
        check("heavy packet loss is reported (weak connection, frozen video or reconnecting), never shown as all clear", warned,
              f"{await p.text_content('#linkT')}: {await p.text_content('#healthB')}")
        tc("change", "dev", "lo", "root", "netem", "loss", "100%")
        lost = await wait_for(p, f"{C}.lost", 25000)
        check("a total network outage is announced: Reconnecting, Not connected, alarm", lost and
              await p.text_content("#pH") == "Not connected" and await p.is_visible("#lostB"), await p.text_content("#linkT"))
        await p.wait_for_timeout(10000)
        tc("del", "dev", "lo", "root")
        back = await wait_for(p, f"{C}.auth&&!{C}.lost&&{C}.vok", 120000)
        # the re-verified call sends media only after verification, so allow a few seconds for the first frames
        live = False
        for _ in range(5):
            if back and await video_moving(p):
                live = True
                break
        check("monitoring recovers by itself after the outage, re-authenticated, without a new invite, video live within 20 s",
              back and live, f"{await p.text_content('#linkT')}, authenticated={back}, video moving={live}")
    finally:
        tc("del", "dev", "lo", "root")
    await nctx.close()
    await pctx.close()


PEER_PROC = []


async def test_outage(browser):
    print("\n== Signalling outage: the PeerJS server stops and comes back ==")
    import subprocess, signal, atexit, urllib.request
    host, port = PEER.split(":")
    pids = subprocess.run(["pgrep", "-f", f"peerjs --port {port}"], capture_output=True, text=True).stdout.split()
    if not pids:
        print("SKIP  the local PeerJS server isn't running from tests/run.sh; signalling outage NOT VERIFIED in this run")
        return
    nctx = await context(browser)
    n = await nctx.new_page()
    await start_nursery(n)
    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    errors = []  # uncaught script errors only: PeerJS itself logs the lost server connection to the console
    n.on("pageerror", lambda e: errors.append(f"nursery: {e}"))
    p.on("pageerror", lambda e: errors.append(f"phone: {e}"))
    await connect_phone(p, n)
    C = "window.__lullo.C"
    for pid in pids:
        try:
            os.kill(int(pid), signal.SIGKILL)
        except ProcessLookupError:
            pass
    await p.wait_for_timeout(25000)
    check("live monitoring continues while the signalling server is down (media and data are peer to peer)",
          await video_moving(p) and await p.evaluate(f"{C}.auth&&!{C}.lost"), await p.text_content("#linkT"))
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
    check("a cry alert still reaches the phone during the outage", await wait_for(p, f"{C}.st==='cry'", 5000))
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
    # Talk needs a new call, which can't be placed while the server is down: say so, don't fail silently
    await p.click("#talkB")  # first press asks for the microphone
    await wait_for(p, f"!!{C}.mic", 8000)
    await p.wait_for_timeout(500)
    await p.dispatch_event("#talkB", "pointerdown")
    await p.wait_for_timeout(800)
    msg = await p.text_content("#toast")
    await p.dispatch_event("#talkB", "pointerup")
    check("Talk during the outage explains it isn't available, instead of failing silently", "reconnects" in msg and not await p.is_visible("#talkO"), msg)
    # the nursery's video call is lost and can't be placed again yet: the old picture must not look live
    await n.evaluate("window.__lullo.authed().forEach(p=>{try{p.call.close()}catch(e){}p.call=null})")
    frozen = await wait_for(p, "/Video frozen/.test(document.querySelector('#healthB').textContent)", 20000)
    check("with no video call during the outage, the phone shows Video frozen and Not live", frozen and await p.is_visible("#staleO"),
          await p.text_content("#healthB"))
    proc = subprocess.Popen(["npx", "peerjs", "--port", port, "--host", host], cwd=str(ROOT),
                            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
    PEER_PROC.append(proc)
    atexit.register(lambda: os.killpg(proc.pid, signal.SIGTERM) if proc.poll() is None else None)
    for _ in range(60):
        try:
            urllib.request.urlopen(f"http://{PEER}/", timeout=1)
            break
        except Exception:
            await p.wait_for_timeout(500)
    ready = await wait_for(n, "document.querySelector('#linkT').textContent==='Ready to pair'", 60000)
    check("the nursery registers again when the signalling server returns", ready, await n.text_content("#linkT"))
    back = await wait_for(p, f"{C}.vok&&!{C}.frozen", 30000)
    live = False
    for _ in range(4):
        if back and await video_moving(p):
            live = True
            break
    check("the nursery places the video call again when the server is back; video is live", live,
          await p.evaluate(f"JSON.stringify({{auth:{C}.auth,lost:{C}.lost,vok:{C}.vok,frozen:{C}.frozen,link:document.querySelector('#linkT').textContent}})"))
    p2ctx = await context(browser, 390, 844)
    p2 = await p2ctx.new_page()
    await connect_phone(p2, n, "parent")
    check("a new phone can pair after the outage", await p2.evaluate("document.querySelector('#pv').videoWidth") > 0)
    check("the first phone stayed connected through the whole outage", await p.evaluate(f"{C}.auth&&!{C}.lost") and await video_moving(p))
    check("no uncaught script errors during the outage", not errors, "; ".join(errors[:3]))
    for c in (nctx, pctx, p2ctx):
        await c.close()


AXE = (NM / "axe-core" / "axe.min.js")


SETTLE = """Promise.race([Promise.all(document.getAnimations().filter(a=>{const t=a.effect&&a.effect.getTiming();return t&&t.iterations!==Infinity})
  .map(a=>a.finished.catch(()=>{}))),new Promise(r=>setTimeout(r,3000))])"""  # contrast is judged on the settled page, not mid-fade


async def axe(page, label, only=None):
    """Run axe-core (WCAG 2.1 A/AA rules) in the page. It is evaluated through DevTools, which the CSP doesn't
    block, so the page's own policy stays as strict as in production."""
    if not await page.evaluate("typeof window.axe!=='undefined'"):
        await page.evaluate(AXE.read_text())
    await page.evaluate(SETTLE)
    res = await page.evaluate("""async(sel)=>{const r=await axe.run(sel?document.querySelector(sel):document,
      {runOnly:{type:'tag',values:['wcag2a','wcag2aa','wcag21a','wcag21aa']},resultTypes:['violations']});
      return r.violations.map(v=>({id:v.id,impact:v.impact,n:v.nodes.length,t:v.nodes.slice(0,2).map(x=>x.target.join(' '))}))}""", only)
    serious = [v for v in res if v["impact"] in ("serious", "critical")]
    check(f"accessibility ({label}): no serious or critical WCAG 2.1 AA problems", not serious,
          "; ".join(f"{v['id']}×{v['n']} {v['t']}" for v in serious)[:300])
    return res


TEXT_SPACING = """(()=>{for(const e of document.querySelectorAll('body *')){const s=e.style;s.lineHeight='1.5';s.letterSpacing='0.12em';
  s.wordSpacing='0.16em';if(e.tagName==='P')s.marginBottom='2em'}})()"""
CLIPPED = """[...document.querySelectorAll('button,label,.chip,h1,h2,h3,p,b,span,summary,a')].filter(e=>{if(!e.offsetParent||!e.textContent.trim()||e.classList.contains('vh'))return false;
  const s=getComputedStyle(e);if(!/hidden|clip/.test(s.overflowX+s.overflowY)&&s.textOverflow!=='ellipsis')return false;
  return e.scrollWidth>e.clientWidth+2||e.scrollHeight>e.clientHeight+2}).map(e=>e.id||e.textContent.trim().slice(0,24))"""


async def test_a11y(browser):
    print("\n== Accessibility (axe-core, WCAG 2.1 A/AA) and keyboard use ==")
    if not AXE.exists():
        check("axe-core is installed (npm ci)", False)
        return
    nctx = await context(browser)
    n = await nctx.new_page()
    await n.goto(url())
    await axe(n, "home screen")
    await start_nursery(n)
    await axe(n, "nursery screen")
    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    await p.goto(url())
    await p.click("#goP")
    await axe(p, "phone join form")
    await connect_phone(p, n)
    await axe(p, "phone, Soothe tab")
    for tab in ("home", "monitor", "soothe", "care", "set"):
        await p.click(f"[data-tab={tab}]")
        await p.wait_for_timeout(300)
        await axe(p, f"phone, {tab} section")
    # keyboard: every switch and tab is reachable with Tab and has a name
    unnamed = await p.evaluate("""[...document.querySelectorAll('button,[role=switch],input,select,summary,a[href]')]
      .filter(e=>e.offsetParent&&!(e.getAttribute('aria-label')||e.textContent.trim()||e.labels&&e.labels.length||e.title||e.placeholder))
      .map(e=>e.id||e.outerHTML.slice(0,60))""")
    check("every visible control has an accessible name", not unnamed, str(unnamed)[:200])
    untabbable = await p.evaluate("""[...document.querySelectorAll('button,[role=switch],input,select,summary')]
      .filter(e=>e.offsetParent&&e.tabIndex<0).map(e=>e.id||e.textContent.slice(0,20))""")
    check("visible controls are reachable with the keyboard", not untabbable, str(untabbable))
    await p.keyboard.press("Tab")
    ring = await p.evaluate("(()=>{const e=document.activeElement,s=getComputedStyle(e);return s.outlineStyle!=='none'||s.boxShadow!=='none'})()")
    check("keyboard focus is visible", ring)
    # critical warnings use words, not colour alone
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
    await p.wait_for_timeout(1200)
    check("crying is announced in words, not by colour alone", await p.text_content("#pH") == "Crying")
    live = await p.evaluate("['#healthB','#lostB'].map(s=>{const e=document.querySelector(s);return e.getAttribute('role')||e.getAttribute('aria-live')})")
    check("warnings are announced to screen readers (role=alert or aria-live)", all(live), str(live))
    check("a change of state is announced to screen readers without moving focus",
          await p.evaluate("(()=>{const e=document.querySelector('#srSt');return e.getAttribute('role')==='status'&&e.textContent==='Nursery: Crying'})()"),
          await p.text_content("#srSt"))
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
    await p.wait_for_timeout(1200)
    check("the return to quiet is announced too", await p.text_content("#srSt") == "Nursery: Quiet", await p.text_content("#srSt"))
    # WCAG 1.4.12 text spacing: wider lines, letters, words and paragraphs must not hide content or controls
    await p.click("[data-tab=soothe]")
    for page, label in ((p, "phone"), (n, "nursery")):
        await page.evaluate(TEXT_SPACING)
        await page.wait_for_timeout(300)
        over = await page.evaluate(OVERFLOW)
        clipped = await page.evaluate(CLIPPED)
        check(f"text spacing ({label}): no sideways scrolling and no cut-off text", over <= 1 and not clipped,
              f"overflow {over}px; clipped {clipped[:4]}")
    await p.reload()
    await n.reload()
    if await p.is_visible("#resume"):
        await p.click("#resume")
    await wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000)
    # WCAG 1.4.10 reflow: everything usable at 320 CSS px wide (a 1280 px screen zoomed to 400%)
    for page, label in ((p, "phone"), (n, "nursery")):
        await page.set_viewport_size({"width": 320, "height": 640})
        await page.wait_for_timeout(500)
        check(f"reflow at 320 px ({label}): no sideways scrolling", await page.evaluate(OVERFLOW) <= 1,
              f"{await page.evaluate(OVERFLOW)}px")
    rm = await browser.new_context(reduced_motion="reduce", viewport={"width": 390, "height": 844})
    r = await rm.new_page()
    await r.goto(url())
    anim = await r.evaluate("[...document.querySelectorAll('*')].some(e=>{const s=getComputedStyle(e);return s.animationName!=='none'&&parseFloat(s.animationDuration)>0})")
    check("with Reduce Motion on, nothing animates", not anim)
    for c in (nctx, pctx, rm):
        await c.close()


VIEWPORTS = {"iPhone SE": (375, 667), "iPhone 15": (393, 852), "iPhone 15 landscape": (852, 393), "Android Pixel 7": (412, 915),
             "small phone 320": (320, 640), "iPad portrait": (820, 1180), "iPad landscape": (1180, 820), "Windows laptop": (1366, 768)}
OVERFLOW = "Math.max(document.documentElement.scrollWidth,document.body.scrollWidth)-window.innerWidth"
SMALL_TARGETS = """[...document.querySelectorAll('button,[role=switch],select,summary,a[href],input[type=checkbox]')]
  .filter(e=>e.offsetParent&&getComputedStyle(e).visibility!=='hidden').map(e=>{const r=e.getBoundingClientRect();return {id:e.id||e.dataset.tab||e.dataset.k||e.textContent.trim().slice(0,16),w:Math.round(r.width),h:Math.round(r.height)}})
  .filter(x=>x.w&&x.h&&(x.w<44||x.h<44))"""


async def test_mobile(browser):
    print("\n== Mobile and tablet viewports (Chromium emulation, not real devices) ==")
    nctx = await context(browser, 820, 1180)
    n = await nctx.new_page()
    await start_nursery(n)
    for name, (w, h) in VIEWPORTS.items():
        ctx = await context(browser, w, h)
        p = await ctx.new_page()
        await p.goto(url())
        home_over = await p.evaluate(OVERFLOW)
        await connect_phone(p, n, "parent")
        over = [await p.evaluate(OVERFLOW)]
        small = []
        for tab in ("home", "monitor", "soothe", "care", "set"):
            await p.click(f"[data-tab={tab}]")
            await p.wait_for_timeout(250)
            over.append(await p.evaluate(OVERFLOW))
            small += await p.evaluate(SMALL_TARGETS)
        await p.click("[data-tab=soothe]")
        await p.evaluate("scrollTo(0,0)")
        await p.wait_for_timeout(200)
        await p.screenshot(path=str(OUT / f"viewport-{name.replace(' ', '-').lower()}.png"))
        check(f"{name} {w}×{h}: no sideways scrolling", home_over <= 1 and max(over) <= 1, f"home {home_over}, phone {over}")
        check(f"{name}: touch targets at least 44 px", not small, str(small[:6]))
        check(f"{name}: video and Talk are on screen without scrolling",
              await p.evaluate("(()=>{const v=document.querySelector('#pv').getBoundingClientRect(),t=document.querySelector('#talkB').getBoundingClientRect();return v.top>=0&&v.top<innerHeight&&t.bottom<=innerHeight+1})()"))
        # a nursery with two cameras (an iPad) adds Switch camera: seven toolbar buttons must still fit without sideways scrolling
        await p.click("[data-tab=home]")
        await p.evaluate("scrollTo(0,0);document.querySelector('#flipB').hidden=false")
        await p.wait_for_timeout(200)
        fit = await p.evaluate("[document.documentElement.scrollWidth-innerWidth,[...document.querySelectorAll('#tools .tb')].every(b=>b.getBoundingClientRect().right<=innerWidth+1),document.querySelector('#talkB').getBoundingClientRect().bottom<=innerHeight+1]")
        check(f"{name}: with Switch camera too (two-camera nursery), the toolbar fits and Talk stays on screen", fit[0] <= 1 and fit[1] and fit[2], str(fit))
        await ctx.close()
    for name in ("iPad portrait", "iPad landscape"):
        w, h = VIEWPORTS[name]
        await n.set_viewport_size({"width": w, "height": h})
        await n.wait_for_timeout(400)
        check(f"nursery on {name}: no sideways scrolling", await n.evaluate(OVERFLOW) <= 1)
        await n.screenshot(path=str(OUT / f"nursery-{name.replace(' ', '-').lower()}.png"))
    page = SRC
    check("the page extends under notches and home bars (viewport-fit=cover) and pads for them (safe-area insets)",
          "viewport-fit=cover" in page and "safe-area-inset-bottom" in page and "safe-area-inset-top" in page)
    check("no service worker: devices can't be held on an old version", "serviceWorker" not in page)
    await nctx.close()


async def test_preview(browser):
    """A copy in a /preview/ folder (tools/make-preview.sh) is a test version kept apart from the live app on the same origin."""
    print("\n== Isolated preview (test version in a /preview/ folder) ==")
    subprocess.run(["bash", str(ROOT / "tools" / "make-preview.sh"), str(OUT / "site")], check=True, capture_output=True)
    pv_url = f"{BASE}tests/out/site/preview/?peer={PEER}"
    ctx = await context(browser)
    prod = await ctx.new_page()
    prod_code = await start_nursery(prod)
    check("the live app shows no TEST VERSION label", await prod.evaluate("document.querySelector('#testV').hidden"))
    await prod.close()
    pv = await ctx.new_page()
    # the live app's keys, read once it has closed (a running nursery can still save movement history until then)
    await pv.goto(f"{BASE}manifest.webmanifest")
    prod_keys = await pv.evaluate("Object.keys(localStorage).sort()")
    await pv.goto(pv_url)
    await pv.wait_for_timeout(600)
    check("the preview shows a TEST VERSION label", await pv.is_visible("#testV") and "TEST VERSION" in await pv.text_content("#testV"))
    check("the preview's page title says TEST", (await pv.title()).startswith("TEST"))
    await pv.click("#goN")
    await pv.click("#allowCam")
    await pv.wait_for_timeout(3500)
    if await pv.is_visible("#nSkip"):
        await pv.click("#nSkip")
    pv_code = (await pv.text_content("#ncode")).replace("-", "")
    check("the preview nursery has its own room code, not the live one", pv_code and pv_code != prod_code, f"{pv_code} vs {prod_code}")
    keys = await pv.evaluate("Object.keys(localStorage).sort()")
    new = [k for k in keys if k not in prod_keys]
    check("the preview stores only under lullo-preview- and leaves the live app's data as it was",
          new and all(k.startswith("lullo-preview-") for k in new) and all(k in keys for k in prod_keys), str(new))
    dbs = await pv.evaluate("indexedDB.databases().then(d=>d.map(x=>x.name).sort())")
    check("the preview's device key is in its own database (lullo-preview)", dbs == ["lullo", "lullo-preview"], str(dbs))
    pv.on("dialog", lambda d: asyncio.ensure_future(d.accept()))
    await pv.click("#nursery summary:has-text('Delete data')")
    await pv.click("#wipeN")
    await confirm_ok(pv)
    await pv.wait_for_timeout(1500)
    after = await pv.evaluate("Object.keys(localStorage).sort()")  # the reloaded page writes its storage version (sv) again
    dbs = await pv.evaluate("indexedDB.databases().then(d=>d.map(x=>x.name).sort())")
    check("Delete all data in the preview leaves the live app's pairings and key alone",
          not any(k.startswith("lullo-preview-") and k != "lullo-preview-sv" for k in after) and all(k in after for k in prod_keys) and "lullo" in dbs and "lullo-preview" not in dbs,
          f"{after} {dbs}")
    m = json.loads((OUT / "site" / "preview" / "manifest.webmanifest").read_text())
    check("the preview's Home Screen name says TEST", "TEST" in m["short_name"] and "TEST" in m["name"])
    await ctx.close()


STALL_FIRST_CONNECT = """(()=>{let P;Object.defineProperty(window,'Peer',{configurable:true,get(){return P},set(v){P=v;const c=v.prototype.connect;let n=0;
 v.prototype.connect=function(...a){if(n++===0)return {on(){},send(){},close(){},open:false,peer:a[0]};return c.apply(this,a)}}})})()"""


async def test_stall(browser):
    """A phone whose first connection attempt never answers (no open, no close) must try again by itself."""
    print("\n== First connection attempt stalls ==")
    nctx = await context(browser)
    n = await nctx.new_page()
    await start_nursery(n)
    pctx = await context(browser, 390, 844)
    await pctx.add_init_script(STALL_FIRST_CONNECT)
    p = await pctx.new_page()
    await p.goto(await invite_link(n))
    await p.wait_for_timeout(8000)
    check("the stalled first attempt shows Connecting (not connected, not an error)", await p.text_content("#linkT") == "Connecting",
          await p.text_content("#linkT"))
    asked = await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 30000)
    check("the phone tries again by itself and reaches the nursery (request shown)", asked, await p.text_content("#pwaitT"))
    if asked:
        await n.click("#pendL [data-acc]")
        check("after Accept the phone gets video", await wait_for(p, "document.querySelector('#pv').videoWidth>0", 15000))
    await nctx.close()
    await pctx.close()


def ntfy_read(topic):
    """Messages on a topic, read back from ntfy.sh the way the ntfy app would (cached for 12 h by ntfy)."""
    import urllib.request
    with urllib.request.urlopen(f"https://ntfy.sh/{topic}/json?poll=1&since=all", timeout=15) as r:
        return [json.loads(x) for x in r.read().decode().splitlines() if x.strip()]


async def ntfy_wait(topic, text, ms=20000):
    for _ in range(ms // 2000):
        msgs = await asyncio.to_thread(ntfy_read, topic)
        hit = [m for m in msgs if m.get("event") == "message" and text in m.get("message", "")]
        if hit:
            return hit[0], msgs
        await asyncio.sleep(2)
    return None, msgs


async def test_ntfy_live(browser):
    """Real delivery to ntfy.sh (needs internet). Two alerts to a fresh random topic: normal use, not a load test.
    It proves the nursery's POST reaches ntfy and a subscriber can read it; a phone's notification is a manual test."""
    print("\n== Locked-phone alerts through the real ntfy.sh ==")
    errors = []
    nctx = await context(browser, real_ntfy=True)
    pctx = await context(browser, 390, 844, real_ntfy=True)
    n, p = await nctx.new_page(), await pctx.new_page()
    watch_errors(n, "nursery", errors)
    watch_errors(p, "phone", errors)
    await start_nursery(n)
    await connect_phone(p, n)
    await p.click("[data-tab=set]")
    await p.fill("#pname", "Robin")
    await p.dispatch_event("#pname", "change")
    await p.click("#pushSw")
    topic = (await p.text_content("#topic")).strip()
    check("phone makes a random alert topic", bool(re.fullmatch(r"lullo-[a-z0-9]{26}", topic)), topic[:8] + "…")
    await wait_for(p, "/No alert sent yet/.test(document.querySelector('#pushStat').textContent)", 5000)
    await p.click("#testT")
    msg, _ = await ntfy_wait(topic, "Test alert from your nursery")
    check("Send a test: the nursery's alert reaches ntfy.sh and can be read back from the topic", msg is not None)
    shown = await wait_for(p, "/handed to ntfy/.test(document.querySelector('#pushStat').textContent)", 5000)
    check("the phone says the test was handed to ntfy (and that delivery to the phone can't be confirmed)", shown and
          "can’t confirm delivery" in await p.text_content("#pushStat"))
    await n.evaluate("window.__lullo.N.lastPush=0;window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
    msg, msgs = await ntfy_wait(topic, "Crying in the nursery")
    check("crying: the alert reaches ntfy.sh", msg is not None)
    if msg:
        room = (await n.text_content("#ncode")).replace("-", "")
        sent = json.dumps(msgs)
        name = "Robin"
        check("only the alert text, title and tag leave the house (no room code or phone name)",
              msg.get("title") == "Lullo" and room.lower() not in sent.lower() and name not in sent,
              f"title={msg.get('title')} tags={msg.get('tags')} priority={msg.get('priority')}")
        check("crying alerts use high priority", msg.get("priority", 3) >= 4, str(msg.get("priority")))
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
    check("no script errors", not errors, "; ".join(errors[:3]))
    await nctx.close()
    await pctx.close()


SCALE_STALLS = """(()=>{const g=RTCRtpSender.prototype.getStats;RTCRtpSender.prototype.getStats=async function(){const r=await g.call(this);
  const e=(this.getParameters().encodings||[])[0];if(!e||e.scaleResolutionDownBy!==2)return r;
  const m=new Map();r.forEach((v,k)=>m.set(k,v.type==='outbound-rtp'?{...v,framesSent:7}:v));return m}})()"""


async def test_saver(browser):
    """Data saver in an engine that stops sending video when it is asked to scale the resolution down (seen in WebKit)."""
    print("\n== Data saver falls back when scaling stops the video ==")
    nctx = await context(browser)
    await nctx.add_init_script(SCALE_STALLS)
    pctx = await context(browser, 390, 844)
    n, p = await nctx.new_page(), await pctx.new_page()
    await start_nursery(n)
    await connect_phone(p, n)
    await p.click("[data-tab=set]")
    await p.click("#qSw")
    enc = "(()=>{const q=window.__lullo.authed()[0];const s=q.call.peerConnection.getSenders().find(x=>x.track&&x.track.kind==='video');return s.getParameters().encodings[0]})()"
    fell = await wait_for(n, "window.__lullo.authed()[0].noScale===true", 15000)
    e = await n.evaluate(enc)
    check("when no frames go out, Data saver drops the scaling and keeps the bitrate and frame-rate limits",
          fell and e.get("scaleResolutionDownBy", 1) == 1 and e.get("maxBitrate") == 250000 and e.get("maxFramerate") == 15, str(e))
    await p.click("#qSw")
    await p.wait_for_timeout(1500)
    e = await n.evaluate(enc)
    check("turning Data saver off restores full quality", "maxBitrate" not in e and e.get("scaleResolutionDownBy", 1) == 1, str(e))
    await nctx.close()
    await pctx.close()
    nctx, pctx = await context(browser), await context(browser, 390, 844)
    n, p = await nctx.new_page(), await pctx.new_page()
    await start_nursery(n)
    await connect_phone(p, n)
    await p.click("[data-tab=set]")
    await p.click("#qSw")
    await p.wait_for_timeout(8000)
    e = await n.evaluate(enc)
    check("in an engine that scales normally, Data saver halves the resolution and stays that way",
          e.get("scaleResolutionDownBy") == 2 and not await n.evaluate("!!window.__lullo.authed()[0].noScale"), str(e))
    await nctx.close()
    await pctx.close()
    # an iPad nursery (Safari's engine): never asked to scale, only to cap bitrate and frame rate (F28)
    nctx, pctx = await context(browser, ua=IPAD_UA), await context(browser, 390, 844)
    n, p = await nctx.new_page(), await pctx.new_page()
    await start_nursery(n)
    await connect_phone(p, n)
    await p.click("[data-tab=set]")
    await p.click("#qSw")
    await p.wait_for_timeout(2500)
    e = await n.evaluate(enc)
    check("an iPad nursery caps bitrate and frame rate for Data saver without scaling the resolution",
          e.get("scaleResolutionDownBy", 1) == 1 and e.get("maxBitrate") == 250000 and e.get("maxFramerate") == 15, str(e))
    await nctx.close()
    await pctx.close()


async def test_ui(browser):
    """Phase 5 interface: set-up guide, sections, preferences, Customise, favourites, care log, Nightstand, diagnostics, layouts."""
    print("\n== Interface: set-up guide, sections, preferences, Nightstand, care log ==")
    errors = []
    nctx = await context(browser)
    n = await nctx.new_page()
    watch_errors(n, "nursery", errors)
    await n.goto(url())
    await n.click("#goN")
    step = lambda: n.text_content("#nStepT")  # noqa: E731
    check("the nursery guide starts at step 1 and asks for the camera first",
          "Step 1 of 4" in await step() and await n.is_visible("#allowCam") and not await n.is_visible("#qr"))
    await n.click("#allowCam")
    ready = await wait_for(n, "document.querySelector('#linkT').textContent==='Ready to pair'", 15000)
    check("step 2 shows the live picture and what this device can do", ready and "Step 2 of 4" in await step() and
          await n.is_visible("#capL") and await n.evaluate("document.querySelector('.nprev').videoWidth>0"))
    await n.click("#nNext")
    check("step 3 is safe placement, with the not-a-medical-device note", "Step 3 of 4" in await step() and
          "not a medical device" in (await n.text_content("#nursery")).lower())
    await n.click("#nBack")
    check("Back returns to the previous step", "Step 2 of 4" in await step())
    await n.click("#nNext")
    await n.click("#nNext")
    check("step 4 shows the invite QR code", "Step 4 of 4" in await step() and await n.is_visible("#qr") and
          bool(await n.evaluate("document.querySelector('#qr').dataset.link||''")))
    await n.click("#nNext")
    check("Finish opens the nursery dashboard", await n.evaluate("document.querySelector('#nursery').dataset.step") == "done" and
          await n.is_visible("#startN") and await n.is_visible("#nHealth"))

    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    watch_errors(p, "phone", errors)
    await connect_phone(p, n)
    C = "window.__lullo.C"
    await p.click("#nav [data-tab=home]")
    healthy = await wait_for(p, "/Working/.test(document.querySelector('#hHealth').textContent)", 6000)  # first heartbeat comes within 2 s
    check("Home shows the welcome, quick actions and nursery health", await p.is_visible("#welC") and await p.is_visible("#qa") and healthy,
          f"welcome {await p.is_visible('#welC')}, health: {(await p.text_content('#hHealth'))[:80]}")
    src0 = await p.evaluate("document.querySelector('#pv').srcObject&&document.querySelector('#pv').srcObject.id")
    for sec in ("monitor", "soothe", "care", "set", "home"):
        await p.click(f"#nav [data-tab={sec}]")
        await p.wait_for_timeout(250)
        check(f"section {sec} opens and is marked current", await p.is_visible(f"#tab-{sec}") and
              await p.get_attribute(f"#nav [data-tab={sec}]", "aria-current") == "page")
    await p.wait_for_timeout(1000)
    check("switching sections keeps the same live connection and video", await p.evaluate(f"{C}.auth&&!{C}.lost") and
          await p.evaluate("document.querySelector('#pv').srcObject&&document.querySelector('#pv').srcObject.id") == src0 and
          await video_moving(p, 2000))
    check("the Monitor section lists connection health", await p.click("#nav [data-tab=monitor]") is None and
          "Working" in await p.text_content("#mConn"))

    # chips and buttons never cut off or overlap their labels
    cut = []
    for sec in ("home", "soothe", "care", "set"):
        await p.click(f"#nav [data-tab={sec}]")
        await p.wait_for_timeout(200)
        cut += await p.evaluate("""[...document.querySelectorAll('#pmain .chip,#pmain .btn,#pmain .seg button,#nav button')].filter(e=>e.offsetParent&&e.scrollWidth>e.clientWidth+1)
          .map(e=>e.textContent.trim().slice(0,20))""")
    check("no button or chip label is cut off", not cut, str(cut[:6]))

    # WCAG 2.4.11: keyboard focus is never left hidden under the sticky live view, header or bottom navigation
    covered = []
    for sec in ("set", "care"):
        await p.click(f"#nav [data-tab={sec}]")
        await p.evaluate("scrollTo(0,0)")
        for _ in range(35):
            await p.keyboard.press("Tab")
            await p.wait_for_timeout(120)
            r = await p.evaluate("""(()=>{const e=document.activeElement,w=document.querySelector('#watch'),nv=document.querySelector('#nav');
              if(!e||!document.querySelector('#pmain').contains(e)||w.contains(e)||nv.contains(e))return null;const r=e.getBoundingClientRect();if(!r.height)return null;
              const top=Math.max(document.querySelector('header').getBoundingClientRect().bottom,w.getBoundingClientRect().bottom),bot=nv.getBoundingClientRect().top;
              return r.bottom<=top+1||r.top>=bot-1?(e.id||e.getAttribute('aria-label')||e.textContent.trim().slice(0,24)):null})()""")
            if r:
                covered.append(f"{sec}:{r}")
    check("keyboard focus is never hidden under the live view or the navigation (WCAG 2.4.11)", not covered, str(covered[:5]))

    # Preferences: saved, applied, validated
    await p.click("#nav [data-tab=set]")
    await p.click("#prTheme [data-v=night]")
    await p.click("#prText [data-v=xl]")
    check("theme and text size apply at once", await p.evaluate("document.documentElement.dataset.theme==='night'&&document.documentElement.dataset.text==='xl'"))
    await p.reload()
    await p.click("#resume")
    await wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000)
    check("preferences are kept after a reload", await p.evaluate("document.documentElement.dataset.theme==='night'&&document.documentElement.dataset.text==='xl'"))
    await p.evaluate("""localStorage.setItem('lullo-prefs',JSON.stringify({theme:'<img src=x>',text:'huge',density:1,start:'evil',
      order:['bogus','quick','quick'],hide:['quick','__proto__'],favs:['x:y','<b>',42],ns:{layout:'nope',bright:900,dim:'yes'},__proto__:{p:1}}))""")
    await p.reload()
    pr = await p.evaluate("(()=>{const d=document.documentElement.dataset;return [d.theme,d.text,d.density]})()")
    check("damaged or hostile preferences fall back to safe values", pr[0] in ("dark", "light") and pr[1] == "m" and pr[2] == "cozy" and
          await p.evaluate("({}).p===undefined"), str(pr))
    await p.click("#resume")
    await wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000)
    await p.wait_for_timeout(500)
    stored = await p.evaluate("JSON.parse(localStorage.getItem('lullo-prefs')||'{}')")
    check("cleaned preferences keep every card once, only known favourites, and a valid Nightstand",
          sorted(stored.get("order", [])) == sorted(["quick", "care", "alerts", "sound", "health", "duty"]) and
          stored.get("favs") == [] and stored.get("ns", {}).get("layout") == "status" and
          0 <= stored.get("ns", {}).get("bright", -1) <= 100, str(stored)[:200])
    await p.click("#nav [data-tab=set]")
    await p.click("#prReset")
    await confirm_ok(p)

    # Customise Home
    await p.click("#nav [data-tab=home]")
    await p.click("#custB")
    await p.click("#custL [data-cv=duty]")
    await p.click('#custL [data-mv="-1"][data-k=health]')
    await p.click("#custX")
    order = await p.evaluate("JSON.parse(localStorage.getItem('lullo-prefs')).order")
    check("Customise hides a card and moves another", not await p.is_visible("[data-card=duty]") and
          order.index("health") < order.index("sound"), str(order))
    await p.click("#custB")
    await p.click("#custR")
    await p.click("#custX")
    check("Customise › Reset shows every card again", await p.is_visible("[data-card=duty]"))

    # Favourite sounds
    await p.click("#nav [data-tab=soothe]")
    await p.click("[data-sc=fav]")
    check("favourites start empty, with a hint", await p.is_visible("#favE"))
    await p.click("[data-sc=all]")
    await p.click('[data-fav="sound:rain"]')
    await p.click("[data-sc=fav]")
    vis = await p.evaluate("[...document.querySelectorAll('#sounds .tile')].filter(t=>!t.hidden).map(t=>t.dataset.id)")
    check("a starred sound appears under Favourites", vis == ["sound:rain"], str(vis))
    await p.click("[data-sc=all]")

    # Care log: log earlier, filter, edit, delete with confirmation
    await p.click("#nav [data-tab=care]")
    await p.click("#logEarly")
    await p.click("#logDK [data-v=diaper]")
    t = await p.evaluate("(()=>{const d=new Date(Date.now()-90*60e3);return String(d.getHours()).padStart(2,'0')+':'+String(d.getMinutes()).padStart(2,'0')})()")
    await p.fill("#logDTm", t)
    await p.click("#logDOk")
    got = await wait_for(n, "window.__lullo.N.log.some(x=>x.k==='diaper'&&Date.now()-x.t>80*60e3)", 5000)
    check("Log earlier stores the entry at the chosen time", got)
    await p.wait_for_timeout(800)
    await p.click("[data-hf=feed]")
    check("the Feeding filter hides other entries", "Diaper" not in await p.text_content("#hist"))
    await p.click("[data-hf=all]")
    check("history says logged sleep is logged, and movement is not breathing",
          "logged" in (await p.text_content("#tab-care")).lower())
    await p.click("#hist [data-edlog]")
    await p.click("#logDK [data-v=feed]")
    await p.click("#logDOk")
    ok = await wait_for(n, "window.__lullo.N.log.some(x=>x.k==='feed')&&!window.__lullo.N.log.some(x=>x.k==='diaper')", 5000)
    check("Edit changes the entry for everyone", ok)
    await p.wait_for_timeout(600)
    await p.click("#hist [data-unlog]")
    check("Delete asks first", await p.is_visible("#ask"))
    await p.click("#askNo")
    await p.wait_for_timeout(500)
    check("Cancel keeps the entry", await n.evaluate("window.__lullo.N.log.length") == 1)
    await p.click("#hist [data-unlog]")
    await confirm_ok(p)
    check("confirmed Delete removes it", await wait_for(n, "window.__lullo.N.log.length===0", 4000))
    # an older nursery (before 2026.12.06-5) refuses log times and edits, so the phone doesn't offer them
    await p.evaluate("window.__lullo.C.info.ver='2026.12.06-4'")
    await p.click("#nav [data-tab=home]")
    await p.click("#nav [data-tab=care]")
    check("with an older nursery, Log earlier is not offered", not await p.is_visible("#logEarly"))
    await p.evaluate(f"window.__lullo.C.info.ver='{VER}'")
    await p.click("#nav [data-tab=home]")
    await p.click("#nav [data-tab=care]")
    check("with this nursery version, Log earlier is offered", await p.is_visible("#logEarly"))

    # Diagnostic summary: useful, and without codes, keys, topics or names
    await pctx.grant_permissions(["clipboard-read", "clipboard-write"])
    await p.click("#nav [data-tab=set]")
    await p.fill("#pname", "Robin")
    await p.press("#pname", "Enter")
    await p.click("#diagCp")
    await p.wait_for_timeout(400)
    txt = await p.evaluate("navigator.clipboard.readText()")
    code = await p.evaluate(f"{C}.code")
    me = await p.evaluate(f"{C}.me")
    check("the diagnostic summary has versions and link state", VER in txt and "Connected" in txt, txt[:120])
    check("the diagnostic summary leaves out the room code, device id and names",
          code not in txt and code.upper() not in txt and (me or "§") not in txt and "Robin" not in txt and not re.search(r"\d+\.\d+\.\d+\.\d+", txt))

    # Nightstand: dim bedside view; warnings are never hidden
    await p.click("#nav [data-tab=monitor]")
    await p.click("#standB")
    check("Nightstand opens with a clock and the nursery state", await p.is_visible("#nstand") and
          bool(re.search(r"\d", await p.text_content("#nsClock"))) and
          await p.text_content("#nsStateT") == await p.text_content("#pH"), f'{await p.text_content("#nsStateT")} / {await p.text_content("#pH")}')
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('cry')")
    shown = await wait_for(p, "!document.querySelector('#nsWarn').hidden&&/Crying/.test(document.querySelector('#nsWarn').textContent)", 4000)
    check("crying shows on the Nightstand and brightens it", shown and await p.evaluate("document.querySelector('#nstand').classList.contains('alert')"))
    await p.click("#nsSetB")
    over = await p.evaluate("(()=>{const w=document.querySelector('#nsWarn').getBoundingClientRect(),s=document.querySelector('#nsSet').getBoundingClientRect();return [Math.round(w.bottom),Math.round(s.top)]})()")
    check("the open Nightstand settings sit below the warning, so no control is hidden under it", over[1] >= over[0], str(over))
    await p.click("#nsAlSw")
    check("with brightening off, the crying warning still shows", await p.is_visible("#nsWarn") and
          not await p.evaluate("document.querySelector('#nstand').classList.contains('alert')"))
    await p.click("#nsAlSw")
    await n.evaluate("window.__lullo.N.hi=window.__lullo.N.mid=window.__lullo.N.low=0;window.__lullo.setSt('quiet')")
    await p.click("#nsLay [data-v=video]")
    await p.wait_for_timeout(800)
    check("the Video layout shows the live picture", await p.evaluate("document.querySelector('#nsVid').videoWidth>0"))
    await p.click("#nsSetB")
    await p.keyboard.press("Escape")
    check("Escape closes the Nightstand", not await p.is_visible("#nstand"))
    await p.click("#standB")
    await p.screenshot(path=str(OUT / "phone-nightstand.png"))
    await n.close()
    lost = await wait_for(p, "!document.querySelector('#nsWarn').hidden&&/Not connected/.test(document.querySelector('#nsWarn').textContent)", 15000)
    check("a lost connection shows on the Nightstand", lost, await p.text_content("#nsWarn"))
    await p.keyboard.press("Escape")
    check("the sound meter says when no sound data is arriving", await p.is_visible("#noData"))
    await p.click("#nav [data-tab=home]")
    await p.evaluate("scrollTo(0,0)")
    box = await p.evaluate("(()=>{const r=document.querySelector('#pwrap').getBoundingClientRect();return [Math.round(r.width),Math.round(r.height)]})()")
    check("the picture keeps its size, marked Not live, when the connection drops", box[0] > 300 and box[1] > 150 and
          await p.is_visible("#staleO"), str(box))
    check("no script errors", not errors, "; ".join(errors[:3]))
    await nctx.close()
    await pctx.close()

    # Layouts from 320 to 2560 px: desktop sidebar, no sideways scrolling
    nctx = await context(browser)
    n = await nctx.new_page()
    await start_nursery(n)
    for w, h in ((320, 640), (768, 1024), (1024, 768), (1440, 900), (1920, 1080), (2560, 1440)):
        ctx = await context(browser, w, h)
        p = await ctx.new_page()
        await connect_phone(p, n, "parent")
        over = []
        for sec in ("home", "monitor", "soothe", "care", "set"):
            await p.click(f"#nav [data-tab={sec}]")
            await p.wait_for_timeout(200)
            over.append(await p.evaluate(OVERFLOW))
        side = await p.evaluate("(()=>{const a=document.querySelector('#nav').getBoundingClientRect(),b=document.querySelector('#stage').getBoundingClientRect();return a.right<=b.left+1})()")
        check(f"{w}×{h}: no sideways scrolling in any section" + (", navigation in a sidebar" if w >= 1024 else ", navigation at the bottom"),
              max(over) <= 1 and (side if w >= 1024 else not side), f"overflow {over}")
        if w in (320, 1440, 2560):
            await p.click("#nav [data-tab=home]")
            await p.screenshot(path=str(OUT / f"layout-{w}.png"))
        await ctx.close()
    await nctx.close()

    # Themes: every theme passes axe on the phone
    nctx = await context(browser)
    n = await nctx.new_page()
    await start_nursery(n)
    pctx = await context(browser, 390, 844)
    p = await pctx.new_page()
    await connect_phone(p, n)
    for th in ("light", "dark", "night"):
        await p.evaluate(f"document.documentElement.dataset.theme='{th}'")
        await p.wait_for_timeout(800)
        for sec in ("home", "set"):
            await p.click(f"#nav [data-tab={sec}]")
            await p.wait_for_timeout(300)
            await axe(p, f"phone, {th} theme, {sec}")
    for th in ("light", "dark"):
        await n.evaluate(f"document.documentElement.dataset.theme='{th}'")
        await n.wait_for_timeout(800)  # let the 0.35 s colour transition finish
        await axe(n, f"nursery dashboard, {th} theme")
    await nctx.close()
    await pctx.close()


TESTS = {"ipad": test_ipad, "pairing": test_pairing, "camera": test_camera, "update": test_update, "security": test_security,
         "extras": test_extras, "attacks": test_attacks, "fake": test_fake_nursery, "health": test_health, "data": test_data,
         "a11y": test_a11y, "mobile": test_mobile, "outage": test_outage, "preview": test_preview, "stall": test_stall,
         "saver": test_saver, "ui": test_ui}
EXTRA = {"live": test_live, "network": test_network, "ntfy": test_ntfy_live}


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
