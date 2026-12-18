/* 📸 18-12-2026 (विक्रम जी, 177-MH- docs/photo-links/DUET-RASOI-FOTO-KRAM-PROMPT-18-12.txt): "डिश-फोटो का क्रम" — सिर्फ़ डायरेक्टर/मालिक।
   हर डिश की सारी फोटो (पुरानी AI + Perplexity + नई मुफ़्त वाली) 177-MH- के GitHub Pages पर: order/rasoi/c/<id>/<n>.webp (1200), <n>-480.webp, <n>-240.webp,
   सूची order/rasoi/c/index.json = {dish: [{n, src, w, h, kb, why, note, lic, by, b}]} — उसका क्रम = Claude का सुझाव (⭐ सुझाया = पहली)।
   विक्रम जी का तय क्रम Firestore के एक ही doc में: hello/rasoiFoto = {j: JSON {dish: {o:[n…], h:[छिपी n], note, ok, at, by}}, at, by}
   (hello = सबके पढ़ने लायक, लिखे सिर्फ़ डायरेक्टर — नियम v13 से; नया नियम नहीं चाहिए)। 177 का ऑर्डर-पेज यही doc पढ़कर मुख्य फोटो/गैलरी का क्रम लगाता है।
   🔒 कोई फोटो कभी नहीं मिटती — "छिपाओ" = सिर्फ़ h में, "↩ वापस" से लौटे। क्रम Claude अपने मन से कभी नहीं बदलता। */
const DF_BASE = (window.MR_CONFIG || {}).rasoiFotoBase || "https://177mhwcanteen-cyber.github.io/177-MH-/order/";
const DF_SRC = { unsplash: "Unsplash", wikimedia: "Wikimedia", openverse: "Openverse", pexels: "Pexels", perplexity: "Perplexity", "purani-ai": "पुरानी", dukan: "दुकान", pixabay: "Pixabay" };
const dfSrcName = s => DF_SRC[String(s || "").split(":")[0]] || String(s || "?");
const dfUrl = (id, n, sz) => DF_BASE + "rasoi/c/" + encodeURIComponent(id) + "/" + n + (sz ? "-" + sz : "") + ".webp";
let DFD = null; /* {j: {...}, at, by} — फ़ोन में भी रखा (नेट न हो तो) */
async function dfLoadDoc() {
  try { const d = FS_ON ? await fsGet("hello", "rasoiFoto") : LS.get("mr_rasoiFoto", null); DFD = d && d.j ? JSON.parse(d.j) : {}; LS.set("mr_rasoiFoto_c", DFD); return true }
  catch (e) { DFD = LS.get("mr_rasoiFoto_c", {}); return false }
}
let DFT = null;
function dfSave(st) {
  clearTimeout(DFT); st("⏳ सहेज रहा…");
  DFT = setTimeout(async () => {
    const o = { j: JSON.stringify(DFD), at: now(), by: ME.name || "डायरेक्टर" }; LS.set("mr_rasoiFoto_c", DFD);
    try { if (FS_ON) await fsSet("hello", "rasoiFoto", o); else LS.set("mr_rasoiFoto", o); st("✅ सहेजा — ग्राहक के पेज पर यही क्रम") }
    catch (e) { st("⚠ नहीं सहेजा: " + (/PERMISSION|insufficient|403/i.test(e.message) ? "Firebase नियम (v13 या नया) Publish नहीं — ☰ → 🛡️ देखें" : /fetch|Network/i.test(e.message) ? "नेट नहीं — फिर बदलें" : e.message)) }
  }, 700);
}
/* क्रम: तय (o) पहले, फिर सूची की नई फोटो जो o में नहीं — सूची में न हो वह नहीं */
function dfOrder(id, list) {
  const ns = list.map(x => x.n), d = DFD[id] || {}, o = (d.o || []).filter(n => ns.includes(n));
  return o.concat(ns.filter(n => !o.includes(n)));
}
async function dfSheet() {
  if (!ME || ME.role !== "owner") return toast("यह सिर्फ़ डायरेक्टर के लिए है");
  const b = sheet(`<h3>📸 डिश-फोटो का क्रम</h3><div id="dfc" class="empty">⏳ फोटो की सूची आ रही…</div>`);
  const [ix, rj, best] = await Promise.all([DF_BASE + "rasoi/c/index.json", DF_BASE + "rasoi.json", DF_BASE + "rasoi-best.json"].map(u => fetch(u, { cache: "no-cache" }).then(r => r.ok ? r.json() : null).catch(() => null)));
  const fsOk = await dfLoadDoc();
  if (!ix) return $("#dfc", b).textContent = "⚠ फोटो की सूची नहीं आई — नेट देखकर फिर खोलें";
  const IT = ((rj || {}).items || []).filter(i => ix[i.id] && ix[i.id].length), CATS = (rj || {}).cats || [];
  const BS = [...((best || {}).nonveg || []), ...((best || {}).veg || [])], BEST = ["rs-chicken-biryani", "rs-kadai-chicken", "rs-butter-chicken", "rs-tandoori-chicken-plate", "rs-tandoori-chicken-half", "rs-tandoori-chicken-full", "rs-paneer-butter-masala", "rs-shahi-paneer", "rs-kadai-paneer", "rs-dal-tadka", "rs-mushroom-masala", "rs-butter-naan", "rs-plain-tandoori-roti", ...BS];
  const isB = id => BEST.includes(id), bRank = id => BEST.indexOf(id);
  const catName = c => ((CATS.find(x => x.id === c) || {}).n) || c;
  const ordered = [...IT.filter(i => isB(i.id)).sort((a, x) => bRank(a.id) - bRank(x.id)), ...IT.filter(i => !isB(i.id))];
  let F = "all", SEL = {}, ST = "";
  const st = t => { ST = t; const e = $("#dfst", b); if (e) e.textContent = t };
  const card = i => {
    const L = ix[i.id], O = dfOrder(i.id, L), d = DFD[i.id] || {}, H = d.h || [], vis = O.filter(n => !H.includes(n)), main = vis[0], sel = SEL[i.id] || main || O[0], ph = L.find(x => x.n === sel) || {};
    const pos = O.indexOf(sel) + 1, hid = H.includes(sel), m1 = sel === main;
    return `<div class="dfk" data-dish="${E(i.id)}"><div class="dfh"><b>${isB(i.id) ? "🔥 " : ""}${E(i.hi || i.n)}</b><span>${E(i.n)}</span>${d.ok ? `<em class="dfok">✔ तय</em>` : `<em>⭐ सुझाया</em>`}${d.note ? `<em class="dfn">✏️ सुधार</em>` : ""}</div>
      <button class="dfbig" data-zoom="${sel}"><img src="${dfUrl(i.id, sel, 480)}" alt="" loading="lazy" decoding="async"><span class="dfl">${m1 ? "⭐ नंबर 1 — मुख्य" : hid ? "🙈 छिपी" : "नंबर " + pos} · ${E(dfSrcName(ph.src))}</span></button>
      <div class="dfs">${O.map((n, k) => { const x = L.find(y => y.n === n) || {}; return `<button data-pick="${n}" class="${n === sel ? "on" : ""} ${H.includes(n) ? "hid" : ""}"><img src="${dfUrl(i.id, n, 240)}" alt="" loading="lazy" decoding="async"><i>${n === main ? "⭐" : H.includes(n) ? "🙈" : k + 1}</i><s>${E(dfSrcName(x.src))}</s></button>` }).join("")}</div>
      <div class="dfa"><button data-do="main" ${m1 || hid ? "disabled" : ""}>⭐ मुख्य बनाओ</button><button data-do="up" ${pos <= 1 ? "disabled" : ""}>⬅ ऊपर</button><button data-do="down" ${pos >= O.length ? "disabled" : ""}>➡ नीचे</button>
      <button data-do="hide">${hid ? "↩ वापस" : "🙈 छिपाओ"}</button><button data-do="note">✏️ क्या सुधार</button>${d.ok ? "" : `<button data-do="ok">✔ यही ठीक</button>`}</div>${d.note ? `<div class="dfnote">✏️ ${E(d.note)}</div>` : ""}</div>`;
  };
  const draw = () => {
    const tay = IT.filter(i => (DFD[i.id] || {}).ok).length, nts = IT.filter(i => (DFD[i.id] || {}).note).length;
    const show = ordered.filter(i => F === "all" || (F === "baki" ? !(DFD[i.id] || {}).ok : (DFD[i.id] || {}).note));
    let last = "", out = "";
    show.forEach(i => { const g = isB(i.id) ? "🔥 बेस्टसेलर" : catName(i.c); if (g !== last) { out += `<div class="h">${E(g)}</div>`; last = g } out += card(i) });
    $("#dfc", b).outerHTML = `<div id="dfc"><div class="dfsum"><b>${IT.length}</b> डिश · <b>${tay}</b> तय · <b>${IT.length - tay}</b> बाकी${nts ? ` · ✏️ ${nts}` : ""}</div>
      <div class="seg"><button data-f="all" class="${F === "all" ? "on" : ""}">सब</button><button data-f="baki" class="${F === "baki" ? "on" : ""}">सिर्फ़ बाकी</button><button data-f="sudhar" class="${F === "sudhar" ? "on" : ""}">सुधार चाहिए</button></div>
      <button class="btn gh sm" data-do="claude" style="width:100%;margin:6px 0">📋 Claude के लिए (सारे सुधार-नोट कॉपी)</button><div class="hint" id="dfst">${E(ST || (fsOk ? "फोटो दबाएँ = बड़ी · नीचे की छोटी फोटो चुनें, फिर बटन" : "⚠ Firebase से क्रम नहीं आया — फ़ोन में रखा दिख रहा"))}</div>
      ${out || `<div class="empty">इस छाँट में कोई डिश नहीं</div>`}</div>`;
  };
  const touch = (id, f) => { const d = DFD[id] = Object.assign({}, DFD[id]); f(d); d.at = now(); d.by = ME.name || "डायरेक्टर"; draw(); dfSave(st) };
  draw();
  b.onclick = async e => {
    const fb = e.target.closest("[data-f]"); if (fb) { F = fb.dataset.f; return draw() }
    const k = e.target.closest("[data-dish]"), id = k && k.dataset.dish, L = id && ix[id];
    const z = e.target.closest("[data-zoom]"); if (z && id) return dfZoom(id, +z.dataset.zoom, L);
    const p = e.target.closest("[data-pick]"); if (p && id) { SEL[id] = +p.dataset.pick; return draw() }
    const a = e.target.closest("[data-do]"); if (!a) return; const act = a.dataset.do;
    if (act === "claude") return dfCopy(IT);
    if (!id) return; const O = dfOrder(id, L), d0 = DFD[id] || {}, vis = O.filter(n => !(d0.h || []).includes(n)), sel = SEL[id] || vis[0] || O[0], i = O.indexOf(sel);
    if (act === "main") touch(id, d => { d.o = [sel, ...O.filter(n => n !== sel)]; d.h = (d.h || []).filter(n => n !== sel); d.ok = 1 });
    else if (act === "up" && i > 0) touch(id, d => { const o = O.slice();[o[i - 1], o[i]] = [o[i], o[i - 1]]; d.o = o });
    else if (act === "down" && i < O.length - 1) touch(id, d => { const o = O.slice();[o[i + 1], o[i]] = [o[i], o[i + 1]]; d.o = o });
    else if (act === "hide") touch(id, d => { const h = d.h || []; d.o = O; d.h = h.includes(sel) ? h.filter(n => n !== sel) : vis.length > 1 || !vis.includes(sel) ? [...h, sel] : h; if (h.length === d.h.length) toast("आख़िरी दिखने वाली फोटो नहीं छिपती — पहले दूसरी वापस लाएँ") });
    else if (act === "ok") touch(id, d => { d.o = O; d.ok = 1 });
    else if (act === "note") { const t = prompt("✏️ इस डिश की फोटो में क्या सुधार चाहिए? (जैसे: यह जली है, बटर चिकन और लाल चाहिए)", d0.note || ""); if (t !== null) touch(id, d => { d.note = t.trim().slice(0, 300); if (!d.note) delete d.note }) }
  };
}
function dfZoom(id, n, L) {
  const x = (L || []).find(y => y.n === n) || {}, z = document.createElement("div");
  z.className = "dfz"; z.innerHTML = `<img src="${dfUrl(id, n)}" alt=""><p>${E(dfSrcName(x.src))}${x.by ? " · " + E(x.by) : ""}${x.lic ? " · " + E(x.lic) : ""} · ${x.w || ""}×${x.h || ""}</p><button>✕ बंद</button>`;
  z.onclick = () => z.remove(); document.body.appendChild(z);
}
function dfCopy(IT) {
  const L = IT.filter(i => (DFD[i.id] || {}).note).map(i => `- ${i.n} (${i.id}): ${DFD[i.id].note}`);
  const t = `मारवाड़ रसोई — डिश-फोटो सुधार (${new Date().toLocaleDateString("en-IN")}, विक्रम जी)\nइन डिश की नई फोटो ढूँढकर order/rasoi/c में जोड़ो (मुफ़्त लाइसेंस, रेस्टोरेंट जैसी); क्रम मैं ऐप से तय करूँगा:\n` + (L.length ? L.join("\n") : "(अभी कोई सुधार-नोट नहीं)");
  const ok = () => toast(L.length ? `📋 ${L.length} नोट कॉपी — Claude Duet को भेज दें` : "कोई सुधार-नोट नहीं — पहले ✏️ से लिखें");
  if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(t).then(ok, () => dfCopyBox(t)); else dfCopyBox(t);
}
function dfCopyBox(t) { const b = sheet(`<h3>📋 Claude के लिए</h3><textarea class="in" rows="10" id="dfct" readonly>${E(t)}</textarea><p class="hint">पूरा चुनकर कॉपी करें, फिर Claude Duet को भेजें।</p>`); const a = $("#dfct", b); a.focus(); a.select() }
