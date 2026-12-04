package in.marwar.rasoi;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.Bundle;

import java.security.MessageDigest;

/**
 * 🔗 योजना-20: VBE मैनेजर (विक्रम जी का अपना ऐप, इसी फ़ोन पर) बिना पिन के रसोई से जुड़े।
 * सिर्फ़ तब जवाब: (1) माँगने वाला ऐप com.vbe.blocktimer हो, (2) उसकी चाबी (signing cert) वही हो,
 * (3) इस फ़ोन पर डायरेक्टर (role owner) लॉगिन हो। लॉगिन-चाबी फ़ोन से बाहर कहीं नहीं जाती — सिर्फ़ इसी फ़ोन के उस एक ऐप को।
 */
public class AuthShare extends Activity {
    static final String VBE_PKG = "com.vbe.blocktimer";
    static final String VBE_CERT = "FBAA6264F6331A10AF22CC0ACFDED7C2AC81644F0486BF79B41B0CCF90BE9398";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent out = new Intent();
        int code = RESULT_CANCELED;
        try {
            String caller = getCallingPackage();
            if (VBE_PKG.equals(caller) && certOk(caller)) {
                SharedPreferences rp = OrderRingService.prefs(this);
                String role = rp.getString("role", "");
                SharedPreferences fp = Fs.prefs(this);
                String rt = fp.getString("rt", ""), key = fp.getString("key", ""), pid = fp.getString("pid", "");
                if ("owner".equals(role) && rt.length() > 0 && pid.length() > 0) {
                    out.putExtra("rt", rt).putExtra("key", key).putExtra("pid", pid).putExtra("em", rp.getString("em", ""));
                    code = RESULT_OK;
                } else out.putExtra("why", rt.length() == 0 ? "nologin" : "notowner");
            } else out.putExtra("why", "caller");
        } catch (Exception e) { out.putExtra("why", "err"); }
        setResult(code, out);
        finish();
    }

    private boolean certOk(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                if (pi.signingInfo == null || pi.signingInfo.hasMultipleSigners()) return false;
                sigs = pi.signingInfo.getSigningCertificateHistory();
            } else {
                @SuppressWarnings("deprecation") PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            if (sigs == null) return false;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (Signature s : sigs) {
                byte[] d = md.digest(s.toByteArray());
                StringBuilder h = new StringBuilder();
                for (byte x : d) h.append(String.format("%02X", x));
                if (VBE_CERT.equals(h.toString())) return true;
            }
        } catch (Exception ignore) { }
        return false;
    }
}
