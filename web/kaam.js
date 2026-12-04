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
  const s = kmSent()[k.id], phs = String(k.ph || "").split(/[ ,]+/).filter(x => /^\d{10}$/.test(x)), ph = phs[0], late = kmLate(k), done = k.st === "done" || k.st === "claim";
  const fr = typeof isFresh === "function" && isFresh("k" + k.id + (k.rej ? "r" : ""));
  /* योजना-20: Swiggy/Blinkit जैसा साफ़ कार्ड — ऊपर हालत की पट्टी, बड़ा शीर्षक, समय-सीमा अलग, जानकारी की पंक्तियाँ, नीचे बड़े बटन */
  const st = k.st === "done" ? ["ok", "✅ पूरा"] : k.st === "claim" ? ["wt", "⏳ मुहर बाकी"] : k.rej ? ["rd", "↺ फिर देखें"] : late ? ["rd", "⏰ लेट"] : k.urgent ? ["rd", "🚨 ज़रूरी"] : fr ? ["nw", "🆕 नया"] : ["op", "📋 खुला"];
  const dd = k.due ? kmDay(k.due) : "", dl = dd ? (late ? "⏰ " + dd : "📅 " + dd + (k.time ? " · " + k.time + " तक" : "")) : k.time ? "🕘 " + k.time : "";
  const age = typeof ageText === "function" ? ageText(k) : "";
  const row = (i, t, extra) => `<div class="tki"><i>${i}</i><span>${t}</span>${extra || ""}</div>`;
  const pty = k.party || (ph ? ph : "");
  return `<div class="tk ${k.urgent ? "urg" : ""} ${late ? "late" : ""} ${done ? "dn" : ""} ${fr ? "fl" : ""}"${k.gc ? ` style="--gc:${E(k.gc)}"` : ""}>
   <div class="tkh"><span class="tkst ${st[0]}">${st[1]}</span>${k.no ? `<span class="tkno">#${E(k.no)}</span>` : ""}<span class="tkby">${ro ? "🙋 " + E(k.who || "") : (done ? "आपका काम" : "आपको करना है") + " · <b>विक्रम जी</b>"}${age && !ro ? " · " + age : ""}</span></div>
   <div class="tk1"><b>${k.urgent ? "🚨 " : ""}${E(k.t)}</b></div>
   ${dl ? `<div class="tkd ${late ? "red" : ""}">${E(dl)}</div>` : ""}
   ${!ro && !done && k.earn ? `<div class="tk2"><span class="earn">⭐ ${k.earn} स्टार — समय पर करें तो ज़्यादा</span></div>` : ""}
   ${k.x && k.x !== k.t ? (String(k.x).length > 180 ? `<details class="tkx"><summary>${E(String(k.x).slice(0, 160))}… <b>पूरा पढ़ें</b></summary><div>${E(k.x).replace(/\n/g, "<br>")}</div></details>` : `<div class="tkx">${E(k.x).replace(/\n/g, "<br>")}</div>`) : ""}
   ${(k.steps || []).length ? (() => { const n = k.steps.filter(x => x.ok).length, pc = Math.round(n * 100 / k.steps.length); return `<div class="kst"><div class="kstb"><i style="width:${pc}%"></i></div><small>☑ ${n}/${k.steps.length} कदम · ${k.steps.map(x => (x.ok ? "✅ " : "⬜ ") + E(x.t)).join("  ")}</small></div>` })() : ""}
   ${k.unit || pty || k.every ? `<div class="tkis">${k.unit ? row("🏢", E(k.unit)) : ""}${pty ? row("👤", E(pty), ph && !ro ? `<a class="tkic" href="tel:${ph}" aria-label="कॉल">📞</a><a class="tkic wa" href="https://wa.me/91${ph}" target="_blank" rel="noopener" aria-label="WhatsApp">💬</a>` : "") : ""}${k.every ? row("🔁", ({ d: "हर दिन", w: "हर हफ़्ते", m: "हर महीने" })[k.every] || "") : ""}</div>` : ""}
   ${k.rej && k.st === "open" ? `<div class="tkrej">↺ विक्रम जी: अभी पूरा नहीं माना — फिर देखिए</div>` : ""}
   ${k.st === "claim" ? `<div class="tksent">✅ आपने "हो गया" भेजा — विक्रम जी की मुहर बाकी</div>` : k.st === "done" ? `<div class="tksent">✅ पूरा</div>` : s && s.at > (k.mt || 0) - 5000 ? `<div class="tksent">${KANS[s.ans][0]} भेजा: ${KANS[s.ans][1]} · ${hm(s.at)}${s.note ? " — " + E(s.note) : ""}</div>` : ""}
   ${ro || done ? "" : s && s.ans === "gaya" && s.at > (k.mt || 0) - 5000 ? `<div class="tkb tkb2"><button class="btn ok" data-tk="done" data-id="${E(k.id)}">✅ काम पूरा हो गया</button><button class="btn gh" data-tk="nahi" data-id="${E(k.id)}">❌ नहीं हुआ</button></div>`
     : `<div class="tkb"><button class="btn ok" data-tk="done" data-id="${E(k.id)}">✅ हो गया</button><button class="btn" data-tk="gaya" data-id="${E(k.id)}">🚗 जा रहा हूँ</button><button class="btn gh" data-tk="nahi" data-id="${E(k.id)}">❌ नहीं</button></div>`}
   ${ro || done ? "" : `<div class="tkl"><button class="lnk" data-tk="note" data-id="${E(k.id)}">💬 स्थिति लिखें</button><button class="lnk ask" data-tk="ask" data-id="${E(k.id)}">❓ विक्रम जी से पूछें</button></div>`}</div>`;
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
  /* योजना-21: विक्रम जी जैसा — सबसे नया ऊपर, ग्रुप-वार (🛒 मार्केट, 📍 जालीपा…), ऊपर छाँटने की चिप्स (याद रहती है) */
  const when = k => k.sent || k.at || 0, fresh = k => now() - when(k) < 864e5;
  const G = {}; op.forEach(k => { const g = k.grp || "📋 बाकी काम"; (G[g] = G[g] || { c: k.gc || "#b45309", L: [] }).L.push(k) });
  const F = [["all", "सब", () => true], ["new", "🆕 नए", fresh], ["urg", "🚨 ज़रूरी", k => k.urgent], ["late", "⏰ लेट", kmLate], ["tm", "🔔 याद/समय वाले", k => k.tm || k.time], ["today", "📅 आज", k => k.due === kmToday()]]
    .concat(Object.keys(G).map(g => ["g:" + g, g, k => (k.grp || "📋 बाकी काम") === g]));
  let fk = LS.get("mr_kf", "all"); if (!F.some(f => f[0] === fk)) fk = "all";
  const ff = F.find(f => f[0] === fk)[2], vis = op.filter(ff).sort((a, b) => when(b) - when(a));
  const VG = {}; vis.forEach(k => { const g = k.grp || "📋 बाकी काम"; (VG[g] = VG[g] || []).push(k) });
  const gOrd = Object.keys(VG).sort((a, b) => when(VG[b][0]) - when(VG[a][0]));
  const chips = `<div class="kfc">${F.map(f => { const n = op.filter(f[2]).length; return f[0] !== "all" && !n ? "" : `<button class="${f[0] === fk ? "on" : ""}" data-kf="${E(f[0])}" ${f[0].startsWith("g:") ? `style="--gc:${E((G[f[1]] || {}).c || "#b45309")}"` : ""}>${E(f[1])} <i>${n}</i></button>` }).join("")}</div>`;
  return `<div class="h">📋 हमारी टीम के काम</div>${head}${err}${op.length ? chips : ""}
   ${gOrd.map(g => `<div class="kgh" style="--gc:${E((G[g] || {}).c || "#b45309")}"><b>${E(g)}</b><span>${VG[g].length}</span></div>${VG[g].map(k => kmCard(k)).join("")}`).join("") || (op.length ? `<div class="empty">इस छँटाई में कोई काम नहीं — "सब" दबाएँ</div>` : `<div class="empty">🎉 अभी आपके पास कोई खुला काम नहीं</div>`)}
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
document.addEventListener("click", e => { const x = e.target.closest("[data-kf]"); if (!x) return; e.stopPropagation(); LS.set("mr_kf", x.dataset.kf); kaamDraw(typeof DIN !== "undefined" ? DIN.host : null) }, true);
(() => { const st = document.createElement("style"); st.textContent = `
.kfc{display:flex;gap:6px;overflow-x:auto;padding:2px 2px 8px;margin:4px -2px 2px;scrollbar-width:none}.kfc::-webkit-scrollbar{display:none}
.kfc button{flex:none;border:0;border-radius:99px;padding:7px 12px;background:#fff;box-shadow:0 1px 3px rgba(60,30,5,.1);font:inherit;font-size:13px;font-weight:700;color:#44403c;border-left:4px solid var(--gc,transparent)}
.kfc button i{font-style:normal;font-weight:800;color:#7a1c1c;margin-left:2px}.kfc button.on{background:#2a1a10;color:#fbe7b6}.kfc button.on i{color:#f8dc93}
.kgh{display:flex;align-items:center;gap:8px;margin:14px 2px 2px;padding:6px 10px;border-radius:10px;background:color-mix(in srgb,var(--gc) 12%,#fff);border-left:5px solid var(--gc)}.kgh b{font-size:14.5px;color:#292524}.kgh span{margin-left:auto;font-weight:800;color:var(--gc)}
.tk{position:relative;background:#fff;border-radius:18px;padding:12px 14px 12px 16px;margin:10px 0;box-shadow:0 1px 2px rgba(60,30,5,.05),0 6px 18px rgba(60,30,5,.07);overflow:hidden}
.tk::before{content:"";position:absolute;left:0;top:0;bottom:0;width:5px;background:var(--gc,#b45309)}.tk.urg::before,.tk.late::before{background:#b91c1c}.tk.dn::before{background:#15803d}.tk.dn{opacity:.8}
.tkh{display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-bottom:6px}.tkst{font-size:12px;font-weight:800;border-radius:99px;padding:2px 9px;background:#fef3c7;color:#7c2d12}
.tkst.rd{background:#fee2e2;color:#991b1b}.tkst.ok{background:#dcfce7;color:#166534}.tkst.wt{background:#e0e7ff;color:#3730a3}.tkst.nw{background:#7a1c1c;color:#f8dc93}
.tkno{font-size:12px;font-weight:800;color:#7a1c1c;background:#fff7ed;border-radius:6px;padding:1px 6px;font-variant-numeric:tabular-nums}.tkby{font-size:12px;color:#6b6258;margin-left:auto;text-align:right}
.tk0{display:none}.tkb2{grid-template-columns:2fr 1fr}
.tk1 b{display:block;font-size:17px;line-height:1.35;font-weight:800;color:#1c1917;letter-spacing:-.01em}
.tkd{display:inline-block;margin-top:6px;font-size:13.5px;font-weight:700;color:#7c2d12;background:#fff7ed;border-radius:10px;padding:4px 10px}.tkd.red{color:#991b1b;background:#fee2e2}
.tk small{display:block;color:#475569;margin:3px 0}.tk .tk2{margin-top:6px}
.tkis{margin-top:8px;border-top:1px solid #f1e8dd}.tki{display:flex;align-items:center;gap:8px;padding:7px 0;border-bottom:1px solid #f1e8dd;font-size:14px;color:#292524}.tki i{font-style:normal;width:24px;text-align:center}.tki span{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis}
.tkic{flex:none;width:36px;height:36px;border-radius:12px;display:grid;place-items:center;background:#f5f0e8;text-decoration:none;font-size:17px}.tkic.wa{background:#dcfce7}
.tkb{display:grid;grid-template-columns:1.3fr 1fr 1fr;gap:7px;margin-top:10px}.tkb .btn{padding:12px 4px;font-size:14.5px;border-radius:13px}
.tkl{display:flex;gap:6px;margin-top:6px}.tkl .lnk{flex:1;border:0;background:#faf6f0;border-radius:11px;padding:8px 6px;font:inherit;font-size:13px;font-weight:600;color:#7c2d12}.tkl .lnk.ask{color:#6d28d9;background:#f5f3ff}
.tkc{display:flex;gap:6px;margin-top:6px;flex-wrap:wrap}.tkrej{background:#fee2e2;color:#991b1b;border-radius:10px;padding:6px 9px;margin-top:8px;font-weight:700;font-size:13px}
.tkx{margin:6px 0 0;font-size:13.5px;color:#44403c;line-height:1.5;background:#faf8f5;border-radius:10px;padding:7px 9px}.tkx summary{cursor:pointer}.tkx summary b{color:#b45309}.tkx div{margin-top:4px;line-height:1.5}
.tksent{background:#ecfdf5;color:#166534;border-radius:10px;padding:6px 9px;margin-top:8px;font-size:13px}
.tkg{background:#fff;border-radius:12px;margin:8px 0;padding:6px 10px}.tkg summary{display:flex;justify-content:space-between;padding:6px 0;cursor:pointer}.tkg summary span{color:#64748b}
.tkstrip{display:block;width:100%;text-align:left;border:0;border-radius:12px;padding:9px 12px;margin:0 0 8px;background:#fef3c7;color:#7c2d12;font:inherit;font-weight:700}.tkstrip.red{background:#fee2e2;color:#991b1b}`;
  document.head.appendChild(st) })();
