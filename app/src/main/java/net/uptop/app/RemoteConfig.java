package net.uptop.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Konfigirasyon aparans a distans (Admin > App Android > Aparans): koulè splash, ba estati,
 * notifikasyon, tèks splash. App la telechaje l chak fwa li louvri epi li kenbe l pou pwochen fwa a,
 * kidonk chanjman yo aplike san rebuild.
 */
final class RemoteConfig {
    private RemoteConfig() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("uptop_rc", Context.MODE_PRIVATE); }

    private static JSONObject cached(Context c) {
        try { return new JSONObject(sp(c).getString("json", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    /** Koulè ki soti nan konfig la, oswa koulè ki konpile nan APK a. */
    static int color(Context c, String key, int fallbackRes) {
        String v = cached(c).optString(key, "");
        if (v.matches("^#[0-9A-Fa-f]{6}$")) {
            try { return Color.parseColor(v); } catch (Exception ignored) { /* fallback */ }
        }
        return c.getColor(fallbackRes);
    }

    static String text(Context c, String key, String fallback) {
        String v = cached(c).optString(key, "").trim();
        return v.isEmpty() ? fallback : v;
    }

    static int integer(Context c, String key, int fallback) { return cached(c).optInt(key, fallback); }

    /** Pèmisyon app la (Admin > App Android > Pèmisyon): "camera", "mic", "files", "kyc_external". */
    static boolean perm(Context c, String key, boolean fallback) {
        JSONObject p = cached(c).optJSONObject("perms");
        return p == null ? fallback : p.optBoolean(key, fallback);
    }

    /** true si yon sit ekstèn (egz. verifikasyon KYC Tranzak) gen dwa mande kamera a. */
    static boolean cameraHost(Context c, String host) {
        if (host == null || host.isEmpty()) return false;
        host = host.toLowerCase(java.util.Locale.ROOT);
        JSONObject p = cached(c).optJSONObject("perms");
        org.json.JSONArray a = p == null ? null : p.optJSONArray("camera_hosts");
        if (a == null) { a = new org.json.JSONArray(); a.put("tranzak.co"); }
        for (int i = 0; i < a.length(); i++) {
            String h = a.optString(i, "").trim().toLowerCase(java.util.Locale.ROOT);
            if (h.isEmpty()) continue;
            if (host.equals(h) || host.endsWith("." + h)) return true;
        }
        return false;
    }

    /** "dark" = ikòn fonse sou ba estati a (pou fon klè); "light" = ikòn blan. */
    static boolean darkStatusIcons(Context c) {
        String v = cached(c).optString("status_icons", "");
        if (v.equals("dark")) return true;
        if (v.equals("light")) return false;
        int col = color(c, "status_bg", R.color.splash_bg);
        double lum = (0.299 * Color.red(col) + 0.587 * Color.green(col) + 0.114 * Color.blue(col)) / 255.0;
        return lum > 0.6;
    }

    /** Telechaje dènye konfig la (rele l sou yon thread an aryè plan). Retounen true si li chanje. */
    static boolean refresh(Context c) {
        HttpURLConnection con = null;
        try {
            URL u = new URL(Api.base(c) + "/api/app/config.php");
            con = (HttpURLConnection) u.openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(15000);
            con.setRequestProperty("Accept", "application/json");
            con.setRequestProperty("User-Agent", "UpTopApp/" + BuildConfigHelper.version(c));
            if (con.getResponseCode() != 200) return false;
            BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null && sb.length() < 20000) sb.append(line);
            r.close();
            JSONObject j = new JSONObject(sb.toString());
            if (!j.optBoolean("success")) return false;
            JSONObject cfg = j.optJSONObject("config");
            if (cfg == null) return false;
            String s = cfg.toString();
            if (s.equals(sp(c).getString("json", ""))) return false;
            sp(c).edit().putString("json", s).apply();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (con != null) con.disconnect();
        }
    }
}
