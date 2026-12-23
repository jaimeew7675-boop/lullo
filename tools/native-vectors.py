#!/usr/bin/env python3
"""Test vectors for the native apps, made by the web app's own code.

Loads index.html in Chromium and records what its functions answer for thousands of seeded inputs: pairing maths, message
validation in both directions, care records, timers, stored milk and retention. native/core's tests must give the same answers.

    python3 -m http.server 8080 --bind 127.0.0.1 &
    python3 tools/native-vectors.py            # writes native/vectors/protocol.json and insights.json
    python3 tools/native-vectors.py --check    # fails if the web app's answers changed since
"""
import asyncio, datetime, json, os, pathlib, sys
from playwright.async_api import async_playwright

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "native" / "vectors" / "protocol.json"
OUT2 = OUT.with_name("insights.json")
URL = os.environ.get("LULLO_URL", "http://127.0.0.1:8080/")

# The app keeps its functions private, so a copy is served from memory with one line added that exposes them. index.html is unchanged.
NAMES = "ALPH te b64u sha devId ECP SIG hmac fpOf transcript valid vRec tmrApply milkApply cExpired TO_N FROM_N RETS DAY NEED CAN".split()

JS = r"""
async () => {
 const{__NAMES__}=window.__vec;
 let s=20261223;const R=()=>{s=(s*1103515245+12345)&0x7fffffff;return s/0x7fffffff},ri=(a,b)=>a+Math.floor(R()*(b-a+1)),pick=a=>a[ri(0,a.length-1)];
 const code=n=>Array.from({length:n},()=>ALPH[ri(0,30)]).join(''),b64=n=>Array.from({length:n},()=>'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_'[ri(0,63)]).join('');
 const T0=1800000000000,fp='sha-256 '+Array.from({length:32},()=>ri(0,255).toString(16).padStart(2,'0').toUpperCase()).join(':');
 // pairing maths, with a throwaway key made here
 const kp=await crypto.subtle.generateKey(ECP,true,['sign','verify']),pub=b64u(await crypto.subtle.exportKey('raw',kp.publicKey));
 const tr=transcript('ABCDEFGHJKMN','n'.repeat(22),'p'.repeat(22),pub,pub,fp,fp),sg=b64u(await crypto.subtle.sign(SIG,kp.privateKey,te.encode('N|'+tr)));
 const auth={pub,id:await devId(pub),transcript:tr,sig:sg,mac:await hmac('SECRET26','INV|'+tr),sha:[]};
 for(const m of['','abc','x'.repeat(55),'x'.repeat(56),'x'.repeat(64),'é€😀'.repeat(40)])auth.sha.push([m,b64u(await sha(m)),await hmac(m||'k',m)]);
 const sdp='v=0\r\na=fingerprint:SHA-256 '+fp.slice(8).toLowerCase()+'\r\na=setup:active\r\n';auth.fp=[[sdp,fpOf(sdp)],['v=0\r\n',fpOf('v=0\r\n')]];
 // messages: valid seeds, then random mutations; the verdict is valid()'s own
 const id=b64(16),rid=code(16),op=code(12),seedN={auth:{v:2,n:b64(22),pk:b64(87),sig:b64(86),name:'Mum',inv:b64(43)},ping:{},name:{name:'Dad’s phone'},q:{v:'low'},qm:{m:'auto'},rv:{},mfp:{id:'mc_x1',l:fp,r:fp},snd:{k:'shush'},song:{k:'drift'},stop:{},vol:{v:40},timer:{v:30},light:{c:'sea',b:20},sens:{v:60},auto:{v:true},flip:{},talk:{on:true},duty:{on:false},push:{topic:null},ptest:{},wcap:{ch:'wp',c:b64(16)+'.'+b64(32),f:false},log:{k:'feed',at:T0},csync:{ep:code(12),seq:7},cdel:{op,id:rid},ctmr:{op,id:rid,a:'switch',at:T0,s:'L'},cmilk:{op,id:rid,a:'use',ml:20.5,at:T0},chack:{op,id:rid},cret:{d:90},cfb:{op,id:rid,o:['fed'],nc:''},sactl:{a:'learn'},devs:{},approve:{rid:code(8)},reject:{rid:code(8)},revoke:{id},mkinv:{role:'temp'},clearlog:{},unlog:{id:'AB12'},edlog:{id:'AB12',k:'sleep',at:T0},prof:{id:'a'},pedit:{a:'add',n:'Sam'},pacc:{id,pr:['a','b1']}};
 const recs={feed:{},breast:{e:T0+900000,sg:[['L',T0,T0+300000],['R',T0+300000,T0+900000]]},bottle:{mk:'formula',of:120,ml:90.5,n:'half'},pump:{sd:'B',l:40,r:35,e:T0+600000,iv:'fridge'},diaper:{ty:'mixed',co:'yellow',cs:'soft'},sleep:{ca:'nap',e:0},wake:{},growth:{wg:4200,ln:530,hc:371.5},act:{a:'tummy',e:T0+60000},appt:{a:'doctor',nm:'Check-up'},note:{n:'Two\nlines'},rem:{nm:'Vitamin D',rp:'day',pu:true},hand:{n:'All fine'},milk:{ml:80,st:'freezer',lb:'A1'},epi:{pk:'cry',sl:'cry',sc:80,sd:['shush'],e:T0+5000},sth:{s:'rain',a:true,vl:40,e:T0+60000},rtn:{nm:'Bath',ca:'bath',tm:1125,dw:127,on:true}};
 const rec=k=>Object.assign({id:code(ri(8,16)),k,t:T0},JSON.parse(JSON.stringify(recs[k])));
 seedN.cput={op,r:rec('diaper'),b:3};
 const seedP={chal:{v:2,n:b64(22),pk:b64(87)},wait:{},deny:{why:'busy'},ok:{sig:b64(86),role:'owner',exp:0,id,pv:b64(43)},hello:{st:'quiet',since:T0,on:T0,events:[],moves:[T0],logs:[],role:'viewer'},info:{duty:null,dutyName:'',push:{on:false},play:null,light:{c:'peach',b:0},sens:60,auto:false,timer:30,vol:40,parents:1,cams:1,video:true,ver:'2026.12.16-5'},st:{st:'cry',since:T0},lv:{v:.31,c:.6,s:.3},mv:{at:T0},logs:{items:[]},cleared:{},talkoff:{},nope:{what:'snd'},care:{ep:code(12),seq:4,ret:365,now:T0,full:true,more:false,items:[]},cok:{op},cno:{op,why:'conflict',r:{}},mfp:{id:'mc_1',l:fp,r:fp},hb:{cam:1,mic:1,vis:true,bat:-1,chg:true},qi:{m:'auto',lv:2,why:''},nst:{at:T0,nt:'',wp:'accepted',rcv:false,test:true},ob:{v:false,k:''},sai:{on:true,l:'cry',c:81,lr:false,md:'full',sm:false},devs:{list:[],pend:[]},inv:{link:'https://x/#r=1',room:code(12),short:code(10),exp:T0,role:'parent'},profs:{list:[],cur:'a'},pacl:{list:[]}};
 const junk=()=>pick([null,true,false,0,1,-1,2,3.5,1e13,-0.1,'','x','<b>','0','true',code(12),b64(16),b64(87),T0,T0+.5,[],[1],['L'],{},{t:1},'a'.repeat(400),'\u0001','ends\n']);
 const mutate=(o,extra)=>{const x=JSON.parse(JSON.stringify(o)),ks=Object.keys(x).filter(k=>k!=='t'),r=R();if(r<.12)return x;if(r<.3&&ks.length)delete x[pick(ks)];else if(r<.42)x[pick(['x','v','at','n','role','e','rev',...extra])]=junk();else if(ks.length){const k=pick(ks);if(typeof x[k]==='string'&&R()<.5)x[k]=x[k]+pick(['x',' ','\n','É']);else if(typeof x[k]==='number'&&R()<.5)x[k]=x[k]*pick([2,-1,.5,1000]);else x[k]=junk()}return x};
 const msgs=(seeds,spec,n)=>{const out=[];for(const t of Object.keys(seeds))for(let i=0;i<n;i++){const o=Object.assign({t},seeds[t]),m=i?mutate(o,[]):o;out.push([JSON.stringify(m),valid(JSON.parse(JSON.stringify(m)),spec[t])?1:0])}return out};
 const toN=msgs(seedN,TO_N,24),toP=msgs(seedP,FROM_N,24);
 const cr=[];for(const k of Object.keys(recs))for(let i=0;i<46;i++){const inb=R()<.5,b=rec(k);if(inb&&R()<.85){b.rev=ri(1,99);b.u=T0}if(inb&&R()<.1){for(const x of Object.keys(b))if(!['id','k','t','rev','u'].includes(x))delete b[x];b.del=1}const m=mutate(b,['sg','ml','st','del','by','ak']);cr.push([JSON.stringify(m),inb?1:0,vRec(JSON.parse(JSON.stringify(m)),inb)?1:0])}
 // timers and milk: random walks, every step and its result
 const tm=[];for(let w=0;w<40;w++){let r=w%4?{id:code(16),k:'breast',t:T0,e:0,sg:[[pick(['L','R']),T0,0]]}:{id:code(16),k:pick(['sleep','pump','act']),t:T0,e:0,ca:'nap'};let at=T0;for(let i=0;i<10;i++){at+=pick([0,1000,600000,7200000,-5000,26000000]);const a=pick(['pause','resume','switch','switch','stop','x']),sd=pick([undefined,undefined,'L','R']),o=tmrApply(r,a,at,sd);tm.push([JSON.stringify(r),a,at,sd||'',o?JSON.stringify(o):'']);if(o)r=o}}
 const mk=[];for(let w=0;w<30;w++){let r={id:code(16),k:'milk',t:T0,ml:pick([80,120.5,33.3]),st:pick(['room','fridge','freezer'])},at=T0;for(let i=0;i<10;i++){at+=60000;const a=pick(['use','use','discard','thaw','move','x']),ml=pick([undefined,10,33.33,.1,500]),st=pick([undefined,'fridge','freezer','room']),[o,why]=milkApply(r,a,ml,st,at);mk.push([JSON.stringify(r),a,ml===undefined?null:ml,st||'',at,o?JSON.stringify(o):'',why||'']);if(o)r=o}}
 const ex=[];for(let i=0;i<200;i++){const k=pick(Object.keys(recs)),r=rec(k),ret=pick(RETS),now=T0+ri(0,800)*DAY;if(R()<.3)r.x='used';if(k==='milk')r.lf=pick([0,40]);if(k==='rem')r.dn=R()<.5;ex.push([JSON.stringify(r),ret,now,cExpired(r,ret,now)?1:0])}
 return{note:'Made by tools/native-vectors.py from index.html. Keys here are throwaway.',auth,toNursery:toN,toPhone:toP,records:cr,timers:tm,milk:mk,expired:ex,need:Object.keys(NEED).sort().map(k=>[k,NEED[k]]),can:Object.keys(CAN).map(k=>[k,[...CAN[k]].sort().join(' ')])};
}
"""


# Care wording, CSV and insights (Phases 6 and 7): seeded family histories in several time zones, across daylight saving changes
WORDS = """PREFS CU cDesc careCSV milkGuide feedStats sleepStats dStats pStats tummy nightWakes napEst nightEst sleepIns sootheIns weekRep
 rtnSuggest addDays sod fmt dtime fTod""".split()
ZONES = [("America/New_York", "2027-03-16T15:20:00Z"), ("America/New_York", "2026-11-03T02:10:00Z"), ("Europe/London", "2026-10-27T09:00:00Z"),
         ("Asia/Kolkata", "2026-12-23T20:45:00Z"), ("Australia/Sydney", "2026-10-06T10:00:00Z")]
JS2 = r"""
([now,seed,oz,h24])=>{const{__NAMES__}=window.__vec;let s=seed;const R=()=>{s=(s*1103515245+12345)&0x7fffffff;return s/0x7fffffff},ri=(a,b)=>a+Math.floor(R()*(b-a+1)),pick=a=>a[ri(0,a.length-1)],M=60000,H=3600000,A='ABCDEFGHJKLMNPQRSTUVWXYZ23456789',code=()=>Array.from({length:16},()=>A[ri(0,30)]).join('');
 PREFS.units=oz?{v:'oz',w:'lb',l:'in'}:{v:'ml',w:'kg',l:'cm'};PREFS.clock=h24?'24':'12';PREFS.ai.adj=pick([0,15,-30]);CU.wk=0;
 const L=[],add=(k,t,o)=>{t=Math.floor(t);if(t<=now)L.push(Object.assign({id:code(),k,t,rev:L.length+1,u:t,by:pick(['Mum','Dad'])},o))},d0=sod(now),n=ri(3,40);
 for(let i=n;i>=0;i--){if(R()<.12)continue;const d=addDays(d0,-i);let t=d+ri(6*60,8*60)*M;
  for(let j=ri(2,4);j>0;j--){t+=ri(60,170)*M;const e=t+ri(20,120)*M;if(e<now)add('sleep',t,{ca:'nap',e});else if(R()<.5&&t<now){add('sleep',t,{ca:'nap',e:0});break}t=e}
  const b=d+ri(18*60+30,22*60)*M;let x=b;for(let j=ri(1,4);j>0;j--){const e=x+ri(60,240)*M;if(e<now)add('sleep',x,{ca:'night',e});x=e+ri(0,50)*M}
  if(R()<.3)add('wake',d+ri(0,300)*M,{});
  for(let j=ri(2,7);j>0;j--){const q=d+ri(0,1439)*M,k=R();if(k<.4){const a=q+ri(3,20)*M,c=a+ri(3,20)*M;if(c<now)add('breast',q,{e:c,sg:[['L',q,a],['R',a,c]]})}else if(k<.8)add('bottle',q,Object.assign({mk:pick(['breast','formula','mixed'])},R()<.8?{ml:ri(200,1800)/10}:{},R()<.5?{of:ri(60,200)}:{},R()<.3?{n:pick(['=1+1','spat up, "a bit"','ok'])}:{}));else add('feed',q,{})}
  for(let j=ri(1,8);j>0;j--)add('diaper',d+ri(0,1439)*M,Object.assign({ty:pick(['wet','dirty','mixed','dry',''])},R()<.3?{co:'yellow',cs:'soft'}:{}));
  if(R()<.4){const q=d+ri(600,1300)*M;add('pump',q,R()<.5?{sd:'B',l:ri(10,90),r:ri(10,90)+.5,e:q+15*M}:{sd:'L',tot:ri(20,160)})}
  if(R()<.6){const q=d+ri(1050,1140)*M;add('act',q,{a:'bath',e:q+ri(5,20)*M})}if(R()<.7){const q=d+ri(540,660)*M;add('act',q,R()<.9?{a:'tummy',e:q+ri(1,20)*M}:pick([{a:'other',nm:'Swing'},{a:'other'},{a:'play'},{a:'walk'}]))}
  if(R()<.6){const q=d+ri(0,1400)*M,e=q+ri(1,900)*1000,o={pk:pick(['cry','fuss']),e};if(R()<.4){o.o=[pick(['sound','fed','held'])]}if(R()<.2)o.nc='talk';if(R()<.3){o.sl='cry';o.sd=['rain']}add('epi',q,o);if(R()<.7)add('sth',q+ri(0,60)*1000,{s:pick(['rain','shush','drift']),a:R()<.5,vl:ri(10,90),e:q+ri(61,1800)*1000})}}
 add('growth',now-ri(1,30)*24*H,{wg:ri(2500,9000),ln:ri(450,700),hc:371.5});add('appt',now-H,{a:'vaccine',nm:'8 weeks'});add('note',now-2*H,{n:'x'.repeat(ri(5,200))});add('rem',now-3*H,{nm:'Vitamin D',rp:'day',dn:R()<.5});add('hand',now-H,{n:'All fine',ak:[['Dad',now-1000]]});
 for(const st of['room','fridge','freezer','thawed'])add('milk',now-ri(1,200)*H,Object.assign({ml:ri(20,200),st},R()<.7?{lf:ri(0,20)}:{},st==='thawed'?{th:now-H}:{}));if(R()<.5)add('rtn',now-9*24*H,{nm:'Bath',ca:'bath',tm:ri(0,1439),dw:ri(1,127),on:R()<.8});
 L.sort((a,b)=>a.t-b.t);const a=addDays(d0,-7),clean=x=>JSON.parse(JSON.stringify(x)),sp=x=>x.replace(/ /g,' ');
 return{now,adj:PREFS.ai.adj,oz,h24,recs:L.map(r=>JSON.stringify(r)),desc:L.map(r=>{const d=cDesc(r,now);return[sp(d.l),sp(d.s)]}),csv:sp(careCSV(L,now)),guide:L.filter(r=>r.k==='milk').map(r=>{const g=milkGuide(r);return[g.by,g.late||0,g.txt]}),
  days:Array.from({length:10},(_,i)=>{const x=addDays(d0,-i),y=addDays(x,1);return clean([x,feedStats(L,x,y,now),sleepStats(L,x,y,now),dStats(L,x,y),pStats(L,x,y),tummy(L,x,y,now),nightWakes(L,x).length,sp(dtime(x+61*M))])}),
  nap:clean(napEst(L,now)),night:clean(nightEst(L,now)),period:clean(sleepIns(L,a,d0,now)),sooth:clean(sootheIns(L,now)).map(({it,...o})=>({...o,n2:it.n})),week:clean(weekRep(L,now)),sug:clean(rtnSuggest(L,now)),tod:sp(fTod(1507.6))}}
"""


async def insights(b, serve):
    out = []
    for i, (tz, at) in enumerate(ZONES):
        ctx = await b.new_context(timezone_id=tz, locale="en-US", bypass_csp=True)
        page = await ctx.new_page()
        await page.route(URL, serve)
        await page.goto(URL)
        for j in range(2):
            now = int(datetime.datetime.fromisoformat(at.replace("Z", "+00:00")).timestamp() * 1000) + j * 7 * 3600000
            r = await page.evaluate(JS2.replace("__NAMES__", ",".join(WORDS)), [now, 1000 * i + 77 * j + 5, j == 1, j == 1])
            out.append({"tz": tz, **r})
        await ctx.close()
    return out


async def main():
    async with async_playwright() as p:
        kw = {"executable_path": os.environ["CHROME"]} if os.environ.get("CHROME") else {}
        b = await p.chromium.launch(**kw)
        page = await b.new_page(bypass_csp=True)
        src = (ROOT / "index.html").read_text()
        hook = "if(LOCAL)window.__lullo="
        assert src.count(hook) == 1, "the test hook line moved"
        body = src.replace(hook, "window.__vec={" + ",".join(f"get {n}(){{return {n}}}" for n in dict.fromkeys(NAMES + WORDS)) + "};" + hook)

        async def serve(route):
            await route.fulfill(body=body, content_type="text/html")

        await page.route(URL, serve)
        errs = []
        page.on("pageerror", lambda e: errs.append(str(e)))
        await page.goto(URL)
        try:
            v = await page.evaluate(JS.replace("__NAMES__", ",".join(NAMES)))
        except Exception:
            print("page errors:", errs)
            raise
        ins = await insights(b, serve)
        await b.close()
    print("insights", len(ins), "histories,", sum(len(x["recs"]) for x in ins), "records; learned nap windows:", sum(not x["nap"]["learn"] for x in ins))
    n = {k: len(x) for k, x in v.items() if isinstance(x, list)}
    ok = {k: sum(r[-1] for r in v[k]) for k in ("toNursery", "toPhone", "records", "expired")}
    print("vectors", n, "accepted", ok)
    for name, key in (("toNursery", "t"), ("toPhone", "t"), ("records", "k")):
        kind = lambda r: str(json.loads(r[0]).get(key))
        good = {kind(r) for r in v[name] if r[-1]}
        seen = {kind(r) for r in v[name]}
        never = {k for k in seen - good if sum(kind(r) == k for r in v[name]) >= 10}
        print(name, len(seen), "kinds; never accepted:", sorted(never) or "none")
    if "--check" in sys.argv:
        old = json.loads(OUT.read_text())
        bad = [k for k in n if old.get(k) != v[k]]
        if json.loads(OUT2.read_text())["histories"] != ins:
            bad.append("insights and wording")
        if bad:
            print("the web app now answers differently for:", ", ".join(bad), "(re-run without --check, then the native tests)")
            sys.exit(1)
        print("the web app still gives the recorded answers")
        return
    # one row per line, so a change shows up as a readable diff
    dump = lambda x: json.dumps(x, ensure_ascii=False, separators=(",", ":"))
    parts = [dump(k) + ":" + ("[\n" + ",\n".join(map(dump, x)) + "\n]" if isinstance(x, list) else dump(x)) for k, x in v.items()]
    OUT.write_text("{" + ",\n".join(parts) + "}\n")
    OUT2.write_text('{"note":"Made by tools/native-vectors.py from index.html; invented families.","histories":[\n' + ",\n".join(map(dump, ins)) + "\n]}\n")
    print("wrote", OUT, OUT.stat().st_size, "and", OUT2, OUT2.stat().st_size, "bytes")


asyncio.run(main())
