"""🔒 योजना-18: निजी वॉकी (डेमो मोड) — नाम चुने बिना नहीं जाता · पक्का करने की स्क्रीन · सिर्फ़ पाने वाले को दिखे · खोलते ही टाइमर · समय पूरा = मिटे · "सबको" पर अलग ✓
चलाएँ: node scripts/build.mjs && python3 tests/vm.py www <shots-dir>"""
import asyncio, re, sys, threading, http.server, functools, os
from playwright.async_api import async_playwright
WWW, SH = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "/tmp")
srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8826), functools.partial(http.server.SimpleHTTPRequestHandler, directory=WWW))
srv.RequestHandlerClass.log_message = lambda *a: None
threading.Thread(target=srv.serve_forever, daemon=True).start()
B = "http://127.0.0.1:8826/"
def ok(c, m):
    if not c: print("❌", m); os._exit(1)
    print("✓", m)
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch(); cx = await b.new_context(viewport={"width": 390, "height": 780}, device_scale_factor=2)
        errs = []
        async def cfg(route):
            r = await route.fetch(); t = re.sub(r'projectId: "[^"]*"', 'projectId: ""', await r.text()); await route.fulfill(response=r, body=t)
        await cx.route("**/config.js*", cfg)
        s = await cx.new_page(); s.on("pageerror", lambda e: errs.append(str(e)))
        await s.goto(B); await s.wait_for_selector("#lgo"); await s.click("#lgo"); await s.wait_for_selector(".empty")
        # डेमो: मैं = स्वरूप सा (मैनेजर, uid m1); टीम की सूची conf/team में (डायरेक्टर का ऐप लिखता है)
        await s.evaluate("ME.uid='m1';LS.set('mr_remdemo',1);COL('conf').set('team',{list:JSON.stringify([{id:'k1',n:'कैलाश भाई',r:'saathi'},{id:'p1',n:'पिंटू भाई',r:'saathi'},{id:'m1',n:'स्वरूप सा',r:'manager'}])})")
        await s.evaluate("talkSheet()"); await s.wait_for_selector('#tkto [data-to="owner"]')
        T = await s.inner_text("#tkto"); ok("विक्रम जी" in T and "कैलाश भाई" in T and "स्वरूप सा" not in T, "सूची: विक्रम जी + साथी, खुद नहीं")
        ok(await s.evaluate("TK.to.length") == 0, "पहले से कोई चुना नहीं (सबको भी नहीं)")
        await s.fill("#vmw", "कल 9 बजे गाड़ी लेकर आना"); await s.click("#vmws"); await s.wait_for_timeout(200)
        ok(await s.locator("#vmgo").count() == 0, "नाम चुने बिना पक्का करने की स्क्रीन नहीं")
        await s.click('#tkto [data-to="k1"]'); await s.click("#vmws"); await s.wait_for_selector("#vmgo")
        t = await s.inner_text("#sheet"); ok("सिर्फ़" in t and "कैलाश भाई" in t and "पिंटू" not in t, "पक्का करें: सिर्फ़ कैलाश भाई"); await s.screenshot(path=SH + "/vm-confirm.png")
        await s.click("#vmgo"); await s.wait_for_timeout(300)
        L = await s.evaluate("LS.get('mr_c_vm',[])"); ok(len(L) == 1 and L[0]["to"] == "k1" and L[0]["fr"] == "m1" and L[0]["op"] == 0 and "गाड़ी" in L[0]["tx"], "एक ही दस्तावेज़, सिर्फ़ कैलाश भाई को")
        # पिंटू भाई को नहीं दिखे
        await s.evaluate("ME.uid='p1';ME.name='पिंटू भाई';ME.role='saathi'"); await s.evaluate("vmLoad()"); ok(await s.evaluate("TK.inb.length") == 0, "पिंटू भाई को नहीं दिखता")
        # कैलाश भाई: बिना देखे = लाल पट्टी; खोलते ही टाइमर
        await s.evaluate("ME.uid='k1';ME.name='कैलाश भाई'"); await s.evaluate("vmLoad().then(vmBadge)"); await s.wait_for_timeout(200)
        ok(await s.evaluate("TK.inb.length") == 1 and "बिना देखे" in await s.inner_text("#vmbar"), "कैलाश भाई: 🔒 1 बिना देखे की पट्टी")
        await s.evaluate("vmOpen(TK.inb[0].id)"); await s.wait_for_selector("#vmt")
        t = await s.inner_text("#sheet"); ok("गाड़ी" in t and "मिट जाएगा" in t and "आगे भेजा" in t, "खुला: हिंदी लिखा + टाइमर + न सेव/फ़ॉरवर्ड"); await s.screenshot(path=SH + "/vm-open.png")
        ok(await s.evaluate("LS.get('mr_c_vm',[])[0].op > 0"), "खोलने का समय दर्ज")
        # समय पूरा → मिटे
        await s.evaluate("(()=>{const a=LS.get('mr_c_vm',[]);a[0].op=Date.now()-200000;LS.set('mr_c_vm',a)})()"); await s.evaluate("vmLoad()"); await s.wait_for_timeout(200)
        V = await s.evaluate("LS.get('mr_c_vm',[])[0]"); ok(V.get("del") == 1 and V.get("a", "") == "" and V.get("tx", "") == "" and await s.evaluate("TK.inb.length") == 0, "2 मिनट बाद मिट गया")
        # सबको: अलग ✓ के बिना नहीं जाता
        await s.evaluate("ME.uid='m1';ME.name='स्वरूप सा';ME.role='manager'"); await s.evaluate("talkSheet()"); await s.wait_for_selector('#tkto [data-to="*"]')
        await s.click('#tkto [data-to="*"]'); await s.fill("#vmw", "सब ध्यान दें"); await s.click("#vmws"); await s.wait_for_selector("#vmok")
        await s.click("#vmgo"); await s.wait_for_timeout(200); ok(len(await s.evaluate("LS.get('mr_c_vm',[])")) == 1, "सबको: ✓ बिना नहीं गया")
        await s.check("#vmok"); await s.click("#vmgo"); await s.wait_for_timeout(400); ok(len(await s.evaluate("LS.get('mr_c_vm',[])")) == 1 + 3, "✓ के बाद हर व्यक्ति का अलग संदेश (3)")
        ok(not errs, "कोई JS गलती नहीं: " + "; ".join(errs[:3]))
        print("✅ निजी वॉकी पास"); await b.close()
asyncio.run(main())
