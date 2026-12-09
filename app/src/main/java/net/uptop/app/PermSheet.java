package net.uptop.app;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Fenèt "Otorizasyon app la" ki monte anba ekran an: kamera, mikwo ak notifikasyon, chak ak yon toggle.
 * - Limen: app la mande pèmisyon Android la (oswa louvri paramèt Android si li te refize pou tout tan).
 * - Etenn: app la sispann itilize l touswit; sou Android 13+ Android retire pèmisyon an tou lè app la fèmen.
 */
final class PermSheet {
    static final String CAMERA = "camera", MIC = "mic", NOTIF = "notif";
    static final int REQ = 47;

    interface Host {
        void permRequest(String[] perms, int code);
        boolean permVisible(String key);
        String tr(String ht, String fr, String en);
    }

    private final Activity act;
    private final Host host;
    private Dialog dialog;
    private LinearLayout rows;
    private String focus;
    private Runnable onClose;
    private String waitingKey;

    PermSheet(Activity a, Host h) { act = a; host = h; }

    boolean isShowing() { return dialog != null && dialog.isShowing(); }

    static String androidPerm(String key) {
        if (CAMERA.equals(key)) return Manifest.permission.CAMERA;
        if (MIC.equals(key)) return Manifest.permission.RECORD_AUDIO;
        if (NOTIF.equals(key)) return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.POST_NOTIFICATIONS : null;
        return null;
    }

    /** Android bay pèmisyon an? */
    static boolean sysGranted(Activity a, String key) {
        if (NOTIF.equals(key)) {
            if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
            try { return a.getSystemService(NotificationManager.class).areNotificationsEnabled(); } catch (Exception e) { return true; }
        }
        String p = androidPerm(key);
        return p == null || a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    /** Pèmisyon an disponib pou app la: Android bay li E kliyan an kite l limen. */
    static boolean usable(Activity a, String key) { return sysGranted(a, key) && Prefs.permOn(a, key); }

    /** Rezime pou sit la (meni Paramèt): {"camera":1,"mic":0,"notif":1} */
    String summaryJson() {
        StringBuilder sb = new StringBuilder("{");
        String[] keys = {CAMERA, MIC, NOTIF};
        boolean first = true;
        for (String k : keys) {
            if (!host.permVisible(k)) continue;
            if (!first) sb.append(',');
            sb.append('"').append(k).append("\":").append(usable(act, k) ? 1 : 0);
            first = false;
        }
        return sb.append('}').toString();
    }

    boolean anyOff() {
        for (String k : new String[]{CAMERA, MIC, NOTIF}) if (host.permVisible(k) && !usable(act, k)) return true;
        return false;
    }

    /** Montre fenèt la. focusKey: pèmisyon yon paj fèk mande (li make an ble). close: aksyon apre li fèmen. */
    void show(String focusKey, Runnable close) {
        if (act.isFinishing()) { if (close != null) close.run(); return; }
        if (isShowing()) {
            // Yon lòt aksyon ap tann: nou kenbe tou de
            final Runnable prev = onClose; final Runnable next = close;
            onClose = new Runnable() { @Override public void run() { if (prev != null) prev.run(); if (next != null) next.run(); } };
            focus = focusKey; refresh();
            return;
        }
        focus = focusKey;
        onClose = close;
        Prefs.setPermSheetAt(act, System.currentTimeMillis());
        dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(build());
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) {
                Runnable r = onClose; onClose = null; dialog = null; waitingKey = null;
                if (r != null) r.run();
            }
        });
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.45f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
        }
        dialog.show();
    }

    void dismiss() { if (isShowing()) dialog.dismiss(); }

    /** Rele apre onRequestPermissionsResult oswa onResume (retou soti nan paramèt Android). */
    void refresh() {
        if (!isShowing() || rows == null) return;
        fillRows();
        // Pèmisyon yon paj t ap tann lan fèk bay: nou fèmen fenèt la pou paj la kontinye.
        if (waitingKey != null && waitingKey.equals(focus) && usable(act, waitingKey)) {
            waitingKey = null;
            rows.postDelayed(new Runnable() { @Override public void run() { dismiss(); } }, 450);
        }
    }

    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, act.getResources().getDisplayMetrics()); }

    private View build() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        box.setBackground(bg);

        View grab = new View(act);
        GradientDrawable gb = new GradientDrawable(); gb.setColor(Color.parseColor("#D7DDE8")); gb.setCornerRadius(dp(3));
        grab.setBackground(gb);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(42), dp(5));
        glp.gravity = Gravity.CENTER_HORIZONTAL; glp.bottomMargin = dp(12);
        box.addView(grab, glp);

        // Tit + bouton X
        FrameLayout head = new FrameLayout(act);
        TextView t = new TextView(act);
        t.setText(host.tr("Otorizasyon app la", "Autorisations de l'app", "App permissions"));
        t.setTextColor(Color.parseColor("#0F172A")); t.setTextSize(19); t.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.START));
        TextView x = new TextView(act);
        x.setText("✕"); x.setTextSize(16); x.setTextColor(Color.parseColor("#334155")); x.setGravity(Gravity.CENTER);
        GradientDrawable xb = new GradientDrawable(); xb.setShape(GradientDrawable.OVAL); xb.setColor(Color.parseColor("#EEF2F7"));
        x.setBackground(xb);
        x.setContentDescription(host.tr("Fèmen", "Fermer", "Close"));
        x.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dismiss(); } });
        head.addView(x, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER_VERTICAL | Gravity.END));
        box.addView(head);

        TextView sub = new TextView(act);
        sub.setText(host.tr("Chwazi sa UpTop ka itilize sou telefòn ou. Ou ka chanje sa nenpòt lè nan Pwofil → Sekirite → Otorizasyon app la.",
                "Choisissez ce qu'UpTop peut utiliser. Modifiable à tout moment dans Profil → Sécurité → Autorisations.",
                "Choose what UpTop can use. You can change this anytime in Profile → Security → App permissions."));
        sub.setTextColor(Color.parseColor("#64748B")); sub.setTextSize(13); sub.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2); slp.topMargin = dp(6); slp.bottomMargin = dp(14);
        box.addView(sub, slp);

        rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(act);
        sc.addView(rows);
        box.addView(sc, new LinearLayout.LayoutParams(-1, -2));
        fillRows();

        TextView sys = new TextView(act);
        sys.setText(host.tr("Louvri paramèt Android app la", "Ouvrir les paramètres Android de l'app", "Open Android app settings"));
        sys.setTextColor(Color.parseColor("#1F5EFF")); sys.setTextSize(13); sys.setTypeface(Typeface.DEFAULT_BOLD);
        sys.setGravity(Gravity.CENTER); sys.setPadding(0, dp(12), 0, dp(4));
        sys.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openAppSettings(); } });
        box.addView(sys, new LinearLayout.LayoutParams(-1, -2));

        TextView done = new TextView(act);
        done.setText(host.tr("Fini", "Terminé", "Done"));
        done.setTextColor(Color.WHITE); done.setTextSize(15); done.setTypeface(Typeface.DEFAULT_BOLD); done.setGravity(Gravity.CENTER);
        GradientDrawable db = new GradientDrawable(); db.setColor(Color.parseColor("#1B2178")); db.setCornerRadius(dp(14));
        done.setBackground(db);
        done.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dismiss(); } });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(50)); dlp.topMargin = dp(10);
        box.addView(done, dlp);
        return box;
    }

    private void fillRows() {
        rows.removeAllViews();
        if (host.permVisible(CAMERA)) addRow(CAMERA, "📷",
                host.tr("Kamera", "Caméra", "Camera"),
                host.tr("Foto pyès idantite ak selfi pou KYC ak verifikasyon kat la", "Photo de la pièce et selfie (KYC, vérification de carte)", "ID photo and selfie for KYC and card verification"));
        if (host.permVisible(MIC)) addRow(MIC, "🎙️",
                host.tr("Mikwo", "Micro", "Microphone"),
                host.tr("Mesaj vokal nan sipò ak chat yo", "Messages vocaux (support, chat)", "Voice messages in support and chat"));
        addRow(NOTIF, "🔔",
                host.tr("Notifikasyon", "Notifications", "Notifications"),
                host.tr("Depo, retrè, transfè, kat ak lòt alèt enpòtan", "Dépôts, retraits, transferts, carte et alertes", "Deposits, withdrawals, transfers, card and alerts"));
    }

    private void addRow(final String key, String emoji, String title, String desc) {
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(12), dp(12), dp(12));
        boolean hl = key.equals(focus);
        GradientDrawable rb = new GradientDrawable();
        rb.setCornerRadius(dp(16));
        rb.setColor(Color.parseColor(hl ? "#F2F6FF" : "#FFFFFF"));
        rb.setStroke(dp(hl ? 2 : 1), Color.parseColor(hl ? "#1F5EFF" : "#E3E9F5"));
        r.setBackground(rb);

        TextView ic = new TextView(act);
        ic.setText(emoji); ic.setTextSize(19); ic.setGravity(Gravity.CENTER);
        GradientDrawable ib = new GradientDrawable(); ib.setCornerRadius(dp(12)); ib.setColor(Color.parseColor("#EEF3FF"));
        ic.setBackground(ib);
        r.addView(ic, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout tx = new LinearLayout(act);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(8), 0);
        TextView a = new TextView(act);
        a.setText(title); a.setTextSize(15); a.setTypeface(Typeface.DEFAULT_BOLD); a.setTextColor(Color.parseColor("#0F172A"));
        tx.addView(a);
        TextView b = new TextView(act);
        boolean sysOk = sysGranted(act, key), on = sysOk && Prefs.permOn(act, key);
        String state = on ? "" : (!Prefs.permOn(act, key) ? host.tr(" · Etenn", " · Désactivé", " · Off")
                : (Prefs.permAsked(act, key) && blocked(key) ? host.tr(" · Bloke nan Android", " · Bloqué dans Android", " · Blocked in Android") : host.tr(" · Poko otorize", " · Pas encore autorisé", " · Not allowed yet")));
        b.setText(desc + state); b.setTextSize(12); b.setTextColor(Color.parseColor("#64748B"));
        tx.addView(b);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));

        final Switch sw = new Switch(act);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton v, boolean checked) { toggle(key, checked); }
        });
        r.addView(sw);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { sw.toggle(); } });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        rows.addView(r, lp);
    }

    /** Moun nan te refize "pou tout tan": Android pa montre fenèt pèmisyon an ankò. */
    private boolean blocked(String key) {
        String p = androidPerm(key);
        if (p == null) return NOTIF.equals(key) && !sysGranted(act, key);
        return !sysGranted(act, key) && !act.shouldShowRequestPermissionRationale(p);
    }

    private void toggle(String key, boolean on) {
        Prefs.setPermOn(act, key, on);
        if (on) {
            if (!sysGranted(act, key)) {
                String p = androidPerm(key);
                if (p == null || (Prefs.permAsked(act, key) && blocked(key))) { waitingKey = key; openAppSettings(); }
                else { Prefs.setPermAsked(act, key); waitingKey = key; host.permRequest(new String[]{p}, REQ); }
            }
        } else {
            // Android 13+: retire pèmisyon an nèt lè app la fèmen (app la deja sispann itilize l touswit).
            String p = androidPerm(key);
            if (Build.VERSION.SDK_INT >= 33 && p != null && sysGranted(act, key)) {
                try { act.revokeSelfPermissionOnKill(p); } catch (Exception ignored) { }
            }
        }
        rows.post(new Runnable() { @Override public void run() { refresh(); } });
    }

    void openAppSettings() {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 26 && NOTIF.equals(waitingKey)) {
                i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, act.getPackageName());
            } else {
                i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.getPackageName()));
            }
            act.startActivity(i);
        } catch (Exception ignored) { }
    }
}
