package in.marwar.rasoi;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

/**
 * 🔔 मारवाड़ रसोई — ऑर्डर की घंटी (Blinkit के राइडर जैसी)।
 * ऐप बंद हो, स्क्रीन बंद हो, तब भी: हर 20 सेकंड Firestore से "orders where status == new" पूछती है (लॉगिन वाले की चाबी से),
 * नया ऑर्डर मिले तो अलार्म की आवाज़ (पूरी आवाज़, लूप) + कंपन + लॉक-स्क्रीन पर पूरी स्क्रीन की सूचना।
 * घंटी तब तक (60 सेकंड बजे, 45 सेकंड रुके, फिर बजे) जब तक कोई साथी ऑर्डर स्वीकार न करे या "🔕 चुप" न दबाए।
 * चाबी (refresh token) सिर्फ़ ऐप की अपनी निजी जगह (SharedPreferences) में।
 */
public class OrderRingService extends Service {
    static final String PREF = "se_ring";
    static final String CH_WATCH = "se_ring_watch";
    static final String CH_ALARM = "se_order_alarm_v1";
    static final int NID_WATCH = 4611;
    static final int NID_ALARM = 4612;
    static final String A_SILENCE = "in.marwar.rasoi.RING_SILENCE";
    static final String A_TEST = "in.marwar.rasoi.RING_TEST";
    static final String A_RDONE = "in.marwar.rasoi.REM_DONE";
    static final String A_RSNZ = "in.marwar.rasoi.REM_SNOOZE";
    static final String A_MACK = "in.marwar.rasoi.MSG_ACK"; // 🚨 योजना-9: सायरन वाला संदेश "देख लिया"
    static final String A_KACK = "in.marwar.rasoi.KAAM_ACK"; // ⏫ योजना-16: न देखे काम — "👁 देख लिया"
    static final String A_DOG = "in.marwar.rasoi.WATCHDOG";  // 🐕 योजना-16: पहरेदार — सेवा मर गई हो तो फिर चालू
    static final int NID_KESC = 4640, NID_OWNK = 4641;
    static final String CH_REM = "mr_remind_v1";
    static final int NID_REM = 4620;

    static volatile boolean running = false;
    static volatile boolean ringing = false;
    static volatile long lastOk = 0;
    static volatile String lastErr = "";
    static volatile int pending = 0;
    static volatile long checks = 0;
    static volatile boolean opened = false; // सूचना से ऐप खुला — JS ऑर्डर दिखाए

    private HandlerThread th;
    private Handler h;
    private PowerManager.WakeLock wl;
    private MediaPlayer mp;
    private Vibrator vib;
    private int oldVol = -1;
    private long ringStart = 0, ringEnd = 0;
    private final Set<String> silenced = new HashSet<>();
    private List<String[]> cur = new ArrayList<>();
    // ⏰ रिमाइंडर (15-11-2026, विक्रम जी): conf/remind से — किसके लिए (पद), किस समय, कौन-सी घंटी, "रसोई पर हो तभी"
    private JSONArray rList = null;
    private double rLat = 0, rLng = 0;
    private long rFetch = 0;
    private MediaPlayer rmp;
    private String testTone = null;
    private final Map<String, Long> rOpen = new HashMap<>(); // बजे पर जवाब नहीं — 15 मिनट बाद "छूटा"
    private final Map<String, String[]> rInfo = new HashMap<>();

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREF, Context.MODE_PRIVATE); }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        th = new HandlerThread("se-ring");
        th.start();
        h = new Handler(th.getLooper());
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rasoi:orderRing");
            wl.setReferenceCounted(false);
            wl.acquire();
        } catch (Exception ignore) { }
        try { vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE); } catch (Exception ignore) { }
        try {
            String s = prefs(this).getString("sil", "");
            for (String x : s.split(",")) if (x.length() > 0) silenced.add(x);
        } catch (Exception ignore) { }
    }

    private void channels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        try { // 🔔 छोटी "टिक" (iPhone जैसी) — नया काम/संदेश/विज़िट; ऊपर से उतरने वाली सूचना
            NotificationChannel tc = new NotificationChannel(CH_TICK, "टीम: नया काम / संदेश (टिक)", NotificationManager.IMPORTANCE_HIGH);
            tc.setSound(Uri.parse("android.resource://" + getPackageName() + "/raw/tick"), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            tc.enableVibration(true); tc.setVibrationPattern(new long[]{0, 40, 60, 40}); tc.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(tc);
        } catch (Exception ignore) { }
        try { // 🎵 v2: चैनल चुप — धुन हम खुद (साथी की चुनी) "धीमा करो" फ़ोकस से बजाते हैं; चमक (LED) + कंपन
            NotificationChannel t2 = new NotificationChannel(CH_TICK2, "टीम: नया काम / याद", NotificationManager.IMPORTANCE_HIGH);
            t2.setSound(null, null); t2.enableVibration(true); t2.setVibrationPattern(new long[]{0, 60, 80, 60}); t2.enableLights(true); t2.setLightColor(0xFFE0B03C);
            t2.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(t2);
            nm.deleteNotificationChannel(CH_TICK);
        } catch (Exception ignore) { }
        NotificationChannel w = new NotificationChannel(CH_WATCH, "ऑर्डर की घंटी चालू", NotificationManager.IMPORTANCE_MIN);
        w.setShowBadge(false);
        nm.createNotificationChannel(w);
        NotificationChannel r = new NotificationChannel(CH_REM, "⏰ रिमाइंडर (अलार्म)", NotificationManager.IMPORTANCE_HIGH);
        r.setSound(null, null);
        r.enableVibration(false);
        r.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        r.setBypassDnd(true);
        nm.createNotificationChannel(r);
        NotificationChannel a = new NotificationChannel(CH_ALARM, "🔔 नया ऑर्डर (अलार्म)", NotificationManager.IMPORTANCE_HIGH);
        a.setSound(null, null); // आवाज़ हम खुद अलार्म की तरह बजाते हैं
        a.enableVibration(false);
        a.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        a.setBypassDnd(true);
        nm.createNotificationChannel(a);
    }

    private PendingIntent openApp(int req, boolean ring) {
        Intent it = new Intent(this, MainActivity.class);
        it.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (ring) it.putExtra("seRing", true);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getActivity(this, req, it, fl);
    }

    private Notification watchNote() {
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_WATCH) : new Notification.Builder(this);
        String sub = lastErr.length() > 0 ? "⚠ " + lastErr : "ऐप बंद हो तब भी नया ऑर्डर आते ही घंटी बजेगी";
        return b.setContentTitle("🔔 ऑर्डर की घंटी चालू")
                .setContentText(sub)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setContentIntent(openApp(1, false))
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        channels();
        Notification n = watchNote();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NID_WATCH, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NID_WATCH, n);
        } catch (Exception e) {
            lastErr = "शुरू नहीं हुई: " + e.getMessage();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!prefs(this).getBoolean("on", false)) { stopSelf(); return START_NOT_STICKY; }
        String a = intent != null ? intent.getAction() : null;
        if (A_SILENCE.equals(a)) {
            h.post(new Runnable() { public void run() { silenceAll(); } });
        } else if (A_TEST.equals(a)) {
            testTone = intent.getStringExtra("tone");
            h.post(new Runnable() { public void run() { test(); } });
        } else if (A_MACK.equals(a)) {
            final String mid = intent.getStringExtra("mid"); final boolean wr = intent.getBooleanExtra("write", true);
            h.post(new Runnable() { public void run() { msgAck(mid, wr); } });
        } else if (A_KACK.equals(a)) {
            final String ids = intent.getStringExtra("ids"); final boolean wr = intent.getBooleanExtra("write", true);
            h.post(new Runnable() { public void run() { kAckDo(ids, wr); } });
        } else if (A_RDONE.equals(a) || A_RSNZ.equals(a)) {
            final String key = intent.getStringExtra("key");
            final boolean done = A_RDONE.equals(a);
            h.post(new Runnable() { public void run() { remAct(key, done ? "done" : "snooze"); } });
        }
        if (!running) {
            running = true;
            h.post(loop);
            h.postDelayed(tloop, 5000);
        } else if (intent != null && intent.getBooleanExtra("now", false)) {
            h.removeCallbacks(loop);
            h.post(loop);
        }
        return START_STICKY;
    }

    /* 🎙️ योजना-5: वॉकी-टॉकी की अपनी घड़ी — ड्यूटी (7–22) में हर 15 से., बाकी समय हर 60 से. (ऑर्डर वाली 2 मिनट की घड़ी से अलग) */
    private final Runnable tloop = new Runnable() {
        public void run() {
            if (!running) return;
            try { talk(); } catch (Exception ignore) { }
            int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            /* 📉 योजना-16 (मुफ़्त सीमा): बात चल रही हो (10 मि में कोई संदेश आया) = 15 से.; बाकी ड्यूटी में 60 से., रात 5 मि। पहले हर फ़ोन हर 15 से. = 3,600 पढ़ाई/दिन */
            boolean hot = System.currentTimeMillis() - tkHot < 10 * 60000L;
            h.postDelayed(this, hot ? 15000L : (hr >= 7 && hr < 22) ? 60000L : 300000L);
        }
    };

    private final Runnable loop = new Runnable() {
        public void run() {
            if (!running) return;
            try { if (prefs(OrderRingService.this).getBoolean("orders", true)) poll(); } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }
            try { remind(); } catch (Exception ignore) { }
            try { kaam(); } catch (Exception ignore) { }
            try { trkWatch(); } catch (Exception ignore) { }
            try { health(); } catch (Exception ignore) { }
            dog();
            h.postDelayed(this, every() * 1000L);
        }
    };

    /** दुकान खुली हो तो 20 सेकंड, बंद समय में 2 मिनट (Firestore की मुफ़्त सीमा बचाने को) */
    private int every() {
        SharedPreferences p = prefs(this);
        int ev = Math.max(10, p.getInt("every", 20));
        int o = p.getInt("open", -1), c = p.getInt("close", -1);
        if (o < 0 || c < 0 || o == c) return ev;
        Calendar k = Calendar.getInstance();
        int m = k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE);
        boolean open = o < c ? (m >= o - 30 && m <= c + 30) : (m >= o - 30 || m <= c + 30);
        return open ? ev : Math.max(ev, 120);
    }

    private static String sv(JSONObject f, String k) {
        JSONObject o = f.optJSONObject(k);
        if (o == null) return "";
        if (o.has("stringValue")) return o.optString("stringValue", "");
        if (o.has("integerValue")) return o.optString("integerValue", "");
        if (o.has("doubleValue")) return o.optString("doubleValue", "");
        return "";
    }

    /** "🛒177<id>…" में से 177 के ऑर्डर की id */
    static String mhIdOf(String note) {
        StringBuilder b = new StringBuilder();
        for (int k = "🛒177".length(); note != null && k < note.length() && b.length() < 40; k++) {
            char ch = note.charAt(k);
            if (Character.isLetterOrDigit(ch) && ch < 128) b.append(ch); else break;
        }
        return b.toString();
    }

    private final Set<String> mhDone = new HashSet<>();
    private final java.util.Map<String, Long> mhAt = new java.util.HashMap<>();
    private final java.util.Map<String, Boolean> mhNew = new java.util.HashMap<>();

    /** 177 कैंटीन में यह ऑर्डर अब भी नया? (177 का pub/ot_<id> — सबको पढ़ने खुला) — हर ऑर्डर 30 सेकंड में एक बार।
        नहीं मिला / नेट नहीं = नया मानो (बजने दो)। उठ चुका → यहाँ की नकल "x177" (सूची से हटे, किसी फ़ोन पर न बजे)। */
    private boolean mhStillNew(SharedPreferences p, String myId, String mid) {
        if (mid.length() == 0) return true;
        if (mhDone.contains(mid)) return false;
        long t = System.currentTimeMillis();
        Long at = mhAt.get(mid);
        if (at != null && t - at < 30000L && mhNew.containsKey(mid)) return mhNew.get(mid);
        mhAt.put(mid, t);
        String mp = p.getString("mhPid", ""), mk = p.getString("mhKey", "");
        if (mp.length() == 0 || mk.length() == 0) return true;
        boolean isNew = true;
        String st = "";
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL("https://firestore.googleapis.com/v1/projects/" + mp
                    + "/databases/(default)/documents/pub/ot_" + java.net.URLEncoder.encode(mid, "UTF-8") + "?key=" + java.net.URLEncoder.encode(mk, "UTF-8")).openConnection();
            h.setConnectTimeout(12000);
            h.setReadTimeout(15000);
            if (h.getResponseCode() < 400) {
                JSONObject j = new JSONObject(Fs.readAll(h.getInputStream()));
                JSONObject f = j.optJSONObject("fields");
                st = f == null ? "" : sv(f, "st");
                isNew = st.length() == 0 || "new".equals(st);
            }
        } catch (Exception ignore) { }
        mhNew.put(mid, isNew);
        if (!isNew) {
            mhDone.add(mid);
            if (mhDone.size() > 300) mhDone.clear();
            try {
                JSONObject fl = new JSONObject().put("status", Fs.str("x177")).put("aby", Fs.str("177 कैंटीन")).put("mhSt", Fs.str(st)).put("ats", Fs.intv(t)).put("ut", Fs.intv(t));
                JSONObject w = new JSONObject().put("update", new JSONObject().put("name", Fs.docPath(this, "orders/" + myId)).put("fields", fl))
                        .put("updateMask", new JSONObject().put("fieldPaths", new JSONArray().put("status").put("aby").put("mhSt").put("ats").put("ut")));
                Fs.commit(this, new JSONArray().put(w));
            } catch (Exception ignore) { }
        }
        return isNew;
    }

    private void poll() throws Exception {
        SharedPreferences p = prefs(this);
        String pid = p.getString("pid", "");
        if (pid.length() == 0) pid = Fs.pid(this);
        if (pid.length() == 0) throw new Exception("प्रोजेक्ट नहीं");
        String q = "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"orders\"}],\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":\"status\"},\"op\":\"EQUAL\",\"value\":{\"stringValue\":\"new\"}}},\"limit\":30}}";
        if (!Fs.ready(this)) { // पुरानी APK से आई चाबी (se_ring) हो तो उसे साझा जगह में ले जाओ
            Fs.set(this, p.getString("rt", ""), p.getString("key", ""), pid, null);
        }
        String s = Fs.runQuery(this, q);
        JSONArray arr = new JSONArray(s);
        List<String[]> now = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.getJSONObject(i).optJSONObject("document");
            if (d == null) continue;
            JSONObject f = d.optJSONObject("fields");
            if (f == null) f = new JSONObject();
            if ("signup".equals(sv(f, "src"))) continue; // नया खाता — ऑर्डर नहीं
            // 🔔 16-11 (विक्रम जी): ऑनलाइन/नए ऑर्डर सिर्फ़ मैनेजर (rk=all); वेटर (rk=call) = सिर्फ़ टेबल की पुकार 💧🙋🧾
            String rk = p.getString("rk", "all");
            if ("none".equals(rk)) continue;
            // 🛒 12-12 दोपहर (विक्रम जी): 177 कैंटीन के ऑर्डर की नकल (नोट "🛒177<177 id>") — मैनेजर/मालिक पर; वेटर पर नहीं।
            // 177 कैंटीन ने पहले उठा लिया (177 का pub/ot_<id> "new" नहीं) → यहाँ न बजे, नकल "x177"
            String nt177 = sv(f, "note");
            if (nt177.startsWith("🛒177")) {
                if ("call".equals(rk)) continue;
                String dn = d.optString("name", "");
                if (!mhStillNew(p, dn.substring(dn.lastIndexOf('/') + 1), mhIdOf(nt177))) continue;
            }
            if ("call".equals(rk)) { String cl = sv(f, "call"); boolean tcall = "call".equals(sv(f, "kind")) && ("water".equals(cl) || "waiter".equals(cl) || "bill".equals(cl));
                /* 🔔 योजना-18 (विक्रम जी: "ऑनलाइन ऑर्डर प्रॉपर आए, मैनेजर ध्यान दे"): मैनेजर "late" सेकंड में न उठाए तो वेटर के फ़ोन पर भी असली ऑर्डर की घंटी */
                if (!tcall) { int late = p.getInt("late", 0); long ts0 = 0;
                    try { JSONObject tv = f.optJSONObject("ts"); if (tv != null) ts0 = (long) Double.parseDouble(tv.optString("integerValue", tv.optString("doubleValue", "0"))); } catch (Exception ignore) { }
                    if (late <= 0 || ts0 <= 0 || "call".equals(sv(f, "kind")) || System.currentTimeMillis() - ts0 < late * 1000L) continue; } }
            // ⏱ मालिक का फोन: "wait" सेकंड तक मैनेजर को मौका — उसके बाद भी ऑर्डर "new" रहे तभी यहाँ घंटी (मारवाड़ रसोई, 13-11-2026)
            int wait = p.getInt("wait", 0);
            if (wait > 0) {
                long ts = 0;
                try { JSONObject tv = f.optJSONObject("ts"); if (tv != null) ts = (long) Double.parseDouble(tv.optString("integerValue", tv.optString("doubleValue", "0"))); } catch (Exception ignore) { }
                if (ts > 0 && System.currentTimeMillis() - ts < wait * 1000L) continue;
            }
            String name = d.optString("name", "");
            String id = name.substring(name.lastIndexOf('/') + 1);
            int items = 0;
            JSONObject it = f.optJSONObject("items");
            if (it != null && it.optJSONObject("arrayValue") != null) {
                JSONArray v = it.optJSONObject("arrayValue").optJSONArray("values");
                if (v != null) items = v.length();
            }
            now.add(new String[]{id, sv(f, "name"), String.valueOf(items), sv(f, "addr")});
        }
        cur = now;
        checks++;
        lastOk = System.currentTimeMillis();
        boolean hadErr = lastErr.length() > 0;
        lastErr = "";
        if (hadErr) refreshWatch();
        // जो ऑर्डर अब "new" नहीं रहे, उनकी चुप्पी भी भूल जाओ
        Set<String> ids = new HashSet<>();
        for (String[] o : now) ids.add(o[0]);
        if (silenced.retainAll(ids)) saveSil();
        List<String[]> loud = new ArrayList<>();
        for (String[] o : now) if (!silenced.contains(o[0])) loud.add(o);
        pending = loud.size();
        long t = System.currentTimeMillis();
        if (loud.isEmpty()) {
            if (ringing) stopSound();
            cancelAlarm();
            return;
        }
        /* 🔕 योजना-22 (विक्रम जी 04-12: "मेरे फ़ोन पर सायरन नहीं, ऑर्डर न उठे तो सिर्फ़ बीप"): मालिक = छोटी बीप (2 मि में एक बार) + चुप सूचना */
        /* 🔔 12-12 विक्रम जी: "पूरी घंटी" — ownLoud हो तो मालिक के फ़ोन पर भी (2 मि बाद) बाकी फ़ोनों जैसी पूरी घंटी; संदेश/काम की आवाज़ पहले जैसी नरम */
        if (p.getInt("wait", 0) > 0 && !p.getBoolean("ownLoud", false)) {
            if (ringing) stopSound();
            if (t - ownBeepAt > 120000L) { ownBeepAt = t; ownNote("🛵 " + loud.size() + " ऑर्डर " + (p.getInt("wait", 0) / 60) + "+ मि से किसी ने नहीं उठाया", "मैनेजर को कॉल करें — VBE मारवाड़ खोलकर देखें", 13); beep(); }
            return;
        }
        alarmNote(loud);
        if (ringing && t - ringStart > 60000) { stopSound(); ringEnd = t; }
        else if (!ringing && (ringEnd == 0 || t - ringEnd > 45000)) startSound();
    }

    private void saveSil() {
        StringBuilder b = new StringBuilder();
        for (String x : silenced) { if (b.length() > 0) b.append(','); b.append(x); }
        prefs(this).edit().putString("sil", b.toString()).apply();
    }

    private void refreshWatch() {
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_WATCH, watchNote()); } catch (Exception ignore) { }
    }

    private void alarmNote(List<String[]> loud) {
        String title = loud.size() == 1 ? "🛵 नया ऑर्डर — " + (loud.get(0)[1].length() > 0 ? loud.get(0)[1] : "ग्राहक") : "🛵 " + loud.size() + " नए ऑर्डर";
        StringBuilder t = new StringBuilder();
        for (String[] o : loud) {
            if (t.length() > 0) t.append(" · ");
            t.append(o[1].length() > 0 ? o[1] : "ग्राहक").append(" (").append(o[2]).append(" सामान)");
        }
        t.append(" — खोलकर स्वीकार करें");
        Intent si = new Intent(this, OrderRingService.class).setAction(A_SILENCE);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent sp = PendingIntent.getService(this, 7, si, fl);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_ALARM) : new Notification.Builder(this);
        b.setContentTitle(title)
                .setContentText(t.toString())
                .setStyle(new Notification.BigTextStyle().bigText(t.toString()))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setCategory(Notification.CATEGORY_ALARM)
                .setPriority(Notification.PRIORITY_MAX)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp(2, true))
                .setFullScreenIntent(openApp(3, true), true)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "🔕 चुप", sp).build())
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "📥 खोलें", openApp(4, true)).build());
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_ALARM, b.build()); } catch (Exception ignore) { }
    }

    private void cancelAlarm() {
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID_ALARM); } catch (Exception ignore) { }
    }

    /* ───────── 📲 फोन का हाल → dev/{uid} (हर 10 मिनट) — डायरेक्टर देखे किसके फोन में क्या बंद है / कब से नेट नहीं ───────── */
    static com.getcapacitor.JSObject perms(Context c) {
        com.getcapacitor.JSObject o = new com.getcapacitor.JSObject();
        boolean g = true;
        try { if (Build.VERSION.SDK_INT >= 33) g = c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED; } catch (Exception ignore) { }
        try { NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE); if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) g = false; } catch (Exception ignore) { }
        o.put("notif", g);
        boolean loc = false, mic = false, cam = false;
        try { loc = c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED; } catch (Exception ignore) { }
        try { mic = c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED; } catch (Exception ignore) { }
        try { cam = c.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED; } catch (Exception ignore) { }
        o.put("loc", loc); o.put("mic", mic); o.put("cam", cam);
        boolean gps = true;
        try { if (Build.VERSION.SDK_INT >= 28) gps = ((LocationManager) c.getSystemService(Context.LOCATION_SERVICE)).isLocationEnabled(); } catch (Exception ignore) { }
        o.put("gps", gps);
        boolean bat = true;
        try { bat = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).isIgnoringBatteryOptimizations(c.getPackageName()); } catch (Exception ignore) { }
        o.put("batt", bat);
        boolean fsi = true;
        try { if (Build.VERSION.SDK_INT >= 34) fsi = ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).canUseFullScreenIntent(); } catch (Exception ignore) { }
        o.put("fsi", fsi);
        int lvl = -1;
        try { lvl = ((android.os.BatteryManager) c.getSystemService(Context.BATTERY_SERVICE)).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY); } catch (Exception ignore) { }
        o.put("bl", lvl);
        return o;
    }

    private long hLast = 0;
    private void health() throws Exception {
        long now = System.currentTimeMillis();
        if (now - hLast < 10 * 60000L || !Fs.ready(this)) return;
        hLast = now;
        com.getcapacitor.JSObject o = perms(this);
        JSONObject f = new JSONObject().put("name", Fs.str(Fs.name(this))).put("role", Fs.str(prefs(this).getString("role", ""))).put("ts", Fs.intv(now))
                .put("track", Fs.bool(TrackService.lastUp > 0 && now - TrackService.lastUp < 30 * 60000L)).put("model", Fs.str(Build.MANUFACTURER + " " + Build.MODEL));
        for (String k : new String[]{"notif", "loc", "mic", "cam", "gps", "batt", "fsi"}) f.put(k, Fs.bool(o.optBoolean(k, false)));
        f.put("bl", Fs.intv(o.optInt("bl", -1)));
        f.put("rk", Fs.str(prefs(this).getString("rk", "all"))); // 🔕 12-12: घंटी किसके लिए (all/call/none) — डायरेक्टर को "घंटी बंद" दिखे
        /* ⏫ योजना-16: विक्रम जी को — कौन-सा APK, कितने खुले, कितने न देखे, सीढ़ी कहाँ तक, सबसे पुराना न देखा कब से; मोबाइल (📞 के लिए) */
        SharedPreferences kp = getSharedPreferences("mr_tk", Context.MODE_PRIVATE);
        f.put("ver", Fs.str(ver(this))).put("kn", Fs.intv(kp.getInt("kn", 0))).put("kun", Fs.intv(kp.getInt("kun", 0))).put("kul", Fs.intv(kp.getInt("kul", 0)))
                .put("kua", Fs.intv(kp.getLong("kua", 0))).put("kq", Fs.intv(kMode)).put("ph", Fs.str(myPh()));
        /* योजना-25: dev पूरा दोबारा लिखा जाता है — वेब की em (असली लॉगिन-ईमेल) यहाँ भी, वरना 10 मि में मिट जाती; VBE इसी से काम भेजता है */
        try { String tem = Fs.email(this); if (tem.length() == 0) tem = prefs(this).getString("em", ""); if (tem.length() > 0) f.put("em", Fs.str(tem.trim().toLowerCase())).put("wts", Fs.intv(now)); } catch (Exception ignore) { }
        JSONArray w = new JSONArray().put(new JSONObject().put("update", new JSONObject().put("name", Fs.docPath(this, "dev/" + Fs.uid(this))).put("fields", f)));
        Fs.commit(this, w);
        try { if ("owner".equals(prefs(this).getString("role", ""))) mgrWatch(now); } catch (Exception ignore) { }
    }

    /* 🩺 12-12 दोपहर (विक्रम जी: "ऐप उड़ा देते हैं, लोकेशन चालू नहीं करते — मुझे पता चले"): डायरेक्टर के फ़ोन पर (ऐप बंद हो तब भी, हर 10 मि)
       मैनेजर के फ़ोन का हाल dev/* से — 40+ मि से संपर्क नहीं / लोकेशन बंद / घंटी बंद → चुप सूचना (हर बात घंटे में एक बार)। सिर्फ़ 8:00–22:30।
       खुले में: यह वही हाल है जो साथी के फ़ोन की APK सबके सामने भेजती है (📱 टीम के फोन)। कुछ छिपा नहीं, कोई नई इजाज़त नहीं। */
    private final java.util.Map<String, Long> mgrSaid = new java.util.HashMap<>();
    private void mgrWatch(long now) throws Exception {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int m = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
        if (m < 480 || m >= 1350) return;
        JSONArray arr = new JSONArray(Fs.runQuery(this, "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"dev\"}],\"limit\":100}}"));
        java.util.Map<String, JSONObject> best = new java.util.HashMap<>();
        java.util.Map<String, Long> bestTs = new java.util.HashMap<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.getJSONObject(i).optJSONObject("document");
            if (d == null) continue;
            JSONObject f = d.optJSONObject("fields");
            if (f == null || !"manager".equals(sv(f, "role"))) continue;
            String nm = sv(f, "name");
            long ts = 0;
            try { ts = (long) Double.parseDouble(sv(f, "ts")); } catch (Exception ignore) { }
            if (nm.length() == 0 || now - ts > 3 * 86400000L) continue; // 3 दिन से पुराना = पुराना फ़ोन/खाता, छोड़ो
            Long b = bestTs.get(nm);
            if (b == null || ts > b) { bestTs.put(nm, ts); best.put(nm, f); }
        }
        for (String nm : best.keySet()) {
            JSONObject f = best.get(nm);
            long ts = bestTs.get(nm);
            String what = "";
            if (now - ts > 40 * 60000L) what = "📵 " + ((now - ts) / 60000L) + " मिनट से फ़ोन से संपर्क नहीं — ऐप हटाया / फ़ोन बंद / नेट बंद?";
            else if ("false".equals(fbool(f, "loc")) || "false".equals(fbool(f, "gps")) || "false".equals(fbool(f, "track"))) what = "📍 लोकेशन बंद है — टीम कहाँ है में नहीं दिखेंगे";
            else if ("none".equals(sv(f, "rk")) || "false".equals(fbool(f, "notif"))) what = "🔕 ऑर्डर की घंटी/सूचना बंद है — ऑर्डर छूट सकते हैं";
            if (what.length() == 0) continue;
            String k = nm + "|" + what.substring(0, 2);
            Long at = mgrSaid.get(k);
            if (at != null && now - at < 3600000L) continue;
            mgrSaid.put(k, now);
            ownNote("🩺 " + nm + " का फ़ोन", what + " · ऐप खोलें → ☰ → 📱 टीम के फोन", 21 + Math.abs(nm.hashCode() % 5));
        }
    }
    private static String fbool(JSONObject f, String k) {
        JSONObject o = f.optJSONObject(k);
        return o == null || !o.has("booleanValue") ? "" : String.valueOf(o.optBoolean("booleanValue"));
    }

    /* ───────── 🎙️ वॉकी-टॉकी: नए talk/* (अपने नहीं) — बिना छुए बजे, स्क्रीन बंद हो तब भी ───────── */
    private MediaPlayer tmp;
    private long tkHot = 0;
    /* 🔒 योजना-18: निजी वॉकी (vm) — सिर्फ़ मेरे लिए आए (to = मेरा uid, डायरेक्टर = "owner"); अपने-आप नहीं बजता:
       सूचना "🔒 X का निजी संदेश — खोलकर सुनें" + टीम की धुन + स्क्रीन जगे। बिना खोले रहे तो हर 10 मि फिर याद (3 बार)। */
    private void talk() throws Exception {
        if (!Fs.ready(this)) return;
        SharedPreferences p = getSharedPreferences("mr_vm", Context.MODE_PRIVATE);
        String me = "owner".equals(prefs(this).getString("role", "")) ? "owner" : Fs.uid(this);
        if (me.length() == 0) return;
        String q = "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"vm\"}],\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":\"to\"},\"op\":\"EQUAL\",\"value\":{\"stringValue\":\"" + me + "\"}}},\"limit\":20}}";
        JSONArray arr = new JSONArray(Fs.runQuery(this, q));
        long nowMs = System.currentTimeMillis();
        String who = ""; int unseen = 0; boolean fresh = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.getJSONObject(i).optJSONObject("document");
            if (d == null) continue;
            JSONObject f = d.optJSONObject("fields");
            if (f == null) continue;
            long op = 0, ts = 0;
            try { op = Long.parseLong(sv(f, "op").split("\\.")[0]); } catch (Exception ignore) { }
            try { ts = Long.parseLong(sv(f, "ts").split("\\.")[0]); } catch (Exception ignore) { }
            if (op > 0 || nowMs - ts > 86400000L) continue;
            String id = d.optString("name", ""); id = id.substring(id.lastIndexOf('/') + 1);
            unseen++; who = sv(f, "frN");
            int n = p.getInt("n_" + id, 0); long at = p.getLong("t_" + id, 0);
            if (n == 0 || (n < 4 && nowMs - at > 10 * 60000L)) { fresh = true; p.edit().putInt("n_" + id, n + 1).putLong("t_" + id, nowMs).apply(); }
        }
        if (unseen == 0) { try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID_REM + 1); } catch (Exception ignore) { } return; }
        if (!fresh) return;
        tkHot = nowMs;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (!pm.isInteractive()) { @SuppressWarnings("deprecation") PowerManager.WakeLock w = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "rasoi:vm"); w.acquire(8000); }
        } catch (Exception ignore) { }
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_REM) : new Notification.Builder(this);
        b.setContentTitle("🔒 " + (unseen > 1 ? unseen + " निजी संदेश" : (who.length() > 0 ? who : "टीम") + " का निजी संदेश"))
                .setContentText("ऐप खोलें → 🎙️ वॉकी में दबाकर सुनें / पढ़ें · खोलने के 2 मिनट बाद मिट जाएगा")
                .setSmallIcon(R.mipmap.ic_launcher).setAutoCancel(true).setContentIntent(openApp(8, false)).setPriority(Notification.PRIORITY_HIGH)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_REM + 1, b.build()); } catch (Exception ignore) { }
        if (!inCall()) kplay(KT_FIX, 2);
    }

    /** "सुना ✓" की रसीद tkh/{संदेश}_{uid} — भेजने वाला (डायरेक्टर) देखे; स्क्रीन 10 से. जगे */
    private void heard(String mid, String by) {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (!pm.isInteractive()) { @SuppressWarnings("deprecation") PowerManager.WakeLock w = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "rasoi:talk"); w.acquire(10000); }
        } catch (Exception ignore) { }
        try {
            String uid = Fs.uid(this);
            JSONObject f = new JSONObject().put("m", Fs.str(mid)).put("uid", Fs.str(uid)).put("by", Fs.str(Fs.name(this))).put("at", Fs.intv(System.currentTimeMillis()));
            JSONArray w = new JSONArray().put(new JSONObject().put("update", new JSONObject().put("name", Fs.docPath(this, "tkh/" + mid + "_" + uid)).put("fields", f)));
            Fs.commit(this, w);
        } catch (Exception ignore) { }
    }

    private void playTalk(String b64, String mt, String by) {
        try {
            byte[] raw = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            java.io.File fl = new java.io.File(getCacheDir(), "talk." + (mt.contains("mp4") ? "m4a" : mt.contains("ogg") ? "ogg" : "webm"));
            java.io.FileOutputStream os = new java.io.FileOutputStream(fl);
            os.write(raw);
            os.close();
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_REM) : new Notification.Builder(this);
            b.setContentTitle("🎙️ " + (by.length() > 0 ? by : "टीम") + " का संदेश").setContentText("वॉकी-टॉकी — जवाब: ऐप खोलें → 🎙️ वॉकी-टॉकी · दोबारा सुन सकते हैं")
                    .setSmallIcon(R.mipmap.ic_launcher).setAutoCancel(true).setContentIntent(openApp(8, false)).setPriority(Notification.PRIORITY_HIGH);
            try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_REM + 1, b.build()); } catch (Exception ignore) { }
            tmp = new MediaPlayer();
            tmp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            tmp.setDataSource(fl.getAbsolutePath());
            tmp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() { public void onCompletion(MediaPlayer m) { try { m.release(); } catch (Exception ignore) { } tmp = null; focusOff(talkFocus); talkFocus = null; } });
            tmp.prepare();
            talkFocus = focusOn(false);
            tmp.start();
            h.postDelayed(new Runnable() { public void run() { try { if (tmp != null) { tmp.release(); tmp = null; } } catch (Exception ignore) { } focusOff(talkFocus); talkFocus = null; } }, 30000);
        } catch (Exception e) { try { if (tmp != null) tmp.release(); } catch (Exception ignore) { } tmp = null; focusOff(talkFocus); talkFocus = null; }
    }

    /* ───────── ⏰ रिमाइंडर ───────── */
    private static Object dec(JSONObject v) {
        if (v == null) return null;
        if (v.has("stringValue")) return v.optString("stringValue", "");
        if (v.has("integerValue")) return Double.parseDouble(v.optString("integerValue", "0"));
        if (v.has("doubleValue")) return v.optDouble("doubleValue", 0);
        if (v.has("booleanValue")) return v.optBoolean("booleanValue", false);
        if (v.has("arrayValue")) {
            JSONArray out = new JSONArray(), a = v.optJSONObject("arrayValue").optJSONArray("values");
            if (a != null) for (int i = 0; i < a.length(); i++) out.put(dec(a.optJSONObject(i)));
            return out;
        }
        if (v.has("mapValue")) {
            JSONObject out = new JSONObject(), f = v.optJSONObject("mapValue").optJSONObject("fields");
            if (f != null) { JSONArray n = f.names(); if (n != null) for (int i = 0; i < n.length(); i++) { try { out.put(n.optString(i), dec(f.optJSONObject(n.optString(i)))); } catch (Exception ignore) { } } }
            return out;
        }
        return null;
    }

    private void remFetch() throws Exception {
        /* 📉 योजना-16: पूरे conf (हर 5 मि ~10 पढ़ाई) की जगह सिर्फ़ conf/remind — 1 पढ़ाई, 10 मि में */
        JSONObject one = Fs.get(this, "conf/remind", null);
        rFetch = System.currentTimeMillis();
        try { // पुराने दिनों की निशानियाँ साफ़
            Calendar k = Calendar.getInstance();
            String day = k.get(Calendar.YEAR) + "-" + (k.get(Calendar.MONTH) + 1) + "-" + k.get(Calendar.DAY_OF_MONTH) + "|";
            SharedPreferences.Editor ed = rp(this).edit();
            for (String key : rp(this).getAll().keySet()) if (!key.startsWith("z|") && !key.startsWith(day)) ed.remove(key);
            ed.apply();
        } catch (Exception ignore) { }
        if (one != null) {
            JSONObject f = one;
            Object l = dec(f.optJSONObject("list"));
            rList = l instanceof JSONArray ? (JSONArray) l : new JSONArray();
            Object la = dec(f.optJSONObject("lat")), ln = dec(f.optJSONObject("lng"));
            rLat = la instanceof Double ? (Double) la : 0;
            rLng = ln instanceof Double ? (Double) ln : 0;
            return;
        }
        rList = new JSONArray();
    }

    /** रसोई के 200 मीटर के अंदर? (जगह तय न हो या लोकेशन न मिले तो हाँ) */
    private boolean near() {
        if (rLat == 0 && rLng == 0) return true;
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String pr : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(pr);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best == null || System.currentTimeMillis() - best.getTime() > 30 * 60000L) return false;
            float[] d = new float[1];
            Location.distanceBetween(best.getLatitude(), best.getLongitude(), rLat, rLng, d);
            return d[0] < 200 + Math.min(150, best.getAccuracy());
        } catch (Exception e) { return true; }
    }

    private static SharedPreferences rp(Context c) { return c.getSharedPreferences("mr_rem", Context.MODE_PRIVATE); }

    private void remind() throws Exception {
        if (!Fs.ready(this)) return;
        long now = System.currentTimeMillis();
        if (rList == null || now - rFetch > 10 * 60000L) remFetch();
        String role = prefs(this).getString("role", "");
        Calendar k = Calendar.getInstance();
        int m = k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE);
        String day = k.get(Calendar.YEAR) + "-" + (k.get(Calendar.MONTH) + 1) + "-" + k.get(Calendar.DAY_OF_MONTH);
        SharedPreferences r = rp(this);
        // जवाब नहीं आया → 15 मिनट बाद "छूटा" (डायरेक्टर को दिखेगा)
        for (String key : new ArrayList<>(rOpen.keySet())) if (now - rOpen.get(key) > 15 * 60000L) remAct(key, "miss");
        // ⏰ 10 मिनट बाद वाले
        for (Map.Entry<String, ?> e : r.getAll().entrySet()) {
            if (!e.getKey().startsWith("z|")) continue;
            long t = 0; try { t = (Long) e.getValue(); } catch (Exception ignore) { }
            String key = e.getKey().substring(2);
            if (t > 0 && now >= t && rInfo.containsKey(key)) { r.edit().remove(e.getKey()).apply(); fire(key); return; }
            if (t > 0 && now - t > 6 * 3600000L) r.edit().remove(e.getKey()).apply();
        }
        if (!rOpen.isEmpty()) return; // एक बार में एक ही
        for (int i = 0; rList != null && i < rList.length(); i++) {
            JSONObject x = rList.optJSONObject(i);
            if (x == null || !x.optBoolean("on", true)) continue;
            String who = x.optString("who", "all");
            if (!who.equals("all") && !who.equals(role)) continue;
            JSONArray at = x.optJSONArray("at");
            boolean here = x.optBoolean("here", false);
            for (int j = 0; at != null && j < at.length(); j++) {
                String hm = at.optString(j, "");
                if (!hm.matches("\\d{1,2}:\\d{2}")) continue;
                int am = Integer.parseInt(hm.split(":")[0]) * 60 + Integer.parseInt(hm.split(":")[1]);
                String key = day + "|" + x.optString("id", "r" + i) + "|" + hm;
                if (r.contains(key)) continue;
                if (m < am || m > am + (here ? 240 : 20)) continue;
                if (here && !near()) continue;
                rInfo.put(key, new String[]{x.optString("id", ""), x.optString("t", "रिमाइंडर"), x.optString("tone", "t11"), hm});
                r.edit().putLong(key, now).apply();
                fire(key);
                return;
            }
        }
    }

    /** 📋 हमारी टीम के काम (16-11-2026, योजना-3 चरण C): हर 60 सेकंड इस फोन वाले के tkaam (खुले) + tmsg (विक्रम जी के) + tvisit;
     *  नया = छोटी "टिक" + कंपन + ऊपर से उतरने वाली सूचना (6 से.); 🚨 ज़रूरी काम पर ही पूरी स्क्रीन + लंबी घंटी।
     *  रात 9 – सुबह 7 चुप (सुबह पहली जाँच पर बजेगा)। पहली बार सिर्फ़ याद, आवाज़ नहीं। नेट न हो तो अगली बार — कुछ छूटता नहीं। */
    /** 📍 पहरेदार: जगह वाली सेवा 10 मिनट से चुप (फ़ोन ने बंद कर दी) = फिर चालू — साथी को कुछ नहीं करना */
    private long trkW = 0;
    private void trkWatch() {
        long now = System.currentTimeMillis();
        if (now - trkW < 300000L) return;
        trkW = now;
        if (!getSharedPreferences("mr_trk", Context.MODE_PRIVATE).getBoolean("on", false)) return;
        if (TrackService.running && now - TrackService.beat < 600000L) return;
        try { androidx.core.content.ContextCompat.startForegroundService(this, new Intent(this, TrackService.class)); } catch (Exception ignore) { }
    }
    static final String CH_TICK = "mr_tick_v1";
    static final String CH_TICK2 = "mr_tick_v2";
    private JSONArray kq(String col, String em) throws Exception {
        String q = "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"" + col + "\"}],\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":\"em\"},\"op\":\"EQUAL\",\"value\":{\"stringValue\":" + JSONObject.quote(em) + "}}},\"limit\":200}}";
        return new JSONArray(Fs.runQuery(this, q));
    }
    /* ───────── 📋 हमारी टीम के काम — योजना-16 (30-11-2026): डाक-घंटी + ज़ोर की सीढ़ी ─────────
     *  📯 हर मिनट (7–21; बाकी 6–23 में 5 मि) सिर्फ़ staff/{मेरा uid}.kv पढ़ो (1 पढ़ाई) — विक्रम जी (VBE/रसोई) इस साथी का कुछ भी लिखें तो kv बदलता है।
     *  बदला / 30 मि हुए / पहली बार → तभी पूरा: tkaam (em==मैं, st=="open") · tmsg (em==मैं, d==आज + ring==true) · tvisit (em==मैं, day==आज/कल)।
     *  (सिर्फ़ बराबरी वाले फ़िल्टर = Firestore के अपने इंडेक्स।) ऐसी पूछ न चले (HTTP 400) → पुराना तरीका (em== सब), फिर भी डाक-घंटी से ही।
     *  पहले: हर मिनट सारे काम+संदेश+विज़िट = ~30,000 पढ़ाई/दिन/फ़ोन — सब साथी जुड़ते ही मुफ़्त सीमा (50,000) टूटती, ग्राहकों के ऑर्डर भी रुकते। */
    private long kFetch = 0, kFull = 0, kEscAt = 0, okF = 0, dogAt = 0;
    private String kBell = null;
    private int kMode = 0; // 0 = छँटी पूछ · 1 = पुराना तरीका
    static String ymd(Calendar c) { return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(c.getTime()); }
    private JSONArray kq2(String col, String em, String f2, String v2) throws Exception {
        String q = "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"" + col + "\"}],\"where\":{\"compositeFilter\":{\"op\":\"AND\",\"filters\":["
                + "{\"fieldFilter\":{\"field\":{\"fieldPath\":\"em\"},\"op\":\"EQUAL\",\"value\":{\"stringValue\":" + JSONObject.quote(em) + "}}},"
                + "{\"fieldFilter\":{\"field\":{\"fieldPath\":\"" + f2 + "\"},\"op\":\"EQUAL\",\"value\":" + v2 + "}}]}},\"limit\":200}}";
        return new JSONArray(Fs.runQuery(this, q));
    }
    private static void addAll(JSONArray to, JSONArray from, HashSet<String> names) {
        for (int i = 0; from != null && i < from.length(); i++) {
            JSONObject d = from.optJSONObject(i) == null ? null : from.optJSONObject(i).optJSONObject("document");
            if (d == null || !names.add(d.optString("name", ""))) continue;
            to.put(from.optJSONObject(i));
        }
    }
    private static String sq(String v) { return "{\"stringValue\":" + JSONObject.quote(v) + "}"; }
    static String ver(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }
    private String myPh() { String d = prefs(this).getString("em", "").replaceAll("@.*", "").replaceAll("[^0-9]", ""); return d.length() >= 10 ? d.substring(d.length() - 10) : ""; }
    private boolean inCall() {
        try { int m = ((AudioManager) getSystemService(Context.AUDIO_SERVICE)).getMode(); return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION || m == AudioManager.MODE_RINGTONE; }
        catch (Exception e) { return false; }
    }

    private void kaam() throws Exception {
        if (!Fs.ready(this) || prefs(this).getString("em", "").length() == 0) return;
        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        int hr = cal.get(Calendar.HOUR_OF_DAY);
        boolean night = hr >= 21 || hr < 7;
        SharedPreferences kp = getSharedPreferences("mr_tk", Context.MODE_PRIVATE);
        boolean first = !kp.getBoolean("init2", false);
        try { if (prefs(this).getInt("wait", 0) > 0) { ownWatch(); ownKaam(); } } catch (Exception ignore) { }
        try { kEsc(kp, false); } catch (Exception ignore) { } // ⏫ सीढ़ी — बिना पढ़ाई, पिछली सूची से
        if ((hr >= 23 || hr < 6) && !first) return;
        if (now - kFetch < (night ? 300000L : 60000L)) return;
        kFetch = now;
        String em = Fs.email(this);
        if (em.length() == 0) em = prefs(this).getString("em", "");
        String bell = null;
        if (!first) { try { JSONObject bf = Fs.get(this, "staff/" + Fs.uid(this), new String[]{"kv"}); bell = bf == null ? "" : sv(bf, "kv"); } catch (Exception e) { bell = null; } }
        boolean full = first || now - kFull > 30 * 60000L || (bell != null && !bell.equals(kBell)) || (bell == null && now - kFull > 5 * 60000L);
        if (!full) return;
        String td = ymd(cal); Calendar c2 = (Calendar) cal.clone(); c2.add(Calendar.DATE, 1); String tm = ymd(c2);
        JSONArray tk = null, ms = new JSONArray(), vs = new JSONArray();
        HashSet<String> names = new HashSet<>();
        if (kMode == 0) {
            try { tk = kq2("tkaam", em, "st", sq("open")); }
            catch (Exception e) { if (String.valueOf(e.getMessage()).contains("HTTP 400")) kMode = 1; else throw e; }
        }
        if (kMode == 1) tk = kq("tkaam", em);
        try { if (kMode == 0) { addAll(ms, kq2("tmsg", em, "d", sq(td)), names); addAll(ms, kq2("tmsg", em, "ring", "{\"booleanValue\":true}"), names); } else ms = kq("tmsg", em); } catch (Exception ignore) { }
        try { if (kMode == 0) { addAll(vs, kq2("tvisit", em, "day", sq(td)), names); addAll(vs, kq2("tvisit", em, "day", sq(tm)), names); } else vs = kq("tvisit", em); } catch (Exception ignore) { }
        kFull = now;
        if (bell != null) kBell = bell;
        String ack = kp.getString("ack", ","), seen = kp.getString("seen", ","), kdone = kp.getString("kdone", ",");
        String sirId = null, sirT = null;
        StringBuilder ns = new StringBuilder(",");
        String newT = null; int cnt = 0; boolean urgent = false; int openN = 0; ArrayList<String> tops = new ArrayList<>();
        JSONArray kop = new JSONArray();
        String ktone = prefs(this).getString("ktone", KT_FIX);
        HashSet<String> vdays = new HashSet<>();
        JSONArray[] all = {tk, ms, vs};
        String[] cols = {"tkaam", "tmsg", "tvisit"};
        for (int ci = 0; ci < 3; ci++) {
            JSONArray arr = all[ci]; String col = cols[ci];
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject d = arr.getJSONObject(i).optJSONObject("document");
                if (d == null) continue;
                JSONObject f = d.optJSONObject("fields");
                if (f == null) continue;
                String nm = d.optString("name", ""), id = nm.substring(nm.lastIndexOf('/') + 1), key, txt;
                boolean ur = false;
                if (col.equals("tkaam")) {
                    Object st = dec(f.optJSONObject("st"));
                    if (st != null && !"open".equals(st) && !"".equals(st)) continue;
                    Object rj = dec(f.optJSONObject("rej")), t = dec(f.optJSONObject("t"));
                    boolean rej = Boolean.TRUE.equals(rj) || (rj instanceof Double && (Double) rj > 0);
                    ur = Boolean.TRUE.equals(dec(f.optJSONObject("urgent")));
                    String kk = id + (rej ? "~r" : "");
                    if (kdone.contains("," + kk + ",")) continue; // साथी ने "✅ हो गया" दबाया — विक्रम जी की मुहर तक गिनती/याद में नहीं
                    key = "k" + kk;
                    openN++; String tt = (ur ? "🚨 " : "") + (t == null ? "" : String.valueOf(t)); if (ur) tops.add(0, tt); else tops.add(tt);
                    kop.put(new JSONObject().put("k", kk).put("t", tt.length() > 90 ? tt.substring(0, 90) : tt).put("ur", ur));
                    txt = (ur ? "🚨 " : "") + (rej ? "↺ फिर देखें: " : "📋 ") + (t == null ? "नया काम" : String.valueOf(t));
                } else if (col.equals("tmsg")) {
                    if (!"d".equals(sv(f, "fr"))) continue;
                    long mat = 0; try { mat = Long.parseLong(sv(f, "at").replaceAll("\\..*", "")); } catch (Exception ignore) { }
                    if (now - mat > 36 * 3600000L) continue; // पुराना संदेश (ring वाली पूछ में सब आते हैं) — याद नहीं
                    key = "m" + id;
                    boolean clap = Boolean.TRUE.equals(dec(f.optJSONObject("clap")));
                    txt = (clap ? "👏 " : "💬 विक्रम जी: ") + sv(f, "t");
                    if (Boolean.TRUE.equals(dec(f.optJSONObject("ring"))) && now - mat < 12 * 3600000L && !ack.contains("," + id + ",")) { sirId = id; sirT = sv(f, "t"); }
                } else {
                    String vd = sv(f, "day");
                    if (vd.length() > 0 && vd.compareTo(td) < 0) continue;
                    vdays.add(vd);
                    key = "v" + id + sv(f, "mt"); txt = "🗺️ " + ("".equals(vd) ? "" : vd + " की ") + "विज़िट आ गई";
                }
                ns.append(key).append(",");
                if (!seen.contains("," + key + ",")) { cnt++; if (newT == null || ur) newT = txt; if (ur) urgent = true; }
            }
        }
        kp.edit().putString("kop", kop.toString()).putInt("kn", openN).apply();
        try { KaamBubble.update(this, openN, !tops.isEmpty() && tops.get(0).startsWith("🚨"), tops); } catch (Exception ignore) { }
        if (sirId != null) siren(sirId, sirT, kp);
        try { kEsc(kp, true); } catch (Exception ignore) { }
        if (night && !first) return;
        kp.edit().putString("seen", ns.toString()).putBoolean("init2", true).apply();
        /* 🗺️ योजना-6 (योजना-3 E6): विज़िट की तय याद — रात 8 बजे "कल की", सुबह 8:30 "आज की" (हर एक दिन में एक बार) */
        try {
            Calendar c = Calendar.getInstance(); int vh = c.get(Calendar.HOUR_OF_DAY), mn = c.get(Calendar.MINUTE);
            String vk = null, vt = null;
            if (vh == 20 && vdays.contains(tm)) { vk = tm + "pm"; vt = "🌙 कल की विज़िट तैयार है — रास्ता देख लीजिए"; }
            else if ((vh == 8 && mn >= 30 || vh == 9) && vdays.contains(td)) { vk = td + "am"; vt = "🗺️ आज की विज़िट — शुभ दिन! पहली यूनिट से शुरू करें"; }
            if (vk != null && !vk.equals(kp.getString("vrem", ""))) {
                kp.edit().putString("vrem", vk).apply();
                Notification.Builder vb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_TICK2) : new Notification.Builder(this);
                vb.setContentTitle(vt).setContentText("ऐप खोलें → मेरा दिन में सबसे ऊपर · समय पर सेवा, हमारी पहचान 🙏").setSmallIcon(R.mipmap.ic_launcher)
                        .setPriority(Notification.PRIORITY_HIGH).setVisibility(Notification.VISIBILITY_PUBLIC).setAutoCancel(true).setContentIntent(openApp(8, false))
                        .setCategory(Notification.CATEGORY_REMINDER).setLights(0xFFE0B03C, 600, 900);
                ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_REM + 3, vb.build());
                kplay(ktone, 1);
            }
        } catch (Exception ignore) { }
        /* 🔁 हर N मिनट याद (साथी चुने: 15/30/60/बंद; डिफ़ॉल्ट 30) — खुले काम हों तो ऊपर उतरती सूचना + चमक + धुन एक बार; रात 9–सुबह 7 नहीं.
         *  (डाक-घंटी के बाद पूरी पढ़ाई कम होती है, इसलिए याद की घड़ी अब kEsc के साथ हर चक्कर में — kRemind) */
        kp.edit().putLong("lblink", cnt > 0 || kp.getLong("lblink", 0) == 0 ? now : kp.getLong("lblink", 0)).apply();
        if (first || cnt == 0) return;
        String body = newT + (cnt > 1 ? "\n+ " + (cnt - 1) + " और" : "");
        String unseen = kUnseen(kp);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, urgent ? CH_REM : CH_TICK2) : new Notification.Builder(this);
        b.setContentTitle(urgent ? "🚨 ज़रूरी काम — हमारी टीम" : "हमारी टीम" + (cnt > 1 ? " · " + cnt + " नए" : ""))
                .setContentText(newT)
                .setStyle(new Notification.BigTextStyle().bigText(body + (unseen.length() > 0 ? "\n\n\"👁 देख लिया\" दबाएँ — विक्रम जी को पता चल जाएगा" : "")))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setPriority(urgent ? Notification.PRIORITY_MAX : Notification.PRIORITY_HIGH)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(openApp(7, false));
        if (unseen.length() > 0) {
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "👁 देख लिया",
                    PendingIntent.getService(this, 40, new Intent(this, OrderRingService.class).setAction(A_KACK).putExtra("ids", unseen), fl)).build());
        }
        if (urgent && !soft()) b.setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(openApp(8, false), true);
        else b.setCategory(Notification.CATEGORY_MESSAGE).setTimeoutAfter(6 * 3600000L);
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_REM + 1, b.build()); } catch (Exception ignore) { }
        kplay(ktone, urgent ? 3 : 2); /* पहले: ज़रूरी पर 40 से. की लूप घंटी — अब साथी की धुन 3 बार, रील रुके नहीं */
    }

    /** न देखे खुले कामों की चाबियाँ (कॉमा से) — "👁 देख लिया" बटन के लिए */
    private String kUnseen(SharedPreferences kp) {
        StringBuilder u = new StringBuilder();
        try {
            JSONArray op = new JSONArray(kp.getString("kop", "[]"));
            String seen = kp.getString("kseen", ","), done = kp.getString("kdone", ",");
            for (int i = 0; i < op.length(); i++) { String k = op.getJSONObject(i).optString("k"); if (k.length() == 0 || seen.contains("," + k + ",") || done.contains("," + k + ",")) continue; if (u.length() > 0) u.append(','); u.append(k); }
        } catch (Exception ignore) { }
        return u.toString();
    }

    /** ⏫ योजना-16: न देखे खुले काम पर ज़ोर की सीढ़ी (विक्रम जी: "जवाब न दें तो अच्छे लेवल की बीप")
     *  0 = आते ही (ऊपर वाली सूचना + धुन) · 1 = 10 मि (🚨 3) ऊँची सूचना + धुन 3 बार + कंपन · 2 = 25 मि (🚨 8) पूरी स्क्रीन + अलार्म (40 से.) · फिर हर 30 मि (🚨 15), कुल 8 सीढ़ी।
     *  सिर्फ़ 7–21 बजे, कॉल के बीच नहीं, दो बार के बीच कम से कम 5 मि। "👁 देख लिया" / ऐप में "मेरा दिन" खुला / कोई जवाब = रुके।
     *  हाल dev में (kun न देखे, kul सीढ़ी, kua कब से) → विक्रम जी के 📡 पन्ने और मालिक के फ़ोन (ownKaam) तक। देखे जा चुके कामों की धीमी याद = kblink (हर 30 मि)। */
    private void kEsc(SharedPreferences kp, boolean force) throws Exception {
        long now = System.currentTimeMillis();
        if (!force && now - kEscAt < 30000L) return;
        kEscAt = now;
        JSONArray op = new JSONArray(kp.getString("kop", "[]"));
        String seen = kp.getString("kseen", ","), done = kp.getString("kdone", ",");
        JSONObject st = new JSONObject(kp.getString("kst", "{}")), nst = new JSONObject();
        ArrayList<JSONObject> un = new ArrayList<>(), due = new ArrayList<>();
        int top = 0, kul = 0; long kua = 0;
        for (int i = 0; i < op.length(); i++) {
            JSONObject x = op.getJSONObject(i); String k = x.optString("k");
            if (k.length() == 0 || seen.contains("," + k + ",") || done.contains("," + k + ",")) continue;
            JSONArray s = st.optJSONArray(k);
            if (s == null) s = new JSONArray().put(now).put(0).put(now);
            nst.put(k, s); un.add(x);
            long f = s.getLong(0), w = s.getLong(2); int lv = s.getInt(1); boolean ur = x.optBoolean("ur");
            kul = Math.max(kul, lv); if (kua == 0 || f < kua) kua = f;
            long nx = lv == 0 ? f + (ur ? 3 : 10) * 60000L : lv == 1 ? Math.max(f + (ur ? 8 : 25) * 60000L, w + (ur ? 5 : 15) * 60000L) : w + (ur ? 15 : 30) * 60000L;
            if (lv < 8 && now >= nx) { due.add(x); top = Math.max(top, lv + 1); }
        }
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean go = !due.isEmpty() && hr >= 7 && hr < 21 && now - kp.getLong("kel", 0) >= 5 * 60000L && !inCall();
        if (go) {
            for (JSONObject x : due) { JSONArray s = nst.getJSONArray(x.optString("k")); s.put(1, s.getInt(1) + 1); s.put(2, now); kul = Math.max(kul, s.getInt(1)); }
        }
        kp.edit().putString("kst", nst.toString()).putInt("kun", un.size()).putInt("kul", un.isEmpty() ? 0 : kul).putLong("kua", kua).apply();
        if (un.isEmpty()) { try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID_KESC); } catch (Exception ignore) { } }
        if (go) { kp.edit().putLong("kel", now).apply(); kFire(un, top); }
        kRemind(kp, un.size());
    }

    private void kFire(ArrayList<JSONObject> un, int lv) {
        StringBuilder ids = new StringBuilder(), body = new StringBuilder();
        boolean urg = false;
        for (int i = 0; i < un.size(); i++) {
            JSONObject x = un.get(i);
            if (ids.length() > 0) ids.append(',');
            ids.append(x.optString("k"));
            if (x.optBoolean("ur")) urg = true;
            if (i < 4) body.append("• ").append(x.optString("t")).append("\n");
        }
        if (un.size() > 4) body.append("+ ").append(un.size() - 4).append(" और\n");
        boolean loud = lv >= 2 && !soft(); /* 🔕 योजना-23: नरम फ़ोन पर पूरी स्क्रीन/अलार्म नहीं */
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent ok = PendingIntent.getService(this, 41, new Intent(this, OrderRingService.class).setAction(A_KACK).putExtra("ids", ids.toString()), fl);
        String title = loud ? "🔔 " + un.size() + " काम आपका इंतज़ार कर रहे हैं — अभी तक नहीं देखे" : "👀 " + (urg ? "🚨 ज़रूरी — " : "") + un.size() + " काम अभी तक नहीं देखे";
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_REM) : new Notification.Builder(this);
        b.setContentTitle(title).setContentText(un.isEmpty() ? "हमारी टीम" : un.get(0).optString("t"))
                .setStyle(new Notification.BigTextStyle().bigText(body + "\n\"👁 देख लिया\" दबाएँ — विक्रम जी तक पहुँच जाएगा।" + (loud ? "" : " नहीं तो थोड़ी देर में अलार्म बजेगा।")))
                .setSmallIcon(R.mipmap.ic_launcher).setCategory(loud ? Notification.CATEGORY_ALARM : Notification.CATEGORY_REMINDER)
                .setPriority(loud ? Notification.PRIORITY_MAX : Notification.PRIORITY_HIGH).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(loud).setAutoCancel(!loud).setContentIntent(openApp(13, false)).setLights(0xFFE0B03C, 500, 500)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "👁 देख लिया", ok).build())
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "📋 खोलें", openApp(14, false)).build());
        if (loud) b.setFullScreenIntent(openApp(15, false), true);
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_KESC, b.build()); } catch (Exception ignore) { }
        /* 🔧 योजना-22 (कैलाश भाई का vivo: सूचना बंद → धुन बजती थी पर कुछ दिखता नहीं था): सूचना बंद हो और "ऊपर दिखाने" की अनुमति हो तो ऐप ख़ुद सामने खोलो */
        try {
            NotificationManager nmx = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            boolean nOff = Build.VERSION.SDK_INT >= 24 && !nmx.areNotificationsEnabled();
            if (nOff && Build.VERSION.SDK_INT >= 23 && android.provider.Settings.canDrawOverlays(this) && !inCall())
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Exception ignore) { }
        try { // बंद स्क्रीन 10 से. जगे — चमक दिखे
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (!pm.isInteractive()) { @SuppressWarnings("deprecation") PowerManager.WakeLock w = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "rasoi:kesc"); w.acquire(10000); }
        } catch (Exception ignore) { }
        if (loud) remSound(prefs(this).getString("tone", "t1"));
        else {
            kplay(prefs(this).getString("ktone", KT_FIX), 3);
            if (!soft()) try { if (vib != null) { long[] pat = new long[]{0, 400, 250, 400, 250, 400}; if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pat, -1)); else vib.vibrate(pat, -1); } } catch (Exception ignore) { }
        }
    }

    /** 🔁 देखे जा चुके (पर पूरे नहीं) कामों की धीमी याद — हर kblink मिनट (15/30/60/बंद, साथी चुने), रात 9–7 नहीं; न देखे हों तो सीढ़ी ही काफ़ी */
    private void kRemind(SharedPreferences kp, int unseen) {
        try {
            long now = System.currentTimeMillis();
            int kb = prefs(this).getInt("kblink", 30), hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            JSONArray op = new JSONArray(kp.getString("kop", "[]"));
            long lb = kp.getLong("lblink", 0);
            if (kb <= 0 || op.length() == 0 || unseen > 0 || hr < 7 || hr >= 21 || !kp.getBoolean("init2", false)) return;
            if (lb == 0) { kp.edit().putLong("lblink", now).apply(); return; }
            if (now - lb < kb * 60000L) return;
            kp.edit().putLong("lblink", now).apply();
            ArrayList<String> tops = new ArrayList<>();
            for (int i = 0; i < op.length(); i++) { String t = op.getJSONObject(i).optString("t"); if (t.startsWith("🚨")) tops.add(0, t); else tops.add(t); }
            StringBuilder bt = new StringBuilder();
            for (int i = 0; i < Math.min(3, tops.size()); i++) bt.append("• ").append(tops.get(i)).append("\n");
            Notification.Builder rb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_TICK2) : new Notification.Builder(this);
            rb.setContentTitle("📋 याद: आपके " + op.length() + " काम बाकी").setContentText(tops.isEmpty() ? "हमारी टीम के काम" : tops.get(0))
                    .setStyle(new Notification.BigTextStyle().bigText(bt.toString() + (op.length() > 3 ? "+ " + (op.length() - 3) + " और\n" : "") + "\nकाम होते ही \"✅ हो गया\" दबाएँ — विक्रम जी तक तुरंत पहुँचता है"))
                    .setSmallIcon(R.mipmap.ic_launcher).setPriority(Notification.PRIORITY_HIGH).setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setAutoCancel(true).setOnlyAlertOnce(false).setContentIntent(openApp(7, false)).setCategory(Notification.CATEGORY_REMINDER)
                    .setLights(0xFFE0B03C, 600, 900);
            if (Build.VERSION.SDK_INT >= 26) rb.setTimeoutAfter(kb * 60000L);
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_REM + 2, rb.build());
            kplay(prefs(this).getString("ktone", KT_FIX), 1);
        } catch (Exception ignore) { }
    }

    /** साथी ने देख लिया (सूचना का बटन / ऐप) — सीढ़ी रुके; write = tkr "seen" (विक्रम जी के 📥 में 👁) — बटन से आया हो तभी (ऐप ख़ुद लिखता है) */
    private void kAckDo(String ids, boolean write) {
        if (ids == null || ids.length() == 0) return;
        kMark(this, ids.split(","), false);
        SharedPreferences kp = getSharedPreferences("mr_tk", Context.MODE_PRIVATE);
        if (write || kUnseen(kp).length() == 0) {
            remStop(); kstop();
            try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID_KESC); } catch (Exception ignore) { }
        }
        try { kEsc(kp, true); } catch (Exception ignore) { }
        if (!write) return;
        try {
            String em = Fs.email(this);
            if (em.length() == 0) em = prefs(this).getString("em", "");
            long at = System.currentTimeMillis(); int i = 0;
            JSONArray w = new JSONArray();
            for (String k : ids.split(",")) {
                String kid = k.replace("~r", "");
                if (kid.length() == 0 || kid.length() > 80) continue;
                JSONObject f = new JSONObject().put("kid", Fs.str(kid)).put("em", Fs.str(em)).put("ans", Fs.str("seen")).put("at", Fs.intv(at)).put("by", Fs.str(Fs.name(this)));
                String did = (kid.length() > 60 ? kid.substring(0, 60) : kid) + "_n" + Long.toString(at + i++, 36);
                w.put(new JSONObject().put("update", new JSONObject().put("name", Fs.docPath(this, "tkr/" + did)).put("fields", f)).put("currentDocument", new JSONObject().put("exists", false)));
                if (w.length() >= 60) break;
            }
            if (w.length() > 0) Fs.commit(this, w);
        } catch (Exception ignore) { }
    }

    /** देखे / "हो गया" वाले कामों की सूची (ऐप में, ",a,b," — आख़िरी ~9 हज़ार अक्षर) — लौटाए: कुछ नया जुड़ा? */
    static synchronized boolean kMark(Context c, String[] ids, boolean done) {
        SharedPreferences kp = c.getSharedPreferences("mr_tk", Context.MODE_PRIVATE);
        String key = done ? "kdone" : "kseen", cur = kp.getString(key, ",");
        StringBuilder add = new StringBuilder();
        for (String k : ids) if (k != null && k.trim().length() > 0 && !cur.contains("," + k.trim() + ",") && add.indexOf("," + k.trim() + ",") < 0) add.append(k.trim()).append(',');
        if (add.length() == 0) return false;
        String nv = cur + add;
        if (nv.length() > 12000) nv = "," + nv.substring(nv.indexOf(',', nv.length() - 9000) + 1);
        kp.edit().putString(key, nv).apply();
        return true;
    }

    /** 👀 योजना-16 — मालिक का फ़ोन, हर 10 मि (8–21): dev/* पढ़ो (हर साथी का फ़ोन ख़ुद लिखता है)।
     *  सीढ़ी 2+ (अलार्म बज चुका) और 30 मि से न देखा → सूचना + 📞 (हर साथी 2 घंटे में एक बार) · फ़ोन 6 घंटे से चुप और खुले काम → दिन में एक बार। */
    private void ownKaam() throws Exception {
        long now = System.currentTimeMillis();
        if (now - okF < 10 * 60000L) return;
        okF = now;
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hr < 8 || hr >= 21) return;
        JSONArray arr = new JSONArray(Fs.runQuery(this, "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"dev\"}],\"limit\":80}}"));
        SharedPreferences kp = getSharedPreferences("mr_tk", Context.MODE_PRIVATE);
        String me = ""; try { me = Fs.uid(this); } catch (Exception ignore) { }
        String td = ymd(Calendar.getInstance());
        StringBuilder t = new StringBuilder(); String first = "", ph1 = ""; int n = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.getJSONObject(i).optJSONObject("document"); if (d == null) continue;
            JSONObject f = d.optJSONObject("fields"); if (f == null) continue;
            String nm = d.optString("name", ""), uid = nm.substring(nm.lastIndexOf('/') + 1);
            if (uid.equals(me) || "owner".equals(sv(f, "role"))) continue;
            long ts = 0, kua = 0; int kun = 0, kul = 0, kn = 0;
            try { ts = Long.parseLong(sv(f, "ts").replaceAll("\\..*", "")); kua = Long.parseLong(("0" + sv(f, "kua")).replaceAll("\\..*", "")); kun = Integer.parseInt("0" + sv(f, "kun")); kul = Integer.parseInt("0" + sv(f, "kul")); kn = Integer.parseInt("0" + sv(f, "kn")); } catch (Exception ignore) { }
            String who = sv(f, "name").length() > 0 ? sv(f, "name") : "साथी", ph = sv(f, "ph"), line = null;
            if (kun > 0 && kul >= 2 && kua > 0 && now - kua > 30 * 60000L && now - ts < 40 * 60000L) {
                if (now - kp.getLong("ow|" + uid, 0) < 2 * 3600000L) continue;
                kp.edit().putLong("ow|" + uid, now).apply();
                line = "👀 " + who + ": " + kun + " काम " + ((now - kua) / 60000L) + " मि से बिना देखे — उनके फ़ोन पर अलार्म बज चुका";
            } else if (kn > 0 && ts > 0 && now - ts > 6 * 3600000L && now - ts < 7 * 86400000L) {
                if (td.equals(kp.getString("od|" + uid, ""))) continue;
                kp.edit().putString("od|" + uid, td).apply();
                line = "📵 " + who + " का फ़ोन " + ((now - ts) / 3600000L) + " घंटे से चुप — " + kn + " काम खुले (ऐप/नेट/बैटरी देखें)";
            }
            if (line == null) continue;
            n++; t.append(line).append("\n"); if (first.length() == 0) first = line; if (ph1.length() == 0 && ph.matches("\\d{10}")) ph1 = ph;
        }
        if (n == 0) return;
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_TICK2) : new Notification.Builder(this);
        b.setContentTitle(n == 1 ? first : "👀 " + n + " साथी काम नहीं देख रहे").setContentText(n == 1 ? "कॉल करके पूछ लीजिए" : first)
                .setStyle(new Notification.BigTextStyle().bigText(t + "\nकॉल करके पूछ लीजिए · VBE मैनेजर → और → 📡 टीम तक पहुँच"))
                .setSmallIcon(R.mipmap.ic_launcher).setPriority(Notification.PRIORITY_HIGH).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true).setContentIntent(openApp(16, false)).setCategory(Notification.CATEGORY_REMINDER).setLights(0xFFDC2626, 500, 500);
        if (ph1.length() == 10) {
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + ph1)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "📞 कॉल", PendingIntent.getActivity(this, 17, dial, fl)).build());
        }
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_OWNK, b.build()); } catch (Exception ignore) { }
        /* 🔕 योजना-22: मालिक के फ़ोन पर कोई धुन/अलार्म नहीं — सिर्फ़ चुप सूचना (खोलें तब हाल) */
    }

    /** 🐕 पहरेदार: हर ~5 मि अगले 20 मि का अलार्म आगे खिसकाओ — सेवा मर जाए (फ़ोन ने मारी) तो अलार्म बजे → Boot फिर चालू करे (बैटरी-छूट वाले फ़ोन पर पक्का) */
    private void dog() {
        long now = System.currentTimeMillis();
        if (now - dogAt < 5 * 60000L) return;
        dogAt = now;
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = PendingIntent.getBroadcast(this, 42, new Intent(this, Boot.class).setAction(A_DOG), PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            long at = now + 20 * 60000L;
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); else am.set(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Exception ignore) { }
    }

    /** 🚨 योजना-9: विक्रम जी का सायरन वाला संदेश — पूरी स्क्रीन + अलार्म की आवाज़ (40 से.), "✅ देख लिया" तक हर 2 मिनट फिर */
    static final int NID_SIR = 4630;
    private void siren(String id, String t, SharedPreferences kp) {
        long now = System.currentTimeMillis(), last = kp.getLong("sl|" + id, 0);
        if (now - last < 120000L) return;
        kp.edit().putLong("sl|" + id, now).apply();
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent ok = PendingIntent.getService(this, 31, new Intent(this, OrderRingService.class).setAction(A_MACK).putExtra("mid", id), fl);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_REM) : new Notification.Builder(this);
        b.setContentTitle("🚨 विक्रम जी का ज़रूरी संदेश").setContentText(t)
                .setStyle(new Notification.BigTextStyle().bigText(t + "\n\n\"✅ देख लिया\" दबाएँ — नहीं दबाया तो विक्रम जी के फ़ोन पर अलार्म बजेगा"))
                .setSmallIcon(R.mipmap.ic_launcher).setCategory(Notification.CATEGORY_ALARM).setPriority(Notification.PRIORITY_MAX)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setContentIntent(openApp(9, true))
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "✅ देख लिया", ok).build());
        if (!soft()) b.setFullScreenIntent(openApp(10, true), true); /* 🔕 योजना-23 */
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_SIR, b.build()); } catch (Exception ignore) { }
        remSound(prefs(this).getString("tone", "t1"));
    }
    private void msgAck(String id, boolean write) {
        if (id == null) return;
        SharedPreferences kp = getSharedPreferences("mr_tk", Context.MODE_PRIVATE);
        String a = kp.getString("ack", ",");
        if (!a.contains("," + id + ",")) { String[] p = a.split(","); StringBuilder nb = new StringBuilder(","); for (int i = Math.max(0, p.length - 60); i < p.length; i++) if (p[i].length() > 0) nb.append(p[i]).append(","); nb.append(id).append(","); kp.edit().putString("ack", nb.toString()).apply(); }
        remStop();
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID_SIR); } catch (Exception ignore) { }
        if (!write) return;
        try {
            String uid = Fs.uid(this);
            JSONObject f = new JSONObject().put("m", Fs.str(id)).put("uid", Fs.str(uid)).put("by", Fs.str(Fs.name(this))).put("at", Fs.intv(System.currentTimeMillis()));
            Fs.commit(this, new JSONArray().put(new JSONObject().put("update", new JSONObject().put("name", Fs.docPath(this, "tkh/" + id + "_" + uid)).put("fields", f))));
        } catch (Exception ignore) { }
    }
    /** 🔕 योजना-22: मालिक के फ़ोन की हर सूचना चुप (CH_TICK2 = बिना आवाज़), पूरी स्क्रीन नहीं */
    private long ownBeepAt = 0;
    private void ownNote(String title, String text, int rq) {
        try {
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_TICK2) : new Notification.Builder(this);
            b.setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                    .setSmallIcon(R.mipmap.ic_launcher).setPriority(Notification.PRIORITY_DEFAULT).setAutoCancel(true).setContentIntent(openApp(rq, false));
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) b.setSound(null).setVibrate(null);
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_SIR + 1 + rq, b.build());
        } catch (Exception ignore) { }
    }
    /** 🔕 योजना-23: नरम फ़ोन = मालिक (wait>0) या जिसे डायरेक्टर ने "सिर्फ़ बीप" दिया (soft) — कोई सायरन/अलार्म/पूरी स्क्रीन नहीं */
    private boolean soft() { SharedPreferences p = prefs(this); return p.getBoolean("soft", false) || p.getInt("wait", 0) > 0; }
    private long chimeAt = 0;
    /** 🔔 iPhone जैसी साफ़ दो-सुर की छोटी घंटी (res/raw/chime, सूचना की आवाज़ पर) — 15 से. में एक बार */
    private void beep() {
        long t = System.currentTimeMillis(); if (t - chimeAt < 15000L || inCall()) return; chimeAt = t;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            android.content.res.AssetFileDescriptor fd = getResources().openRawResourceFd(R.raw.chime);
            mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength()); fd.close();
            mp.setOnCompletionListener(m -> { try { m.release(); } catch (Exception ignore) { } });
            mp.prepare(); mp.start();
        } catch (Exception e) {
            new Thread(() -> { android.media.ToneGenerator tg = null;
                try { tg = new android.media.ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80); tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 160); Thread.sleep(300); } catch (Exception ignore) { } finally { if (tg != null) try { tg.release(); } catch (Exception ignore) { } } }).start();
        }
    }
    /** 🚨 मालिक का फ़ोन: सायरन वाला संदेश 3 मिनट में किसी ने "देख लिया" नहीं किया → यहाँ अलार्म (एक बार) */
    private long owF = 0;
    private void ownWatch() throws Exception {
        long now = System.currentTimeMillis();
        if (now - owF < 60000L) return;
        owF = now;
        /* 📉 योजना-16: 3 घंटे की जगह 25 मि की खिड़की — 3 मि बाद वाला अलार्म इतने में बज चुका होता है; पढ़ाई कम */
        String q = "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"tmsg\"}],\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":\"at\"},\"op\":\"GREATER_THAN\",\"value\":{\"integerValue\":\"" + (now - 25 * 60000L) + "\"}}},\"limit\":100}}";
        JSONArray arr = new JSONArray(Fs.runQuery(this, q));
        SharedPreferences kp = getSharedPreferences("mr_tk", Context.MODE_PRIVATE);
        String esc = kp.getString("esc", ",");
        java.util.ArrayList<String[]> wait = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.getJSONObject(i).optJSONObject("document"); if (d == null) continue;
            JSONObject f = d.optJSONObject("fields"); if (f == null) continue;
            String nm = d.optString("name", ""), id = nm.substring(nm.lastIndexOf('/') + 1);
            if (!Boolean.TRUE.equals(dec(f.optJSONObject("ring"))) || !"d".equals(sv(f, "fr")) || esc.contains("," + id + ",")) continue;
            long at = 0; try { at = Long.parseLong(sv(f, "at").replaceAll("\\..*", "")); } catch (Exception ignore) { }
            if (now - at < 180000L) continue;
            wait.add(new String[]{id, sv(f, "to"), sv(f, "t")});
        }
        if (wait.isEmpty()) return;
        String q2 = "{\"structuredQuery\":{\"from\":[{\"collectionId\":\"tkh\"}],\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":\"at\"},\"op\":\"GREATER_THAN\",\"value\":{\"integerValue\":\"" + (now - 40 * 60000L) + "\"}}},\"limit\":300}}";
        JSONArray hs = new JSONArray(Fs.runQuery(this, q2));
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < hs.length(); i++) { JSONObject d = hs.getJSONObject(i).optJSONObject("document"); if (d != null && d.optJSONObject("fields") != null) seen.add(sv(d.optJSONObject("fields"), "m")); }
        StringBuilder who = new StringBuilder(); String txt = "";
        for (String[] w : wait) { esc = esc + w[0] + ","; if (seen.contains(w[0])) continue; if (who.length() > 0) who.append(", "); who.append(w[1].length() > 0 ? w[1] : "साथी"); txt = w[2]; }
        kp.edit().putString("esc", esc.length() > 3000 ? "," + esc.substring(esc.length() - 2000) : esc).apply();
        if (who.length() == 0) return;
        /* 🔕 योजना-22: पहले यहाँ पूरी स्क्रीन + अलार्म बजता था (विक्रम जी दफ़्तर में परेशान) — अब सिर्फ़ चुप सूचना */
        ownNote("⚠ " + who + " ने संदेश नहीं देखा", txt + " — कॉल करके पूछ लीजिए", 11);
    }

    private void fire(String key) {
        String[] x = rInfo.get(key);
        if (x == null) return;
        rOpen.put(key, System.currentTimeMillis());
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent dn = PendingIntent.getService(this, 21, new Intent(this, OrderRingService.class).setAction(A_RDONE).putExtra("key", key), fl);
        PendingIntent sz = PendingIntent.getService(this, 22, new Intent(this, OrderRingService.class).setAction(A_RSNZ).putExtra("key", key), fl);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CH_REM) : new Notification.Builder(this);
        b.setContentTitle("⏰ " + x[1])
                .setContentText("मारवाड़ रसोई · " + x[3] + " — काम देखकर \"✅ हो गया\" दबाएँ")
                .setStyle(new Notification.BigTextStyle().bigText(x[1] + "\n\nमारवाड़ रसोई · " + x[3] + " — देखकर \"✅ हो गया\" दबाएँ (डायरेक्टर को दिखता है)"))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setCategory(Notification.CATEGORY_ALARM)
                .setPriority(Notification.PRIORITY_MAX)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setContentIntent(openApp(5, false))
                .setFullScreenIntent(openApp(6, false), true)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "✅ हो गया", dn).build())
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "⏰ 10 मिनट बाद", sz).build());
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NID_REM, b.build()); } catch (Exception ignore) { }
        remSound(x[2]);
    }

    private synchronized void remSound(String t) {
        if (soft()) { beep(); return; } // 🔕 योजना-22/23: मालिक/नरम फ़ोन = सिर्फ़ एक घंटी, अलार्म नहीं
        remStop();
        try {
            int id = getResources().getIdentifier("order_" + t, "raw", getPackageName());
            Uri u = id != 0 ? Uri.parse("android.resource://" + getPackageName() + "/" + id) : tone();
            rmp = new MediaPlayer();
            rmp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            rmp.setDataSource(this, u);
            rmp.setLooping(true);
            rmp.prepare();
            remFocus = focusOn(false);
            rmp.start();
            if (vib != null) {
                long[] pat = new long[]{0, 500, 300, 500, 1500};
                if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pat, -1)); else vib.vibrate(pat, -1);
            }
        } catch (Exception e) { rmp = null; }
        h.postDelayed(new Runnable() { public void run() { remStop(); } }, 40000);
    }

    private synchronized void remStop() {
        try { if (rmp != null) { rmp.stop(); rmp.release(); } } catch (Exception ignore) { }
        rmp = null; focusOff(remFocus); remFocus = null;
    }

    /** ✅ हो गया / ⏰ बाद में / छूटा → rlog (डायरेक्टर देखे) */
    private void remAct(String key, String act) {
        if (key == null) return;
        String[] x = rInfo.get(key);
        rOpen.remove(key);
        remStop();
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NID_REM); } catch (Exception ignore) { }
        if ("snooze".equals(act)) rp(this).edit().putLong("z|" + key, System.currentTimeMillis() + 10 * 60000L).apply();
        if (x == null) return;
        try {
            JSONObject f = new JSONObject()
                    .put("rid", Fs.str(x[0])).put("t", Fs.str(x[1])).put("at", Fs.str(x[3])).put("act", Fs.str(act))
                    .put("by", Fs.str(Fs.name(this))).put("role", Fs.str(prefs(this).getString("role", "")))
                    .put("ts", Fs.intv(System.currentTimeMillis()));
            String id = "n" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1e6), 36);
            JSONArray w = new JSONArray().put(new JSONObject().put("update", new JSONObject().put("name", Fs.docPath(this, "rlog/" + id)).put("fields", f)));
            Fs.commit(this, w);
        } catch (Exception ignore) { }
    }

    /** 🎵 चुनी हुई धुन: t1..t10 (APK में res/raw/order_tN) या "sys" = फोन का अलार्म */
    private Uri tone() {
        String t = testTone != null ? testTone : prefs(this).getString("tone", "t1");
        if (t != null && t.matches("t\\d{1,2}")) {
            int id = getResources().getIdentifier("order_" + t, "raw", getPackageName());
            if (id != 0) return Uri.parse("android.resource://" + getPackageName() + "/" + id);
        }
        Uri u = null;
        try { u = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM); } catch (Exception ignore) { }
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        return u;
    }

    /* 🎧 योजना-4 (16-11, विक्रम जी: "साथी YouTube रील देखते हैं तो आवाज़ बंद हो जाती है"): हर आवाज़ से पहले फ़ोकस माँगो,
       बजते ही लौटाओ — छोटी धुन = "धीमा करो" (रील धीमी होकर फिर चले), अलार्म = "थोड़ी देर रुको" (फिर अपने-आप चले)। */
    private final AudioManager.OnAudioFocusChangeListener afl = new AudioManager.OnAudioFocusChangeListener() { public void onAudioFocusChange(int c) { } };
    private Object focusOn(boolean duck) {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            int g = duck ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK : AudioManager.AUDIOFOCUS_GAIN_TRANSIENT;
            if (Build.VERSION.SDK_INT >= 26) {
                android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(g)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(duck ? AudioAttributes.USAGE_NOTIFICATION : AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setOnAudioFocusChangeListener(afl).build();
                am.requestAudioFocus(r);
                return r;
            }
            am.requestAudioFocus(afl, duck ? AudioManager.STREAM_NOTIFICATION : AudioManager.STREAM_ALARM, g);
            return afl;
        } catch (Exception e) { return null; }
    }
    private void focusOff(Object r) {
        if (r == null) return;
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && r instanceof android.media.AudioFocusRequest) am.abandonAudioFocusRequest((android.media.AudioFocusRequest) r);
            else am.abandonAudioFocus(afl);
        } catch (Exception ignore) { }
    }
    private Object ringFocus, remFocus, talkFocus, kFocus;

    /** 🎵 काम की धुन (साथी ने चुनी: tick या t1..t20) — times बार, सूचना की आवाज़ में (फ़ोन साइलेंट = चुप), 20 से. से ज़्यादा नहीं */
    private MediaPlayer kmp;
    /* 🎵 योजना-17 (04-12, विक्रम जी): हर साथी के फ़ोन पर एक ही पक्की धुन "ऑर्डर-3", अच्छी (अलार्म) आवाज़ में — बदलने का विकल्प नहीं */
    static final String KT_FIX = "t3";
    private int kOldVol = -1;
    private synchronized void kplay(String t, final int times) {
        if (soft()) { beep(); return; } // 🔕 योजना-22/23: मालिक/नरम फ़ोन पर सिर्फ़ एक घंटी
        t = KT_FIX;
        try { if (kmp != null) { kmp.release(); kmp = null; } } catch (Exception ignore) { }
        focusOff(kFocus); kFocus = null; kvolBack();
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            int mx = am.getStreamMaxVolume(AudioManager.STREAM_ALARM), v = am.getStreamVolume(AudioManager.STREAM_ALARM), want = (int) Math.ceil(mx * 0.85);
            if (v < want && !ringing) { kOldVol = v; am.setStreamVolume(AudioManager.STREAM_ALARM, want, 0); }
        } catch (Exception ignore) { }
        try {
            int id = 0;
            if (t != null && t.matches("t\\d{1,2}")) id = getResources().getIdentifier("order_" + t, "raw", getPackageName());
            if (id == 0) id = getResources().getIdentifier("tick", "raw", getPackageName());
            if (id == 0) return;
            kFocus = focusOn(true);
            kmp = new MediaPlayer();
            kmp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            kmp.setDataSource(this, Uri.parse("android.resource://" + getPackageName() + "/" + id));
            kmp.prepare();
            final int[] left = {Math.max(1, times)};
            kmp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() { public void onCompletion(MediaPlayer m) {
                if (--left[0] > 0) { try { m.seekTo(0); m.start(); return; } catch (Exception ignore) { } }
                kstop(); } });
            kmp.start();
            h.postDelayed(new Runnable() { public void run() { kstop(); } }, 20000);
        } catch (Exception e) { kstop(); }
    }
    private synchronized void kstop() {
        try { if (kmp != null) { kmp.release(); } } catch (Exception ignore) { }
        kmp = null; focusOff(kFocus); kFocus = null; kvolBack();
    }
    private void kvolBack() {
        if (kOldVol < 0 || ringing) return;
        try { ((AudioManager) getSystemService(Context.AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_ALARM, kOldVol, 0); } catch (Exception ignore) { }
        kOldVol = -1;
    }

    private synchronized void startSound() {
        if (ringing) return;
        ringing = true;
        ringStart = System.currentTimeMillis();
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            int mx = am.getStreamMaxVolume(AudioManager.STREAM_ALARM), v = am.getStreamVolume(AudioManager.STREAM_ALARM);
            int want = (int) Math.ceil(mx * 0.85);
            if (prefs(this).getBoolean("loud", true) && v < want) { oldVol = v; am.setStreamVolume(AudioManager.STREAM_ALARM, want, 0); }
        } catch (Exception ignore) { }
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            mp.setDataSource(this, tone());
            mp.setLooping(true);
            mp.prepare();
            ringFocus = focusOn(false);
            mp.start();
        } catch (Exception e) {
            try { if (mp != null) mp.release(); } catch (Exception ignore) { }
            mp = null;
        }
        try {
            if (vib != null) {
                long[] pat = new long[]{0, 700, 400, 700, 400, 1200, 800};
                if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pat, 0), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
                else vib.vibrate(pat, 0);
            }
        } catch (Exception ignore) { }
    }

    private synchronized void stopSound() {
        ringing = false;
        try { if (mp != null) { mp.stop(); mp.release(); } } catch (Exception ignore) { }
        mp = null; focusOff(ringFocus); ringFocus = null;
        try { if (vib != null) vib.cancel(); } catch (Exception ignore) { }
        try {
            if (oldVol >= 0) { ((AudioManager) getSystemService(Context.AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_ALARM, oldVol, 0); oldVol = -1; }
        } catch (Exception ignore) { }
    }

    private void silenceAll() {
        for (String[] o : cur) silenced.add(o[0]);
        saveSil();
        pending = 0;
        stopSound();
        ringEnd = 0;
        cancelAlarm();
    }

    private void test() {
        List<String[]> l = new ArrayList<>();
        l.add(new String[]{"_test", "जाँच — घंटी ठीक है ✓", "0", ""});
        alarmNote(l);
        stopSound();
        startSound();
        h.postDelayed(new Runnable() { public void run() { testTone = null; if (pending == 0) { stopSound(); cancelAlarm(); } } }, 8000);
    }

    @Override
    public void onDestroy() {
        running = false;
        try { h.removeCallbacksAndMessages(null); } catch (Exception ignore) { }
        stopSound();
        remStop();
        cancelAlarm();
        try { th.quitSafely(); } catch (Exception ignore) { }
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception ignore) { }
        super.onDestroy();
    }

    /** फोन चालू होते ही / ऐप अपडेट के बाद — घंटी चालू थी तो फिर से */
    public static class Boot extends android.content.BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            try {
                // 📍 16-11: फ़ोन दोबारा चालू हो तो जगह वाली सेवा भी अपने-आप (साथी को कुछ नहीं करना)
                // 🔌 28-11 (योजना-13): फ़ोन चालू हुआ — दर्ज (बंद कब हुआ था, TrackService ने PWROFF लिखा)
                // 🐕 30-11 योजना-16: पहरेदार का अलार्म — जो सेवा चल रही हो उसे मत छेड़ो, सिर्फ़ मरी हुई फिर चालू
                boolean dog = A_DOG.equals(i.getAction());
                if (c.getSharedPreferences("mr_trk", Context.MODE_PRIVATE).getBoolean("on", false) && Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))
                    TrackService.append(c, System.currentTimeMillis() + ",PWRON");
                if (c.getSharedPreferences("mr_trk", Context.MODE_PRIVATE).getBoolean("on", false) && !(dog && TrackService.running))
                    try { androidx.core.content.ContextCompat.startForegroundService(c, new Intent(c, TrackService.class)); } catch (Exception ignore) { }
                if (!prefs(c).getBoolean("on", false)) return;
                if (dog && running) return;
                androidx.core.content.ContextCompat.startForegroundService(c, new Intent(c, OrderRingService.class));
            } catch (Exception ignore) { }
        }
    }
}
