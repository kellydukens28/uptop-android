package net.uptop.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Done app la kenbe sou telefòn nan (token aparèy, dènye notifikasyon, mòd tan reyèl). */
final class Prefs {
    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("uptop", Context.MODE_PRIVATE);
    }
    static String token(Context c) { return sp(c).getString("token", ""); }

    /** Kle sekrè aparèy la pou siyen lyen notifikasyon yo (lòt app pa ka konnen l). */
    static synchronized String intentKey(Context c) {
        String k = sp(c).getString("intent_key", "");
        if (k.length() < 32) {
            byte[] b = new byte[32];
            new java.security.SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            k = sb.toString();
            sp(c).edit().putString("intent_key", k).commit();
        }
        return k;
    }
    static void setToken(Context c, String t) {
        // Nouvo token = nouvo kont: nou rekòmanse kontè notifikasyon yo.
        sp(c).edit().putString("token", t == null ? "" : t).putLong("last_id", 0L).putBoolean("primed", false).apply();
    }
    static boolean primed(Context c) { return sp(c).getBoolean("primed", false); }
    static void setPrimed(Context c) { sp(c).edit().putBoolean("primed", true).apply(); }
    static long lastId(Context c) { return sp(c).getLong("last_id", 0L); }
    static void setLastId(Context c, long id) { sp(c).edit().putLong("last_id", id).apply(); }
    static boolean realtime(Context c) { return sp(c).getBoolean("realtime", false); }
    static void setRealtime(Context c, boolean on) { sp(c).edit().putBoolean("realtime", on).apply(); }
    static int interval(Context c) { return sp(c).getInt("interval", 30); }
    static void setInterval(Context c, int s) { sp(c).edit().putInt("interval", Math.max(15, Math.min(300, s))).apply(); }
    /** Lang itilizatè a (ht/fr/en) pou paj san koneksyon an. */
    static String lang(Context c) { return sp(c).getString("lang", ""); }
    static void setLang(Context c, String l) { if (l != null && l.matches("ht|fr|en")) sp(c).edit().putString("lang", l).apply(); }
    /** Konbyen segonn an aryè plan anvan app la mande PIN ankò (-1 = pa janm). */
    static int lockSeconds(Context c) { return sp(c).getInt("lock", 120); }
    static void setLockSeconds(Context c, int s) { sp(c).edit().putInt("lock", Math.max(-1, s)).apply(); }
    /** Otorizasyon kliyan an kite limen nan app la (kamera, mikwo, notif). Pa defo: wi. */
    static boolean permOn(Context c, String k) { return sp(c).getBoolean("perm_on_" + k, true); }
    static void setPermOn(Context c, String k, boolean on) { sp(c).edit().putBoolean("perm_on_" + k, on).apply(); }
    static boolean permAsked(Context c, String k) { return sp(c).getBoolean("perm_asked_" + k, false); }
    static void setPermAsked(Context c, String k) { sp(c).edit().putBoolean("perm_asked_" + k, true).apply(); }
    static long permSheetAt(Context c) { return sp(c).getLong("perm_sheet_at", 0L); }
    static void setPermSheetAt(Context c, long t) { sp(c).edit().putLong("perm_sheet_at", t).apply(); }
    private Prefs() {}
}
