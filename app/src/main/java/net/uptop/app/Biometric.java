package net.uptop.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Sekirite avanse: debloke app la ak anprent / figi (biometrik solid Android).
 * Done biometrik yo PA JANM kite telefòn nan: Android verifye dwèt/figi a. Nou kenbe sèlman yon jeton
 * sèvè a bay, chifre ak yon kle Android Keystore ki mande biometrik chak fwa pou l itilize.
 */
final class Biometric {
    interface Result { void done(boolean ok, String value, String error); }

    private static final String KEY = "uptop_bio_key";

    private Biometric() { }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("uptop_bio", Context.MODE_PRIVATE); }

    /** "ok", "none" (pa gen anprent anrejistre), "unsupported". */
    static String availability(Context c) {
        if (Build.VERSION.SDK_INT < 30) return "unsupported";
        BiometricManager bm = c.getSystemService(BiometricManager.class);
        if (bm == null) return "unsupported";
        int r = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);
        if (r == BiometricManager.BIOMETRIC_SUCCESS) return "ok";
        if (r == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) return "none";
        return "unsupported";
    }

    static boolean enrolled(Context c) { return !sp(c).getString("ct", "").isEmpty(); }

    static void clear(Context c) {
        sp(c).edit().clear().apply();
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            ks.deleteEntry(KEY);
        } catch (Exception ignored) { /* pa gen kle */ }
    }

    private static SecretKey key(boolean create) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY)) return (SecretKey) ks.getKey(KEY, null);
        if (!create) return null;
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true);
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
        kg.init(b.build());
        return kg.generateKey();
    }

    private static void prompt(final Activity a, String title, String sub, Cipher cipher, final BiometricPrompt.AuthenticationCallback cb) {
        BiometricPrompt.Builder pb = new BiometricPrompt.Builder(a)
                .setTitle(title)
                .setSubtitle(sub)
                .setNegativeButton(a.getString(android.R.string.cancel), a.getMainExecutor(), (d, w) -> cb.onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "cancel"));
        if (Build.VERSION.SDK_INT >= 30) pb.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG);
        pb.build().authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(), a.getMainExecutor(), cb);
    }

    /** Aktive: kliyan an mete dwèt li, epi nou chifre jeton sèvè a. */
    static void enable(final Activity a, final String token, String title, String sub, final Result r) {
        try {
            clear(a);
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            prompt(a, title, sub, cipher, new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult res) {
                    try {
                        Cipher c = res.getCryptoObject().getCipher();
                        byte[] ct = c.doFinal(token.getBytes(StandardCharsets.UTF_8));
                        sp(a).edit().putString("ct", Base64.encodeToString(ct, Base64.NO_WRAP))
                                .putString("iv", Base64.encodeToString(c.getIV(), Base64.NO_WRAP)).apply();
                        r.done(true, "", "");
                    } catch (Exception e) {
                        clear(a);
                        r.done(false, "", "crypto");
                    }
                }
                @Override public void onAuthenticationError(int code, CharSequence msg) {
                    clear(a);
                    r.done(false, "", code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED ? "cancel" : String.valueOf(msg));
                }
            });
        } catch (Exception e) {
            clear(a);
            r.done(false, "", "unsupported");
        }
    }

    /** Debloke: kliyan an mete dwèt li, epi nou dechifre jeton an pou voye l bay sèvè a. */
    static void unlock(final Activity a, String title, String sub, final Result r) {
        try {
            String ct = sp(a).getString("ct", ""), iv = sp(a).getString("iv", "");
            SecretKey k = key(false);
            if (ct.isEmpty() || iv.isEmpty() || k == null) { r.done(false, "", "not_enrolled"); return; }
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            try {
                cipher.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            } catch (KeyPermanentlyInvalidatedException e) {
                clear(a);   // yon nouvo anprent te ajoute sou telefòn nan: fòk kliyan an reaktive l
                r.done(false, "", "invalidated");
                return;
            }
            final byte[] data = Base64.decode(ct, Base64.NO_WRAP);
            prompt(a, title, sub, cipher, new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult res) {
                    try {
                        byte[] pt = res.getCryptoObject().getCipher().doFinal(data);
                        r.done(true, new String(pt, StandardCharsets.UTF_8), "");
                    } catch (Exception e) {
                        r.done(false, "", "crypto");
                    }
                }
                @Override public void onAuthenticationError(int code, CharSequence msg) {
                    r.done(false, "", code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED ? "cancel" : String.valueOf(msg));
                }
            });
        } catch (Exception e) {
            r.done(false, "", "unsupported");
        }
    }
}
