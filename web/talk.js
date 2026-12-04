/* मारवाड़ रसोई — 🔒 निजी वॉकी-टॉकी (योजना-18, 04-12-2026, विक्रम जी):
   "जिस व्यक्ति को भेजी गई है उसी को दिखे · थोड़ी देर में अपने-आप मिट जाए (टाइमर दिखे) · न सेव, न फ़ॉरवर्ड · हिंदी में लिखा भी दिखे ·
    बिना देखे संदेश नज़र आता रहे · हर बार एक-एक व्यक्ति चुनें, संदेश फिर से पक्का करें · 'सबको' तभी जब खुद चुनें और पक्का करें · सबके फ़ोन में अपने-आप न बजे"
   संग्रह vm/{id} (हर पाने वाले का अलग दस्तावेज़): {fr: भेजने वाले का uid, frN, to: पाने वाले का uid | "owner", toN, ts, a: आवाज़ base64 (वैकल्पिक), mt, d सेकंड, tx: हिंदी में लिखा, op: खोलने का समय (0 = अभी नहीं देखा)}
   नियम v15: पढ़े सिर्फ़ भेजने वाला या पाने वाला; पाने वाला सिर्फ़ op बदले; दोनों मिटा सकें। खुलने के VM_EXP सेकंड बाद दोनों तरफ़ से मिटता है; न खुले तो 24 घंटे बाद।
   पुराना talk/ (सबको दिखता था, सबके फ़ोन में अपने-आप बजता था) बंद। APK: नया संदेश = सिर्फ़ सूचना + धुन ("🔒 खोलकर सुनें") — अपने-आप नहीं बजता। */
const VM_EXP = 120, VM_KEEP = 864e5;
const TKR = () => Object.assign({}, ROLES, { saathi: "साथी" });
const TK = { to: [], ppl: [], rec: null, ch: [], t0: 0, inb: [], out: [], au: null, tmr: null, draft: null };
const b64 = blob => new Promise(r => { const f = new FileReader(); f.onload = () => r(String(f.result).split(",")[1] || ""); f.readAsDataURL(blob) });
const vmMe = () => ME && ME.role === "owner" ? "owner" : (ME && ME.uid) || "";
const vmLeft = m => m.op ? Math.max(0, Math.ceil(VM_EXP - (now() - m.op) / 1000)) : -1;
const vmGone = m => (m.op && vmLeft(m) <= 0) || now() - (m.ts || 0) > VM_KEEP;
/* 📇 किसे भेज सकते हैं: डायरेक्टर = staff सूची (और वही conf/team में लिख देता है); बाकी = विक्रम जी + conf/team */
async function vmPeople() {
  let P = [];
  if (ME.role === "owner" && FS_ON) {
    try { P = (await fsQuery({ from: [{ collectionId: "staff" }], limit: 150 })).filter(u => u.id !== ME.uid && TKR()[u.role] && u.role !== "owner").map(u => ({ id: u.id, n: u.name || u.phone || "?", r: u.role }));
      fsSet("conf", "team", { list: JSON.stringify(P), at: now() }).catch(() => 0) } catch (e) { }
  } else {
    P = [{ id: "owner", n: "विक्रम जी", r: "owner" }];
    try { const c = FS_ON ? await fsGet("conf", "team") : (await COL("conf").list()).find(x => x.id === "team"); JSON.parse((c && c.list) || "[]").forEach(u => { if (u.id !== ME.uid) P.push(u) }) } catch (e) { }
  }
  return P
}
/* 📥📤 अपने संदेश: पाए (to = मैं) + भेजे (fr = मैं) — दूसरों के कभी नहीं */
async function vmLoad() {
  const me = vmMe(); let I = [], O = [];
  if (FS_ON) {
    const q = (f, v) => fsQuery({ from: [{ collectionId: "vm" }], where: { fieldFilter: { field: { fieldPath: f }, op: "EQUAL", value: { stringValue: v } } }, limit: 60 }).catch(() => []);
    [I, O] = await Promise.all([q("to", me), q("fr", ME.uid || me)]);
  } else { const L = await COL("vm").list(); I = L.filter(m => m.to === me && !m.del); O = L.filter(m => m.fr === (ME.uid || me) && !m.del) }
  /* समय पूरा = मिटाओ (दोनों तरफ़) */
  [...I, ...O].filter(vmGone).forEach(m => vmDel(m.id));
  TK.inb = I.filter(m => !vmGone(m)).sort((a, b) => b.ts - a.ts); TK.out = O.filter(m => !vmGone(m)).sort((a, b) => b.ts - a.ts);
  return TK.inb
}
const vmDel = id => FS_ON ? fs("DELETE", "/vm/" + id).catch(() => 0) : COL("vm").set(id, { del: 1, a: "", tx: "" });
const vmUnread = () => TK.inb.filter(m => !m.op).length;
/* खोलना: टाइमर उसी पल से शुरू; दोबारा खोलने पर भी उतना ही बचा समय */
async function vmOpen(id) {
  const m = TK.inb.find(x => x.id === id); if (!m) return;
  if (!m.op) { m.op = now(); FS_ON ? fs("PATCH", `/vm/${id}?updateMask.fieldPaths=op`, { fields: encF({ op: m.op }) }).catch(() => 0) : COL("vm").set(id, { op: m.op }) }
  vmSecure(true); vmBadge();
  const b = sheet(`<h3>🔒 ${E(m.frN || "")} का निजी संदेश</h3><div class="vmt" id="vmt">⏱ ${vmLeft(m)} सेकंड में यह संदेश मिट जाएगा</div>
   ${m.tx ? `<div class="vmtx">${E(m.tx)}</div>` : `<p class="hint">लिखा हुआ नहीं — सुनें</p>`}
   ${m.a ? `<button class="btn big" id="vmp">▶ सुनें${m.d ? " (" + m.d + " से.)" : ""}</button>` : ""}
   <p class="hint">यह संदेश सिर्फ़ आपके लिए है — न सेव होगा, न आगे भेजा जा सकता है।</p>
   <button class="btn gh" id="vmr">🎙️ ${E(String(m.frN || "").split(" ")[0])} को जवाब दें</button>`);
  const p = $("#vmp", b); if (p) p.onclick = () => vmPlay(m);
  $("#vmr", b).onclick = () => { clearInterval(TK.tmr); vmSecure(false); TK.to = [m.frN === "विक्रम जी" && ME.role !== "owner" ? "owner" : m.fr]; talkSheet(true) };
  clearInterval(TK.tmr); TK.tmr = setInterval(() => { const l = vmLeft(m), el = $("#vmt");
    if (l <= 0) { clearInterval(TK.tmr); vmStop(); vmDel(m.id); TK.inb = TK.inb.filter(x => x.id !== m.id); if (el) { closeSheet(); toast("🔒 संदेश मिट गया") } vmSecure(false); return }
    if (el) el.textContent = "⏱ " + l + " सेकंड में यह संदेश मिट जाएगा"; else { clearInterval(TK.tmr); vmSecure(false) } }, 1000);
  if (m.a) vmPlay(m)
}
/* बजाना: APK में अपने प्लेयर से (हर तरह की आवाज़ — AMR भी), वरना ब्राउज़र; कहीं डाउनलोड/फ़ाइल नहीं */
function vmPlay(m) { const P = NAT(); if (P && P.vplay) return P.vplay({ a: m.a, mt: m.mt || "" }).catch(() => toast("बज नहीं पाया"));
  try { (TK.au = TK.au || new Audio()).src = "data:" + (m.mt || "audio/webm") + ";base64," + m.a; TK.au.play().catch(() => toast("बज नहीं पाया")) } catch (e) { } }
function vmStop() { const P = NAT(); try { P && P.vstop && P.vstop() } catch (e) { } try { TK.au && TK.au.pause() } catch (e) { } }
/* 📵 स्क्रीनशॉट/रिकॉर्डिंग बंद (APK: FLAG_SECURE) — संदेश खुला रहे तब तक */
function vmSecure(on) { const P = NAT(); try { P && P.secure && P.secure({ on }).catch(() => 0) } catch (e) { } }

/* 🎙️ बोलना: APK में Google का बोलकर-लिखना (हिंदी लिखा + आवाज़ दोनों); न हो तो दबाए रखकर सिर्फ़ आवाज़ */
async function vmSpeak() { const P = NAT();
  if (P && P.voice) { try { const r = await P.voice({ lang: "hi-IN" }); if (r && (r.text || r.a)) return vmDraft({ tx: r.text || "", a: r.a || "", mt: r.mt || "", d: r.d || 0 }); return toast("कुछ सुनाई नहीं दिया — फिर बोलें") } catch (e) { toast("बोलकर-लिखना नहीं खुला — नीचे का बटन दबाए रखकर बोलें") } }
  else toast("नीचे का 🎙️ बटन दबाए रखकर बोलें") }
async function tkStart(btn) { if (TK.rec) return;
  if (!navigator.mediaDevices || !window.MediaRecorder) return toast("इस फोन में आवाज़ रिकॉर्ड नहीं होती");
  let st; try { st = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } }) } catch (e) { return toast("🎙️ माइक की इजाज़त दें") }
  const mt = ["audio/webm;codecs=opus", "audio/ogg;codecs=opus", "audio/webm", "audio/mp4"].find(x => MediaRecorder.isTypeSupported && MediaRecorder.isTypeSupported(x)) || "";
  TK.ch = []; TK.rec = new MediaRecorder(st, Object.assign({ audioBitsPerSecond: 24000 }, mt ? { mimeType: mt } : {})); TK.t0 = now();
  TK.rec.ondataavailable = e => e.data.size && TK.ch.push(e.data);
  TK.rec.onstop = async () => { st.getTracks().forEach(t => t.stop()); const d = (now() - TK.t0) / 1000, mime = TK.rec.mimeType || mt || "audio/webm"; TK.rec = null; btn && btn.classList.remove("on");
    if (d < 0.7) return toast("बटन दबाए रखकर बोलें"); vmDraft({ a: await b64(new Blob(TK.ch, { type: mime })), mt: mime.split(";")[0], d: Math.round(d * 10) / 10, tx: ($("#vmw") || {}).value || "" }) };
  TK.rec.start(); btn && btn.classList.add("on"); navigator.vibrate && navigator.vibrate(40); setTimeout(() => TK.rec && TK.rec.state === "recording" && TK.rec.stop(), 30000) }
const tkStop = () => { if (TK.rec && TK.rec.state === "recording") TK.rec.stop() };

/* ✅ पक्का करना: किसको (नाम साफ़), क्या (लिखा + ▶ सुनें) — तभी जाएगा। "सबको" पर अलग से दूसरी हाँ। */
function vmDraft(x) {
  const to = TK.ppl.filter(p => TK.to.includes(p.id)); if (!to.length) { TK.draft = x; return toast("👤 पहले चुनें किसे भेजना है") }
  TK.draft = x; const all = to.length > 1 && to.length === TK.ppl.length;
  const b = sheet(`<h3>✅ भेजने से पहले पक्का करें</h3>
   <div class="vmto">${all ? "👥 <b>सबको</b> (" + to.length + " लोग): " : "👤 सिर्फ़: "}${to.map(p => `<b>${E(p.n)}</b>`).join(", ")}</div>
   <label class="hint">📝 हिंदी में लिखा (बदल सकते हैं)</label><textarea class="in" id="vmtx" rows="3" maxlength="400" placeholder="कीबोर्ड का 🎤 दबाकर भी लिख सकते हैं">${E(x.tx || "")}</textarea>
   ${x.a ? `<button class="btn gh" id="vmpp">▶ अपनी आवाज़ सुनें (${x.d || "?"} से.)</button>` : ""}
   ${all ? `<label class="vmall"><input type="checkbox" id="vmok"> हाँ, यह संदेश <b>सबको (${to.length})</b> भेजना है</label>` : ""}
   <p class="hint">🔒 सिर्फ़ इन्हीं को दिखेगा · खोलने के ${VM_EXP / 60} मिनट बाद अपने-आप मिट जाएगा · आपके फ़ोन से भी।</p>
   <div class="vmbt"><button class="btn gh" id="vmx">✕ रद्द</button><button class="btn big" id="vmgo">📤 भेजें</button></div>`);
  const pp = $("#vmpp", b); if (pp) pp.onclick = () => vmPlay(x);
  $("#vmx", b).onclick = () => { TK.draft = null; closeSheet() };
  $("#vmgo", b).onclick = async () => { x.tx = $("#vmtx", b).value.trim(); if (!x.tx && !x.a) return toast("कुछ लिखें या बोलें");
    if (all && !$("#vmok", b).checked) return toast("सबको भेजना है तो ऊपर ✓ लगाएँ");
    const bt = $("#vmgo", b); bt.disabled = true; bt.textContent = "⏳ भेज रहे…"; let k = 0;
    for (const p of to) { try { await COL("vm").add({ fr: ME.uid || vmMe(), frN: ME.role === "owner" ? "विक्रम जी" : ME.name, to: p.id, toN: p.n, a: x.a || "", mt: x.mt || "", d: x.d || 0, tx: x.tx.slice(0, 400), op: 0 }); k++ } catch (e) { } }
    if (k && FS_ON && typeof kBump === "function") kBump(to.map(p => p.id).filter(id => id !== "owner"));
    TK.draft = null; closeSheet(); toast(k ? "🔒 " + (k === 1 ? to[0].n + " को" : k + " लोगों को") + " भेजा ✔" : "नहीं गया — नेट देखें") }
}
const vmRow = (m, out) => { const l = vmLeft(m);
  return `<button class="tkr ${m.op || out ? "" : "nw"}" data-vm="${out ? "" : m.id}"><i>${out ? "📤" : m.op ? "🔓" : "🔒"}</i><span><b>${E(out ? "→ " + m.toN : m.frN || "")}</b> <small>${hm(m.ts)}${m.d ? " · " + m.d + " से." : ""}${out ? (m.op ? ` · <b style="color:#15803d">👁 देखा ${hm(m.op)}</b> · ⏱ ${Math.max(l, 0)} से.` : " · ⏳ अभी नहीं देखा") : m.op ? " · ⏱ " + l + " से. बाकी" : " · <b style=\"color:#dc2626\">नया — दबाकर खोलें</b>"}</small>${!out && m.op && m.tx ? `<small class="vmpv">${E(m.tx.slice(0, 60))}…</small>` : ""}</span></button>` };
async function talkSheet(keep) {
  if (!keep) TK.to = [];
  const b = sheet(`<h3>🔒 निजी वॉकी-टॉकी</h3><div class="h" style="margin-top:0">📥 आपके लिए</div><div id="vmi"><div class="empty">⏳…</div></div>
   <div class="h">1️⃣ किसे भेजना है? <small style="font-weight:400">(एक-एक नाम दबाएँ)</small></div><div class="chips" id="tkto"><span class="hint">⏳…</span></div>
   <div class="h">2️⃣ बोलें</div><button class="btn big" id="vms">🎤 बोलें — हिंदी में लिखा भी जाएगा</button>
   <div class="vmor">या बटन <b>दबाए रखकर</b> सिर्फ़ आवाज़:</div><button class="tkbig" id="tkb">🎙️<small>दबाए रखकर बोलें</small></button>
   <textarea class="in" id="vmw" rows="2" maxlength="400" placeholder="✍️ या यहाँ लिखकर भेजें"></textarea><button class="btn gh" id="vmws">✍️ लिखा हुआ भेजें</button>
   <div class="h">📤 आपने भेजे <small style="font-weight:400">(सामने वाले के खोलने के ${VM_EXP / 60} मिनट बाद मिटेंगे)</small></div><div id="tkl"><div class="empty">⏳…</div></div>`), btn = $("#tkb", b);
  const st = e => { e.preventDefault(); if (!TK.to.length) return toast("👤 पहले नाम चुनें"); tkStart(btn) }, sp = e => { e.preventDefault(); tkStop() };
  btn.addEventListener("pointerdown", st); ["pointerup", "pointerleave", "pointercancel"].forEach(k => btn.addEventListener(k, sp)); btn.oncontextmenu = e => e.preventDefault();
  $("#vms", b).onclick = () => TK.to.length ? vmSpeak() : toast("👤 पहले नाम चुनें");
  $("#vmws", b).onclick = () => { const t = $("#vmw", b).value.trim(); if (t.length < 2) return toast("कुछ लिखें"); if (!TK.to.length) return toast("👤 पहले नाम चुनें"); vmDraft({ tx: t }) };
  b.onclick = e => { const o = e.target.closest("[data-to]"); if (o) { const v = o.dataset.to;
      if (v === "*") TK.to = TK.to.length === TK.ppl.length ? [] : TK.ppl.map(p => p.id); else TK.to = TK.to.includes(v) ? TK.to.filter(x => x !== v) : TK.to.concat([v]);
      return $$("#tkto [data-to]", b).forEach(x => x.classList.toggle("on", x.dataset.to === "*" ? TK.to.length === TK.ppl.length && TK.ppl.length > 1 : TK.to.includes(x.dataset.to))) }
    const t = e.target.closest("[data-vm]"); if (t && t.dataset.vm) vmOpen(t.dataset.vm) };
  TK.ppl = await vmPeople();
  $("#tkto", b).innerHTML = TK.ppl.map(p => `<button data-to="${E(p.id)}" class="${TK.to.includes(p.id) ? "on" : ""}">👤 ${E(p.n)}${p.r && p.r !== "owner" ? ` <small>${E(roleHi(p.r))}</small>` : ""}</button>`).join("")
    + (TK.ppl.length > 1 ? `<button data-to="*">👥 सबको (${TK.ppl.length})</button>` : "") || `<span class="hint">सूची नहीं मिली — नेट देखें</span>`;
  await vmLoad(); vmDrawLists()
}
function vmDrawLists() { const i = $("#vmi"), o = $("#tkl");
  if (i) i.innerHTML = TK.inb.map(m => vmRow(m)).join("") || `<div class="empty">कोई नया संदेश नहीं</div>`;
  if (o) o.innerHTML = TK.out.map(m => vmRow(m, true)).join("") || `<div class="empty">अभी कुछ नहीं भेजा</div>` }
/* ऐप खुला हो: हर 20 से. नए निजी संदेश देखो — बजाओ नहीं, सिर्फ़ टिक + पट्टी (APK अपनी सूचना देता है); समय पूरा = मिटाओ */
async function vmPoll() { if (!ME || !TKR()[ME.role] || document.hidden || (DB.mode === "local" && !LS.get("mr_remdemo", 0))) return;
  const before = new Set(TK.inb.map(m => m.id)); await vmLoad().catch(() => 0); vmDrawLists(); vmBadge();
  const nw = TK.inb.filter(m => !m.op && !before.has(m.id)); if (nw.length) { if (typeof tick === "function") tick(); toast("🔒 " + nw[0].frN + " का निजी संदेश — 🎙️ में खोलें") } }
setInterval(vmPoll, 20000); setTimeout(vmPoll, 5000); document.addEventListener("visibilitychange", () => { if (!document.hidden) setTimeout(vmPoll, 800) });
/* बिना देखे संदेश ऊपर लाल पट्टी में दिखते रहें */
function vmBadge() { let el = $("#vmbar"); const n = vmUnread();
  if (!n) { if (el) el.remove(); return }
  if (!el) { el = document.createElement("button"); el.id = "vmbar"; el.onclick = () => talkSheet(); document.body.appendChild(el) }
  el.textContent = "🔒 " + n + " निजी संदेश बिना देखे — दबाकर खोलें" }
(() => { const st = document.createElement("style"); st.textContent = `
.tkr.nw{background:#fee2e2}.vmt{background:#111827;color:#fbbf24;border-radius:10px;padding:8px 10px;font-weight:700;text-align:center;margin:6px 0}
.vmtx{background:#fff;border:2px solid #e5e7eb;border-radius:12px;padding:12px;font-size:17px;line-height:1.5;margin:8px 0;user-select:none;-webkit-user-select:none}
.vmpv{display:block;color:#475569}.vmto{background:#ecfeff;border-radius:10px;padding:8px 10px;margin:6px 0 10px}.vmall{display:flex;gap:8px;align-items:center;background:#fef3c7;border-radius:10px;padding:8px;margin:8px 0}
.vmbt{display:grid;grid-template-columns:1fr 2fr;gap:8px;margin-top:8px}.vmor{font-size:12.5px;color:#64748b;margin:8px 0 2px;text-align:center}
#vmbar{position:fixed;left:10px;right:10px;bottom:84px;z-index:15;border:0;border-radius:14px;padding:11px 12px;background:#dc2626;color:#fff;font:inherit;font-weight:700;box-shadow:0 6px 20px #dc262666;animation:vmb 2s ease-in-out infinite}
@keyframes vmb{0%,100%{transform:scale(1)}50%{transform:scale(1.02)}}`; document.head.appendChild(st) })();
