"""मारवाड़ रसोई — 📸 डिश-फोटो का क्रम (18-12, सिर्फ़ डायरेक्टर, डेमो मोड): ⭐ मुख्य · ⬅➡ क्रम · 🙈 छिपाओ/↩ वापस · ✏️ नोट · 📋 Claude के लिए।
कोई फोटो कभी नहीं मिटती — सिर्फ़ क्रम/छिपी सूची बदलती है। 177 की फोटो-सूची यहाँ नकली (route) है, नेट नहीं चाहिए।
चलाएँ: node scripts/build.mjs && python3 tests/dfoto.py www <shots-dir>"""
import asyncio, re, sys, json, threading, http.server, functools, os, base64
from playwright.async_api import async_playwright
WWW, SH = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "/tmp")
srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8827), functools.partial(http.server.SimpleHTTPRequestHandler, directory=WWW))
srv.RequestHandlerClass.log_message = lambda *a: None
threading.Thread(target=srv.serve_forever, daemon=True).start()
def ok(c, m):
    if not c: print("❌", m); os._exit(1)
    print("✓", m)
PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==")
IX = {"rs-butter-chicken": [{"n": 1, "src": "pexels", "w": 1200, "h": 800, "by": "", "lic": "Pexels License"}, {"n": 2, "src": "perplexity", "w": 1200, "h": 900}, {"n": 3, "src": "purani-ai", "w": 402, "h": 611}],
      "rs-dal-tadka": [{"n": 1, "src": "pexels", "w": 1200, "h": 800}]}
RJ = {"cats": [{"id": "veg", "n": "वेज"}, {"id": "nonveg", "n": "नॉन-वेज"}], "items": [{"id": "rs-dal-tadka", "n": "DAL TADKA", "hi": "दाल तड़का", "c": "veg"}, {"id": "rs-butter-chicken", "n": "BUTTER CHICKEN", "hi": "बटर चिकन", "c": "nonveg"}, {"id": "rs-jeera-rice", "n": "JEERA RICE", "c": "rice"}]}
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch(); cx = await b.new_context(viewport={"width": 390, "height": 780}, device_scale_factor=2); errs = []
        async def cfg(route):
            r = await route.fetch(); await route.fulfill(response=r, body=re.sub(r'projectId: "[^"]*"', 'projectId: ""', await r.text()))
        await cx.route("**/config.js*", cfg)
        async def ord_(route):
            u = route.request.url
            if u.endswith("rasoi/c/index.json"): return await route.fulfill(json=IX)
            if u.endswith("rasoi.json"): return await route.fulfill(json=RJ)
            if u.endswith("rasoi-best.json"): return await route.fulfill(json={"veg": ["rs-dal-tadka"], "nonveg": []})
            if u.endswith(".webp"): return await route.fulfill(body=PNG, content_type="image/png")
            await route.abort()
        await cx.route("https://177mhwcanteen-cyber.github.io/**", ord_)
        await cx.add_init_script("if(!localStorage.getItem('mr_me'))localStorage.setItem('mr_me',JSON.stringify({name:'विक्रम जी',role:'owner'}));")
        s = await cx.new_page(); s.on("pageerror", lambda e: errs.append(str(e)))
        await s.goto("http://127.0.0.1:8827/"); await s.wait_for_selector(".sum.own"); await s.wait_for_timeout(500)
        await s.click('[data-t="more"]'); await s.click('[data-a="dfoto"]'); await s.wait_for_selector(".dfsum")
        t = await s.inner_text("#dfc"); ok("2 डिश · 0 तय · 2 बाकी" in t.replace("\n", " ") and "🔥 बेस्टसेलर" in t, "गिनती + बेस्टसेलर ऊपर: " + t[:120])
        ok(await s.locator('[data-dish="rs-butter-chicken"] [data-pick]').count() == 3 and "JEERA" not in t, "बटर चिकन की 3 फोटो, बिना फोटो वाली डिश नहीं")
        bt = await s.locator('[data-dish="rs-butter-chicken"] .dfa button').first.bounding_box(); ok(bt["height"] >= 48, "बटन बड़े (≥48px): %d" % bt["height"])
        D = '[data-dish="rs-butter-chicken"] '
        await s.click(D + '[data-pick="2"]'); await s.click(D + '[data-do="main"]'); await s.wait_for_timeout(1000)
        J = lambda: s.evaluate("JSON.parse(JSON.parse(localStorage.getItem('mr_rasoiFoto')).j)")
        j = await J(); ok(j["rs-butter-chicken"]["o"][0] == 2 and j["rs-butter-chicken"]["ok"] == 1, "⭐ मुख्य बनाओ → नंबर 2 सबसे ऊपर, तय: " + json.dumps(j))
        ok("1 तय" in await s.inner_text(".dfsum") and "⭐ नंबर 1" in await s.inner_text(D + ".dfl"), "गिनती में 1 तय")
        await s.click(D + '[data-pick="3"]'); await s.click(D + '[data-do="up"]'); await s.wait_for_timeout(1000); j = await J(); ok(j["rs-butter-chicken"]["o"] == [2, 3, 1], "⬅ ऊपर: " + str(j["rs-butter-chicken"]["o"]))
        await s.click(D + '[data-do="hide"]'); await s.wait_for_timeout(1000); j = await J(); ok(j["rs-butter-chicken"]["h"] == [3] and j["rs-butter-chicken"]["o"] == [2, 3, 1], "🙈 छिपी, सूची से मिटी नहीं")
        ok(await s.locator(D + '[data-pick="3"]').count() == 1, "छिपी फोटो भी पट्टी में दिखती (वापस लाने को)")
        await s.click(D + '[data-do="hide"]'); await s.wait_for_timeout(1000); j = await J(); ok(j["rs-butter-chicken"]["h"] == [], "↩ वापस")
        E = '[data-dish="rs-dal-tadka"] '; await s.click(E + '[data-do="hide"]'); await s.wait_for_timeout(1000); j = await J(); ok(not (j.get("rs-dal-tadka") or {}).get("h"), "आख़िरी दिखने वाली फोटो नहीं छिपती")
        s.once("dialog", lambda d: asyncio.ensure_future(d.accept("यह जली है, ज़्यादा लाल चाहिए"))); await s.click(D + '[data-do="note"]'); await s.wait_for_timeout(1000)
        j = await J(); ok(j["rs-butter-chicken"]["note"] == "यह जली है, ज़्यादा लाल चाहिए", "✏️ नोट सहेजा")
        await s.click('[data-f="sudhar"]'); ok(await s.locator("[data-dish]").count() == 1, "छाँट: सुधार चाहिए"); await s.click('[data-f="baki"]'); ok(await s.locator("[data-dish]").count() == 1 and await s.locator(E).count() == 1, "छाँट: सिर्फ़ बाकी")
        await s.click('[data-f="all"]'); await s.screenshot(path=SH + "/rasoi-dfoto.png")
        await s.evaluate("Object.defineProperty(navigator,'clipboard',{value:undefined,configurable:true})"); await s.click('[data-do="claude"]'); await s.wait_for_selector("#dfct")
        ok("यह जली है" in await s.input_value("#dfct") and "rs-butter-chicken" in await s.input_value("#dfct"), "📋 Claude के लिए नोट")
        await s.reload(); await s.wait_for_selector(".sum.own"); await s.click('[data-t="more"]'); await s.click('[data-a="dfoto"]'); await s.wait_for_selector(".dfsum")
        ok("⭐ नंबर 1" in await s.inner_text(D + ".dfl") and "✏️" in await s.inner_text(D + ".dfh"), "दोबारा खोलने पर क्रम/नोट वही"); await s.click("#sheet .sx")
        await s.evaluate("ME={name:'स्वरूप सा',role:'manager'};LS.set('mr_me',ME);draw()"); await s.click('[data-t="more"]'); ok(await s.locator('[data-a="dfoto"]').count() == 0, "मैनेजर को बटन नहीं")
        ok(not errs, "कोई JS गलती नहीं: " + str(errs)); await b.close(); print("✅ dfoto PASS")
asyncio.run(main())
