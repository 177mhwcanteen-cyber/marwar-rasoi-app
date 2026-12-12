package in.marwar.rasoi;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import android.os.Build;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.util.Base64;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.getcapacitor.annotation.ActivityCallback;
import androidx.activity.result.ActivityResult;

import java.io.OutputStream;
import java.util.Set;
import java.util.UUID;

/**
 * सब्ज़ी एक्सप्रेस — ब्लूटूथ थर्मल प्रिंटर (ESC/POS, Bluetooth Classic SPP) और A4 प्रिंट/PDF।
 * JS: BtPrinter.list(), BtPrinter.print({address, data(base64)}), BtPrinter.printHtml({html, name})
 */
@CapacitorPlugin(
    name = "BtPrinter",
    permissions = {
        @Permission(alias = "bt", strings = { Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN }),
        @Permission(alias = "loc", strings = { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION }),
        @Permission(alias = "notif", strings = { Manifest.permission.POST_NOTIFICATIONS }),
        @Permission(alias = "mic", strings = { Manifest.permission.RECORD_AUDIO }),
        @Permission(alias = "cam", strings = { Manifest.permission.CAMERA })
    }
)
public class BtPrinterPlugin extends Plugin {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private WebView printView; // प्रिंट पूरा होने तक रखना ज़रूरी

    private boolean needPerm() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && getPermissionState("bt") != PermissionState.GRANTED;
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) getContext().getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    @PluginMethod
    public void list(PluginCall call) {
        if (needPerm()) { requestPermissionForAlias("bt", call, "afterPermList"); return; }
        doList(call);
    }

    @PermissionCallback
    private void afterPermList(PluginCall call) {
        if (needPerm()) { call.reject("Bluetooth की अनुमति नहीं मिली"); return; }
        doList(call);
    }

    @SuppressLint("MissingPermission")
    private void doList(PluginCall call) {
        BluetoothAdapter a = adapter();
        if (a == null) { call.reject("इस फोन में Bluetooth नहीं है"); return; }
        if (!a.isEnabled()) { call.reject("फोन का Bluetooth चालू करें"); return; }
        JSArray arr = new JSArray();
        Set<BluetoothDevice> bonded = a.getBondedDevices();
        if (bonded != null) for (BluetoothDevice d : bonded) {
            JSObject o = new JSObject();
            o.put("name", d.getName());
            o.put("address", d.getAddress());
            arr.put(o);
        }
        JSObject r = new JSObject();
        r.put("devices", arr);
        call.resolve(r);
    }

    @PluginMethod
    public void print(PluginCall call) {
        if (needPerm()) { requestPermissionForAlias("bt", call, "afterPermPrint"); return; }
        doPrint(call);
    }

    @PermissionCallback
    private void afterPermPrint(PluginCall call) {
        if (needPerm()) { call.reject("Bluetooth की अनुमति नहीं मिली"); return; }
        doPrint(call);
    }

    @SuppressLint("MissingPermission")
    private void doPrint(final PluginCall call) {
        final String address = call.getString("address");
        final String data = call.getString("data");
        if (address == null || data == null) { call.reject("प्रिंटर या डेटा नहीं"); return; }
        new Thread(() -> {
            BluetoothSocket s = null;
            try {
                BluetoothAdapter a = adapter();
                if (a == null || !a.isEnabled()) throw new Exception("फोन का Bluetooth चालू करें");
                // Android 12+ पर cancelDiscovery को BLUETOOTH_SCAN चाहिए — हम खोज करते ही नहीं, इसलिए न मिले तो छोड़ दो
                try { a.cancelDiscovery(); } catch (SecurityException ignore) {}
                BluetoothDevice dev = a.getRemoteDevice(address);
                byte[] bytes = Base64.decode(data, Base64.DEFAULT);
                try {
                    s = dev.createRfcommSocketToServiceRecord(SPP);
                    s.connect();
                } catch (Exception first) {
                    try { if (s != null) s.close(); } catch (Exception ignore) {}
                    s = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                    s.connect();
                }
                OutputStream out = s.getOutputStream();
                int chunk = 512;
                for (int i = 0; i < bytes.length; i += chunk) {
                    out.write(bytes, i, Math.min(chunk, bytes.length - i));
                    out.flush();
                    Thread.sleep(12);
                }
                Thread.sleep(400);
                call.resolve();
            } catch (Exception e) {
                call.reject("प्रिंटर से जुड़ नहीं पाए — प्रिंटर चालू है? " + e.getMessage());
            } finally {
                try { if (s != null) s.close(); } catch (Exception ignore) {}
            }
        }).start();
    }

    @PluginMethod
    public void printHtml(final PluginCall call) {
        final String html = call.getString("html", "");
        final String name = call.getString("name", "सब्ज़ी एक्सप्रेस रिपोर्ट");
        getActivity().runOnUiThread(() -> {
            try {
                WebView wv = new WebView(getActivity());
                wv.getSettings().setJavaScriptEnabled(false);
                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        PrintManager pm = (PrintManager) getActivity().getSystemService(Context.PRINT_SERVICE);
                        PrintDocumentAdapter ad = view.createPrintDocumentAdapter(name);
                        PrintAttributes attrs = new PrintAttributes.Builder()
                            .setMediaSize(PrintAttributes.MediaSize.ISO_A4).build();
                        pm.print(name, ad, attrs);
                        call.resolve();
                    }
                });
                printView = wv;
                wv.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null);
            } catch (Exception e) {
                call.reject("प्रिंट नहीं खुला: " + e.getMessage());
            }
        });
    }

    /** बिल PDF/फोटो बनाकर WhatsApp (या कोई भी ऐप) से भेजना। phone 10 अंक हो तो सीधे उसी नंबर की चैट खुलती है। */
    @PluginMethod
    public void shareFile(PluginCall call) {
        try {
            String b64 = call.getString("data");
            String name = call.getString("name", "bill").replaceAll("[^A-Za-z0-9_-]", "_");
            boolean pdf = Boolean.TRUE.equals(call.getBoolean("pdf", true));
            String phone = call.getString("phone", "");
            String text = call.getString("text", "");
            String mime = call.getString("mime", "");
            String ext = call.getString("ext", "").replaceAll("[^A-Za-z0-9]", "");
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            File dir = new File(getContext().getCacheDir(), "share");
            dir.mkdirs();
            File f;
            if (mime != null && !mime.isEmpty() && ext != null && !ext.isEmpty()) {
                f = new File(dir, name + "." + ext);
                FileOutputStream os = new FileOutputStream(f);
                os.write(bytes);
                os.close();
            } else if (pdf) {
                Bitmap bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                PdfDocument doc = new PdfDocument();
                PdfDocument.PageInfo pi = new PdfDocument.PageInfo.Builder(bm.getWidth(), bm.getHeight(), 1).create();
                PdfDocument.Page pg = doc.startPage(pi);
                pg.getCanvas().drawColor(Color.WHITE);
                pg.getCanvas().drawBitmap(bm, 0, 0, null);
                doc.finishPage(pg);
                f = new File(dir, name + ".pdf");
                FileOutputStream os = new FileOutputStream(f);
                doc.writeTo(os);
                os.close();
                doc.close();
            } else {
                f = new File(dir, name + ".png");
                FileOutputStream os = new FileOutputStream(f);
                os.write(bytes);
                os.close();
            }
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent it = new Intent(Intent.ACTION_SEND);
            it.setType(mime != null && !mime.isEmpty() ? mime : (pdf ? "application/pdf" : "image/png"));
            it.putExtra(Intent.EXTRA_STREAM, uri);
            if (text != null && !text.isEmpty()) it.putExtra(Intent.EXTRA_TEXT, text);
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (phone != null && phone.length() == 10) {
                it.putExtra("jid", "91" + phone + "@s.whatsapp.net");
                for (String pkg : new String[] { "com.whatsapp", "com.whatsapp.w4b" }) {
                    try {
                        it.setPackage(pkg);
                        getActivity().startActivity(it);
                        call.resolve();
                        return;
                    } catch (ActivityNotFoundException ignore) { }
                }
                it.setPackage(null);
                it.removeExtra("jid");
            }
            Intent ch = Intent.createChooser(it, "बिल भेजें");
            ch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(ch);
            call.resolve();
        } catch (Exception e) {
            call.reject("शेयर नहीं हुआ: " + e.getMessage());
        }
    }

    /* ================= 📍 गाड़ी की लोकेशन ================= */
    private boolean locOk() { return getPermissionState("loc") == PermissionState.GRANTED; }

    private boolean gpsOn() {
        android.location.LocationManager lm = (android.location.LocationManager) getContext().getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return false;
        try { return lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER); } catch (Exception e) { return false; }
    }

    private JSObject trackState() {
        JSObject o = new JSObject();
        o.put("perm", locOk());
        o.put("gps", gpsOn());
        o.put("running", TrackService.running);
        o.put("lastFix", TrackService.lastFix);
        return o;
    }

    @PluginMethod
    public void trackStatus(PluginCall call) { call.resolve(trackState()); }

    @PluginMethod
    public void trackStart(PluginCall call) {
        if (!locOk()) { requestPermissionForAlias("loc", call, "afterLoc"); return; }
        startTrack(call);
    }

    @PermissionCallback
    private void afterLoc(PluginCall call) {
        if (!locOk()) { call.resolve(trackState()); return; }
        if (Build.VERSION.SDK_INT >= 33 && getPermissionState("notif") != PermissionState.GRANTED) {
            requestPermissionForAlias("notif", call, "afterNotif");
            return;
        }
        startTrack(call);
    }

    @PermissionCallback
    private void afterNotif(PluginCall call) { startTrack(call); }

    private void startTrack(PluginCall call) {
        try {
            Intent it = new Intent(getContext(), TrackService.class);
            it.putExtra("name", call.getString("name", ""));
            getContext().getSharedPreferences("mr_trk", android.content.Context.MODE_PRIVATE).edit().putBoolean("on", true).apply(); // बूट/पहरेदार फिर चालू करें
            androidx.core.content.ContextCompat.startForegroundService(getContext(), it);
        } catch (Exception e) {
            JSObject o = trackState();
            o.put("error", String.valueOf(e.getMessage()));
            call.resolve(o);
            return;
        }
        call.resolve(trackState());
    }

    @PluginMethod
    public void trackStop(PluginCall call) {
        try { getContext().getSharedPreferences("mr_trk", android.content.Context.MODE_PRIVATE).edit().putBoolean("on", false).apply(); getContext().stopService(new Intent(getContext(), TrackService.class)); } catch (Exception ignore) { }
        call.resolve(trackState());
    }

    @PluginMethod
    public void trackDrain(PluginCall call) {
        JSObject o = trackState();
        o.put("data", TrackService.drain(getContext()));
        call.resolve(o);
    }

    @PluginMethod
    public void openLocationSettings(PluginCall call) {
        try {
            Intent it = new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getActivity().startActivity(it);
        } catch (Exception ignore) { }
        call.resolve();
    }

    /* ✉️ SMS ऐप खोलकर संदेश तैयार */
    @PluginMethod
    public void sms(PluginCall call) {
        try {
            Intent it = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + call.getString("phone", "")));
            it.putExtra("sms_body", call.getString("text", ""));
            getActivity().startActivity(it);
            call.resolve();
        } catch (Exception e) { call.reject("SMS नहीं खुला: " + e.getMessage()); }
    }

    /* कोई भी फाइल (जैसे AI वाली PDF) — base64 से बनाकर भेजना/सेव करना */
    @PluginMethod
    public void shareBytes(PluginCall call) {
        try {
            String name = call.getString("name", "file").replaceAll("[^A-Za-z0-9_.-]", "_");
            byte[] bytes = Base64.decode(call.getString("data", ""), Base64.DEFAULT);
            File dir = new File(getContext().getCacheDir(), "share");
            dir.mkdirs();
            File f = new File(dir, name);
            FileOutputStream os = new FileOutputStream(f);
            os.write(bytes);
            os.close();
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent it = new Intent(Intent.ACTION_SEND);
            it.setType(call.getString("mime", "application/pdf"));
            it.putExtra(Intent.EXTRA_STREAM, uri);
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent ch = Intent.createChooser(it, "PDF भेजें / सेव करें");
            ch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(ch);
            call.resolve();
        } catch (Exception e) { call.reject("फाइल नहीं बनी: " + e.getMessage()); }
    }

    /* टेक्स्ट फाइल (AI ऑडिट पैक) बनाकर भेजना/सेव करना */
    @PluginMethod
    public void shareText(PluginCall call) {
        try {
            String name = call.getString("name", "report").replaceAll("[^A-Za-z0-9_.-]", "_");
            File dir = new File(getContext().getCacheDir(), "share");
            dir.mkdirs();
            File f = new File(dir, name);
            FileOutputStream os = new FileOutputStream(f);
            os.write(call.getString("text", "").getBytes("UTF-8"));
            os.close();
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent it = new Intent(Intent.ACTION_SEND);
            it.setType(call.getString("mime", "text/plain"));
            it.putExtra(Intent.EXTRA_STREAM, uri);
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent ch = Intent.createChooser(it, "फाइल भेजें / सेव करें");
            ch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(ch);
            call.resolve();
        } catch (Exception e) { call.reject("फाइल नहीं बनी: " + e.getMessage()); }
    }

    /* ================= 🔔 ऑर्डर की घंटी (ऐप बंद हो तब भी) ================= */
    /* 📲 फोन की तैयारी (15-11-2026): एक बार में सब इजाज़तें — JS क्रम से पूछता है; हाल डायरेक्टर को dev/{uid} से (OrderRingService.health) */
    @PluginMethod
    public void permAll(PluginCall call) { call.resolve(OrderRingService.perms(getContext())); }

    @PluginMethod
    public void permAsk(PluginCall call) {
        String w = call.getString("what", "");
        if (("notif".equals(w) && Build.VERSION.SDK_INT >= 33) || "loc".equals(w) || "mic".equals(w) || "cam".equals(w)) {
            if (getPermissionState(w) != PermissionState.GRANTED) { requestPermissionForAlias(w, call, "afterPermAsk"); return; }
        }
        call.resolve(OrderRingService.perms(getContext()));
    }

    @PermissionCallback
    private void afterPermAsk(PluginCall call) { call.resolve(OrderRingService.perms(getContext())); }

    private JSObject ringState() {
        Context c = getContext();
        JSObject o = new JSObject();
        android.content.SharedPreferences p = OrderRingService.prefs(c);
        o.put("on", p.getBoolean("on", false));
        o.put("running", OrderRingService.running);
        o.put("ringing", OrderRingService.ringing);
        o.put("pending", OrderRingService.pending);
        o.put("lastOk", OrderRingService.lastOk);
        o.put("lastErr", OrderRingService.lastErr);
        o.put("checks", OrderRingService.checks);
        o.put("opened", OrderRingService.opened);
        o.put("notif", Build.VERSION.SDK_INT < 33 || getPermissionState("notif") == PermissionState.GRANTED);
        boolean bat = true;
        try {
            if (Build.VERSION.SDK_INT >= 23) bat = ((android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE)).isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (Exception ignore) { }
        o.put("battery", bat);
        boolean fsi = true;
        try {
            if (Build.VERSION.SDK_INT >= 34) fsi = ((android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).canUseFullScreenIntent();
        } catch (Exception ignore) { }
        o.put("fsi", fsi);
        boolean chOn = true;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                chOn = nm.areNotificationsEnabled();
                android.app.NotificationChannel ch = nm.getNotificationChannel(OrderRingService.CH_ALARM);
                if (ch != null && ch.getImportance() == android.app.NotificationManager.IMPORTANCE_NONE) chOn = false;
            }
        } catch (Exception ignore) { }
        o.put("chan", chOn);
        return o;
    }

    @PluginMethod
    public void ringStatus(PluginCall call) {
        JSObject o = ringState();
        if (call.getBoolean("consume", false)) OrderRingService.opened = false;
        call.resolve(o);
    }

    @PluginMethod
    public void ringStart(PluginCall call) {
        android.content.SharedPreferences.Editor e = OrderRingService.prefs(getContext()).edit();
        String rt = call.getString("rt", "");
        if (rt != null && rt.length() > 0) e.putString("rt", rt);
        e.putString("key", call.getString("key", ""));
        e.putString("pid", call.getString("pid", ""));
        e.putInt("every", call.getInt("every", 20));
        e.putInt("wait", call.getInt("wait", 0)); // मालिक: इतने सेकंड बाद ही घंटी
        e.putBoolean("ownLoud", call.getBoolean("ownLoud", false)); // 🔔 12-12: मालिक के फ़ोन पर भी पूरी घंटी (बीप नहीं)
        e.putBoolean("soft", call.getBoolean("soft", false)); // 🔕 योजना-23: सिर्फ़ एक घंटी, सायरन नहीं
        e.putInt("late", call.getInt("late", 0)); // 🔔 योजना-18: वेटर = मैनेजर इतने सेकंड में न उठाए तो ऑनलाइन/नए ऑर्डर पर भी घंटी
        e.putInt("open", call.getInt("open", -1));
        e.putInt("close", call.getInt("close", -1));
        e.putBoolean("loud", call.getBoolean("loud", true));
        e.putBoolean("orders", call.getBoolean("orders", true)); // वाइस शेफ: ऑर्डर की घंटी नहीं, सिर्फ़ रिमाइंडर
        e.putString("role", call.getString("role", ""));
        e.putString("em", call.getString("em", ""));
        e.putString("mhPid", call.getString("mhPid", "")); // 🛒 12-12: 177 कैंटीन का प्रोजेक्ट (pub/ot_ पढ़ने को)
        e.putString("mhKey", call.getString("mhKey", ""));
        e.putString("rk", call.getString("rk", "all")); // 🔔 all = हर ऑर्डर (मैनेजर) · call = सिर्फ़ टेबल की पुकार (वेटर) · none // 📋 हमारी टीम के काम: इस फोन वाले का लॉगिन (मोबाइल@marwar-rasoi.app)
        String tone = call.getString("tone", "");
        if (tone != null && tone.length() > 0) e.putString("tone", tone);
        String kt = call.getString("ktone", ""); // 🎵 साथी की काम की धुन (योजना-4)
        if (kt != null && kt.length() > 0) e.putString("ktone", kt);
        if (call.getData().has("kblink")) e.putInt("kblink", call.getInt("kblink", 30)); // 🔁 हर N मिनट याद, 0 = बंद
        e.putBoolean("on", true);
        e.apply();
        Fs.set(getContext(), rt, call.getString("key", ""), call.getString("pid", ""), call.getString("name", null));
        if (Build.VERSION.SDK_INT >= 33 && getPermissionState("notif") != PermissionState.GRANTED && call.getBoolean("ask", true)) {
            requestPermissionForAlias("notif", call, "afterRingNotif");
            return;
        }
        startRing(call, false);
    }

    @PermissionCallback
    private void afterRingNotif(PluginCall call) { startRing(call, false); }

    private void startRing(PluginCall call, boolean now) {
        try {
            Intent it = new Intent(getContext(), OrderRingService.class);
            if (now) it.putExtra("now", true);
            androidx.core.content.ContextCompat.startForegroundService(getContext(), it);
        } catch (Exception e) {
            JSObject o = ringState();
            o.put("error", String.valueOf(e.getMessage()));
            call.resolve(o);
            return;
        }
        call.resolve(ringState());
    }

    /** 🔑 लॉगिन की चाबी ऐप की निजी जगह में — ऐप बंद हो तब भी घंटी और लोकेशन Firestore से बात कर सकें */
    @PluginMethod
    public void authSet(PluginCall call) {
        Fs.set(getContext(), call.getString("rt", ""), call.getString("key", ""), call.getString("pid", ""), call.getString("name", null));
        JSObject o = new JSObject();
        o.put("ok", Fs.ready(getContext()));
        o.put("lastUp", TrackService.lastUp);
        o.put("upErr", TrackService.upErr);
        call.resolve(o);
    }

    @PluginMethod
    public void authClear(PluginCall call) {
        Fs.clear(getContext());
        call.resolve();
    }

    /** 🚨 योजना-9: वेब में "देख लिया" दबाया — APK की घंटी रोके (रसीद वेब लिख चुका) */
    @PluginMethod
    public void kAck(PluginCall call) {
        try {
            Intent it = new Intent(getContext(), OrderRingService.class).setAction(OrderRingService.A_MACK).putExtra("mid", call.getString("id", "")).putExtra("write", false);
            androidx.core.content.ContextCompat.startForegroundService(getContext(), it);
        } catch (Exception ignore) { }
        call.resolve();
    }

    /** ⏫ योजना-16: वेब ने काम दिखा दिए ("मेरा दिन" खुला) या साथी ने जवाब दिया — {ids:[चाबी], done:[चाबी]} (चाबी = tkaam id + "~r" अगर फिर खोला)।
     *  ids = देख लिया → ज़ोर की सीढ़ी रुके; done = "✅ हो गया" दबाया → विक्रम जी की मुहर तक गिनती/याद में नहीं। रसीद (tkr) वेब ख़ुद लिखता है। */
    @PluginMethod
    public void kSeen(PluginCall call) {
        boolean ch = false;
        try {
            java.util.ArrayList<String> ids = new java.util.ArrayList<>(), dn = new java.util.ArrayList<>();
            JSArray a = call.getArray("ids"), d = call.getArray("done");
            if (a != null) for (int i = 0; i < a.length(); i++) ids.add(a.getString(i));
            if (d != null) for (int i = 0; i < d.length(); i++) { dn.add(d.getString(i)); ids.add(d.getString(i)); }
            ch = OrderRingService.kMark(getContext(), ids.toArray(new String[0]), false);
            if (!dn.isEmpty()) ch = OrderRingService.kMark(getContext(), dn.toArray(new String[0]), true) || ch;
            if (ch && OrderRingService.running) {
                StringBuilder j = new StringBuilder(); for (String x : ids) { if (j.length() > 0) j.append(','); j.append(x); }
                Intent it = new Intent(getContext(), OrderRingService.class).setAction(OrderRingService.A_KACK).putExtra("ids", j.toString()).putExtra("write", false);
                androidx.core.content.ContextCompat.startForegroundService(getContext(), it);
            }
        } catch (Exception ignore) { }
        JSObject o = new JSObject(); o.put("ok", true); o.put("ch", ch);
        call.resolve(o);
    }

    /** 🫧 योजना-9: साथी का बबल — {on} सहेजे; अनुमति न हो और ask हो तो सेटिंग खोले। लौटाए {on, can} */
    @PluginMethod
    public void bubble(PluginCall call) {
        if (call.getData().has("on")) OrderRingService.prefs(getContext()).edit().putBoolean("bub", call.getBoolean("on", true)).apply();
        boolean can = KaamBubble.can(getContext());
        if (!can && call.getBoolean("ask", false) && Build.VERSION.SDK_INT >= 23) {
            try { Intent it = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + getContext().getPackageName())); it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); getContext().startActivity(it); } catch (Exception ignore) { }
        }
        if (!OrderRingService.prefs(getContext()).getBoolean("bub", true)) KaamBubble.hideNow();
        JSObject o = new JSObject(); o.put("on", OrderRingService.prefs(getContext()).getBoolean("bub", true)); o.put("can", can);
        call.resolve(o);
    }

    @PluginMethod
    public void ringStop(PluginCall call) {
        OrderRingService.prefs(getContext()).edit().putBoolean("on", false).remove("rt").apply();
        try { getContext().stopService(new Intent(getContext(), OrderRingService.class)); } catch (Exception ignore) { }
        call.resolve(ringState());
    }

    @PluginMethod
    public void ringSilence(PluginCall call) {
        if (OrderRingService.running) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(getContext(), new Intent(getContext(), OrderRingService.class).setAction(OrderRingService.A_SILENCE));
            } catch (Exception ignore) { }
        }
        OrderRingService.opened = false;
        call.resolve(ringState());
    }

    @PluginMethod
    public void ringTest(PluginCall call) {
        try {
            Intent ti = new Intent(getContext(), OrderRingService.class).setAction(OrderRingService.A_TEST);
            String tt = call.getString("tone", "");
            if (tt != null && tt.length() > 0) ti.putExtra("tone", tt);
            androidx.core.content.ContextCompat.startForegroundService(getContext(), ti);
        } catch (Exception e) { call.reject("घंटी नहीं बजी: " + e.getMessage()); return; }
        call.resolve(ringState());
    }

    /** 🔋 बैटरी बचत से छूट (नहीं तो कुछ फोन घंटी को सुला देते हैं) */
    @PluginMethod
    public void ringBattery(PluginCall call) {
        try {
            Intent it = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getContext().getPackageName()));
            getActivity().startActivity(it);
        } catch (Exception e) {
            try { getActivity().startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignore) { }
        }
        call.resolve(ringState());
    }

    /** 📱 लॉक-स्क्रीन पर पूरी स्क्रीन वाली सूचना (Android 14+) / सूचना की सेटिंग */
    @PluginMethod
    public void ringSettings(PluginCall call) {
        String what = call.getString("what", "notif");
        try {
            Intent it;
            if ("gps".equals(what)) {
                it = new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            } else if ("fsi".equals(what) && Build.VERSION.SDK_INT >= 34) {
                it = new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + getContext().getPackageName()));
            } else if (Build.VERSION.SDK_INT >= 26) {
                it = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getContext().getPackageName());
            } else {
                it = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getContext().getPackageName()));
            }
            getActivity().startActivity(it);
        } catch (Exception e) {
            try { getActivity().startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getContext().getPackageName()))); } catch (Exception ignore) { }
        }
        call.resolve(ringState());
    }

    /* ───── 🔒 योजना-18: निजी वॉकी ───── */
    /** 🎤 Google का बोलकर-लिखना (हिंदी) — लिखा हुआ + (जहाँ फ़ोन दे) आवाज़ AMR में; {text, a, mt} */
    @PluginMethod
    public void voice(PluginCall call) {
        try {
            Intent it = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            it.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            String lang = call.getString("lang", "hi-IN");
            it.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, lang);
            it.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
            it.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "बोलिए — हिंदी में लिखा जाएगा");
            it.putExtra("android.speech.extra.GET_AUDIO_FORMAT", "audio/AMR");
            it.putExtra("android.speech.extra.GET_AUDIO", true);
            startActivityForResult(call, it, "voiceRes");
        } catch (Exception e) { call.reject("no-voice"); }
    }
    @ActivityCallback
    private void voiceRes(PluginCall call, ActivityResult res) {
        if (call == null) return;
        JSObject o = new JSObject();
        try {
            Intent d = res.getData();
            if (res.getResultCode() != android.app.Activity.RESULT_OK || d == null) { o.put("text", ""); call.resolve(o); return; }
            java.util.ArrayList<String> L = d.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            o.put("text", L != null && L.size() > 0 ? L.get(0) : "");
            Uri u = d.getData();
            if (u != null) {
                try (java.io.InputStream in = getContext().getContentResolver().openInputStream(u)) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
                    while (in != null && (n = in.read(buf)) > 0 && bo.size() < 400000) bo.write(buf, 0, n);
                    if (bo.size() > 200) { o.put("a", Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP)); o.put("mt", "audio/amr"); o.put("d", Math.round(bo.size() / 1600.0)); }
                } catch (Exception ignore) { }
            }
        } catch (Exception e) { o.put("text", ""); }
        call.resolve(o);
    }
    private android.media.MediaPlayer vmp;
    /** ▶ निजी संदेश बजाना — कैश में अस्थायी फ़ाइल, बजते ही मिटा दी जाती है (कहीं सेव नहीं) */
    @PluginMethod
    public void vplay(PluginCall call) {
        vstopIn();
        try {
            byte[] raw = Base64.decode(call.getString("a", ""), Base64.DEFAULT);
            String mt = call.getString("mt", "");
            final File f = new File(getContext().getCacheDir(), "vm_" + System.nanoTime() + (mt.contains("amr") ? ".amr" : mt.contains("mp4") ? ".m4a" : mt.contains("ogg") ? ".ogg" : ".webm"));
            try (FileOutputStream os = new FileOutputStream(f)) { os.write(raw); }
            vmp = new android.media.MediaPlayer();
            vmp.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
            vmp.setDataSource(f.getAbsolutePath());
            vmp.prepare();
            f.delete();
            vmp.setOnCompletionListener(m -> vstopIn());
            vmp.start();
            call.resolve();
        } catch (Exception e) { vstopIn(); call.reject("play"); }
    }
    @PluginMethod
    public void vstop(PluginCall call) { vstopIn(); call.resolve(); }
    private void vstopIn() { try { if (vmp != null) vmp.release(); } catch (Exception ignore) { } vmp = null; }
    /** 📵 स्क्रीनशॉट/स्क्रीन-रिकॉर्ड बंद — निजी संदेश खुला रहे तब तक */
    @PluginMethod
    public void secure(PluginCall call) {
        final boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        getActivity().runOnUiThread(() -> {
            try { if (on) getActivity().getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); else getActivity().getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); } catch (Exception ignore) { }
        });
        call.resolve();
    }
}
