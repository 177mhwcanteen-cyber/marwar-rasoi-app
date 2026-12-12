/* मारवाड़ रसोई — सेटिंग (गुप्त नहीं; डेटा की सुरक्षा firestore.rules से)
   firebase.projectId खाली हो तो ऐप "डेमो मोड" में चलता है (टेस्ट इसी से चलते हैं)। 13-11-2026: विक्रम जी का प्रोजेक्ट marwar-rasoi-24d56 जुड़ा। */
window.MR_CONFIG = {
  org: "rasoi", // 🏢 संस्था — कभी न बदलें (177 = "mh177", भैरव = "bhairav")
  firebase: { apiKey: "AIzaSyBRBI02RqhoNztujaI46xajEOu7ETguE4U", authDomain: "marwar-rasoi-24d56.firebaseapp.com", projectId: "marwar-rasoi-24d56", storageBucket: "marwar-rasoi-24d56.firebasestorage.app", messagingSenderId: "590704192333", appId: "1:590704192333:web:f19b44534dd3a4dcd2a504" },
  shop: "Marwar Rasoi", place: "Amenity Centre, Jalipa",
  tables: 16,
  manager: { name: "स्वरूप सा", phone: "9166753417" },
  dirMail: "marwarrasoimr@gmail.com", // 🎩 डायरेक्टर की ईमेल (विक्रम जी, 15-11-2026) — नियम में भी यही
  ownerLoud: true,
  /* 🛒 12-12 दोपहर (विक्रम जी): 177 कैंटीन के ऑनलाइन ऑर्डर भी स्वरूप जी के इसी ऐप में — 177 ने उठा लिया या नहीं, यह 177 के pub/ot_<id> से (सिर्फ़ पढ़ना) */
  mh177: { pid: "mh177-canteen", key: "AIzaSyBhvxZD72IquK2VFda9IbtWuDd5kh4EpPY" }, // 🔔 12-12 विक्रम जी: "पूरी घंटी" — मालिक के फ़ोन पर भी ऑर्डर की पूरी घंटी (पहले सिर्फ़ बीप, 04-12)
  ownerWait: 120, // सेकंड — मैनेजर इतनी देर में स्वीकार न करे तो डायरेक्टर को घंटी (12-12 विक्रम जी: 1-1 मिनट की सीढ़ी — स्वरूप जी → 177 कैंटीन फ़ोन (1 मि) → मालिक (2 मि))
  // ⏰ ग्राहक के ऑर्डर का समय (विक्रम जी, 13-11-2026): रात 10:30 से सुबह 8:00 तक कोई ऑर्डर नहीं; बाकी समय हर कोई ऑर्डर कर सके (रसोई बंद हो तब भी — फोन पर समझा देंगे)
  orderFrom: "08:00", orderTo: "22:30", hurryFrom: "21:00", // 9 बजे के बाद: "जल्दी ऑर्डर करें"
  lunch: ["11:30", "14:30"], dinner: ["19:15", "22:30"], eveFrom: "17:00", // शाम 5 के बाद: "रसोई 7:15 पर शुरू — सबसे पहले आपका ऑर्डर"
  prep: [15, 25, 35, 45], // स्वीकार करते समय "कितने मिनट में तैयार"
  // 🏠 घर से ऑर्डर = 177 का बड़ा ऑर्डर-पेज (Restaurant · Grocery · Vegetables) — वहाँ से रसोई के ऑर्डर सीधे इसी Firebase में आते हैं (विक्रम जी, 13-11-2026)
  homeUrl: "https://177mhwcanteen-cyber.github.io/177-MH-/order/?s=rasoi",
  base: "https://177mhwcanteen-cyber.github.io/marwar-rasoi-app/"
};
