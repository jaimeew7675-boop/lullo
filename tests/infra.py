#!/usr/bin/env python3
"""Phase 9 infrastructure tests: Lullo's own services (services/), coturn and the built site, all on this machine.

    python3 tests/infra.py [group ...]      groups: signal relay alerts outage cameras migrate (default: all)

Starts, on 127.0.0.1: coturn (tests/fixtures/turnserver-test.conf, test-only settings), a stand-in push service and
ntfy server (tests/fixtures/fake-push.mjs), Lullo's services (services/bin/lullo-services.js) and the site built
for "development" (tools/build-site.py) served with its _headers (tools/serve-site.py). Nothing on the internet is
contacted: any request to a public host is recorded and refused, and a test fails if the app tried one.
Needs: node 20+, `npm ci` in services/, coturn (`turnserver`), Playwright's Chromium.
"""
import asyncio
import base64
import hashlib
import hmac
import json
import os
import secrets
import shutil
import signal
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import e2e  # noqa: E402
from e2e import check, wait_for, invite_link, to_soothe  # noqa: E402
from playwright.async_api import async_playwright  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "tests" / "out"
SITE = OUT / "site-infra"
OLD_SITE = OUT / "site-old-origin"
SITE_PORT, OLD_PORT, SVC_PORT, PUSH_PORT, TURN_PORT = 8090, 8091, 8787, 8799, 3478
BASE = f"http://127.0.0.1:{SITE_PORT}/"
API = f"http://127.0.0.1:{SVC_PORT}"
# INFRA_EXTERNAL=1: test a stack that is already running on these ports (deploy/compose.dev.yml) instead of starting one;
# INFRA_TURN_SECRET is its coturn secret. Only the groups that don't stop or fake services run that way.
EXTERNAL = os.environ.get("INFRA_EXTERNAL") == "1"
EXTERNAL_GROUPS = ("signal", "relay", "cameras")
TURN_SECRET, TURN_SECRET_OLD = os.environ.get("INFRA_TURN_SECRET") or secrets.token_urlsafe(32), secrets.token_urlsafe(32)
ADMIN = secrets.token_urlsafe(32)
PROCS = {}
PUBLIC_REQUESTS = []

# Force every RTCPeerConnection to use only relay candidates (as on a network that blocks direct connections).
RELAY_ONLY = ("(()=>{const R=window.RTCPeerConnection;window.RTCPeerConnection=function(c,...a){c=Object.assign({},c||{},{iceTransportPolicy:'relay'});"
              "return new R(c,...a)};window.RTCPeerConnection.prototype=R.prototype;Object.setPrototypeOf(window.RTCPeerConnection,R)})()")
# Stand-in for the browser's push subscription (headless Chromium has no push service): returns the fake service's subscription.
def push_stub():
    """The browser's push subscription, stood in (headless Chromium has no push service): a subscription made by the fake
    push service, fetched here because the page's CSP rightly lets the page reach only Lullo's own services."""
    sub = json.dumps(http("GET", f"http://127.0.0.1:{PUSH_PORT}/sub")[1])
    return """(()=>{if(!window.PushManager)return;let cur=null;const S=%s;
 PushManager.prototype.getSubscription=async function(){return cur};
 PushManager.prototype.subscribe=async function(o){if(!o||!o.userVisibleOnly||!o.applicationServerKey)throw new Error('bad options');
  window.__pushKey=o.applicationServerKey;
  cur={endpoint:S.endpoint,toJSON:()=>({endpoint:S.endpoint,keys:S.keys}),unsubscribe:async()=>{cur=null;window.__unsubscribed=(window.__unsubscribed||0)+1;return true}};return cur}})()""" % sub


def http(method, url, body=None, headers=None):
    req = urllib.request.Request(url, method=method, data=None if body is None else json.dumps(body).encode(),
                                 headers={"content-type": "application/json", **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            t = r.read().decode()
            return r.status, (json.loads(t) if t.strip().startswith(("{", "[")) else t)
    except urllib.error.HTTPError as e:
        return e.code, None
    except Exception:
        return 0, None


def wait_http(url, secs=20):
    t = time.time()
    while time.time() - t < secs:
        if http("GET", url)[0] == 200:
            return True
        time.sleep(0.25)
    return False


def turn_creds(secret, label, ttl):
    user = f"{int(time.time()) + ttl}:{label}"
    return user, base64.b64encode(hmac.new(secret.encode(), user.encode(), hashlib.sha1).digest()).decode()


def start_services(extra=None):
    env = {**os.environ, "PORT": str(SVC_PORT), "HOST": "127.0.0.1", "DATA_DIR": str(OUT / "svc-data"), "LULLO_ENV": "development",
           "APP_ORIGINS": f"http://127.0.0.1:{SITE_PORT},http://127.0.0.1:{OLD_PORT}", "TURN_PROVIDER": "coturn",
           "TURN_SECRETS": TURN_SECRET, "TURN_URLS": f"turn:127.0.0.1:{TURN_PORT}?transport=udp,turn:127.0.0.1:{TURN_PORT}?transport=tcp",
           "STUN_URLS": f"stun:127.0.0.1:{TURN_PORT}", "TURN_PROBE": f"127.0.0.1:{TURN_PORT}", "PUSH": "1",
           "VAPID_SUBJECT": "mailto:tests@example.invalid", "PUSH_HOSTS": "127.0.0.1", "NTFY_BASE": f"http://127.0.0.1:{PUSH_PORT}",
           "FCM_SERVICE_ACCOUNT": FCM["account"], "FCM_BASE": f"http://127.0.0.1:{PUSH_PORT}", "FCM_TOKEN_URL": f"http://127.0.0.1:{PUSH_PORT}/token",
           "ADMIN_TOKEN": ADMIN, "LOG_LEVEL": "info", **VAPID, **(extra or {})}
    log = open(OUT / "svc.log", "a")
    PROCS["svc"] = subprocess.Popen(["node", "bin/lullo-services.js"], cwd=ROOT / "services", env=env, stdout=log, stderr=subprocess.STDOUT)
    return wait_http(f"{API}/healthz")


def stop_services(sig=signal.SIGTERM):
    p = PROCS.pop("svc", None)
    if p:
        p.send_signal(sig)
        try:
            p.wait(12)
        except subprocess.TimeoutExpired:
            p.kill()
        return p.returncode
    return None


def start_turn(secrets_list):
    args = ["turnserver", "-c", str(ROOT / "tests/fixtures/turnserver-test.conf")] + [f"--static-auth-secret={s}" for s in secrets_list]
    PROCS["turn"] = subprocess.Popen(args, stdout=open(OUT / "turn.log", "w"), stderr=subprocess.STDOUT)
    time.sleep(1.0)


VAPID = {}
FCM = {"account": ""}  # a throwaway Google service account, made for each run


def start_stack():
    OUT.mkdir(parents=True, exist_ok=True)
    if EXTERNAL:
        return wait_http(f"{API}/healthz", 5) and wait_http(BASE, 5)
    (OUT / "svc.log").write_text("")
    shutil.rmtree(OUT / "svc-data", ignore_errors=True)
    v = subprocess.run(["node", "-e", "import('./src/webpush.js').then(m=>console.log(JSON.stringify(m.generateVapidKeys())))"],
                       cwd=ROOT / "services", capture_output=True, text=True, check=True)
    k = json.loads(v.stdout)
    VAPID.update({"VAPID_PUBLIC_KEY": k["publicKey"], "VAPID_PRIVATE_KEY": k["privateKey"]})
    v = subprocess.run(["node", "-e", "console.log(JSON.stringify({project_id:'lullo-test',client_email:'t@example.invalid',private_key_id:'k',private_key:"
                        "require('crypto').generateKeyPairSync('rsa',{modulusLength:2048}).privateKey.export({type:'pkcs8',format:'pem'})}))"], capture_output=True, text=True, check=True)
    FCM["account"] = v.stdout.strip()
    subprocess.run([sys.executable, "tools/build-site.py", str(SITE), "--env", "development", "--api", API,
                    "--signal", f"ws://127.0.0.1:{SVC_PORT}/signal/", "--ice", "--push", "--ntfy"], cwd=ROOT, check=True, capture_output=True)
    # the "old origin": today's GitHub Pages copy (no services), on another port = another origin
    if OLD_SITE.exists():
        shutil.rmtree(OLD_SITE)
    OLD_SITE.mkdir(parents=True)
    for f in ["index.html", "sw.js", "manifest.webmanifest", "lullo-config.json", "icon-192.png"]:
        shutil.copy2(ROOT / f, OLD_SITE / f)
    for d in ["vendor", "fonts"]:
        shutil.copytree(ROOT / d, OLD_SITE / d)
    PROCS["site"] = subprocess.Popen([sys.executable, "tools/serve-site.py", str(SITE), "--port", str(SITE_PORT)], cwd=ROOT, stdout=subprocess.DEVNULL)
    PROCS["old"] = subprocess.Popen([sys.executable, "tools/serve-site.py", str(OLD_SITE), "--port", str(OLD_PORT)], cwd=ROOT, stdout=subprocess.DEVNULL)
    PROCS["push"] = subprocess.Popen(["node", "tests/fixtures/fake-push.mjs", str(PUSH_PORT)], cwd=ROOT, stdout=subprocess.DEVNULL)
    start_turn([TURN_SECRET, TURN_SECRET_OLD])
    ok = start_services()
    ok = ok and wait_http(BASE) and wait_http(f"http://127.0.0.1:{PUSH_PORT}/log")
    return ok


def stop_stack():
    if EXTERNAL:
        return
    stop_services()
    for p in PROCS.values():
        try:
            p.terminate()
            p.wait(5)
        except Exception:
            p.kill()
    PROCS.clear()


def pushlog():
    return http("GET", f"http://127.0.0.1:{PUSH_PORT}/log")[1] or []


async def ctx(browser, w=1280, h=800, relay=False, push=False, perms=("camera", "microphone")):
    c = await e2e.context(browser, w, h)
    if push:
        await c.grant_permissions(list(perms) + ["notifications"], origin=BASE.rstrip("/"))
    if relay:
        await c.add_init_script(RELAY_ONLY)
    if push:
        await c.add_init_script(push_stub())
    c.on("request", lambda r: PUBLIC_REQUESTS.append(r.url) if not r.url.startswith(("http://127.0.0.1", "data:", "blob:")) else None)
    return c


async def start_nursery(page, base=BASE):
    await page.goto(base)
    await page.click("#goN")
    await page.click("#allowCam")
    await page.wait_for_timeout(3500)
    if await page.is_visible("#nSkip"):
        await page.click("#nSkip")
    return (await page.text_content("#ncode")).replace("-", "")


async def pair(page, n, role=None):
    await page.goto(await invite_link(n, role))
    asked = await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 30000)
    if asked:
        await n.click("#pendL [data-acc]")
    ok = await wait_for(page, "window.__lullo&&window.__lullo.C.auth&&document.querySelector('#pv').videoWidth>0", 30000)
    await page.wait_for_timeout(500)
    await to_soothe(page)
    return asked and ok


async def path_of(page):
    """'relay' or 'direct' for the phone's live video call, from its own getStats."""
    return await page.evaluate("""(async()=>{const c=window.__lullo.C.vcall;if(!c||!c.peerConnection)return null;const s=await c.peerConnection.getStats();
     let pair=null;s.forEach(r=>{if(r.type==='transport'&&r.selectedCandidatePairId)pair=s.get(r.selectedCandidatePairId)});
     if(!pair)s.forEach(r=>{if(r.type==='candidate-pair'&&r.nominated&&r.state==='succeeded')pair=r});if(!pair)return null;
     const l=s.get(pair.localCandidateId),r=s.get(pair.remoteCandidateId);return l.candidateType==='relay'||r.candidateType==='relay'?'relay':'direct'})()""")


async def frames(page):
    return await page.evaluate("(()=>{const v=document.querySelector('#pv');return v.getVideoPlaybackQuality?v.getVideoPlaybackQuality().totalVideoFrames:0})()")


async def video_moves(page, secs=3):
    a = await frames(page)
    await page.wait_for_timeout(secs * 1000)
    return await frames(page) > a + 5


async def test_signal(browser):
    print("\n== Private signalling: authenticated, bound room addresses, no public servers ==")
    PUBLIC_REQUESTS.clear()
    nc = await ctx(browser)
    n = await nc.new_page()
    errs = []
    e2e.watch_errors(n, "nursery", errs)
    await start_nursery(n)
    check("the nursery loads the environment's config and uses Lullo's own signalling server",
          await wait_for(n, "window.__lullo&&window.__lullo.N.peer&&window.__lullo.N.peer.open&&window.__lullo.N.peer.options.host==='127.0.0.1'&&window.__lullo.N.peer.options.port===%d" % SVC_PORT, 15000))
    pc = await ctx(browser, 390, 844)
    p = await pc.new_page()
    e2e.watch_errors(p, "phone", errs)
    check("a phone pairs and watches through the private signalling server", await pair(p, n))
    check("the phone signs its own random id (p-…)", (await p.evaluate("window.__lullo.C.peer.id")).startswith("p-"))
    await p.click("#nav [data-tab=monitor]")
    await p.evaluate("document.querySelector('#diagD').open=true")
    await wait_for(p, "/Signalling/.test(document.querySelector('#diagD').textContent)", 8000)
    diag = await p.evaluate("document.querySelector('#diagD').textContent")
    check("Connection details name the signalling server", "Lullo’s own server" in diag or "Lullo's own server" in diag, diag[:160])
    # a raw WebSocket without a token, and with a stolen-looking token for the nursery's id, are refused
    code = (await n.text_content("#ncode")).replace("-", "").lower()
    r = await p.evaluate("""(id)=>new Promise(res=>{const w=new WebSocket('ws://127.0.0.1:%d/signal/peerjs?key=lullo&id='+id+'&token=x&version=1.5.5');
      w.onmessage=e=>res(JSON.parse(e.data));setTimeout(()=>res('timeout'),4000)})""" % SVC_PORT, "lullo-" + code)
    check("a connection without a valid token is refused", isinstance(r, dict) and r.get("payload", {}).get("msg") == "lullo-auth", str(r))
    r = await p.evaluate("""async(id)=>{const kp=await crypto.subtle.generateKey({name:'ECDSA',namedCurve:'P-256'},false,['sign']);
      const b=x=>btoa(String.fromCharCode(...new Uint8Array(x))).replace(/\\+/g,'-').replace(/\\//g,'_').replace(/=+$/,'');
      const pk=b(await crypto.subtle.exportKey('raw',kp.publicKey)),ts=String(Date.now());
      const sig=b(await crypto.subtle.sign({name:'ECDSA',hash:'SHA-256'},kp.privateKey,new TextEncoder().encode('lullo-svc-1|signal|%s|'+id+'|'+ts)));
      return await new Promise(res=>{const w=new WebSocket('ws://127.0.0.1:%d/signal/peerjs?key=lullo&id='+id+'&token=1.'+ts+'.'+pk+'.'+sig+'&version=1.5.5');
       w.onmessage=e=>res(JSON.parse(e.data));setTimeout(()=>res('timeout'),4000)})}""" % (API, SVC_PORT), "lullo-" + code)
    check("another device's valid token can't take the nursery's room address", isinstance(r, dict) and r.get("payload", {}).get("msg") == "lullo-bound", str(r))
    check("the live session is untouched by those attempts", await video_moves(p))
    # a reloaded nursery takes its own address back at once (no 'unavailable-id' wait as on the public server)
    t0 = time.time()
    await n.reload()
    await e2e.resume(n)
    back = await wait_for(n, "window.__lullo&&window.__lullo.N.peer&&window.__lullo.N.peer.open", 20000)
    took = time.time() - t0
    check("a reloaded nursery is back on its address within seconds", back and took < 12, f"{took:.1f} s")
    again = await wait_for(p, "window.__lullo.C.auth&&!window.__lullo.C.lost", 40000)
    check("…and the phone reconnects to it", again and await video_moves(p))
    check("no request to a public server (PeerJS cloud, ntfy.sh, fonts, CDNs)", not PUBLIC_REQUESTS, ", ".join(PUBLIC_REQUESTS[:3]))
    check("no script errors", not errs, "; ".join(errs[:3]))
    STATE["n"], STATE["nc"], STATE["p"], STATE["pc"] = n, nc, p, pc


STATE = {}


async def test_relay(browser):
    print("\n== Relay (TURN) with short-lived credentials from the service ==")
    nc = await ctx(browser, relay=True)
    n = await nc.new_page()
    await start_nursery(n)
    pc = await ctx(browser, 390, 844, relay=True)
    p = await pc.new_page()
    ok = await pair(p, n)
    check("with direct connections blocked, the phone still pairs and watches", ok)
    ice = await p.evaluate("window.__lullo.ICE.s")
    turn = [s for s in (ice or []) if s.get("username")]
    check("relay credentials came from the service, not from the page's code", bool(turn) and ":" in turn[0]["username"], str(turn)[:120])
    if turn:
        exp = int(turn[0]["username"].split(":")[0])
        check("…and expire (TURN_TTL, 6 hours by default)", 0 < exp - time.time() <= 6 * 3600 + 60, f"{(exp - time.time()) / 3600:.2f} h")
    check("the video goes through the relay", await path_of(p) == "relay", str(await path_of(p)))
    check("relayed video plays", await video_moves(p))
    port = await p.evaluate("""(async()=>{const s=await window.__lullo.C.vcall.peerConnection.getStats();let pr=null;
      s.forEach(r=>{if(r.type==='transport'&&r.selectedCandidatePairId)pr=s.get(r.selectedCandidatePairId)});if(!pr)return 0;
      const l=s.get(pr.localCandidateId);return l.candidateType==='relay'?l.port:0})()""")
    check("the relay address is one coturn handed out (its relay port range)", 49160 <= (port or 0) <= 49260, str(port))
    # expired credentials: no relay candidate; fresh ones (signed with the old or the new secret): relay candidates
    gather = """async(s)=>{const pc=new RTCPeerConnection({iceServers:[s],iceTransportPolicy:'relay'});pc.createDataChannel('x');
      const types=[];pc.onicecandidate=e=>{if(e.candidate)types.push(e.candidate.type)};await pc.setLocalDescription(await pc.createOffer());
      await new Promise(r=>{const t=setTimeout(r,6000);pc.onicegatheringstatechange=()=>{if(pc.iceGatheringState==='complete'){clearTimeout(t);r()}}});pc.close();return types}"""
    u, c = turn_creds(TURN_SECRET, "testexpired", -60)
    t1 = await p.evaluate(gather, {"urls": f"turn:127.0.0.1:{TURN_PORT}?transport=udp", "username": u, "credential": c})
    check("an expired credential gets no relay", "relay" not in t1, str(t1))
    u, c = turn_creds(TURN_SECRET, "testfresh", 120)
    t2 = await p.evaluate(gather, {"urls": f"turn:127.0.0.1:{TURN_PORT}?transport=udp", "username": u, "credential": c})
    check("a fresh credential gets a relay", "relay" in t2, str(t2))
    if not EXTERNAL:  # needs coturn started with two secrets
        u, c = turn_creds(TURN_SECRET_OLD, "testrotated", 120)
        t3 = await p.evaluate(gather, {"urls": f"turn:127.0.0.1:{TURN_PORT}?transport=udp", "username": u, "credential": c})
        check("during a secret rotation, credentials signed with the previous secret still work", "relay" in t3, str(t3))
    u, c = turn_creds("not-the-secret-" + secrets.token_hex(8), "testforged", 120)
    t4 = await p.evaluate(gather, {"urls": f"turn:127.0.0.1:{TURN_PORT}?transport=udp", "username": u, "credential": c})
    check("a credential made without the secret gets no relay", "relay" not in t4, str(t4))
    # the production coturn config refuses to relay into private or loopback addresses (no SSRF through the relay)
    pair_js = """async(s)=>{const cfg={iceServers:[s],iceTransportPolicy:'relay'};const a=new RTCPeerConnection(cfg),b=new RTCPeerConnection(cfg);
      a.onicecandidate=e=>e.candidate&&b.addIceCandidate(e.candidate).catch(()=>{});b.onicecandidate=e=>e.candidate&&a.addIceCandidate(e.candidate).catch(()=>{});
      a.createDataChannel('x');await a.setLocalDescription(await a.createOffer());await b.setRemoteDescription(a.localDescription);
      await b.setLocalDescription(await b.createAnswer());await a.setRemoteDescription(b.localDescription);
      const r=await new Promise(res=>{const t=setTimeout(()=>res(a.iceConnectionState),12000);a.oniceconnectionstatechange=()=>{
        if(['connected','completed','failed'].includes(a.iceConnectionState)){clearTimeout(t);res(a.iceConnectionState)}}});a.close();b.close();return r}"""
    u, c = turn_creds(TURN_SECRET, "testloop", 120)
    via_test = await p.evaluate(pair_js, {"urls": f"turn:127.0.0.1:{TURN_PORT}?transport=udp", "username": u, "credential": c})
    if not EXTERNAL and shutil.which("turnserver"):
        prod = subprocess.Popen(["turnserver", "-c", str(ROOT / "deploy/coturn/turnserver.conf"), "--listening-port", "3479", "--listening-ip", "127.0.0.1",
                                 "--relay-ip", "127.0.0.1", "--min-port", "49300", "--max-port", "49350", "--no-tls", "--no-dtls",
                                 "--pidfile", str(OUT / "turn-prod.pid"), f"--static-auth-secret={TURN_SECRET}"],
                                stdout=open(OUT / "turn-prod.log", "w"), stderr=subprocess.STDOUT)
        try:
            time.sleep(1.0)
            via_prod = await p.evaluate(pair_js, {"urls": "turn:127.0.0.1:3479?transport=udp", "username": u, "credential": c})
        finally:
            prod.terminate()
            prod.wait(5)
        check("the production coturn config refuses to relay to loopback/private addresses (the test config allows it)",
              via_test in ("connected", "completed") and via_prod not in ("connected", "completed"), f"test config: {via_test}, production config: {via_prod}")
    # renewal: the phone replaces its credentials at half their life (forced here) and new connections use them
    before = await p.evaluate("JSON.stringify(window.__lullo.ICE.s)")
    await p.evaluate("window.__lullo.ICE.ref=0")
    await p.evaluate("window.__lullo.iceFetch(true)")
    after = await p.evaluate("JSON.stringify(window.__lullo.ICE.s)")
    live = await p.evaluate("JSON.stringify(window.__lullo.C.peer.options.config.iceServers)")
    check("credentials are renewed and handed to the live PeerJS instance for new connections", before != after and after in live)
    check("the call in progress keeps playing through the renewal", await video_moves(p))
    for x in (nc, pc):
        await x.close()


async def test_alerts(browser):
    print("\n== Alerts through Lullo's own service: ntfy relay, Web Push, receipts, revocation ==")
    n, p = STATE["n"], STATE["p"]
    errs = []
    # ntfy through the service
    await p.click("#nav [data-tab=set]")
    check("the ntfy warning is hidden where the service publishes ntfy alerts", await p.evaluate("document.querySelector('#ntfyNote').hidden"))
    await p.click("#pushSw")
    topic = (await p.text_content("#topic")).strip()
    reg = await wait_for(n, "Object.values(window.__lullo.N.caps).some(c=>c.nt)", 8000)
    check("turning on ntfy registers the topic with the service and gives the nursery only a capability", reg)
    caps = await n.evaluate("JSON.stringify(window.__lullo.N.caps)")
    check("the nursery never stores the topic for the service path", topic not in caps)
    await p.click("#testT")
    t_test = time.time()
    await asyncio.sleep(2)
    nt = [x for x in pushlog() if x["ch"] == "ntfy"]
    check("Send a test: the service publishes to the phone's topic", nt and nt[-1]["body"]["topic"] == topic and "Test alert" in nt[-1]["body"]["message"], str(nt[-1:])[:200].replace(topic or "-", "<topic>"))
    check("…from the server, with no browser Origin (what ntfy.sh requires)", nt and nt[-1]["origin"] is None)
    # Web Push
    STATE["pc"].on("request", lambda r: None)
    await p.context.grant_permissions(["camera", "microphone", "notifications"], origin=BASE.rstrip("/"))
    await p.context.add_init_script(push_stub())
    await p.reload()
    await e2e.resume(p)
    await wait_for(p, "window.__lullo.C.auth", 30000)
    await p.click("#nav [data-tab=set]")
    await p.wait_for_timeout(300)
    check("Lullo notifications are offered", await p.is_visible("#wpSw"))
    await p.click("#wpSw")
    wp = await wait_for(n, "Object.values(window.__lullo.N.caps).some(c=>c.wp)", 10000)
    check("turning them on registers a subscription and hands the nursery a capability", wp)
    reg = await p.evaluate("navigator.serviceWorker.getRegistration().then(r=>!!(r&&r.active))")
    check("the notification service worker is registered", reg)
    sw = (ROOT / "sw.js").read_text()
    check("the service worker has no fetch handler and caches nothing", "'fetch'" not in sw and "caches." not in sw)
    k = await p.evaluate("window.__pushKey?btoa(String.fromCharCode(...new Uint8Array(window.__pushKey))):''")
    check("the browser subscribed with the service's VAPID key", bool(k))
    await asyncio.sleep(max(0, 31 - (time.time() - t_test)))  # tests are limited to one per 30 s per phone
    n0 = len(pushlog())
    await p.click("#wpTest")
    await asyncio.sleep(2.5)
    L = pushlog()[n0:]
    w = [x for x in L if x["ch"] == "webpush"]
    check("Send a test reaches the push service, encrypted and VAPID-signed", w and w[-1]["vapidOk"] and w[-1]["payload"].get("k") == "test", str(w[-1:])[:200])
    st = await wait_for(p, "/accepted by the push service/.test(document.querySelector('#wpStat').textContent)", 6000)
    check("the phone says 'accepted by the push service', not delivered", st, await p.text_content("#wpStat"))
    # deliver that push to the service worker (as the browser's push service would) and wait for the receipt
    payload = json.dumps(w[-1]["payload"]) if w else "{}"
    cdp = await p.context.new_cdp_session(p)
    regs = []
    cdp.on("ServiceWorker.workerRegistrationUpdated", lambda e: regs.extend(e["registrations"]))
    await cdp.send("ServiceWorker.enable")
    rid = None
    for _ in range(40):  # the registration list arrives as an event; give a slow machine up to 10 s
        rid = next((r["registrationId"] for r in regs if not r.get("isDeleted")), None)
        if rid:
            break
        await asyncio.sleep(0.25)
    if rid:
        await cdp.send("ServiceWorker.deliverPushMessage", {"origin": BASE.rstrip("/"), "registrationId": rid, "data": payload})
    got = await wait_for(p, "/shown on this phone/.test(document.querySelector('#wpStat').textContent)", 30000)
    shown = await p.evaluate("navigator.serviceWorker.ready.then(r=>r.getNotifications()).then(l=>l.length).catch(e=>String(e))")
    check("when the service worker shows it, the receipt turns the status into 'shown on this phone'", got,
          f"registration {'found' if rid else 'NOT found'}; notifications shown: {shown}; status: {await p.text_content('#wpStat')}")
    # crying: both channels, one message each; duplicates suppressed
    n0 = len(pushlog())
    await n.evaluate("window.__lullo.N.lastPush=0;window.__lullo.setSt('cry')")
    await asyncio.sleep(3)
    L = pushlog()[n0:]
    check("crying sends one Web Push and one ntfy alert to this phone", sum(1 for x in L if x["ch"] == "webpush") == 1 and sum(1 for x in L if x["ch"] == "ntfy") == 1, str([(x['ch']) for x in L]))
    cry = [x for x in L if x["ch"] == "webpush"]
    check("the cry push is urgent, short-lived and carries only the fixed text",
          cry and cry[0]["urgency"] == "high" and cry[0]["ttl"] == "300" and cry[0]["payload"]["b"] == "Crying in the nursery" and set(cry[0]["payload"]) == {"t", "b", "k", "e", "r", "x"})
    await n.evaluate("window.__lullo.setSt('quiet')")
    # fussing alerts are opt-in
    # Chrome's test microphone beeps, and the detector may call that fussing by itself. setSt('fuss') then changes nothing and
    # no alert is due. Silence it (the track stays live) and wait until the detector has heard two silent seconds.
    await n.evaluate("window.__lullo.N.stream.getAudioTracks().forEach(t=>t.enabled=false)")
    check("the detector hears the silenced microphone", await wait_for(n, "window.__lullo.N.low>=2", 10000))
    await n.evaluate("window.__lullo.setSt('quiet')")
    n0 = len(pushlog())
    await n.evaluate("window.__lullo.setSt('fuss')")
    await asyncio.sleep(2)
    check("no fussing alert unless the phone asked for it", not pushlog()[n0:])
    await n.evaluate("window.__lullo.setSt('quiet')")
    await p.click("#fussSw")
    check("the nursery learns that this phone wants fussing alerts", await wait_for(n, "Object.values(window.__lullo.N.caps).some(c=>c.f)", 5000))
    await n.evaluate("window.__lullo.setSt('fuss')")
    await asyncio.sleep(2.5)
    L = pushlog()[n0:]
    check("with 'Also for fussing' on, fussing sends a gentler alert", any(x["ch"] == "webpush" and x["payload"]["k"] == "fuss" and x["urgency"] == "normal" for x in L), str([(x["ch"], x.get("payload", {}).get("k", "")) for x in L]))
    await n.evaluate("window.__lullo.N.stream.getAudioTracks().forEach(t=>t.enabled=true)")
    await n.evaluate("window.__lullo.setSt('quiet')")
    # authorization: a viewer can't register a capability; malformed capabilities are refused
    vc = await ctx(browser, 390, 844)
    v = await vc.new_page()
    await pair(v, n, "viewer")
    await v.evaluate("window.__lullo.C.conn.send({t:'wcap',ch:'wp',c:'A'.repeat(16)+'.'+'B'.repeat(32),f:true})")
    await v.wait_for_timeout(800)
    caps = await n.evaluate("JSON.stringify(window.__lullo.N.caps)")
    check("a viewer can't give the nursery an alert capability", "AAAAAAAAAAAAAAAA" not in caps)
    before = await n.evaluate("JSON.stringify(window.__lullo.N.caps)")
    for bad in ["{t:'wcap',ch:'wp',c:'short',f:true}", "{t:'wcap',ch:'zz',c:'',f:true}", "{t:'wcap',ch:'wp',c:'',f:'yes'}", "{t:'wcap',ch:'wp',c:'',f:true,x:1}"]:
        await p.evaluate(f"window.__lullo.C.conn.send({bad})")
    await p.wait_for_timeout(600)
    check("malformed capability messages change nothing", before == await n.evaluate("JSON.stringify(window.__lullo.N.caps)"))
    check("the phone stays connected after them", await p.evaluate("window.__lullo.C.auth"))
    await vc.close()
    # revocation: Lullo notifications off → service forgets it; Remove → nursery revokes the rest
    cap_wp = await n.evaluate("Object.values(window.__lullo.N.caps).map(c=>c.wp).find(Boolean)")
    await p.click("#wpSw")
    await asyncio.sleep(1.5)
    s, _ = http("POST", f"{API}/v1/push/send", {"cap": cap_wp, "k": "cry", "e": "after-off"}, {"origin": BASE.rstrip("/")})
    check("turning Lullo notifications off revokes the subscription at the service", s == 404, str(s))
    check("…unsubscribes in the browser and removes the service worker",
          await p.evaluate("navigator.serviceWorker.getRegistration().then(r=>!r)") and await p.evaluate("window.__unsubscribed>=1"))
    cap_nt = await n.evaluate("Object.values(window.__lullo.N.caps).map(c=>c.nt).find(Boolean)")
    pid = await n.evaluate("Object.keys(window.__lullo.N.caps).find(k=>window.__lullo.N.caps[k].nt)")
    await n.evaluate("id=>window.__lullo.removeDev(id)", pid)
    await asyncio.sleep(1.5)
    s, _ = http("POST", f"{API}/v1/push/send", {"cap": cap_nt, "k": "cry", "e": "after-remove"}, {"origin": BASE.rstrip("/")})
    check("Remove on the nursery revokes that phone's alert capability at the service", s == 404, str(s))
    check("…and the nursery forgets it", await n.evaluate("id=>!(id in window.__lullo.N.caps)", pid))
    check("no script errors in the alert tests", not errs, "; ".join(errs[:3]))


async def test_watch(browser):
    print("\n== 'Lullo can't reach the nursery' when the nursery stops renewing (real 3-minute window) ==")
    rigs = []
    for _ in range(2):  # A disappears without turning off; B is turned off properly. Same real wait for both.
        nc = await ctx(browser)
        n = await nc.new_page()
        await start_nursery(n)
        pc = await ctx(browser, 390, 844)
        p = await pc.new_page()
        await pair(p, n)
        await p.click("#nav [data-tab=set]")
        await p.click("#pushSw")
        await wait_for(n, "Object.values(window.__lullo.N.caps).some(c=>c.nt)", 8000)
        topic = (await p.text_content("#topic")).strip()
        await n.evaluate("window.__lullo.svcWatch(true)")
        rigs.append((nc, n, pc, p, topic))
    await asyncio.sleep(1)
    n0 = len(pushlog())
    t0 = time.time()
    await rigs[0][0].close()  # power cut, crash or closed tab: renewals just stop
    await rigs[1][1].evaluate("window.__lullo.stopNursery()")  # Turn off nursery
    await asyncio.sleep(1)
    await rigs[1][0].close()
    got = None
    while time.time() - t0 < 240:
        await asyncio.sleep(5)
        L = [x for x in pushlog()[n0:] if x["ch"] == "ntfy" and x["body"]["topic"] == rigs[0][4]]
        if L and got is None:
            got = time.time() - t0
        if got and time.time() - t0 > got + 60:
            break
    LA = [x for x in pushlog()[n0:] if x["ch"] == "ntfy" and x["body"]["topic"] == rigs[0][4]]
    LB = [x for x in pushlog()[n0:] if x["ch"] == "ntfy" and x["body"]["topic"] == rigs[1][4]]
    check("a nursery that vanishes: its phone gets a 'can't reach the nursery' alert about 3 minutes later",
          got is not None and 150 < got < 240 and LA and "can't reach the nursery" in LA[0]["body"]["message"], f"{got:.0f} s" if got else "none")
    check("…only once", len(LA) == 1, str(len(LA)))
    check("a nursery turned off with Turn off nursery: no such alert in the same real window", not LB, f"{time.time() - t0:.0f} s waited")
    for r in rigs:
        try:
            await r[2].close()
        except Exception:
            pass


async def test_outage(browser):
    print("\n== Service outage and restart: live sessions continue, everything reconnects ==")
    n, p = STATE["n"], STATE["p"]
    await wait_for(p, "window.__lullo.C.auth", 20000)
    rc = stop_services(signal.SIGTERM)
    check("the services stop gracefully on SIGTERM (exit code 0)", rc == 0, str(rc))
    await asyncio.sleep(3)
    check("with signalling down, the live video carries on (peer to peer)", await video_moves(p, 4))
    check("…and the phone doesn't raise the lost-connection alarm", not await p.evaluate("window.__lullo.C.lost"))
    await asyncio.sleep(12)
    check("…still live 15 s later", await video_moves(p, 3) and not await p.evaluate("window.__lullo.C.lost"))
    check("the services come back", start_services())
    back = await wait_for(n, "window.__lullo.N.peer&&window.__lullo.N.peer.open&&!window.__lullo.N.peer.disconnected", 30000)
    check("the nursery reconnects to signalling with a fresh signed token", back)
    pb = await wait_for(p, "window.__lullo.C.peer&&!window.__lullo.C.peer.disconnected", 30000)
    check("so does the phone", pb)
    qc = await ctx(browser, 390, 844)
    q = await qc.new_page()
    check("a new phone can pair after the restart", await pair(q, n))
    # a hard crash (SIGKILL) and restart: same result
    stop_services(signal.SIGKILL)
    await asyncio.sleep(2)
    check("after a crash the live video still plays", await video_moves(p, 3))
    start_services()
    back = await wait_for(n, "window.__lullo.N.peer&&window.__lullo.N.peer.open&&!window.__lullo.N.peer.disconnected", 30000)
    check("after a crash and restart the nursery reconnects and keeps its address (binding stored on disk)", back)
    # the TURN server going down: status page says so, direct sessions unaffected
    PROCS["turn"].terminate()
    PROCS["turn"].wait(5)
    await asyncio.sleep(1)
    status_code, _ = http("GET", f"{API}/status.json")
    # the probe runs every 30 s; ask the service to probe now through a restart-free path: wait for the next probe
    await asyncio.sleep(31)
    _, st = http("GET", f"{API}/status.json")
    check("the public status shows the relay as down when coturn stops", st and st.get("relay") == "down", str(st))
    check("direct sessions are unaffected by the relay outage", await video_moves(p, 3))
    start_turn([TURN_SECRET, TURN_SECRET_OLD])
    await qc.close()
    refused = [l for l in (OUT / "svc.log").read_text().splitlines() if '"why":"auth-signature"' in l or '"why":"locked"' in l]
    check("no reconnection attempt was refused (no wrongly signed retries, no retry flood)", not refused, f"{len(refused)} refused")


async def test_cameras(browser):
    print("\n== Several cameras and caregivers through private infrastructure ==")
    errs = []
    n1c, n2c = await ctx(browser), await ctx(browser)
    n1, n2 = await n1c.new_page(), await n2c.new_page()
    await start_nursery(n1)
    await start_nursery(n2)
    pc = await ctx(browser, 390, 844)
    p = await pc.new_page()
    e2e.watch_errors(p, "phone", errs)
    check("camera 1 pairs", await pair(p, n1))
    asked, req = await e2e.pair_second(p, n2)
    ok2 = await wait_for(p, "document.querySelector('#pv').videoWidth>0", 20000)
    check("camera 2 pairs on the same phone as another camera (its own key and pairing)", asked and req and ok2)
    await p.goto(BASE + "?grid=1")
    await p.wait_for_timeout(1500)
    states = await wait_for(p, "document.querySelectorAll('#gridW .gt').length===2&&[...document.querySelectorAll('.gst')].every(x=>['quiet','fuss'].includes(x.dataset.k))", 40000)
    live = await wait_for(p, "[...document.querySelectorAll('iframe')].every(f=>f.contentDocument&&f.contentDocument.querySelector('#pv')&&f.contentDocument.querySelector('#pv').videoWidth>0)", 20000)
    check("All cameras shows both, each tile connected through the private server and live (tiles allowed by frame-ancestors 'self')", states and live)
    await n2.evaluate("window.__lullo.setSt('cry')")
    cry2 = await wait_for(p, "document.querySelector('.gt[data-slot=\"2\"] .gst').dataset.k==='cry'", 8000)
    calm1 = await p.evaluate("document.querySelector('.gt[data-slot=\"1\"] .gst').dataset.k")
    check("a cry on camera 2 shows on its tile only", cry2 and calm1 != "cry", calm1)
    await n2.evaluate("window.__lullo.setSt('quiet')")
    qc = await ctx(browser, 390, 844)
    q = await qc.new_page()
    check("a second caregiver pairs with camera 1", await pair(q, n1, "parent"))
    check("both caregivers watch at once", await video_moves(q) and await n1.evaluate("window.__lullo.authed().length>=2"))
    check("no script errors", not errs, "; ".join(errs[:3]))
    for x in (n1c, n2c, pc, qc):
        await x.close()


async def test_migrate(browser):
    print("\n== Moving from the old address: care history by backup file, devices paired again ==")
    oc = await e2e.context(browser)
    o = await oc.new_page()
    # the old copy's config can announce the new address: a note with the steps, never a redirect
    cfg = OLD_SITE / "lullo-config.json"
    keep = cfg.read_text()
    cfg.write_text(json.dumps({"v": 1, "env": "production", "moved": "javascript:alert(1)"}))
    await o.goto(f"http://127.0.0.1:{OLD_PORT}/")
    await o.wait_for_timeout(1500)
    check("a 'moved' address that isn't https is ignored", not await o.evaluate("document.querySelector('#movedD').open"))
    cfg.write_text(json.dumps({"v": 1, "env": "production", "moved": "https://lullo.example.org/"}))
    await o.reload()
    shown = await wait_for(o, "document.querySelector('#movedD').open", 6000)
    link = await o.evaluate("[document.querySelector('#movedA').href,document.querySelector('#movedA').rel]")
    check("the old address tells families where Lullo moved, with the steps (back up, set up, invite again)",
          shown and link == ["https://lullo.example.org/", "noopener noreferrer"] and o.url.startswith(f"http://127.0.0.1:{OLD_PORT}"), str(link))
    await o.click("#movedX")
    await o.reload()
    await o.wait_for_timeout(1500)
    check("'Not now' hides it for a day", not await o.evaluate("document.querySelector('#movedD').open"))
    cfg.write_text(keep)
    await start_nursery(o, f"http://127.0.0.1:{OLD_PORT}/")
    check("the old-address copy (no services in its config) runs as before, on the public PeerJS server",
          await o.evaluate("!window.__lullo.INFRA&&!!window.__lullo.N.peer&&window.__lullo.N.peer.options.host==='0.peerjs.com'"))
    await wait_for(o, "window.__lullo.CS&&window.__lullo.CS.ok", 15000)
    now = int(time.time() * 1000)
    recs = [{"id": "MIG" + e2e.rop(13), "k": "diaper", "t": now - i * 3600000, "ty": "wet", "rev": 1, "u": now} for i in range(25)]
    seed = OUT / "migrate-seed.json"
    # two babies: entries 0-9 belong to a second baby "Mia" (id mia2), the rest to the first
    seed.write_text(json.dumps({"lullo": "care-backup", "v": 1, "records": recs, "profiles": [{"id": "a", "n": "Baby"}, {"id": "mia2", "n": "Mia"}],
                                "bps": {r["id"]: "mia2" for r in recs[:10]}}))
    await o.set_input_files("#nRes", str(seed))
    await e2e.confirm_ok(o)
    await wait_for(o, "/restored/.test(document.querySelector('#nResT').textContent)", 8000)
    n_rec = await o.evaluate("[...window.__lullo.CS.recs.values()].filter(r=>!r.del&&/^MIG/.test(r.id)).length")
    check("the old address holds care history (25 entries)", n_rec == 25, str(n_rec))
    old_id = await o.evaluate("window.__lullo.myKey()")
    async with o.expect_download() as dl:
        await o.click("#nBak")
    f = await (await dl.value).path()
    data = json.loads(Path(f).read_text())
    check("the old nursery saves a backup file of the care history", data.get("lullo") == "care-backup" and len(data["records"]) >= 25, f"{len(data.get('records', []))} records")
    check("the backup holds no keys, pairing or device ids", all(k not in json.dumps(data) for k in ["priv", "\"pk\"", "lullo-devs", "\"id\":\"" + str(old_id)]))
    nc = await ctx(browser)
    n = await nc.new_page()
    await start_nursery(n)
    await n.set_input_files("#nRes", f)
    await e2e.confirm_ok(n)
    got = await wait_for(n, "window.__lullo.CS&&[...window.__lullo.CS.recs.values()].filter(r=>!r.del&&/^MIG/.test(r.id)).length>=25", 15000)
    check("the new address restores every care entry from the file", got)
    split = await n.evaluate("""(()=>{const L=window.__lullo,m=[...L.CS.recs.values()].filter(r=>!r.del&&/^MIG/.test(r.id));
      return {mia:L.N.bp.list.some(b=>b.id==='mia2'&&b.n==='Mia'),inMia:m.filter(r=>r.bp==='mia2').length,inFirst:m.filter(r=>!r.bp||r.bp==='a').length}})()""")
    check("…with each baby's entries still under that baby (babies come back from the file)", split == {"mia": True, "inMia": 10, "inFirst": 15}, str(split))
    new_id = await n.evaluate("window.__lullo.myKey()")
    check("the new address has its own device key (keys are never exported); phones pair again", new_id and new_id != old_id)
    check("the new address starts with no paired phones", await n.evaluate("Object.keys(window.__lullo.N.devs||{}).length===0"))
    await oc.close()
    await nc.close()


async def test_native(browser):
    """The native apps' core on Lullo's own services: signed signalling, relay credentials and native push. Needs
    native/core/build/probe.cp (cd native && ./gradlew :core:probeClasspath); CI's native job runs it."""
    print("\n== Native phone on the private stack ==")
    from native import Phone, CP
    if not CP.exists():
        check("native: the core's test phone is built", False, "run: cd native && ./gradlew :core:probeClasspath")
        return
    c = await ctx(browser)
    n = await c.new_page()
    await start_nursery(n)
    p = await Phone(infra=((SITE / "lullo-config.json").read_text(), BASE.rstrip("/"))).start()
    await p.do("join", link=await invite_link(n))
    if await wait_for(n, "!!document.querySelector('#pendL [data-acc]')", 20000):
        await n.click("#pendL [data-acc]")
    st = await p.until(lambda s: s["live"], 20)
    check("native: pairs and sees live video through the private signalling server", st, await p.do("state"))
    before = len(pushlog())
    check("native: an unusable push token is refused", await p.do("push", type="fcm", token="short") is False)
    check("native: its push token is registered with a signed request", await p.do("push", type="fcm", token="t0ken:" + "Ab9-" * 30))
    check("native: the nursery received this phone's alert capability", await wait_for(n, "Object.values(__lullo.N.caps).some(c=>c.wp)", 6000))
    await n.evaluate("__lullo.setSt('cry')")
    got = []
    for _ in range(40):
        got = [x for x in pushlog()[before:] if x["ch"] == "fcm" and x["body"]["message"]["data"]["k"] == "cry"]
        if got:
            break
        await asyncio.sleep(.25)
    check("native: crying on the nursery reaches Google's push service as a high-priority message", got and got[0]["body"]["message"]["android"]["priority"] == "HIGH", pushlog()[before:])
    if got:
        d = got[0]["body"]["message"]["data"]
        check("native: the message holds only the kind and random ids", sorted(d) == ["e", "k", "r", "x"], d)
        st = await p.until(lambda s: s["nst"] and s["nst"]["wp"] == "accepted" and not s["nst"]["rcv"], 8)
        check("native: accepted is not shown as received", st, (await p.do("state"))["nst"])
        http("POST", API + "/v1/push/rcpt", {"r": d["r"]})
    # removing the phone on the nursery revokes its alerts at the service
    def stored():
        f = OUT / "svc-data" / "subs.json"
        return f.read_text() if f.exists() else ""
    for _ in range(24):
        if "t0ken" in stored():
            break
        await asyncio.sleep(.5)
    check("native: (the service holds the token before removal)", "t0ken" in stored())
    me = (await p.do("state"))["me"]
    await n.evaluate("id=>__lullo.removeDev(id)", me)
    ok = False
    for _ in range(24):
        ok = "t0ken" not in stored()
        if ok:
            break
        await asyncio.sleep(.5)
    check("native: removing the phone deletes its push token from the service", ok)
    check("native: no public server was contacted", not PUBLIC_REQUESTS, PUBLIC_REQUESTS[:3])
    check("native: no errors in the core", not [e for e in p.err if "PROBE ERROR" in e], p.err[:6])
    await p.quit()
    await c.close()


GROUPS = {"signal": test_signal, "relay": test_relay, "outage": test_outage, "alerts": test_alerts,
          "cameras": test_cameras, "migrate": test_migrate, "watch": test_watch, "native": test_native}


async def main(sel):
    if not start_stack():
        print("FAIL  could not start the local stack (see tests/out/svc.log, turn.log)")
        return 1
    try:
        async with async_playwright() as pw:
            # Full Chromium, not the stripped "headless shell" Playwright uses by default: the alert tests need
            # service-worker notifications, as on a real phone or computer
            kw = {"executable_path": os.environ["CHROME"]} if os.environ.get("CHROME") else {"channel": "chromium"}
            browser = await pw.chromium.launch(args=e2e.ARGS, **kw)
            order = [g for g in GROUPS if g in sel]
            if any(g in order for g in ("alerts", "outage")) and "signal" not in order:
                order.insert(0, "signal")
            for g in order:
                await GROUPS[g](browser)
            await browser.close()
    finally:
        stop_stack()
    f = e2e.failures
    print(f"\n{'All infrastructure tests passed' if not f else str(len(f)) + ' failed: ' + ', '.join(f)}  (index.html version {e2e.VER})")
    return 1 if f else 0


if __name__ == "__main__":
    # "native" needs the Kotlin build, so it runs only when named
    picked = [a for a in sys.argv[1:] if a in GROUPS] or [g for g in GROUPS if g != "native"]
    if EXTERNAL:
        picked = [g for g in picked if g in EXTERNAL_GROUPS]
    sys.exit(asyncio.run(main(picked)))
