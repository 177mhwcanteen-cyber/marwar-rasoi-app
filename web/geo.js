/* 📍 हर एंट्री पर जगह की मुहर — विक्रम जी (28-11-2026): "साथी कुछ भी दर्ज करे तो उसकी लोकेशन दर्ज हो; लोकेशन बंद हो तो ऐप माँगे,
   चालू करते ही उसी एंट्री पर जगह लग जाए"। योजना: VBE रिपो docs/योजना-13-जगह-की-मुहर.md
   - एंट्री कभी नहीं रुकती (ऑर्डर/काम का नुकसान नहीं) — मुहर अलग से trk/{दिन_uid_घंटा}.pts में लाइन:
     "ts,E,<संग्रह>,<id>,lat,lng,acc,<देर मिनट>,<जगह का नाम>"  (lat खाली = अभी जगह नहीं मिली, बाद में देर के साथ आएगी)
   - नियम (firestore.rules) नहीं बदलते: trk पर टीम पहले से लिख सकती है, एंट्री के दस्तावेज़ में कोई नया खाना नहीं जुड़ता।
   - लोकेशन बंद/इजाज़त नहीं → ऊपर लाल पट्टी + पूरी शीट "लोकेशन चालू करें" (बटन सीधे सेटिंग); हर बार बंद मिलने पर "ts,NOLOC" दर्ज। */
const GX = { q: LS.get("mr_geoq", []), last: null, busy: 0, seen: {}, bad: "", t: 0 };
GX.SKIP = ["trk", "live", "ver", "tprof"];
/* सिर्फ़ APK में (साथी असली ऐप से ही काम करते हैं); टेस्ट के लिए LS mr_geotest */
GX.on = () => !!(ME && ME.role && ME.role !== "owner" && (NAT() || LS.get("mr_geotest", 0)));
GX.uid = () => (window.AUTH && AUTH.u && AUTH.u.uid) || (ME && ME.name) || "demo";
GX.place = p => { try { return p && typeof placeAt === "function" && GEO.places.length ? (placeAt(p) || {}).n || "" : "" } catch (e) { return "" } };
GX.pos = (ms = 9000) => new Promise(res => {
  if (GX.last && now() - GX.last.ts < 120000) return res(GX.last);
  try {
    if (!navigator.geolocation) return res(null);
    navigator.geolocation.getCurrentPosition(p => { const c = p.coords; GX.last = { lat: +c.latitude.toFixed(6), lng: +c.longitude.toFixed(6), acc: Math.round(c.accuracy), ts: now() }; res(GX.last) },
      () => res(null), { enableHighAccuracy: true, timeout: ms, maximumAge: 60000 })
  } catch (e) { res(null) } });
/* फ़ोन की हालत: APK हो तो उसकी सेवा से (इजाज़त/GPS), नहीं तो ब्राउज़र से */
GX.state = async () => { const P = NAT(); if (P) { try { const s = await P.trackStatus(); if (!s.perm) return "perm"; if (!s.gps) return "gps"; } catch (e) { } } return "" };
/* core.js का fs()/DB/COL हर लिखाई के बाद यहाँ बताता है */
GX.note = (col, id) => {
  if (!GX.on() || !col || GX.SKIP.includes(col)) return; const k = col + "|" + (id || ""), t = now();
  if (GX.seen[k] && t - GX.seen[k] < 60000) return; GX.seen[k] = t;
  GX.q.push({ at: t, c: String(col).slice(0, 12), id: String(id || "").slice(0, 40) }); GX.q = GX.q.slice(-300); LS.set("mr_geoq", GX.q);
  setTimeout(GX.flush, 50) };
/* एक लाइन trk में — असली मोड में Firestore :commit (appendMissingElements), डेमो में इसी फोन में */
GX.up = async lines => { if (!lines.length) return; const uid = GX.uid(), G = {};
  lines.forEach(l => { const d = new Date(+l.split(",")[0]), id = dkey(+d) + "_" + uid + "_" + String(d.getHours()).padStart(2, "0"); (G[id] = G[id] || { date: dkey(+d), hr: d.getHours(), L: [] }).L.push(l) });
  if (!FS_ON) { const a = LS.get("mr_c_trk", []); Object.keys(G).forEach(id => { let x = a.find(v => v.id === id); if (!x) { x = { id, uid, name: ME.name, date: G[id].date, hr: G[id].hr, pts: [] }; a.push(x) } x.pts = x.pts.concat(G[id].L) }); LS.set("mr_c_trk", a); return }
  const base = FSB.replace(/^https:\/\/firestore\.googleapis\.com\/v1\//, "");
  await fs("POST", ":commit", { writes: Object.keys(G).map(id => ({
    update: { name: base + "/trk/" + id, fields: encF({ uid, name: ME.name, date: G[id].date, hr: G[id].hr }) },
    updateMask: { fieldPaths: ["uid", "name", "date", "hr"] },
    updateTransforms: [{ fieldPath: "pts", appendMissingElements: { values: G[id].L.map(s => ({ stringValue: s })) } }] })) }) };
GX.flush = async () => {
  if (GX.busy || !GX.q.length || !GX.on()) return; GX.busy = 1;
  try {
    const st = await GX.state(), p = st ? null : await GX.pos();
    if (!p) { GX.bad = st || "nofix"; GX.ask(); const t = now(); if (!GX.t || t - GX.t > 10 * 60000) { GX.t = t; await GX.up([t + ",NOLOC," + GX.bad + "," + GX.q.length]).catch(() => 0) } return }
    const pl = GX.place(p).replace(/,/g, " "), Q = GX.q.slice();
    await GX.up(Q.map(e => [e.at, "E", e.c, e.id, p.lat, p.lng, p.acc, Math.max(0, Math.round((p.ts - e.at) / 60000)), pl].join(",")));
    GX.q = GX.q.filter(e => !Q.includes(e)); LS.set("mr_geoq", GX.q); GX.bad = ""; GX.unask()
  } catch (e) { } finally { GX.busy = 0; GX.bar() } };
/* ऊपर की लाल पट्टी — हमेशा दिखे जब तक लोकेशन बंद */
GX.bar = () => { if (!document.body) return; let e = document.getElementById("gxbar");
  const show = GX.on() && (GX.bad || GX.q.length);
  if (!show) { if (e) e.remove(); return }
  if (!e) { e = document.createElement("button"); e.id = "gxbar"; e.style.cssText = "position:fixed;left:0;right:0;top:0;z-index:9998;background:#b91c1c;color:#fff;border:0;padding:calc(env(safe-area-inset-top,0px) + 7px) 10px 7px;font:700 13px/1.3 inherit;text-align:center"; e.onclick = () => GX.ask(1); document.body.appendChild(e) }
  e.textContent = "📍 लोकेशन बंद है — " + GX.q.length + " एंट्री बिना जगह · विक्रम जी को दिख रहा है · चालू करें ›" };
GX.ask = force => { GX.bar(); if (!force && GX.asked && now() - GX.asked < 3 * 60000) return; GX.asked = now();
  if (document.getElementById("gxask")) return;
  const b = sheet(`<div id="gxask"><h3>📍 लोकेशन चालू करें</h3><p style="margin:6px 0 10px;line-height:1.5">आपने अभी जो दर्ज किया (${GX.q.length}), वह <b>सेव हो गया है</b>, पर उसकी जगह दर्ज नहीं हो पाई।<br>लोकेशन चालू करते ही जगह अपने-आप उसी एंट्री पर लग जाएगी।<br><small style="color:var(--mut)">ड्यूटी (सुबह 6 – रात 11) में लोकेशन बंद रखना विक्रम जी की रिपोर्ट में दिखता है।</small></p>
    <button class="btn big" id="gxset">⚙️ लोकेशन चालू करें</button><button class="btn" id="gxtry" style="margin-top:8px">🔄 चालू कर दी — फिर से देखें</button></div>`);
  $("#gxset", b).onclick = async () => { const P = NAT(); try { if (P) { const s = await P.trackStatus(); if (!s.perm) await P.trackStart({ name: ME.name }); else await P.openLocationSettings() } else GX.pos(15000).then(() => GX.flush()) } catch (e) { } };
  $("#gxtry", b).onclick = () => { GX.last = null; toast("⏳ जगह ढूँढ रहे हैं…"); GX.flush().then(() => { if (!GX.q.length) toast("✅ जगह दर्ज हो गई") }) } };
GX.unask = () => { if (document.getElementById("gxask")) closeSheet() };
/* लोकेशन बंद हो तो बार-बार कोशिश (ऐप खुला हो तब): हर 20 से. और ऐप पर लौटते ही */
setInterval(() => { if (GX.q.length && !document.hidden) GX.flush() }, 20000);
document.addEventListener("visibilitychange", () => { if (!document.hidden) { GX.last = null; GX.flush() } });
/* ऐप खुलने पर भी हालत देखो — लोकेशन बंद हो तो पट्टी, ताकि एंट्री से पहले ही पता रहे */
GX.check = async () => { if (!GX.on()) return GX.bar(); const st = await GX.state(); GX.bad = st; GX.bar() };
setInterval(() => { if (!document.hidden) GX.check() }, 60000);
setTimeout(() => GX.check(), 3000);
