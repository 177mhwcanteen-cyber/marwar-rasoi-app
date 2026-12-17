/* मारवाड़ रसोई — 📲 फोन की तैयारी + 📱 टीम के फोन (15-11-2026)
   Android किसी ऐप को खुद इजाज़त लेने नहीं देता — पर लॉगिन के बाद यह शीट एक-एक करके सब इजाज़तें माँगती है (साथी सिर्फ़ "Allow" दबाए, एक बार)।
   फिर APK (OrderRingService.health) हर 10 मिनट dev/{uid} में हाल लिखता है — डायरेक्टर देखें किसका क्या बंद है / कब से नेट नहीं; दोबारा माँगने को फोन पर यही शीट खुलती है। */
const PERM = [["notif", "🔔", "सूचना (घंटी/रिमाइंडर)"], ["loc", "📍", "लोकेशन"], ["gps", "🛰️", "GPS चालू"], ["mic", "🎙️", "माइक (वॉकी-टॉकी)"], ["cam", "📷", "कैमरा (स्कैन)"], ["batt", "🔋", "बैटरी-बचत से छूट"], ["fsi", "📱", "लॉक-स्क्रीन पर पूरी स्क्रीन"], ["ovl", "🫧", "दूसरे ऐप के ऊपर (नया काम सामने खुले)"]];
const permNeed = r => r !== "owner" ? PERM : PERM.filter(p => p[0] !== "loc" && p[0] !== "gps" && p[0] !== "ovl");
/* योजना-22: "ऊपर दिखाना" (overlay) — APK के bubble() से पता चलता है; पुरानी APK में न हो तो ✅ मानें */
async function permAllX(P) { const S = await P.permAll(); try { S.ovl = P.bubble ? !!(await P.bubble({})).can : true } catch (e) { S.ovl = true } return S }
async function phoneSetup(auto) { const P = NAT(); if (!P || !P.permAll) return auto ? 0 : toast("इसके लिए नई APK डालें");
  let S = await permAllX(P).catch(() => null); if (!S) return; const miss = () => permNeed(ME.role).filter(p => !S[p[0]]);
  if (auto && (!miss().length || LS.get("mr_ps_day", "") === dkey())) return; LS.set("mr_ps_day", dkey());
  const b = sheet(`<h3>📲 फोन की तैयारी — एक बार</h3><p class="hint">ऐप ठीक चले इसके लिए नीचे सब ✅ होने चाहिए। "सब ठीक करें" दबाएँ और हर बार <b>Allow / अनुमति दें</b> चुनें। लोकेशन में <b>"हर समय / Allow all the time"</b> चुनें।</p><div id="psl"></div><button class="btn ok big" id="psgo">⚡ सब ठीक करें</button>`);
  const show = () => $("#psl", b).innerHTML = permNeed(ME.role).map(p => `<button class="psr ${S[p[0]] ? "ok" : ""}" data-ps="${p[0]}"><i>${p[1]}</i><span>${p[2]}</span><b>${S[p[0]] ? "✅" : "❌ ठीक करें"}</b></button>`).join("") + (miss().length ? "" : `<div class="empty">✅ फोन तैयार है — धन्यवाद!</div>`);
  const fix = async k => { try { if (["notif", "loc", "mic", "cam"].includes(k)) { S = await P.permAsk({ what: k }); if (k === "notif" && !S.notif) { toast("सेटिंग खुल रही है — \"Allow notifications / सूचना\" चालू करें"); await P.ringSettings({ what: "notif" }).catch(() => 0) } } else if (k === "ovl") { if (P.bubble) await P.bubble({ ask: true }).catch(() => 0) } else if (k === "batt") await P.ringBattery(); else if (k === "fsi") await P.ringSettings({ what: "fsi" }); else if (k === "gps") await P.ringSettings({ what: "gps" }).catch(() => toast("सेटिंग में Location चालू करें")) } catch (e) { } };
  show(); b.onclick = async e => { const t = e.target.closest("[data-ps],#psgo"); if (!t) return; if (t.dataset.ps) await fix(t.dataset.ps); else for (const p of miss()) { await fix(p[0]); if (["batt", "fsi", "gps", "ovl"].includes(p[0])) break } S = await permAllX(P).catch(() => S); show() };
  document.addEventListener("visibilitychange", async () => { if (!document.hidden && $("#psl")) { S = await permAllX(P).catch(() => S); show() } }) }
/* 📱 डायरेक्टर: टीम के फोन का हाल */
async function devSheet() { const b = sheet(`<h3>📱 टीम के फोन</h3><div id="dvl" class="empty">⏳…</div>`); let L = [];
  try { L = (await COL("dev").list()).sort((a, c) => c.ts - a.ts) } catch (e) { return $("#dvl", b).textContent = "नहीं खुला — Firebase के नए नियम (v9) Publish करें" }
  /* 11-12 (स्वरूप जी): नया पिन बना पर उस खाते से फ़ोन पर ऐप कभी नहीं खुला = dev में कुछ नहीं, सूची में दिखता ही नहीं था। अब हर चालू खाता दिखे; पुराने (बंद/नया पिन) खाते के फ़ोन फीके */
  const ST = await devStaff(), byId = {}; ST.forEach(u => byId[u.id] = u); const has = new Set(L.map(d => d.id));
  const never = ST.filter(u => !["owner", "off", "pending"].includes(u.role) && !has.has(u.id));
  const isOld = d => { const u = byId[d.id]; return !!(u && u.role === "off") };
  L = L.filter(d => !isOld(d)).concat(L.filter(isOld)); const vmax = L.map(d => d.ver || "").filter(Boolean).sort(verCmp).pop() || "";
  const ago = t => { const m = Math.round((now() - t) / 60000); return m < 60 ? m + " मिनट पहले" : m < 1440 ? Math.round(m / 60) + " घंटे पहले" : Math.round(m / 1440) + " दिन पहले" };
  $("#dvl", b).outerHTML = `<div id="dvl"><p class="hint">हर फोन (नई APK) 10 मिनट में अपना हाल भेजता है। 30 मिनट से पुराना = फोन बंद / नेट बंद / ऐप हटाया। लाल ❌ = वह इजाज़त बंद — उस साथी के फोन में ☰ और → 📲 फोन की तैयारी खुलवाएँ।</p>
  ${L.map(d => { const old = now() - d.ts > 30 * 60000, bad = permNeed(d.role).filter(p => d[p[0]] === false); return `<div class="oc ${old || bad.length ? "late" : ""}" style="--sc:${old ? "#dc2626" : bad.length ? "#b45309" : "#15803d"}"><div class="r1"><span class="w">${E(d.name || "?")} <small>${E(roleHi(d.role || ""))}</small></span><span class="t">${old ? "🔴 " : "🟢 "}${ago(d.ts)}</span></div>
    <div class="chips" style="flex-wrap:wrap;margin-top:4px">${permNeed(d.role).map(p => `<span class="${d[p[0]] === false ? "bad" : ""}">${p[1]} ${d[p[0]] === false ? "❌" : "✅"}</span>`).join("")}${d.bl >= 0 ? `<span>🔋 ${d.bl}%</span>` : ""}${d.track === false && d.role !== "owner" ? `<span class="bad">🗺️ लोकेशन नहीं जा रही</span>` : ""}${d.rk === "none" && d.role !== "owner" ? `<span class="bad">🔕 घंटी बंद</span>` : ""}${d.kun > 0 ? `<span class="${d.kul >= 2 ? "bad" : ""}">👀 ${d.kun} काम बिना देखे${d.kul >= 2 ? " · 🔔 अलार्म बज चुका" : d.kul === 1 ? " · तेज़ धुन बजी" : ""}</span>` : d.kn > 0 ? `<span>📋 ${d.kn} खुले · 👁 सब देखे</span>` : ""}<span class="${d.ver && verCmp(d.ver, vmax) >= 0 ? "" : "bad"}">📦 ${d.ver ? "APK " + E(d.ver) + (verCmp(d.ver, vmax) < 0 ? " — नई " + E(vmax) + " डालें" : "") : "पुराना APK — नया डालें"}</span></div>${d.role !== "owner" && !isOld(d) && !(d.ver && verCmp(d.ver, vmax) >= 0) ? dvAct(byId[d.id] || { id: d.id, name: d.name, phone: d.ph }, vmax) : ""}<div class="who">${isOld(d) ? "पुराना खाता (बंद / नया पिन बन चुका) · " : ""}${E(d.model || "")}</div></div>` }).join("") || (never.length ? "" : `<div class="empty">अभी किसी फोन ने हाल नहीं भेजा — नई APK डालकर लॉगिन करें</div>`)}</div>`;
  $$("#dvl .oc", b).forEach((el, i) => { if (L[i] && isOld(L[i])) el.style.opacity = ".55" });
  if (never.length) $("#dvl", b).insertAdjacentHTML("afterbegin", `<div class="h" style="margin:4px 0">📵 खाता है, पर फ़ोन पर ऐप कभी नहीं खुला (${never.length})</div>${never.map(u => `<div class="oc late dvnever" style="--sc:#dc2626"><div class="r1"><span class="w">${E(u.name || "?")} <small>${E(roleHi(u.role || ""))}</small></span><span class="t">🔴 कभी नहीं</span></div><div class="who">इस खाते से अभी तक फ़ोन पर लॉगिन नहीं हुआ — घंटी और काम इस फ़ोन पर नहीं जा रहे। नई APK डालकर नए पिन से लॉगिन करवाएँ।</div>${dvAct(u, vmax)}</div>`).join("")}`);
  /* 🔁 नया पिन — वही पुराना रास्ता (mateRepin: नया खाता, पुराना "off", कुछ मिटता नहीं); पिन ऐप कहीं नहीं रखता, इसलिए "पुराना पिन दोबारा भेजना" होता ही नहीं */
  b.addEventListener("click", e => { const t = e.target.closest("[data-dvpin]"); if (!t) return; const u = ST.find(x => x.id === t.dataset.dvpin); if (!u) return toast("यह खाता नहीं मिला");
    if (confirm(u.name + " को नया पिन दें? पुराना पिन बंद हो जाएगा, उन्हें नए पिन से दोबारा लॉगिन करना होगा।")) mateRepin(u, null).catch(() => toast("नहीं हुआ")) }) }
/* 📦 17-12 (विक्रम जी, VBE योजना-30): पुरानी APK वाले साथी के कार्ड के नीचे — 💬 नई APK + लॉगिन का संदेश WhatsApp पर (Send विक्रम जी दबाएँ), 🔁 नया पिन (WhatsApp वाली पिन-शीट) */
const dvMob = u => String((u && u.phone) || "").replace(/\D/g, "").slice(-10);
const dvMsg = (n, ph, v) => `🙏 ${n}, मारवाड़ रसोई ऐप का नया वर्ज़न${v ? " " + v : ""} आ गया है। इसे डाल लीजिए, तभी काम की घंटी और "देखा" ठीक से पहुँचेंगे।\n\n1) नया ऐप डालें: ${APK_URL}\n2) खोलकर लॉगिन — मोबाइल नंबर: ${ph}\n3) पिन: वही जो पहले भेजा था (याद न हो तो मुझे बताइए, नया भेज दूँगा)\n4) ☰ और → 📲 फोन की तैयारी → सब ✅ करें\n\n— विक्रम`;
function dvAct(u, v) { const ph = dvMob(u); if (ph.length !== 10) return `<div class="who" style="color:#b91c1c">📵 इस खाते में मोबाइल नंबर नहीं — संदेश नहीं बनेगा</div>`;
  return `<div class="dvact" style="display:flex;gap:6px;flex-wrap:wrap;margin-top:6px"><a class="btn ok sm" data-dvwa="${E(u.id || "")}" href="https://wa.me/91${ph}?text=${encodeURIComponent(dvMsg(u.name || "", ph, v))}" target="_blank" rel="noopener">💬 नई APK + लॉगिन भेजें</a>${u.id && u.role ? `<button class="btn gh sm" data-dvpin="${E(u.id)}">🔁 नया पिन भेजें</button>` : ""}</div>` }
/* खाते: असली में staff संग्रह, डेमो में LS */
async function devStaff() { try { return DB.mode === "fs" ? await fsQuery({ from: [{ collectionId: "staff" }], limit: 200 }) : LS.get("mr_demo_staff", []) } catch (e) { return [] } }
const verCmp = (a, c) => { const x = String(a || "").split(".").map(Number), y = String(c || "").split(".").map(Number); for (let i = 0; i < Math.max(x.length, y.length); i++) { const d = (x[i] || 0) - (y[i] || 0); if (d) return d } return 0 };
/* 🩺 योजना-18 चरण 2 (#23 #25 #26, विक्रम जी: "सौंपते ही उसके फ़ोन पर सायरन के साथ"): साथी/मैनेजर/वेटर के खुले ऐप में ऊपर लाल पट्टी जब तक
   (क) पुरानी APK (निजी वॉकी/पक्की धुन वाली नहीं) · (ख) सूचना बंद · (ग) बैटरी-बचत चालू · (घ) ब्राउज़र में खुला (APK नहीं) — तब तक घंटी पक्की नहीं। दबाओ = ठीक करो। */
const APK_URL = "https://github.com/177mhwcanteen-cyber/marwar-rasoi-app/releases/latest/download/marwar-rasoi.apk";
async function healthBar() { if (!ME || ME.role === "owner" || ME.role === "pending" || ME.role === "off" || DB.mode === "local") return hbSet("");
  const P = NAT(); if (!P) return hbSet("📲 यह ऐप वेब में खुला है — घंटी नहीं बजेगी। VBE मारवाड़ APK डालें", "apk");
  if (!P.voice) return hbSet("⬆️ पुरानी APK — नई डालें, वरना काम/संदेश की घंटी पूरी नहीं बजेगी", "apk");
  /* 11-12 (दिनेश जी 1.62, पिंटू भाई): voice वाली पर पुरानी APK भी पकड़ें — फ़ोन की APK का वर्ज़न बनाम GitHub की सबसे नई */
  const [mine, top] = await Promise.all([apkMine(), apkTop()]); if (mine && top && verCmp(mine, top) < 0) return hbSet(`⬆️ आपकी APK ${mine} पुरानी है — नई ${top} डालें (दबाएँ)`, "apk");
  let S = null; try { S = await P.permAll() } catch (e) { } if (!S) return hbSet("");
  const m = []; if (!S.notif) m.push("🔔 सूचना बंद"); if (!S.batt) m.push("🔋 बैटरी-बचत चालू"); if (S.fsi === false) m.push("📱 पूरी स्क्रीन बंद");
  hbSet(m.length ? "⚠ घंटी नहीं बजेगी: " + m.join(" · ") + " — दबाकर ठीक करें" : "", "fix") }
function hbSet(t, k) { let el = document.getElementById("hbar"); if (!t) { if (el) el.remove(); return }
  if (!el) { el = document.createElement("button"); el.id = "hbar"; el.style.cssText = "position:fixed;left:8px;right:8px;top:calc(env(safe-area-inset-top,0px) + 70px);z-index:16;border:0;border-radius:12px;padding:10px 12px;background:#b91c1c;color:#fff;font:inherit;font-weight:700;font-size:14px;box-shadow:0 6px 18px #b91c1c55;text-align:left"; document.body.appendChild(el) }
  el.textContent = t; el.onclick = () => k === "apk" ? (location.href = APK_URL) : phoneSetup(false) }
setInterval(() => healthBar().catch(() => 0), 60000); setTimeout(() => healthBar().catch(() => 0), 6000);
document.addEventListener("visibilitychange", () => { if (!document.hidden) setTimeout(() => healthBar().catch(() => 0), 1200) });

/* 🛡️ 11-12: Firebase में कौन-से नियम चालू हैं — डायरेक्टर के अपने खाते से पढ़कर (बाहर से v14/v15 अलग नहीं दिखते)।
   vm की अपनी पढ़ाई चले = v15 · tkh चले = v14 · नहीं तो 13 (या पहले)। 6 घंटे में एक बार; कुछ लिखता नहीं। */
const RULES_NEW = 15, RULES_URL = "https://raw.githubusercontent.com/177mhwcanteen-cyber/marwar-rasoi-app/main/firestore.rules";
async function rulesVer(force) { if (!ME || ME.role !== "owner" || DB.mode !== "fs") return 0;
  const c = LS.get("mr_rv", null); if (!force && c && now() - c.ts < 6 * 3600e3) return c.v;
  const can = async (col, w) => { try { await fsQuery(Object.assign({ from: [{ collectionId: col }], limit: 1 }, w ? { where: { fieldFilter: { field: { fieldPath: w[0] }, op: "EQUAL", value: { stringValue: w[1] } } } } : {})); return true } catch (e) { if (e.code === 403) return false; throw e } };
  let v; try { v = await can("vm", ["to", "owner"]) ? 15 : await can("tkh") ? 14 : 13 } catch (e) { return c ? c.v : 0 }
  LS.set("mr_rv", { v, ts: now() }); return v }
async function rulesSheet() { const b = sheet(`<h3>🛡️ Firebase नियम</h3><div id="rvl" class="empty">⏳ जाँच रहे हैं…</div>`);
  const v = await rulesVer(true).catch(() => 0); MORE.rv = v || MORE.rv;
  $("#rvl", b).outerHTML = `<div id="rvl">${!v ? `<div class="empty">नेट नहीं — बाद में देखें</div>` : v >= RULES_NEW ? `<div class="empty">✅ नियम v${v} चालू हैं — सब ठीक, कुछ नहीं करना।</div>` : `<p class="hint" style="color:#b91c1c;font-weight:700">अभी Firebase में v${v} (या उससे पुराने) नियम चालू हैं। नए v${RULES_NEW} के बिना 🔒 निजी वॉकी नहीं चलेगा।</p>
    <ol class="hint" style="padding-left:20px;line-height:1.7"><li>नीचे "📋 नियम कॉपी करें" दबाएँ</li><li>console.firebase.google.com → प्रोजेक्ट <b>marwar-rasoi-24d56</b> → Firestore Database → <b>Rules</b></li><li>पुराना सब हटाकर पेस्ट करें → <b>Publish</b></li><li>वापस आकर "फिर जाँचें" दबाएँ</li></ol>
    <button class="btn big" id="rvcp">📋 नियम कॉपी करें</button><button class="btn" id="rvop" style="margin-top:6px">🌐 Firebase कंसोल खोलें</button><button class="btn" id="rvre" style="margin-top:6px">🔁 फिर जाँचें</button><p class="hint">Spark मुफ़्त प्लान में ही — कुछ ख़र्च नहीं।</p>`}</div>`;
  b.onclick = async e => { if (e.target.closest("#rvre")) { LS.set("mr_rv", null); closeSheet(); return rulesSheet() }
    if (e.target.closest("#rvop")) return open("https://console.firebase.google.com/project/marwar-rasoi-24d56/firestore/rules", "_blank");
    if (e.target.closest("#rvcp")) { try { const t = await (await fetch(RULES_URL + "?t=" + now(), { cache: "no-store" })).text(); if (!/rules_version/.test(t)) throw 0; await navigator.clipboard.writeText(t); toast("✅ नियम कॉपी हो गए — कंसोल में पेस्ट करें") } catch (er) { open(RULES_URL, "_blank"); toast("नियम का पन्ना खुला — सब चुनकर कॉपी करें") } } } }

/* 📦 इस फ़ोन की APK का वर्ज़न (Capacitor App) और GitHub पर सबसे नई (12 घंटे में एक बार पूछें; नेट न हो तो पिछला) */
async function apkMine() { try { const A = window.Capacitor && Capacitor.Plugins && Capacitor.Plugins.App; return A && A.getInfo ? String((await A.getInfo()).version || "") : "" } catch (e) { return "" } }
async function apkTop() { const c = LS.get("mr_apktop", null); if (c && now() - c.ts < 12 * 3600e3) return c.v;
  try { const j = await (await fetch("https://api.github.com/repos/177mhwcanteen-cyber/marwar-rasoi-app/releases/latest", { cache: "no-store" })).json(); const v = (String(j.tag_name || "").match(/v(\d+\.\d+)/) || [])[1] || ""; if (v) LS.set("mr_apktop", { v, ts: now() }); return v || (c ? c.v : "") } catch (e) { return c ? c.v : "" } }
