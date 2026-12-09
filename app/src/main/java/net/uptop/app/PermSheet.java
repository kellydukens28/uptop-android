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
import android.widget.ImageView;
import android.widget.Toast;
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

    /** Kamera ak mikwo obligatwa: kliyan an pa ka etenn yo nan app la. */
    static boolean mandatory(String key) { return CAMERA.equals(key) || MIC.equals(key); }

    /** Pèmisyon an disponib pou app la: Android bay li (E kliyan an kite l limen, pou sa ki opsyonèl). */
    static boolean usable(Activity a, String key) { return sysGranted(a, key) && (mandatory(key) || Prefs.permOn(a, key)); }

    /** Gen yon otorizasyon obligatwa ki manke? */
    boolean missingRequired() {
        for (String k : new String[]{CAMERA, MIC}) if (host.permVisible(k) && !sysGranted(act, k)) return true;
        return false;
    }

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

    private TextView doneBtn, warn;

    private ImageView icon(int res, String color, int sizeDp) {
        ImageView v = new ImageView(act);
        v.setImageResource(res);
        v.setColorFilter(Color.parseColor(color));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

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

        FrameLayout head = new FrameLayout(act);
        TextView t = new TextView(act);
        t.setText(host.tr("Otorizasyon app la", "Autorisations de l'app", "App permissions"));
        t.setTextColor(Color.parseColor("#0F172A")); t.setTextSize(19); t.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.START));
        FrameLayout x = new FrameLayout(act);
        GradientDrawable xb = new GradientDrawable(); xb.setShape(GradientDrawable.OVAL); xb.setColor(Color.parseColor("#EEF2F7"));
        x.setBackground(xb);
        x.setContentDescription(host.tr("Fèmen", "Fermer", "Close"));
        ImageView xi = icon(R.drawable.ic_perm_close, "#334155", 18);
        x.addView(xi, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        x.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dismiss(); } });
        head.addView(x, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER_VERTICAL | Gravity.END));
        box.addView(head);

        TextView sub = new TextView(act);
        sub.setText(host.tr("Kamera ak mikwo obligatwa pou sèvis UpTop yo mache byen. Men poukisa nou bezwen chak otorizasyon. Ou ka wè fenèt sa a ankò nan Pwofil → Sekirite → Otorizasyon app la.",
                "La caméra et le micro sont obligatoires pour le bon fonctionnement d'UpTop. Voici pourquoi. Retrouvez cette fenêtre dans Profil → Sécurité → Autorisations.",
                "Camera and microphone are required for UpTop to work properly. Here is why. Find this window again in Profile → Security → App permissions."));
        sub.setTextColor(Color.parseColor("#64748B")); sub.setTextSize(13); sub.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2); slp.topMargin = dp(6); slp.bottomMargin = dp(14);
        box.addView(sub, slp);

        rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(act);
        sc.addView(rows);
        int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.52f);
        box.addView(sc, new LinearLayout.LayoutParams(-1, -2));
        sc.getLayoutParams().height = -2;
        sc.post(new Runnable() { @Override public void run() { if (sc.getHeight() > maxH) { sc.getLayoutParams().height = maxH; sc.requestLayout(); } } });

        warn = new TextView(act);
        warn.setTextSize(12.5f); warn.setTextColor(Color.parseColor("#B45309")); warn.setLineSpacing(0, 1.1f);
        warn.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable wb = new GradientDrawable(); wb.setColor(Color.parseColor("#FFF7E6")); wb.setCornerRadius(dp(12)); wb.setStroke(dp(1), Color.parseColor("#FDE3B0"));
        warn.setBackground(wb);
        warn.setText(host.tr("San kamera ak mikwo, ou pa p ka fè KYC, verifye kat ou, voye foto oswa mesaj vokal.",
                "Sans caméra ni micro, impossible de faire le KYC, vérifier la carte, envoyer des photos ou des messages vocaux.",
                "Without camera and microphone you cannot do KYC, verify your card, send photos or voice messages."));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2); wlp.topMargin = dp(2);
        box.addView(warn, wlp);

        LinearLayout sys = new LinearLayout(act);
        sys.setOrientation(LinearLayout.HORIZONTAL); sys.setGravity(Gravity.CENTER);
        sys.setPadding(0, dp(12), 0, dp(4));
        sys.addView(icon(R.drawable.ic_perm_settings, "#1F5EFF", 16));
        TextView st = new TextView(act);
        st.setText(host.tr("Paramèt Android app la", "Paramètres Android de l'app", "Android app settings"));
        st.setTextColor(Color.parseColor("#1F5EFF")); st.setTextSize(13); st.setTypeface(Typeface.DEFAULT_BOLD); st.setPadding(dp(6), 0, 0, 0);
        sys.addView(st);
        sys.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { waitingKey = null; openAppSettings(); } });
        box.addView(sys, new LinearLayout.LayoutParams(-1, -2));

        doneBtn = new TextView(act);
        doneBtn.setTextColor(Color.WHITE); doneBtn.setTextSize(15); doneBtn.setTypeface(Typeface.DEFAULT_BOLD); doneBtn.setGravity(Gravity.CENTER);
        GradientDrawable db = new GradientDrawable(); db.setColor(Color.parseColor("#1B2178")); db.setCornerRadius(dp(14));
        doneBtn.setBackground(db);
        doneBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (missingRequired()) requestRequired(); else dismiss(); }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(50)); dlp.topMargin = dp(10);
        box.addView(doneBtn, dlp);
        fillRows();
        return box;
    }

    /** Bouton anba a: mande tout otorizasyon obligatwa ki manke yo an menm tan. */
    private void requestRequired() {
        java.util.ArrayList<String> ask = new java.util.ArrayList<>();
        boolean blockedAny = false;
        for (String k : new String[]{CAMERA, MIC}) {
            if (!host.permVisible(k) || sysGranted(act, k)) continue;
            if (Prefs.permAsked(act, k) && blocked(k)) { blockedAny = true; continue; }
            Prefs.setPermAsked(act, k);
            ask.add(androidPerm(k));
        }
        if (!ask.isEmpty()) host.permRequest(ask.toArray(new String[0]), REQ);
        else if (blockedAny) {
            Toast.makeText(act, host.tr("Otorize Kamera ak Mikwo nan Pèmisyon yo", "Autorisez Caméra et Micro dans Autorisations", "Allow Camera and Microphone under Permissions"), Toast.LENGTH_LONG).show();
            waitingKey = null; openAppSettings();
        }
    }

    private void fillRows() {
        rows.removeAllViews();
        if (host.permVisible(CAMERA)) addRow(CAMERA, R.drawable.ic_perm_camera,
                host.tr("Kamera", "Caméra", "Camera"),
                host.tr("• Pran foto pyès idantite ou ak yon selfi pou KYC UpTop.\n• Verifikasyon idantite pou Kat Vityèl ou.\n• Voye foto: prèv peman, kapti pou sipò.\nKamera a louvri SÈLMAN lè ou peze yon bouton pou sa. UpTop pa janm pran foto oswa filme w san ou pa konnen.",
                        "• Photo de votre pièce d'identité et selfie pour le KYC UpTop.\n• Vérification d'identité pour votre Carte virtuelle.\n• Envoi de photos : preuve de paiement, captures pour le support.\nLa caméra s'ouvre UNIQUEMENT quand vous appuyez sur un bouton prévu pour cela.",
                        "• Photo of your ID and a selfie for UpTop KYC.\n• Identity verification for your Virtual card.\n• Sending photos: payment proof, screenshots for support.\nThe camera opens ONLY when you tap a button for it. UpTop never takes photos or films you without your knowledge."));
        if (host.permVisible(MIC)) addRow(MIC, R.drawable.ic_perm_mic,
                host.tr("Mikwo", "Micro", "Microphone"),
                host.tr("• Voye mesaj vokal bay ekip sipò a (tikè).\n• Mesaj vokal nan chat jwèt yo ak chat ekip la.\n• Kèk etap verifikasyon idantite ka mande l.\nMikwo a limen SÈLMAN pandan w ap anrejistre. Anyen pa anrejistre san ou pa peze bouton an.",
                        "• Messages vocaux au support (tickets).\n• Messages vocaux dans les chats de jeux et d'équipe.\n• Certaines étapes de vérification d'identité peuvent l'exiger.\nLe micro s'active UNIQUEMENT pendant l'enregistrement.",
                        "• Voice messages to the support team (tickets).\n• Voice messages in game and team chats.\n• Some identity verification steps may need it.\nThe microphone is on ONLY while you record. Nothing is recorded unless you press the button."));
        addRow(NOTIF, R.drawable.ic_perm_notif,
                host.tr("Notifikasyon", "Notifications", "Notifications"),
                host.tr("• Konfimasyon depo, retrè ak transfè ou yo.\n• Alèt sekirite: koneksyon sou yon lòt aparèy, chanjman PIN.\n• Kat Vityèl ou pare, repons sipò, nouvote.\nOpsyonèl: ou ka etenn yo nenpòt lè.",
                        "• Confirmation de vos dépôts, retraits et transferts.\n• Alertes de sécurité : connexion sur un autre appareil, changement de PIN.\n• Carte virtuelle prête, réponses du support, nouveautés.\nFacultatif : désactivable à tout moment.",
                        "• Confirmation of your deposits, withdrawals and transfers.\n• Security alerts: sign-in on another device, PIN change.\n• Virtual card ready, support replies, news.\nOptional: you can turn them off anytime."));
        boolean miss = missingRequired();
        if (warn != null) warn.setVisibility(miss ? View.VISIBLE : View.GONE);
        if (doneBtn != null) doneBtn.setText(miss ? host.tr("Otorize kamera ak mikwo", "Autoriser caméra et micro", "Allow camera and microphone") : host.tr("Fini", "Terminé", "Done"));
    }

    private void addRow(final String key, int iconRes, String title, String detail) {
        final boolean req = mandatory(key);
        boolean sysOk = sysGranted(act, key), on = usable(act, key);
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        boolean hl = key.equals(focus) || (req && !sysOk);
        GradientDrawable rb = new GradientDrawable();
        rb.setCornerRadius(dp(16));
        rb.setColor(Color.parseColor(key.equals(focus) ? "#F2F6FF" : "#FFFFFF"));
        rb.setStroke(dp(hl ? 2 : 1), Color.parseColor(key.equals(focus) ? "#1F5EFF" : (req && !sysOk ? "#F5B94A" : "#E3E9F5")));
        card.setBackground(rb);

        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout ic = new FrameLayout(act);
        GradientDrawable ib = new GradientDrawable(); ib.setCornerRadius(dp(12)); ib.setColor(Color.parseColor("#EEF3FF"));
        ic.setBackground(ib);
        ic.addView(icon(iconRes, "#1F5EFF", 22), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        r.addView(ic, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout tx = new LinearLayout(act);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(8), 0);
        LinearLayout tl = new LinearLayout(act);
        tl.setOrientation(LinearLayout.HORIZONTAL); tl.setGravity(Gravity.CENTER_VERTICAL);
        TextView a = new TextView(act);
        a.setText(title); a.setTextSize(15); a.setTypeface(Typeface.DEFAULT_BOLD); a.setTextColor(Color.parseColor("#0F172A"));
        tl.addView(a);
        TextView badge = new TextView(act);
        badge.setText(req ? host.tr("Obligatwa", "Obligatoire", "Required") : host.tr("Opsyonèl", "Facultatif", "Optional"));
        badge.setTextSize(10.5f); badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(Color.parseColor(req ? "#B45309" : "#475569"));
        GradientDrawable bb = new GradientDrawable(); bb.setCornerRadius(dp(20)); bb.setColor(Color.parseColor(req ? "#FFF1D6" : "#EEF2F7"));
        badge.setBackground(bb); badge.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2); blp.leftMargin = dp(8);
        tl.addView(badge, blp);
        tx.addView(tl);
        TextView b = new TextView(act);
        String state = on ? host.tr("Otorize", "Autorisé", "Allowed")
                : (!sysOk && Prefs.permAsked(act, key) && blocked(key)) ? host.tr("Bloke nan Android: peze pou ouvri paramèt yo", "Bloqué dans Android : touchez pour ouvrir les paramètres", "Blocked in Android: tap to open settings")
                : (!req && sysOk) ? host.tr("Etenn", "Désactivé", "Off") : host.tr("Poko otorize", "Pas encore autorisé", "Not allowed yet");
        b.setText(state); b.setTextSize(12); b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor(on ? "#15803D" : (req ? "#B45309" : "#64748B")));
        tx.addView(b);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));

        if (req && on) {
            // Obligatwa epi deja otorize: pa gen bouton pou etenn li
            r.addView(icon(R.drawable.ic_perm_check, "#16A34A", 26));
        } else {
            final Switch sw = new Switch(act);
            sw.setChecked(on);
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton v, boolean checked) { toggle(key, checked); }
            });
            r.addView(sw);
            card.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { sw.toggle(); } });
        }
        card.addView(r);

        TextView why = new TextView(act);
        why.setText(host.tr("Poukisa?", "Pourquoi ?", "Why?") + "\n" + detail);
        why.setTextSize(12.5f); why.setTextColor(Color.parseColor("#475569")); why.setLineSpacing(0, 1.18f);
        why.setPadding(dp(2), dp(10), dp(2), 0);
        card.addView(why);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        rows.addView(card, lp);
    }

    /** Moun nan te refize "pou tout tan": Android pa montre fenèt pèmisyon an ankò. */
    private boolean blocked(String key) {
        String p = androidPerm(key);
        if (p == null) return NOTIF.equals(key) && !sysGranted(act, key);
        return !sysGranted(act, key) && !act.shouldShowRequestPermissionRationale(p);
    }

    private void toggle(String key, boolean on) {
        if (mandatory(key) && !on) {
            Toast.makeText(act, host.tr("Otorizasyon sa a obligatwa.", "Cette autorisation est obligatoire.", "This permission is required."), Toast.LENGTH_SHORT).show();
            rows.post(new Runnable() { @Override public void run() { refresh(); } });
            return;
        }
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
