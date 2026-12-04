/* 📋 हमारी टीम के काम (16-11-2026, विक्रम जी: "ये सिर्फ़ मेरे नहीं, हम सबके काम हैं")
   काम विक्रम जी के "VBE मैनेजर" ऐप से आते हैं (वहीं जोड़े/सौंपे जाते हैं) — Firestore `tkaam/{कामid}`:
     {em (साथी का लॉगिन = मोबाइल@marwar-rasoi.app), who (नाम), t, x, unit, party, ph, due (YYYY-MM-DD), time, urgent, st: open|claim|done|gone, rej, mt}
   हर साथी को सिर्फ़ अपने (नियम v12)। जवाब `tkr/{id}` {kid, em, ans: done|gaya|nahi, note, at, by} → VBE उठाकर मुहर/फ़ॉलो-अप/स्टार।
   कुछ मिटता नहीं। भूमिका `saathi` = रसोई से बाहर के साथी (कैलाश भाई जैसे) — उन्हें सिर्फ़ यही पन्ना दिखे। */
const KM = { L: [], ts: 0, err: "", busy: false };
const KANS = { done: ["✅", "हो गया"], gaya: ["🚗", "गया / कर रहे हैं"], nahi: ["❌", "नहीं हुआ"], note: ["💬", "स्थिति"] };
/* 🔑 योजना-16: असली लॉगिन-ईमेल id token से — "🔁 नया पिन" वालों का पता <मोबाइल>.k@… होता है; mail(मोबाइल) उनके काम नहीं ढूँढ पाता था (नियम 403) */
const kmEm = () => { try { const p = JSON.parse(atob(AUTH.u.idt.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))); if (p && p.email) return String(p.email).trim().toLowerCase() } catch (e) { } return AUTH.u && AUTH.u.ph ? mail(AUTH.u.ph) : "" };
/* ⏫ योजना-16: APK की "ज़ोर की सीढ़ी" को बताओ कि साथी ने काम देख लिया / "हो गया" दबाया (चाबी = id + "~r" अगर विक्रम जी ने फिर खोला) */
const kKey = k => k.id + (k.rej ? "~r" : "");
function kNat(ids, done) { if (!ids || !ids.length) return; try { const P = NAT(); P && P.kSeen && P.kSeen({ ids, done: done ? ids : [] }).catch(() => 0) } catch (e) { } }
/* 📯 योजना-16: डाक-घंटी — staff/{मेरा uid}.kv; विक्रम जी कुछ भी लिखें तो बदलता है। खुला ऐप पहले यही (1 पढ़ाई) देखे — न बदला हो और 5 मि से कम हुए = पूरी पढ़ाई नहीं */
const KB = { v: null, full: 0 };
async function kBellSkip() { if (DB.mode !== "fs" || !ME || !ME.uid) return false;
  try { const d = await fsGet("staff", ME.uid), v = String((d || {}).kv || ""); if (KB.v !== null && v === KB.v && now() - KB.full < 300000) return true; KB.v = v; KB.full = now(); return false } catch (e) { return false } }
const kmSent = () => LS.get("mr_tkans", {});
const kmDay = s => { if (!s) return ""; const d = new Date(s + "T00:00"), t = new Date(today0()), n = Math.round((d - t) / 864e5);
  return n === 0 ? "आज" : n === 1 ? "कल" : n === -1 ? "कल था" : n < 0 ? (-n) + " दिन लेट" : d.toLocaleDateString("hi-IN", { day: "numeric", month: "short" }) };
const kmToday = () => { const d = new Date(); return d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0") + "-" + String(d.getDate()).padStart(2, "0") };
const kmLate = k => !!k.due && k.due < kmToday() && (k.st === "open" || !k.st);
const kmOpen = () => KM.L.filter(k => !k.st || k.st === "open");
async function kaamLoad(force) {
  if (DB.mode !== "fs" || !AUTH.u) { KM.L = LS.get("mr_tk_demo", []); return KM.L }
  if (!force && now() - KM.ts < 60000) return KM.L;
  if (KM.busy) return KM.L; KM.busy = true;
  try {
    const own = ME && ME.role === "owner", em = kmEm();
    const q = own ? { from: [{ collectionId: "tkaam" }], limit: 400 } : { from: [{ collectionId: "tkaam" }], where: { fieldFilter: { field: { fieldPath: "em" }, op: "EQUAL", value: { stringValue: em } } }, limit: 200 };
    KM.L = own || em ? await fsQuery(q) : []; KM.ts = now(); KM.err = "";
    /* योजना-18 (04-12, दिनेश जी के फ़ोन का स्क्रीनशॉट): "हो गया" दबाया पर विक्रम जी की मुहर अभी नहीं लगी → सर्वर से लौटकर फिर "खुला/लेट" दिखता था।
       अपना भेजा "हो गया" (उसके बाद विक्रम जी ने कुछ न बदला हो) = "मुहर बाकी" — खुले/लेट में नहीं गिनते */
    if (!own) { const S = kmSent(); KM.L.forEach(k => { const s = S[k.id]; if (s && s.ans === "done" && s.at > (k.mt || 0) - 5000 && (!k.st || k.st === "open")) k.st = "claim" }) }
  } catch (e) { KM.err = e.code === 403 ? "नियम v12 अभी Firebase में नहीं लगे" : "नेट नहीं"; } finally { KM.busy = false }
  return KM.L;
}
/* एक काम का कार्ड — बड़े बटन, कॉल/WhatsApp, विक्रम जी का "↺ फिर देखें" लाल पट्टी में */
function kmCard(k, ro) {
  const s = kmSent()[k.id], ph = String(k.ph || "").split(/[ ,]+/).filter(x => /^\d{10}$/.test(x))[0], late = kmLate(k), done = k.st === "done" || k.st === "claim";
  const fr = typeof isFresh === "function" && isFresh("k" + k.id + (k.rej ? "r" : ""));
  return `<div class="tk ${k.urgent ? "urg" : ""} ${late ? "late" : ""} ${done ? "dn" : ""} ${fr ? "fl" : ""}">
   ${ro ? "" : `<div class="tk0">📋 ${done ? "आपका काम" : "आपको करना है"} · <b>विक्रम जी</b> ने दिया${typeof ageText === "function" && ageText(k) ? " · " + ageText(k) : ""}</div>`}
   <div class="tk1"><b>${k.urgent ? "🚨 " : ""}${E(k.t)}</b><span class="${late ? "red" : ""}">${k.due ? (late ? "⏰ " : "📅 ") + E(kmDay(k.due)) : ""}${k.time ? " · " + E(k.time) : ""}</span></div>
   ${!ro && !done && k.earn ? `<div class="tk2"><span class="earn">⭐ ${k.earn} स्टार मिलेंगे — जल्दी करें, समय पर = ज़्यादा</span></div>` : ""}
   ${k.x && k.x !== k.t ? (String(k.x).length > 180 ? `<details class="tkx"><summary>${E(String(k.x).slice(0, 160))}… <b>पूरा पढ़ें</b></summary><div>${E(k.x).replace(/\n/g, "<br>")}</div></details>` : `<small>${E(k.x).replace(/\n/g, "<br>")}</small>`) : ""}
   ${(k.steps || []).length ? (() => { const n = k.steps.filter(x => x.ok).length, pc = Math.round(n * 100 / k.steps.length); return `<div class="kst"><div class="kstb"><i style="width:${pc}%"></i></div><small>☑ ${n}/${k.steps.length} कदम · ${k.steps.map(x => (x.ok ? "✅ " : "⬜ ") + E(x.t)).join("  ")}</small></div>` })() : ""}
   <div class="chips">${k.every ? `<span>🔁 ${({ d: "हर दिन", w: "हर हफ़्ते", m: "हर महीने" })[k.every] || ""}</span>` : ""}${k.unit ? `<span>🏢 ${E(k.unit)}</span>` : ""}${k.party ? `<span>👤 ${E(k.party)}</span>` : ""}${ro ? `<span>🙋 ${E(k.who || "")}</span>` : ""}</div>
   ${k.rej && k.st === "open" ? `<div class="tkrej">↺ विक्रम जी: अभी पूरा नहीं माना — फिर देखिए</div>` : ""}
   ${k.st === "claim" ? `<div class="tksent">✅ आपने "हो गया" भेजा — विक्रम जी की मुहर बाकी</div>` : k.st === "done" ? `<div class="tksent">✅ पूरा</div>` : s && s.at > (k.mt || 0) - 5000 ? `<div class="tksent">${KANS[s.ans][0]} भेजा: ${KANS[s.ans][1]} · ${hm(s.at)}${s.note ? " — " + E(s.note) : ""}</div>` : ""}
   ${ro || done ? "" : s && s.ans === "gaya" && s.at > (k.mt || 0) - 5000 ? `<div class="tkb tkb2"><button class="btn ok" data-tk="done" data-id="${E(k.id)}">✅ काम पूरा हो गया</button><button class="btn gh" data-tk="nahi" data-id="${E(k.id)}">❌ नहीं हुआ</button></div><button class="lnk" data-tk="note" data-id="${E(k.id)}">💬 स्थिति लिखें</button>`
     : `<div class="tkb"><button class="btn ok" data-tk="done" data-id="${E(k.id)}">✅ हो गया</button><button class="btn" data-tk="gaya" data-id="${E(k.id)}">🚗 जा रहा हूँ</button><button class="btn gh" data-tk="nahi" data-id="${E(k.id)}">❌ नहीं</button></div><button class="lnk" data-tk="note" data-id="${E(k.id)}">💬 स्थिति लिखें (क्या किया, कितना बाकी)</button>`}
   ${ro || done ? "" : `<button class="lnk ask" data-tk="ask" data-id="${E(k.id)}">❓ इस काम के बारे में विक्रम जी से पूछें</button>`}
   ${ph && !ro ? `<div class="tkc"><a class="btn gh sm" href="tel:${ph}">📞 ${E(k.party || ph)}</a><a class="btn gh sm" href="https://wa.me/91${ph}" target="_blank" rel="noopener">💬 WhatsApp</a></div>` : ""}</div>`;
}
/* पूरा पन्ना: साथी = अपने खुले काम (ज़रूरी/लेट ऊपर) + पूरे हुए मोड़कर; डायरेक्टर = हर साथी के कितने खुले, नाम दबाओ तो सूची (सिर्फ़ देखना — बदलाव VBE में) */
function vKaam() {
  const own = ME.role === "owner", L = KM.L.filter(k => k.st !== "gone");
  const ord = (a, b) => (b.urgent - a.urgent) || (kmLate(b) - kmLate(a)) || String(a.due || "9").localeCompare(String(b.due || "9"));
  const op = L.filter(k => !k.st || k.st === "open").sort(ord), dn = L.filter(k => k.st === "done" || k.st === "claim").sort((a, b) => (b.mt || 0) - (a.mt || 0)).slice(0, 15);
  const head = `<div class="sum"><div><b>${op.length}</b><small>खुले काम</small></div><div><b style="${op.some(k => k.urgent) ? "color:#dc2626" : ""}">${op.filter(k => k.urgent).length}</b><small>🚨 ज़रूरी</small></div><div><b style="${op.some(kmLate) ? "color:#dc2626" : ""}">${op.filter(kmLate).length}</b><small>⏰ लेट</small></div></div>`;
  const err = KM.err ? `<div class="empty">⚠ ${E(KM.err)}</div>` : "";
  if (own) {
    const by = {}; op.forEach(k => (by[k.who || "?"] = by[k.who || "?"] || []).push(k));
    return `<div class="h">📋 हमारी टीम के काम</div>${head}${err}<p class="hint">काम VBE मैनेजर में जोड़ें/सौंपें — यहाँ हर साथी का हाल।</p>
    ${Object.keys(by).sort((a, b) => by[b].length - by[a].length).map(n => `<details class="tkg"><summary><b>${E(n)}</b><span>${by[n].length} खुले${by[n].some(k => k.urgent) ? " · 🚨 " + by[n].filter(k => k.urgent).length : ""}</span></summary>${by[n].map(k => kmCard(k, true)).join("")}</details>`).join("") || `<div class="empty">अभी किसी के पास खुला काम नहीं</div>`}`;
  }
  return `<div class="h">📋 हमारी टीम के काम</div>${head}${err}${op.map(k => kmCard(k)).join("") || `<div class="empty">🎉 अभी आपके पास कोई खुला काम नहीं</div>`}
   ${dn.length ? `<details class="tkg"><summary><b>✅ पूरे हुए</b><span>${dn.length}</span></summary>${dn.map(k => kmCard(k)).join("")}</details>` : ""}
   <button class="btn gh" data-tk="ref">🔄 ताज़ा करें</button>`;
}
/* जवाब भेजना — "नहीं" पर कारण ज़रूरी */
async function kaamAns(id, ans, host) {
  const k = KM.L.find(x => x.id === id); if (!k) return;
  const go = async note => {
    const at = now(), rid = id.slice(0, 60) + "_" + at.toString(36), doc = { kid: id, em: kmEm(), ans, at, by: ME.name };
    if (note) doc.note = note.slice(0, 500);
    const S = kmSent(); S[id] = { ans, at, note: note || "" }; LS.set("mr_tkans", S); if (ans === "done") { k.st = "claim"; k.mt = at }
    if (DB.mode === "fs") qSend("tkr", rid, doc);
    kNat([kKey(k)], ans === "done");
    toast(ans === "nahi" ? "ठीक है — विक्रम जी को पता चल गया, मिलकर हल करेंगे" : ans === "done" ? "✅ शाबाश! विक्रम जी की मुहर पर ⭐ पक्के" : KANS[ans][0] + " भेज दिया — विक्रम जी को दिखेगा"); if (ans === "done" && typeof burstStars === "function") burstStars(k.earn); kaamDraw(host) };
  /* ❓ योजना-19 (विक्रम जी: "उस काम को लेकर वो मेरे से कुछ पूछ भी सकें, ताकि कॉल न करना पड़े"): tmsg fr s + kid → VBE में उसी काम के साथ */
  if (ans === "ask") return noteSheet("❓ विक्रम जी से पूछें", k.t, "जैसे: पार्टी का नंबर क्या है? / कितने नग लाने हैं?", q => { const at = now(), doc = { em: kmEm(), fr: "s", t: "❓ " + String(k.t).slice(0, 80) + " — " + q, kid: String(k.id).slice(0, 80), at, by: ME.name };
    if (typeof DIN !== "undefined" && DIN.M) DIN.M.push(Object.assign({ id: "loc" + at }, doc)); if (DB.mode === "fs") qSend("tmsg", "s" + at.toString(36) + Math.random().toString(36).slice(2, 6), doc); toast("❓ विक्रम जी को पूछ लिया — जवाब यहीं 💬 में आएगा"); kaamDraw(host) },
    ["📞 पार्टी का नंबर चाहिए", "📍 जगह/यूनिट साफ़ बताएँ", "🔢 कितना/कितने नग?", "💰 पैसे कौन देगा?", "📅 कब तक करना है?"]);
  if (ans === "nahi") return noteSheet("❌ क्या रुकावट है?", k.t, "जैसे: पार्टी फोन नहीं उठा रही / कल जाऊँगा", go, ["📵 पार्टी फ़ोन नहीं उठा रही", "🚪 पार्टी नहीं मिली", "📦 माल/सामान नहीं आया", "📅 कल कर दूँगा"]);
  if (ans === "note") return noteSheet("💬 स्थिति बताएँ", k.t, "क्या किया, कितना बाकी, कब तक", go, ["🚗 रास्ते में हूँ", "⏳ आधा काम हो गया", "📦 सामान का इंतज़ार", "📞 पार्टी से बात हो गई", "🕐 आज शाम तक हो जाएगा", "📅 कल तक हो जाएगा"]);
  go("");
}
function kaamDraw(host) { if (host && host.isConnected) host.innerHTML = ME && ME.role !== "owner" && typeof vDin === "function" ? vDin() : vKaam(); else if (ME && ME.role === "saathi") saathiDraw(); else if (typeof draw === "function") draw() }
/* ☰ और से खुलने वाली शीट (मैनेजर/वेटर/वाइस शेफ/डायरेक्टर) */
async function kaamSheet() {
  const b = sheet(`<div id="kmh" class="empty">⏳…</div>`); const host = $("#kmh", b); host.className = "";
  await kaamLoad(true); if (ME.role !== "owner") await dinLoad(); kaamDraw(host); if (ME.role !== "owner") dinSeen(); DIN.host = host;
  b.addEventListener("click", e => { const x = e.target.closest("[data-tk]"); if (!x) return; if (x.dataset.tk === "ref") return Promise.all([kaamLoad(true), dinLoad()]).then(() => kaamDraw(host)); if (["msend", "vz"].includes(x.dataset.tk)) return dinClick(x); kaamAns(x.dataset.id, x.dataset.tk, host) });
}
(() => { const st = document.createElement("style"); st.textContent = `
.tk{background:#fff;border-radius:14px;padding:10px 12px;margin:8px 0;box-shadow:0 1px 3px #0002;border-left:5px solid #b45309}
.tk.urg{border-left-color:#dc2626}.tk.late{background:#fff7f7}.tk.dn{opacity:.75;border-left-color:#15803d}
.tk0{font-size:12px;color:#7c2d12;background:#fff7ed;border-radius:8px;padding:3px 8px;margin:-2px 0 6px;display:inline-block}.tkb2{grid-template-columns:2fr 1fr}
.tk1{display:flex;gap:8px;align-items:flex-start;justify-content:space-between}.tk1 b{font-size:15.5px;line-height:1.35}.tk1 span{white-space:nowrap;font-size:12.5px;color:#64748b}.tk1 span.red{color:#dc2626;font-weight:700}
.tk small{display:block;color:#475569;margin:3px 0}.tk .chips{margin:4px 0}
.tkb{display:grid;grid-template-columns:1.3fr 1fr 1fr;gap:6px;margin-top:8px}.tkb .btn{padding:10px 4px;font-size:14px}
.tkc{display:flex;gap:6px;margin-top:6px;flex-wrap:wrap}.tkrej{background:#fee2e2;color:#991b1b;border-radius:8px;padding:5px 8px;margin-top:6px;font-weight:700;font-size:13px}
.tkx{margin:4px 0;font-size:13px;color:#475569}.tkx summary{cursor:pointer}.tkx summary b{color:#b45309}.tkx div{margin-top:4px;line-height:1.5}.lnk.ask{color:#7c3aed}
.tksent{background:#ecfdf5;color:#166534;border-radius:8px;padding:5px 8px;margin-top:6px;font-size:13px}
.tkg{background:#fff;border-radius:12px;margin:8px 0;padding:6px 10px}.tkg summary{display:flex;justify-content:space-between;padding:6px 0;cursor:pointer}.tkg summary span{color:#64748b}
.tkstrip{display:block;width:100%;text-align:left;border:0;border-radius:12px;padding:9px 12px;margin:0 0 8px;background:#fef3c7;color:#7c2d12;font:inherit;font-weight:700}.tkstrip.red{background:#fee2e2;color:#991b1b}`;
  document.head.appendChild(st) })();
