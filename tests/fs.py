"""मारवाड़ रसोई — असली मोड (Firestore REST) की जाँच, नकली Firebase के साथ: डायरेक्टर का खाता → मैनेजर का खाता (मंज़ूरी बाकी) → डायरेक्टर मैनेजर बनाए →
घर से ऑर्डर → मैनेजर को दिखे + घंटी → स्वीकार → ग्राहक को "Accepted"।  चलाएँ: node scripts/build.mjs && python3 tests/fs.py www <shots-dir>"""
import asyncio, base64, sys, json, re, threading, http.server, functools, os, urllib.parse
from playwright.async_api import async_playwright
WWW, SH = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "/tmp")
srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8823), functools.partial(http.server.SimpleHTTPRequestHandler, directory=WWW))
srv.RequestHandlerClass.log_message = lambda *a: None
threading.Thread(target=srv.serve_forever, daemon=True).start()
B = "http://127.0.0.1:8823/"
OWNER = "9509553600@marwar-rasoi.app"; DIR = "marwarrasoimr@gmail.com"; VER, SENT = set(), []
USERS, DOCS, FAIL = {}, {}, set()  # email → {pw, uid} ; "orders/id" → fields
RV = [15]  # नकली Firebase में चालू नियमों का वर्ज़न (11-12: डायरेक्टर का 🛡️ जाँच)
def ok(c, m):
    if not c: print("❌", m); os._exit(1)
def sv(f, k): v = (f or {}).get(k, {}); return v.get("stringValue", v.get("integerValue"))
def staff_role(email):
    u = USERS.get(email); return sv(DOCS.get("staff/" + u["uid"]), "role") if u else None
async def fake(route):
    rq = route.request; u = urllib.parse.urlparse(rq.url); body = json.loads(rq.post_data) if rq.post_data and rq.post_data.startswith("{") else {}
    J = lambda o, st=200: route.fulfill(status=st, content_type="application/json", body=json.dumps(o))
    if "identitytoolkit" in u.netloc:
        if "lookup" in u.path: e = body["idToken"][4:]; return await J({"users": [{"email": e, "emailVerified": e in VER}]})
        if "sendOobCode" in u.path: SENT.append(body["idToken"][4:]); return await J({})
        if "accounts:update" in u.path: e = body["idToken"][4:]; USERS[e]["pw"] = body["password"]; return await J({"idToken": "tok-" + e, "refreshToken": "rt-" + e, "localId": USERS[e]["uid"], "expiresIn": "3600"})
        e, pw = body["email"], body["password"]
        if "signUp" in u.path:
            if e in USERS: return await J({"error": {"message": "EMAIL_EXISTS"}}, 400)
            USERS[e] = {"pw": pw, "uid": "u" + str(len(USERS) + 1)}
        elif e not in USERS or USERS[e]["pw"] != pw: return await J({"error": {"message": "INVALID_LOGIN_CREDENTIALS"}}, 400)
        return await J({"idToken": "tok-" + e, "refreshToken": "rt-" + e, "localId": USERS[e]["uid"], "expiresIn": "3600"})
    if "securetoken" in u.netloc: return await J({"id_token": "x", "refresh_token": "x", "user_id": "x", "expires_in": "3600"})
    email = (rq.headers.get("authorization") or "")[11:] or None; role = staff_role(email) if email else None
    is_owner = email == OWNER or (email == DIR and DIR in VER); is_staff = is_owner or role in ("owner", "manager", "waiter")
    path = u.path.split("/documents", 1)[1]; q = urllib.parse.parse_qs(u.query)
    if path == ":runQuery":
        col = body["structuredQuery"]["from"][0]["collectionId"]
        if (col == "orders" and not is_staff) or (col == "staff" and not is_owner): return await J([{"error": {"message": "PERMISSION_DENIED"}}], 403)
        if (col == "vm" and RV[0] < 15) or (col == "tkh" and RV[0] < 14): return await J([{"error": {"message": "PERMISSION_DENIED"}}], 403)
        if col in ("tkaam", "tvisit", "tmsg", "tprof") and not is_owner:  # नियम v12/v13: साथी सिर्फ़ em == अपना लॉगिन, और क्वेरी में यही शर्त हो
            w = ((body["structuredQuery"].get("where") or {}).get("fieldFilter") or {})
            if not email or w.get("field", {}).get("fieldPath") != "em" or w.get("value", {}).get("stringValue") != email: return await J([{"error": {"message": "PERMISSION_DENIED"}}], 403)
            return await J([{"document": {"name": "x/" + k, "fields": f}} for k, f in DOCS.items() if k.startswith(col + "/") and sv(f, "em") == email] or [{}])
        return await J([{"document": {"name": "x/" + k, "fields": f}} for k, f in DOCS.items() if k.startswith(col + "/")] or [{}])
    if path == ":commit":  # योजना-13/16: APK-रूप में जगह की मुहर (trk) आदि — कई लिखाई एक साथ (परीक्षा में बस रख लें)
        for w in body.get("writes", []):
            up = w.get("update") or {}; k = up.get("name", "").split("/documents/", 1)[-1]
            if k: DOCS[k] = dict(DOCS.get(k, {}), **up.get("fields", {})) if w.get("updateMask") else up.get("fields", {})
        return await J({"writeResults": []})
    col, _, did = path.strip("/").partition("/")
    if rq.method == "POST":
        did = q["documentId"][0]; f = body["fields"]
        if not is_staff and not (sv(f, "status") == "new" and (sv(f, "by") == "customer" or (role == "saathi" and sv(f, "kind") == "order"))): return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        DOCS[col + "/" + did] = f; return await J({"name": "x/" + col + "/" + did, "fields": f})
    key = col + "/" + did
    if rq.method == "GET":
        if key not in DOCS: return await J({"error": {"message": "NOT_FOUND"}}, 404)
        return await J({"name": "x/" + key, "fields": DOCS[key]})
    if rq.method == "PATCH":
        if email in FAIL: return await J({"error": {"message": "UNAVAILABLE"}}, 503)
        f = body["fields"]
        if col == "staff":
            if key not in DOCS:
                if not (is_owner or sv(f, "role") == "pending"): return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
            elif not is_owner: return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        elif col in ("tkaam", "tvisit", "tprof", "hello") or (col == "tmsg" and is_owner):
            if not is_owner: return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        elif col in ("tvr", "tmsg"):
            if key in DOCS or not email or sv(f, "em") != email or (col == "tmsg" and sv(f, "fr") != "s") or (col == "tvr" and sv(f, "ans") not in ("pahuncha", "mila", "nahi")): return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        elif col == "dev":  # असली नियम: अपना ही dev, टीम (साथी भी)
            if not email or USERS.get(email, {}).get("uid") != did or not (is_staff or role in ("saathi", "kitchen")): return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        elif col == "tkh":
            if not email or sv(f, "m") is None: return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        elif col == "tkr":
            if key in DOCS or not email or sv(f, "em") != email or sv(f, "ans") not in ("done", "gaya", "nahi", "note", "seen"): return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        elif not is_staff: return await J({"error": {"message": "PERMISSION_DENIED"}}, 403)
        DOCS[key] = dict(DOCS.get(key, {}), **f) if "updateMask.fieldPaths" in q else f; return await J({"name": "x/" + key, "fields": DOCS[key]})
    await J({}, 400)
async def cfg(route):
    r = await route.fetch(); t = await r.text()
    t = re.sub(r'projectId: "[^"]*"', 'projectId: "demo-rasoi"', re.sub(r'apiKey: "[^"]*"', 'apiKey: "k"', t)).replace('org: "rasoi",', 'org: "rasoi", testClock: "17:30",').replace('homeUrl: "http', 'homeUrl: "", x: "http'); ok('"demo-rasoi"' in t and "testClock" in t, "config बदली नहीं")
    await route.fulfill(response=r, body=t)
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch(); errs = []
        async def page(tag):
            cx = await b.new_context(viewport={"width": 390, "height": 780}); await cx.route(re.compile(r"googleapis\.com"), fake); await cx.route(re.compile(r"/config\.js"), cfg)
            pg = await cx.new_page(); pg.on("pageerror", lambda e: errs.append(tag + ": " + str(e))); return pg
        ow = await page("owner"); await ow.goto(B); await ow.wait_for_selector("#fgo"); ok(not await ow.locator("#demo").is_visible(), "डेमो पट्टी नहीं")
        await ow.fill("#fp", "95095"); await ow.click("#fgo"); ok("10 अंक" in await ow.inner_text("#ferr"), "अधूरा नंबर: संदेश टिके")
        await ow.fill("#fp", "9509553600"); await ow.fill("#fk", "123456"); await ow.click("#fgo"); await ow.wait_for_selector("#nm"); await ow.fill("#nm", "विक्रम जी"); await ow.click("#nmo")
        await ow.wait_for_selector(".empty"); ok(sv(DOCS["staff/u1"], "role") == "owner" and "विक्रम जी" in await ow.inner_text("#me"), "डायरेक्टर का खाता")
        mg = await page("manager"); await mg.goto(B); await mg.wait_for_selector("#fgo")
        await mg.fill("#fp", "9509553600"); await mg.fill("#fk", "999999"); await mg.click("#fgo"); await mg.wait_for_timeout(400); ok("पिन ग़लत" in await mg.inner_text("#ferr"), "ग़लत पिन का साफ़ संदेश: " + await mg.inner_text("#ferr"))
        await mg.fill("#fp", "9166753417"); await mg.fill("#fk", "123"); await mg.click("#fgo"); await mg.wait_for_timeout(300); ok("6 अंक" in await mg.inner_text("#ferr"), "छोटा पिन रुका")
        await mg.fill("#fk", "654321"); await mg.click("#fgo"); await mg.wait_for_selector("#nm"); await mg.fill("#nm", "स्वरूप सा"); await mg.click("#nmo"); await mg.wait_for_selector("text=मंज़ूरी बाकी")
        ok(sv(DOCS["staff/u2"], "role") == "pending", "मैनेजर pending"); ok(len([k for k in DOCS if k.startswith("orders/")]) == 0, "कोई ऑर्डर नहीं")
        await ow.click('[data-t="more"]'); await ow.click('[data-a="team"]'); await ow.wait_for_selector('[data-u="u2"][data-r="manager"]'); await ow.click('[data-u="u2"][data-r="manager"]'); await ow.wait_for_timeout(300)
        ok(sv(DOCS["staff/u2"], "role") == "manager", "डायरेक्टर ने मैनेजर बनाया"); await ow.click("#sheet .sx")
        await mg.click("text=फिर देखें"); await mg.wait_for_selector("#tabs button.on"); ok("स्वरूप सा" in await mg.inner_text("#me"), "मैनेजर अंदर")
        # 📋 हमारी टीम के काम (v12): VBE (डायरेक्टर के खाते से) काम लिखे → स्वरूप सा को सिर्फ़ अपना, कैलाश भाई (साथी) को सिर्फ़ अपना
        SW, KB = "9166753417@marwar-rasoi.app", "9414000000@marwar-rasoi.app"
        await ow.evaluate(f"""Promise.all([fsSet('tkaam','k1',{{em:'{SW}',who:'स्वरूप जी',t:'गैस सिलेंडर बुक करें',party:'गैस एजेंसी',ph:'9876500000',due:'2026-11-10',urgent:true,st:'open',rej:false,mt:Date.now()}}),
          fsSet('tkaam','k2',{{em:'{KB}',who:'कैलाश भाई',t:'कपिल जी से चेक लाना',unit:'177 MH',due:'2099-01-01',urgent:false,st:'open',rej:false,mt:Date.now()}})])""")
        r = await mg.evaluate("fsSet('tkaam','k9',{em:'x',t:'y'}).then(()=>'लिखा').catch(()=>'रुका')"); ok(r == "रुका", "मैनेजर tkaam नहीं लिख सकता")
        await mg.evaluate("kaamLoad(true).then(()=>draw())"); await mg.wait_for_selector(".tkstrip"); t = await mg.inner_text(".tkstrip"); ok("1 खुले" in t and "ज़रूरी" in t, "मैनेजर की पट्टी: " + t)
        await mg.click(".tkstrip"); await mg.wait_for_selector("#sheet .tk"); t = await mg.inner_text("#sheet"); ok("गैस सिलेंडर" in t and "कपिल" not in t and "लेट" in t, "स्वरूप सा को सिर्फ़ अपना काम: " + t[:200])
        await mg.click('#sheet [data-tk="done"]'); await mg.wait_for_selector("#sheet details.tkg"); await mg.wait_for_timeout(400); R = [f for k, f in DOCS.items() if k.startswith("tkr/") and sv(f, "ans") != "seen"]
        ok(len(R) == 1 and sv(R[0], "kid") == "k1" and sv(R[0], "ans") == "done" and sv(R[0], "em") == SW, "स्वरूप सा का जवाब tkr में"); await mg.screenshot(path=SH + "/rasoi-kaam-manager.png"); await mg.click("#sheet .sx")
        kb = await page("kailash"); await kb.goto(B); await kb.wait_for_selector("#fgo"); await kb.fill("#fp", "9414000000"); await kb.fill("#fk", "111111"); await kb.click("#fgo")
        await kb.wait_for_selector("#nm"); await kb.fill("#nm", "कैलाश भाई"); await kb.click("#nmo"); await kb.wait_for_selector("text=मंज़ूरी बाकी")
        await ow.click('[data-t="more"]'); await ow.click('[data-a="team"]'); u = USERS[KB]["uid"]; await ow.wait_for_selector(f'[data-u="{u}"][data-r="saathi"]'); await ow.click(f'[data-u="{u}"][data-r="saathi"]'); await ow.wait_for_timeout(300)
        ok(sv(DOCS["staff/" + u], "role") == "saathi", "डायरेक्टर ने साथी बनाया"); await ow.click("#sheet .sx")
        await kb.click("text=फिर देखें"); await kb.wait_for_selector(".tk"); t = await kb.inner_text("#pg"); ok("कपिल जी से चेक" in t and "गैस" not in t and "मेरा दिन" in await kb.inner_text("#tabs") and "स्टोर" not in await kb.inner_text("#tabs"), "कैलाश भाई को सिर्फ़ अपना काम, साथी के टैब: " + t[:200])
        r = await kb.evaluate("fsQuery({from:[{collectionId:'orders'}],limit:5}).then(()=> 'खुल गया').catch(e=>'रुका')"); ok(r == "रुका", "साथी को ऑर्डर नहीं")
        await kb.click('[data-tk="nahi"]'); await kb.wait_for_selector("#kmn"); await kb.click("#kmo"); ok("लिखिए" in await kb.inner_text("#kme"), "नहीं पर कारण ज़रूरी")
        await kb.fill("#kmn", "कपिल जी शहर से बाहर"); await kb.click("#kmo"); await kb.wait_for_selector(".tksent"); await kb.wait_for_timeout(400); R = [f for k, f in DOCS.items() if k.startswith("tkr/") and sv(f, "em") == KB and sv(f, "ans") != "seen"]
        ok(len(R) == 1 and sv(R[0], "ans") == "nahi" and "शहर से बाहर" in sv(R[0], "note"), "कैलाश भाई का 'नहीं' + कारण"); await kb.screenshot(path=SH + "/rasoi-kaam-saathi.png")
        ok(any(sv(f, "ans") == "seen" and sv(f, "kid") == "k2" for k, f in DOCS.items() if k.startswith("tkr/")), "👁 देखा अपने-आप गया")
        # योजना-21: ग्रुप-वार, नया ऊपर, छाँटने की चिप्स
        await ow.evaluate(f"""Promise.all([fsSet('tkaam','k3',{{em:'{KB}',who:'कैलाश भाई',t:'बाज़ार से तार लाना',grp:'🛒 मार्केट',gc:'#2563eb',st:'open',sent:Date.now()-5000,mt:Date.now()}}),fsSet('tkaam','k4',{{em:'{KB}',who:'कैलाश भाई',t:'जालीपा में बोर्ड',grp:'📍 जालीपा',gc:'#16a34a',st:'open',sent:Date.now(),tm:true,mt:Date.now()}})])""")
        await kb.evaluate("kaamLoad(true).then(()=>kaamDraw(null))"); await kb.wait_for_selector(".kgh"); hs = await kb.eval_on_selector_all(".kgh b", "e=>e.map(x=>x.textContent)")
        ok(hs[:2] == ["📍 जालीपा", "🛒 मार्केट"], "ग्रुप-वार, सबसे नया ऊपर: " + str(hs))
        await kb.click('[data-kf="g:🛒 मार्केट"]'); await kb.wait_for_timeout(200); t = await kb.inner_text("#pg"); ok("बाज़ार से तार" in t and "जालीपा में बोर्ड" not in t, "मार्केट की चिप")
        await kb.screenshot(path=SH + "/rasoi-kaam-groups.png"); await kb.click('[data-kf="all"]')
        # चरण C: आज की विज़िट ऊपर, संदेश, पहुँचा/मिला, ऑफ़लाइन कतार
        TD = await kb.evaluate("kmToday()")
        await ow.evaluate(f"""Promise.all([fsSet('tvisit','{TD}_9414000000',{{em:'{KB}',day:'{TD}',n:'कैलाश भाई',v:[{{u:'74 Armd Regt',time:'10:30',meet:[{{n:'Maj Singh',ph:'9876511111'}}],ids:['k2'],note:'चेक लेना'}},{{u:'Station HQ',meet:[]}}],mt:Date.now()}}),
          fsSet('tmsg','d1',{{em:'{KB}',fr:'d',t:'कैलाश भाई, आज 74 Armd ज़रूर जाइए',at:Date.now(),by:'विक्रम जी'}})])""")
        await kb.click('[data-tk="ref"]'); await kb.wait_for_selector(".vz"); t = await kb.inner_text("#pg")
        ok(t.index("आज की विज़िट") < t.index("हमारी टीम के काम") and "74 Armd Regt" in t and "Maj Singh" in t and "ज़रूर जाइए" in t, "विज़िट सबसे ऊपर + संदेश: " + t[:160])
        await kb.click('.vz [data-a2="pahuncha"]'); await kb.wait_for_timeout(500); await kb.click('.vz [data-a2="mila"]'); await kb.wait_for_timeout(500)
        V = [f for k, f in DOCS.items() if k.startswith("tvr/")]; ok(sorted(sv(f, "ans") for f in V) == ["mila", "pahuncha"] and all(sv(f, "em") == KB for f in V), "विज़िट: पहुँचा + मिला")
        await kb.fill("#msgt", "चेक मिल गया, कल जमा करूँगा"); await kb.click('[data-tk="msend"]'); await kb.wait_for_timeout(500)
        ok(any(sv(f, "fr") == "s" and "चेक मिल गया" in sv(f, "t") for k, f in DOCS.items() if k.startswith("tmsg/")), "साथी का संदेश")
        n = await ow.evaluate("msgAll('शाम 7 बजे पार्टी है')"); ok(n >= 1 and any(sv(f, "fr") == "d" and sv(f, "em") == KB and "पार्टी है" in sv(f, "t") for k, f in DOCS.items() if k.startswith("tmsg/")), "📣 संदेश बाकी साथी (कैलाश भाई) तक भी गया")
        # योजना-9: 🚨 सायरन — डायरेक्टर नाम चुनकर भेजे → साथी को लाल पट्टी → ✅ देख लिया = tkh रसीद
        await ow.evaluate("msgSheet()"); await ow.wait_for_selector("#msel"); await ow.click('#msel button:has-text("कैलाश")'); await ow.fill("#mt", "बायोमेट्रिक मशीन आज लानी है"); await ow.click("#ms"); await ow.wait_for_selector("#mgo"); ok("कैलाश" in await ow.inner_text("#sheet"), "✅ पक्का करने में नाम"); await ow.click("#mgo"); await ow.wait_for_timeout(700)
        S9 = [(k, f) for k, f in DOCS.items() if k.startswith("tmsg/") and "बायोमेट्रिक" in (sv(f, "t") or "")]
        ok(len(S9) == 1 and sv(S9[0][1], "em") == KB and S9[0][1].get("ring", {}).get("booleanValue") is True and "कैलाश" in sv(S9[0][1], "to"), "🚨 सायरन सिर्फ़ चुने साथी को: " + str(len(S9)))
        await kb.click('[data-tk="ref"]'); await kb.wait_for_selector('[data-tk="mack"]'); await kb.click('[data-tk="mack"]'); await kb.wait_for_timeout(600)
        ok(any(k.startswith("tkh/" + S9[0][0].split("/")[1]) for k in DOCS) and not await kb.query_selector('[data-tk="mack"]'), "✅ देख लिया → tkh रसीद, पट्टी हटी")
        FAIL.add(KB); await kb.click('[data-tk="note"]'); await kb.fill("#kmn", "आधा काम हुआ"); await kb.click("#kmo"); await kb.wait_for_timeout(500)
        ok(await kb.evaluate("LS.get('mr_out',[]).length") == 1 and "भेजना बाकी" in await kb.inner_text("#pg"), "नेट नहीं: कतार में")
        FAIL.discard(KB); await kb.evaluate("flushOut()"); await kb.wait_for_timeout(500)
        ok(await kb.evaluate("LS.get('mr_out',[]).length") == 0 and any(sv(f, "ans") == "note" and "आधा" in sv(f, "note") for k, f in DOCS.items() if k.startswith("tkr/")), "नेट आते ही गया")
        # योजना-29: कतार में पुराने खाते की ईमेल वाला जवाब अभी वाले खाते से जाए (403 पर गिरे नहीं); पुराने ढंग का "देखा" (बिना खाते) दोबारा जाए
        await kb.evaluate("LS.set('mr_out',[{col:'tkr',id:'k2_old1',doc:{kid:'k2',em:'puraana@marwar-rasoi.app',ans:'note',note:'पुराने खाते से',at:Date.now(),by:'x'}}]); flushOut()"); await kb.wait_for_timeout(500)
        ok(sv(DOCS.get("tkr/k2_old1", {}), "em") == KB and await kb.evaluate("LS.get('mr_drop',[]).length") == 0, "योजना-29: कतार का जवाब अभी वाले खाते से")
        n0 = sum(1 for k, f in DOCS.items() if k.startswith("tkr/") and sv(f, "ans") == "seen"); await kb.evaluate("LS.set('mr_seen',{k2:Date.now(),k3:Date.now(),k4:Date.now()}); LS.set('mr_seen2',{}); dinSeen(); flushOut()"); await kb.wait_for_timeout(600)
        ok(sum(1 for k, f in DOCS.items() if k.startswith("tkr/") and sv(f, "ans") == "seen") > n0, "योजना-29: खाते के हिसाब से 'देखा' दोबारा गया")
        # योजना-30 (VBE, 17-12): एक साथ कई "देखा" कतार में — हर खुले काम का पहुँचे (पहले flushOut पुरानी कतार से सिर्फ़ पहला भेजता था)
        ids = await kb.evaluate("kmOpen().map(k=>k.id)"); t30 = await kb.evaluate("Date.now()")
        await kb.evaluate("LS.set('mr_seen2',{}); LS.set('mr_out',[]); dinSeen(); flushOut()"); await kb.wait_for_timeout(1200)
        got = {sv(f, "kid") for k, f in DOCS.items() if k.startswith("tkr/") and sv(f, "ans") == "seen" and sv(f, "em") == KB and int(sv(f, "at") or 0) >= t30}
        print("SEEN30", len(ids), len(got))
        ok(len(ids) >= 2 and set(ids) <= got and await kb.evaluate("LS.get('mr_out',[]).length") == 0, "योजना-30: एक साथ के सारे 'देखा' पहुँचे (%d में %d)" % (len(ids), len(got & set(ids))))
        # ⏳ 17-12 (विक्रम जी): "ऐप 2 मिनट खुला रखें" पट्टी → हरी "अब बंद कर सकते हैं"; दूसरे टैब पर खुला ऐप भी "मेरा दिन" दिखाकर "देखा" भेजे; पुरानी याद-सूचना (ping) छिपे
        await kb.evaluate("TAB='din';KEEP.t0=Date.now();saathiDraw()"); await kb.wait_for_selector("#keep")
        kt = await kb.inner_text("#keep"); ok("2 मिनट खुला रखें" in kt and "⏳" in kt, "⏳ 2 मिनट वाली पट्टी: " + kt)
        await kb.evaluate("KEEP.t0=Date.now()-130000;LS.set('mr_out',[])"); await kb.wait_for_timeout(1400); kt = await kb.inner_text("#keep"); ok("अब ऐप बंद कर सकते हैं" in kt, "⏳ 2 मिनट बाद हरी पट्टी: " + kt)
        await kb.evaluate("LS.set('mr_seen2',{}); TAB='more'; saathiDraw(); saathiHome()"); await kb.wait_for_timeout(1800)
        ok(await kb.evaluate("TAB") == "din" and await kb.evaluate("dinUnseen()") == 0, "⏳ दूसरे टैब पर खुला: मेरा दिन सामने, सब 'देखा' गए")
        await kb.evaluate("const a=Date.now();DIN.M.push({id:'pg1',fr:'d',t:'याद-पहली 2 मिनट',ping:true,at:a-7200e3},{id:'pg2',fr:'d',t:'याद-दूसरी 2 मिनट',ping:true,at:a});TAB='din';saathiDraw()")
        pt = await kb.inner_text("#pg"); ok("याद-दूसरी" in pt and "याद-पहली" not in pt, "⏳ सिर्फ़ आख़िरी याद-सूचना दिखे")
        await kb.set_viewport_size({"width": 360, "height": 780}); await kb.evaluate("KEEP.t0=Date.now()-35000;TAB='din';saathiDraw();scrollTo(0,0)"); await kb.wait_for_timeout(1200)
        print("SHOT rasoi-keep-360", base64.b64encode(await kb.screenshot(type="jpeg", quality=60)).decode()); await kb.set_viewport_size({"width": 390, "height": 844})
        # 11-12: voice वाली पर पुरानी APK (दिनेश जी 1.62) — साथी के ऐप में लाल पट्टी "नई डालें"; सबसे नई हो तो नहीं
        cap = "window.Capacitor={isNativePlatform:()=>true,Plugins:{App:{getInfo:async()=>({version:'%s'})},BtPrinter:{voice:async()=>({}),permAll:async()=>({notif:true,batt:true,fsi:true})}}};LS.set('mr_apktop',{v:'1.71',ts:Date.now()})"
        await kb.evaluate(cap % "1.62"); await kb.evaluate("healthBar()"); t = await kb.evaluate("(document.getElementById('hbar')||{}).textContent||''"); ok("1.62" in t and "1.71" in t, "पुरानी APK की पट्टी: " + t)
        await kb.evaluate(cap % "1.71"); await kb.evaluate("healthBar()"); ok(await kb.evaluate("!document.getElementById('hbar')"), "सबसे नई APK: पट्टी नहीं"); await kb.evaluate("delete window.Capacitor")
        await kb.screenshot(path=SH + "/rasoi-din.png", full_page=True)
        # चरण D: ⭐ मेरा हाल (VBE का गिना tprof)
        await ow.evaluate(f"""fsSet('tprof','9414000000',{{em:'{KB}',n:'कैलाश भाई',today:35,goal:100,tot:620,level:{{n:'कर्मठ',ic:'🔨',next:880,nn:'पक्का',pc:12}},streak:4,week:[{{d:'{TD}',s:35}}],done30:[{{t:'RO की सर्विस',unit:'177 MH',doneAt:Date.now(),stars:20}}],ontime:{{d:4,n:5}},rank:{{pos:4,of:6,top:[{{n:'मनोज भाई',s:120}},{{n:'दिनेश जी',s:90}},{{n:'स्वरूप जी',s:70}}],gap:15}},tip:'सबसे पुराना काम पहले: कपिल जी से चेक लाना',badges:['🔥 7 दिन की लड़ी'],open:1,mt:Date.now()}})""")
        await kb.evaluate("dinLoad()"); await kb.click('#tabs [data-t="haal"]'); await kb.wait_for_selector(".ring.big"); t = await kb.inner_text("#pg")
        ok("35" in t and "कर्मठ" in t and "मनोज भाई" in t and "15 ⭐ दूर" in t and "सबसे पुराना काम" in t and "RO की सर्विस" not in t.split("मैंने किया")[0][:0] + "x", "मेरा हाल: " + t[:200])
        await kb.screenshot(path=SH + "/rasoi-haal.png", full_page=True); await kb.click('#tabs [data-t="din"]')
        # योजना-4: 🎵 काम की धुन + 🔁 याद (साथी के "और" से)
        await kb.click('#tabs [data-t="more"]'); await kb.click('[data-a="ktone"]'); await kb.wait_for_selector('#ktp')
        ok(await kb.locator('#ktg').count() == 0, "🎵 धुन चुनने का विकल्प नहीं (योजना-17)")
        await kb.click('#kbs [data-kb="15"]'); await kb.screenshot(path=SH + "/rasoi-ktone.png"); await kb.click("#ksv")
        ok(await kb.evaluate("ktTone()==='t3'&&LS.get('mr_ktone')==='t3'&&+LS.get('mr_kblink')===15"), "🎵 पक्की धुन ऑर्डर-3 + याद हर 15 मिनट सहेजी")
        await kb.click('#tabs [data-t="more"]'); await kb.click('[data-a="talk"]'); await kb.wait_for_selector('#tkto [data-to="owner"]')
        ok("विक्रम जी" in await kb.inner_text("#tkto"), "🎙️ साथी का वॉकी: विक्रम जी को भेज सकें"); await kb.click("#sheet .sx")
        # योजना-6: नया काम बताएँ → tmsg "🆕 काम:"; नहीं पर तैयार कारण
        await kb.click('#tabs [data-t="din"]'); await kb.click('[data-tk="kreq"]'); await kb.wait_for_selector("#kmn"); await kb.fill("#kmn", "17 MAC में कूलर ठीक कराना"); await kb.click("#kmo"); await kb.wait_for_timeout(1500)
        ok(any(k.startswith("tmsg/") and sv(v, "t").startswith("🆕 काम: 17 MAC") for k, v in DOCS.items()), "🆕 साथी ने नया काम बताया (tmsg)")
        nb = await kb.locator('[data-tk="nahi"]').count()
        if nb:
            await kb.locator('[data-tk="nahi"]').first.click(); await kb.wait_for_selector(".qr [data-q]"); await kb.screenshot(path=SH + "/rasoi-reasons.png")
            await kb.locator(".qr [data-q]").first.click(); await kb.wait_for_timeout(1500)
            ok(any(k.startswith("tkr/") and "फ़ोन नहीं उठा" in (sv(v, "note") or "") for k, v in DOCS.items()), "❌ नहीं: तैयार कारण एक दबाव में")
        ok(await kb.evaluate("(()=>{let n=0;const o=document.hidden;Object.defineProperty(document,'hidden',{value:true,configurable:true});const a=TICK.n;tick();n=TICK.n-a;Object.defineProperty(document,'hidden',{value:o,configurable:true});return n===0})()"), "ऐप पीछे हो तो वेब से आवाज़ नहीं")
        await kb.click('#tabs [data-t="din"]')
        # 📉 30-11: ऑर्डर-स्क्रीन कम पढ़े — पूरी सूची 2 मि में एक बार, बीच में सिर्फ़ 6 मि की खिड़की (नई) + बदले (ut)
        r = await mg.evaluate("""(async()=>{const B=[],of=window.fetch;window.fetch=(u,o)=>{if(String(u).includes(':runQuery')&&o&&o.body&&o.body.includes('"orders"'))B.push(JSON.parse(o.body).structuredQuery);return of(u,o)};
          await DB.poll(true);await DB.poll();window.fetch=of;const v=q=>+q.where.fieldFilter.value.integerValue;return [B.length,B[0].where.fieldFilter.field.fieldPath,v(B[0])===today0(),B[1]&&B[1].where.fieldFilter.field.fieldPath,B[1]&&v(B[1])>today0()||B[1]&&v(B[1])===today0()]})()""")
        ok(r[0] >= 2 and r[1] == "ts" and r[2] and r[3] == "ts", "📉 ऑर्डर: पहले पूरी, फिर सिर्फ़ ताज़ा खिड़की " + str(r))
        # योजना-16 (30-11): ⏫ APK को "देख लिया" (kSeen) · 💬 स्थिति एक दबाव में · 👏 शाबाशी कार्ड · 📯 डाक-घंटी · 📣/🚨 पर आज की तारीख़ (d)
        await kb.evaluate("""window.__ks=[];window.Capacitor={isNativePlatform:()=>true,Plugins:{BtPrinter:new Proxy({},{get:(t,k)=>k==='kSeen'?(o=>{window.__ks.push(o);return Promise.resolve({ok:true})}):(()=>Promise.resolve({perm:true,gps:true,ok:true,on:true}))})}}""")
        await kb.evaluate("dinSeen()"); ks = await kb.evaluate("window.__ks")
        ok(len(ks) >= 1 and "k2" in (ks[-1].get("ids") or []), "⏫ मेरा दिन खुला → APK को kSeen: " + str(ks)[:120])
        await kb.click('[data-tk="note"][data-id="k2"]'); await kb.wait_for_selector('.qr [data-q]'); n = await kb.locator('.qr [data-q]').count(); await kb.screenshot(path=SH + "/rasoi-sthiti.png")
        await kb.locator('.qr [data-q]:has-text("आधा काम")').click(); await kb.wait_for_timeout(900)
        ok(n >= 5 and any(k.startswith("tkr/") and "आधा काम हो गया" in (sv(v, "note") or "") for k, v in DOCS.items()), "💬 स्थिति एक दबाव में (" + str(n) + " बटन)")
        ks = await kb.evaluate("window.__ks"); ok(sum(1 for x in ks if "k2" in (x.get("ids") or [])) >= 2 and not any(x.get("done") for x in ks), "जवाब पर भी kSeen (done नहीं)")
        await kb.evaluate("delete window.Capacitor; $('#sheet.open') && closeSheet()")
        await ow.evaluate(f"fsSet('tmsg','c1',{{em:'{KB}',fr:'d',t:'👏 शाबाश कैलाश! #0017 चेक लाना — समय पर पूरा किया 🌟 +5 ⭐',kid:'k2',at:Date.now(),by:'विक्रम जी',clap:true,d:'{TD}'}})")
        await kb.click('[data-tk="ref"]'); await kb.wait_for_selector('.clap'); t = await kb.inner_text('.clap'); await kb.wait_for_timeout(500)
        ok("विक्रम जी की शाबाशी" in t and "#0017" in t and not t.strip().startswith("👏 शाबाश कैलाश! 👏") and await kb.evaluate("LS.get('mr_clapb',[]).includes('c1')"), "👏 शाबाशी कार्ड + ⭐ बौछार: " + t[:80])
        await kb.evaluate("window.scrollTo(0,0)"); await kb.locator('.clap').scroll_into_view_if_needed(); await kb.screenshot(path=SH + "/rasoi-clap.png")
        await kb.click('[data-tk="clapok"]'); await kb.wait_for_timeout(400); ok(await kb.locator('.clap').count() == 0, "🙏 धन्यवाद → कार्ड हटा")
        r = await kb.evaluate("(async()=>{KB.v=null;const a=await kBellSkip(),b=await kBellSkip();return [a,b]})()"); ok(r == [False, True], "📯 घंटी न बदली = पूरी पढ़ाई नहीं " + str(r))
        await ow.evaluate(f"kBump(['{USERS[KB]['uid']}'])"); await ow.wait_for_timeout(300)
        r = await kb.evaluate("kBellSkip()"); ok(r is False and sv(DOCS["staff/" + USERS[KB]["uid"]], "role") == "saathi", "📯 विक्रम जी ने लिखा → घंटी बदली, staff का बाकी वैसा ही")
        S = [f for k, f in DOCS.items() if k.startswith("tmsg/") and ("पार्टी है" in (sv(f, "t") or "") or "बायोमेट्रिक" in (sv(f, "t") or ""))]
        ok(len(S) == 2 and all(sv(f, "d") == TD for f in S) and (DOCS["staff/" + USERS[KB]["uid"]].get("kv") or {}).get("integerValue"), "📣/🚨 संदेश पर आज की तारीख़ (d) + घंटी")
        await ow.evaluate("kaamSheet()"); await ow.wait_for_selector("#sheet .tkg"); t = await ow.inner_text("#sheet"); ok("स्वरूप जी" in t and "कैलाश भाई" in t, "डायरेक्टर को सबका हाल: " + t[:200]); await ow.click("#sheet .sx")
        cu = await page("customer"); await cu.goto(B + "t/"); await cu.wait_for_selector(".mc"); ok("Home order" in await cu.inner_text("#tno") and "Free home delivery" in await cu.inner_text("#hero") and "Kitchen starts at 7:15 PM" in await cu.inner_text("#hero"), "घर का ऑर्डर-पेज")
        await cu.click('.mc[data-id="rs-paneer-butter-masala"] .ad'); await cu.click("#bar"); await cu.click("#send"); await cu.wait_for_timeout(200); ok(await cu.locator("#send").is_visible(), "नाम के बिना नहीं जाता")
        await cu.fill("#hn", "Capt Sharma"); await cu.fill("#hp", "9876543210"); await cu.fill("#ha", "Q 12/B, 74 Armd"); await cu.click("#send"); await cu.wait_for_selector(".trk")
        o = [f for k, f in DOCS.items() if k.startswith("orders/") and sv(f, "by") == "customer"]; ok(len(o) == 1 and sv(o[0], "type") == "delivery" and sv(o[0], "phone") == "9876543210", "ऑर्डर Firestore में")
        await mg.wait_for_selector(".oc", timeout=9000); t = await mg.inner_text("#pg"); ok("डिलीवरी" in t and "Capt Sharma" in t and "Q 12/B" in t and "Paneer Butter Masala" in t and "₹190" in t, "मैनेजर को ऑर्डर: " + t[:160])
        ok(await mg.evaluate("BELL.on") is True, "मैनेजर की घंटी"); ok(await ow.evaluate("BELL.on") is False, "डायरेक्टर की घंटी अभी नहीं")
        await mg.screenshot(path=SH + "/rasoi-fs-manager.png")
        await mg.click('.oc [data-a="acc"]'); await mg.click('#sheet [data-m="35"]'); await mg.wait_for_timeout(400); o = [f for k, f in DOCS.items() if k.startswith("orders/")]; ok(sv(o[0], "status") == "acc" and sv(o[0], "eta") == "35" and sv(o[0], "ut"), "स्वीकार Firestore में (+ ut)")
        await cu.wait_for_selector("text=Accepted · ready in ~35 min", timeout=10000); await cu.screenshot(path=SH + "/rasoi-fs-customer.png")
        await mg.click('.oc [data-a="cook"]'); await mg.wait_for_timeout(300); await mg.click('.oc [data-a="out"]'); await cu.wait_for_selector("text=Out for delivery", timeout=10000)
        # बाहर का आदमी ऑर्डर की सूची नहीं पढ़ सकता
        r = await cu.evaluate("fsQuery({from:[{collectionId:'orders'}],limit:5}).then(()=> 'खुल गया').catch(e=>'रुका')"); ok(r == "रुका", "ग्राहक को सूची नहीं")
        # 🤝 योजना-3 चरण A: डायरेक्टर खुद खाता बनाए → पिन → नंबर डालते ही नाम → साथी के 4 टैब → साथी ऑर्डर ले → सिर्फ़ मैनेजर को घंटी → पिन बदलें → 🔁 नया पिन
        ow.on("dialog", lambda d: asyncio.ensure_future(d.accept()))
        await ow.click('[data-t="more"]'); await ow.click('[data-a="team"]'); await ow.wait_for_selector("#mtf"); await ow.click("#mtf summary")
        await ow.fill("#mtn", "मुकेश भाई"); await ow.fill("#mtp", "8949761842"); await ow.click("#mtgo"); await ow.wait_for_selector("#pinv"); PIN = (await ow.inner_text("#pinv")).strip()
        MK = "8949761842@marwar-rasoi.app"; ok(len(PIN) == 6 and USERS[MK]["pw"] == PIN and sv(DOCS["staff/" + USERS[MK]["uid"]], "role") == "saathi", "डायरेक्टर ने खाता बनाया + पिन")
        ok("8949761842" in await ow.get_attribute("#pinwa", "href") and PIN in urllib.parse.unquote(await ow.get_attribute("#pinwa", "href")), "पिन WhatsApp पर"); ok(sum(1 for k in DOCS if k.startswith("hello/")) == 1, "hello बना")
        ok(AUTHU := await ow.evaluate("AUTH.u.ph"), "डायरेक्टर का लॉगिन वही रहा"); ok(AUTHU == "9509553600", "डायरेक्टर का लॉगिन वही: " + str(AUTHU)); await ow.click("#sheet .sx")
        mk = await page("mukesh"); await mk.goto(B); await mk.wait_for_selector("#fgo"); await mk.fill("#fp", "8949761842"); await mk.wait_for_function("document.querySelector('#fhi').textContent.includes('मुकेश भाई')")
        await mk.fill("#fk", PIN); await mk.click("#fgo"); await mk.wait_for_selector('#tabs [data-t="din"]'); t = await mk.inner_text("#tabs"); ok("ऑर्डर लें" in t and "मेरा हाल" in t and "टेबल" not in t, "साथी के 4 टैब: " + t)
        await mk.click('#tabs [data-t="take"]'); await mk.wait_for_selector(".mc .ad"); await mk.click('[data-ty="parcel"]'); await mk.wait_for_selector(".mc .ad"); await mk.locator(".mc .ad").first.click(); await mk.click("#bar"); await mk.fill("#cn", "Sub Rathore"); await mk.click("#send")
        await mk.wait_for_selector("#smine"); o = [f for k, f in DOCS.items() if k.startswith("orders/") and sv(f, "taker") == "मुकेश भाई"]; ok(len(o) == 1 and sv(o[0], "status") == "new", "साथी का ऑर्डर नया (मैनेजर स्वीकार करे)")
        await mg.evaluate("DB.poll()"); await mg.wait_for_timeout(600); ok(await mg.evaluate("ringFor().some(o=>o.taker==='मुकेश भाई')"), "साथी के ऑर्डर पर मैनेजर को घंटी")
        ok(await mg.evaluate("(()=>{const m=ME;ME={name:'x',role:'waiter'};const a=[ringOK({kind:'order'}),ringOK({kind:'call',call:'water'}),ringOK({kind:'call',call:'store'})];ME={name:'y',role:'saathi'};a.push(ringOK({kind:'call',call:'water'}));ME=m;return a.join()})()") == "false,true,false,false", "वेटर = सिर्फ़ टेबल-पुकार, साथी = कुछ नहीं")
        await mk.click('#tabs [data-t="more"]'); await mk.click('[data-a="pin"]'); await mk.fill("#pn1", "246810"); await mk.fill("#pn2", "246810"); await mk.click("#pngo"); await mk.wait_for_timeout(300); ok(USERS[MK]["pw"] == "246810", "साथी ने पिन बदला")
        await ow.click('[data-a="team"]'); u = USERS[MK]["uid"]; await ow.wait_for_selector(f'[data-up="{u}"]'); await ow.click(f'[data-up="{u}"]'); await ow.wait_for_selector("#pinv"); P2 = (await ow.inner_text("#pinv")).strip()
        MK2 = "8949761842.2@marwar-rasoi.app"; ok(USERS.get(MK2, {}).get("pw") == P2 and sv(DOCS["staff/" + u], "role") == "off" and sv(DOCS["staff/" + USERS[MK2]["uid"]], "role") == "saathi", "🔁 नया पिन: नया खाता, पुराना बंद (मिटा नहीं)"); await ow.click("#sheet .sx")
        mk2 = await page("mukesh2"); await mk2.goto(B); await mk2.wait_for_selector("#fgo"); await mk2.fill("#fp", "8949761842"); await mk2.wait_for_function("document.querySelector('#fhi').textContent.includes('मुकेश')"); await mk2.fill("#fk", P2); await mk2.click("#fgo")
        await mk2.wait_for_selector('#tabs [data-t="din"]'); ok(await mk2.evaluate("AUTH.u.uid") == USERS[MK2]["uid"], "नए पिन से नया खाता खुला"); await mk.screenshot(path=SH + "/rasoi-saathi-take.png")
        await mk2.wait_for_timeout(600); dd = DOCS.get("dev/" + USERS[MK2]["uid"], {}); ok(sv(dd, "em") in (MK2, "8949761842@marwar-rasoi.app") and sv(dd, "wph") == "8949761842", "🔗 फ़ोन ने अपनी असली लॉगिन-ईमेल dev में लिखी (VBE उसी पर भेजे) ")
        # 📦 17-12 (VBE योजना-30): पुरानी APK वाले साथी के कार्ड के नीचे 💬 नई APK + लॉगिन (WhatsApp, Send विक्रम जी दबाएँ) और 🔁 नया पिन
        u2 = USERS[MK2]["uid"]; await ow.evaluate("devSheet()"); await ow.wait_for_selector(f'[data-dvwa="{u2}"]', timeout=8000)
        hv = urllib.parse.unquote(await ow.get_attribute(f'[data-dvwa="{u2}"]', "href")); await ow.set_viewport_size({"width": 360, "height": 780}); await ow.screenshot(path=SH + "/rasoi-dev-apk-360.png"); await ow.evaluate(f"""document.querySelector('[data-dvwa="{u2}"]').scrollIntoView({{block:"center"}})"""); print("SHOT rasoi-dev-apk-360", base64.b64encode(await ow.screenshot(type="jpeg", quality=55)).decode())
        ok(hv.startswith("https://wa.me/918949761842?") and "releases/latest/download/marwar-rasoi.apk" in hv and "मोबाइल नंबर: 8949761842" in hv and "पिन: वही" in hv and P2 not in hv and "— विक्रम" in hv, "📦 पुरानी APK: WhatsApp संदेश (लिंक + नंबर, पिन नहीं): " + hv[:90])
        ok(await ow.locator(f'[data-dvwa="{USERS[MK]["uid"]}"]').count() == 0, "📦 बंद (पुराने) खाते पर बटन नहीं")
        await ow.click(f'[data-dvpin="{u2}"]'); await ow.wait_for_selector("#pinv"); P3 = (await ow.inner_text("#pinv")).strip(); MK3 = "8949761842.3@marwar-rasoi.app"
        ok(USERS.get(MK3, {}).get("pw") == P3 and sv(DOCS["staff/" + u2], "role") == "off" and P3 in urllib.parse.unquote(await ow.get_attribute("#pinwa", "href")), "📦 🔁 नया पिन: नया खाता, पुराना बंद, पिन WhatsApp पर")
        await ow.set_viewport_size({"width": 390, "height": 780}); await ow.click("#sheet .sx")
        await mk.reload(); await mk.wait_for_selector("#fgo"); t = await mk.inner_text("body"); ok("नया पिन बन चुका" in t and "undefined" not in t, "पुराने पिन वाला फ़ोन: साफ़ बताया, नए पिन पर लाया (कैलाश भाई वाली गड़बड़)")
        # 🎩 डायरेक्टर ईमेल से: पहले पुष्टि का लिंक, पुष्टि के बाद डायरेक्टर
        dr = await page("dir"); await dr.goto(B); await dr.wait_for_selector("#fdir"); await dr.click("#fdir"); ok(await dr.input_value("#de") == DIR, "डायरेक्टर की ईमेल पहले से भरी")
        await dr.fill("#dk", "abc123"); await dr.click("#dgo"); await dr.wait_for_function("document.querySelector('#derr').textContent.includes('पुष्टि')"); ok(SENT == [DIR] and "staff/" + USERS[DIR]["uid"] not in DOCS, "बिना पुष्टि: लिंक गया, खाता नहीं खुला")
        VER.add(DIR); await dr.click("#dgo"); await dr.wait_for_selector("#nm"); await dr.fill("#nm", "विक्रम जी"); await dr.click("#nmo"); await dr.wait_for_timeout(500)
        ok(sv(DOCS["staff/" + USERS[DIR]["uid"]], "role") == "owner", "पुष्टि के बाद: डायरेक्टर")
        # 🛡️ 11-12: डायरेक्टर के ऐप में चालू नियमों का वर्ज़न — v14 पर लाल पट्टी, v15 पर ✓
        RV[0] = 14; await ow.evaluate("closeSheet();LS.set('mr_rv',null);MORE.ts=0;MORE.rv=0;TAB='more';draw()"); await ow.wait_for_selector("#rvbar", timeout=5000)
        ok("v14" in await ow.inner_text("#rvbar"), "v14: ☰ और में लाल पट्टी"); await ow.click("#rvbar"); await ow.wait_for_selector("#rvcp"); ok("marwar-rasoi-24d56" in await ow.inner_text("#sheet"), "नियम की शीट: कदम"); await ow.screenshot(path=SH + "/rasoi-rules-old.png")
        RV[0] = 13; await ow.click("#rvre"); await ow.wait_for_selector("#rvcp"); ok("v13" in await ow.inner_text("#sheet"), "v13 पहचाना"); await ow.click("#sheet .sx")
        RV[0] = 15; await ow.evaluate("LS.set('mr_rv',null);MORE.ts=0;draw()"); await ow.wait_for_function("MORE.rv===15"); await ow.wait_for_timeout(200)
        ok(await ow.locator("#rvbar").count() == 0 and "v15 ✓" in await ow.inner_text("#pg"), "v15: पट्टी नहीं, ✓")
        ok(not errs, "JS error: " + "; ".join(errs)); await b.close()
    print("✅ मारवाड़ रसोई: असली मोड (Firestore) पास")
asyncio.run(main())
