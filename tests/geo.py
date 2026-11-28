"""योजना-13 (28-11): हर एंट्री पर जगह की मुहर, लोकेशन बंद = पट्टी + शीट + NOLOC, चालू करते ही देर वाली मुहर, मालिक का ड्यूटी-हिसाब.
चलाएँ: node scripts/build.mjs && python3 tests/geo.py www <shots-dir>"""
import asyncio, re, sys, threading, http.server, functools, os
from playwright.async_api import async_playwright
WWW, SH = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "/tmp")
srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8826), functools.partial(http.server.SimpleHTTPRequestHandler, directory=WWW))
srv.RequestHandlerClass.log_message = lambda *a: None
threading.Thread(target=srv.serve_forever, daemon=True).start()
B = "http://127.0.0.1:8826/"
def ok(c, m):
    if not c: print("❌", m); os._exit(1)
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch()
        cx = await b.new_context(viewport={"width": 390, "height": 780}, geolocation={"latitude": 25.8301, "longitude": 71.3802}, permissions=["geolocation"])
        async def cfg(route):
            r = await route.fetch(); t = re.sub(r'projectId: "[^"]*"', 'projectId: ""', await r.text()); await route.fulfill(response=r, body=t)
        await cx.route("**/config.js*", cfg)
        errs = []; pg = await cx.new_page(); pg.on("pageerror", lambda e: errs.append(str(e)))
        await pg.add_init_script("localStorage.setItem('mr_geotest','1');localStorage.setItem('mr_me',JSON.stringify({name:'स्वरूप सा',role:'manager'}))")
        await pg.goto(B); await pg.wait_for_timeout(1500)
        ok(await pg.evaluate("GX.on()"), "मैनेजर पर मुहर चालू")
        # 1) लोकेशन चालू: एंट्री → तुरंत जगह
        await pg.evaluate("COL('stock').add({t:'in',n:'टेस्ट'})"); await pg.wait_for_timeout(1500)
        L = await pg.evaluate("[].concat(...LS.get('mr_c_trk',[]).map(d=>d.pts))")
        e1 = [l for l in L if ",E,stock," in l]; ok(len(e1) == 1 and ",25.8301,71.3802," in e1[0], "मुहर: %s" % L)
        ok(await pg.evaluate("GX.q.length") == 0 and await pg.locator("#gxbar").count() == 0, "कतार खाली, पट्टी नहीं")
        # 2) लोकेशन बंद: एंट्री सेव, पर पट्टी + शीट + NOLOC
        await pg.evaluate("GX._st=GX.state;GX.state=async()=>'gps';GX.last=null;GX.asked=0;DB.add({kind:'order',type:'table',table:3,items:[],total:0,by:'स्वरूप सा'})"); await pg.wait_for_timeout(1500)
        ok(await pg.evaluate("DB.all().length") >= 1, "एंट्री फिर भी सेव")
        ok(await pg.evaluate("GX.q.length") == 1 and await pg.locator("#gxbar").count() == 1 and await pg.locator("#gxask").count() == 1, "बंद: पट्टी + शीट")
        L = await pg.evaluate("[].concat(...LS.get('mr_c_trk',[]).map(d=>d.pts))"); ok(any(",NOLOC,gps," in l for l in L), "NOLOC दर्ज")
        await pg.screenshot(path=SH + "/rasoi-geo-ask.png")
        # 3) चालू की: उसी एंट्री पर मुहर (देर के साथ), पट्टी/शीट हटे
        await pg.evaluate("GX.state=GX._st;GX.q[0].at-=12*60000"); await pg.click("#gxtry"); await pg.wait_for_timeout(1800)
        L = await pg.evaluate("[].concat(...LS.get('mr_c_trk',[]).map(d=>d.pts))"); e2 = [l for l in L if ",E,orders," in l]
        ok(len(e2) == 1 and e2[0].split(",")[7] in ("12", "13"), "देर वाली मुहर: %s" % e2)
        ok(await pg.locator("#gxbar").count() == 0 and await pg.locator("#gxask").count() == 0, "चालू: पट्टी/शीट हटीं")
        # 4) मालिक का हिसाब: trkDay → एंट्री, NOLOC, MOCK, PWROFF, स्कोर
        D = await pg.evaluate("""()=>{const d=LS.get('mr_c_trk',[]);const uid=d[0].uid,t=Date.now();d[0].pts.push((t-60000)+',MOCK',(t-50000)+',PWROFF',(t-40000)+',PWRON',(t-30000)+',25.8301,71.3802,12,0');
          const D=trkDay(d,uid);return {en:D.En.length,late:D.sc.late,mock:D.sc.mock,pwr:D.sc.pwr,noloc:D.sc.noloc,ok:D.sc.ok,h:scHTML(D.sc),pts:D.P.length}}""")
        ok(D["en"] == 2 and D["late"] == 1 and D["mock"] == 1 and D["pwr"] == 1 and D["noloc"] == 1 and not D["ok"] and D["pts"] == 1, "हिसाब: %s" % D)
        ok("नकली GPS" in D["h"] and "ध्यान दें" in D["h"], "स्कोर-पट्टी")
        # 5) मालिक पर मुहर नहीं
        await pg.evaluate("ME={name:'विक्रम जी',role:'owner'}"); ok(not await pg.evaluate("GX.on()"), "मालिक पर नहीं")
        ok(not errs, "JS गलती: %s" % errs)
        print("✅ मारवाड़ रसोई: जगह की मुहर पास"); await b.close()
asyncio.run(main())
