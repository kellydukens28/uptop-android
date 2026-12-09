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
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Otorizasyon app la, nan yon fenèt ki monte anba ekran an.
 * - Mòd etap pa etap: Kamera → Mikwo → Notifikasyon, youn apre lòt. Tout obligatwa: fenèt la PA KA fèmen
 *   (pa gen X, bouton retou bloke) toutotan youn nan yo pa otorize.
 * - Mòd rezime (meni Pwofil → Sekirite) lè tout deja otorize.
 * Gen tou fenèt "app la pa soti nan Play Store" la (showInstallHint).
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
    private FrameLayout body;
    private boolean wizard;
    private String focus;
    private Runnable onClose;
    private String deniedKey;
    private boolean settingsOpened;

    PermSheet(Activity a, Host h) { act = a; host = h; }

    boolean isShowing() { return dialog != null && dialog.isShowing(); }

    static String androidPerm(String key) {
        if (CAMERA.equals(key)) return Manifest.permission.CAMERA;
        if (MIC.equals(key)) return Manifest.permission.RECORD_AUDIO;
        if (NOTIF.equals(key)) return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.POST_NOTIFICATIONS : null;
        return null;
    }

    static boolean sysGranted(Activity a, String key) {
        if (NOTIF.equals(key)) {
            if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
            try { return a.getSystemService(NotificationManager.class).areNotificationsEnabled(); } catch (Exception e) { return true; }
        }
        String p = androidPerm(key);
        return p == null || a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    /** Tout otorizasyon yo obligatwa: app la ka itilize youn depi Android bay li. */
    static boolean usable(Activity a, String key) { return sysGranted(a, key); }

    private java.util.List<String> keys() {
        java.util.ArrayList<String> k = new java.util.ArrayList<>();
        if (host.permVisible(CAMERA)) k.add(CAMERA);
        if (host.permVisible(MIC)) k.add(MIC);
        k.add(NOTIF);
        return k;
    }

    private java.util.List<String> missing() {
        java.util.ArrayList<String> m = new java.util.ArrayList<>();
        for (String k : keys()) if (!sysGranted(act, k)) m.add(k);
        return m;
    }

    boolean missingRequired() { return !missing().isEmpty(); }
    boolean anyOff() { return missingRequired(); }

    String summaryJson() {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (String k : keys()) {
            if (!first) sb.append(',');
            sb.append('"').append(k).append("\":").append(sysGranted(act, k) ? 1 : 0);
            first = false;
        }
        return sb.append('}').toString();
    }

    /** Montre fenèt la. Si gen otorizasyon ki manke: mòd etap pa etap (pa ka fèmen). Sinon: rezime. */
    void show(String focusKey, Runnable close) {
        if (act.isFinishing()) { if (close != null) close.run(); return; }
        if (isShowing()) {
            final Runnable prev = onClose; final Runnable next = close;
            onClose = new Runnable() { @Override public void run() { if (prev != null) prev.run(); if (next != null) next.run(); } };
            if (focusKey != null) focus = focusKey;
            refresh();
            return;
        }
        if (missing().isEmpty() && close != null) { close.run(); close = null; if (focusKey != null) return; }
        focus = focusKey;
        onClose = close;
        wizard = !missing().isEmpty();
        deniedKey = null;
        Prefs.setPermSheetAt(act, System.currentTimeMillis());
        dialog = sheet(act, !wizard);
        body = new FrameLayout(act);
        LinearLayout box = container(act);
        box.addView(grab(act));
        box.addView(body, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(box);
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) {
                Runnable r = onClose; onClose = null; dialog = null; body = null;
                if (r != null) r.run();
            }
        });
        render();
        dialog.show();
        fit(dialog);
    }

    void dismiss() { if (isShowing()) dialog.dismiss(); }

    /** Apre repons Android oswa retou soti nan paramèt yo. */
    void refresh() {
        if (!isShowing()) return;
        if (wizard && missing().isEmpty()) { renderDone(); return; }
        render();
    }

    /* ------------------------------------------------------------------ UI */

    static int dp(Activity a, float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()); }
    private int dp(float v) { return dp(act, v); }

    /** Yon fenèt vid ki monte anba ekran an. */
    static Dialog sheet(Activity a, boolean cancelable) {
        Dialog d = new Dialog(a, android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(cancelable);
        d.setCanceledOnTouchOutside(cancelable);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.5f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
        }
        return d;
    }

    /**
     * Fòse fenèt la pran TOUT lajè ekran an epi kole anba. Fòk sa fèt APRE show(): Android remete lajè
     * "dialog" pa defo a (etwat) lè kontni an mete. Nou kite plas pou ba navigasyon an tou.
     */
    static void fit(Dialog d) {
        Window w = d.getWindow();
        if (w == null) return;
        View decor = w.getDecorView();
        decor.setPadding(0, 0, 0, 0);
        decor.setMinimumWidth(0);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.gravity = Gravity.BOTTOM;
        lp.horizontalMargin = 0f;
        lp.verticalMargin = 0f;
        w.setAttributes(lp);
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        if (Build.VERSION.SDK_INT >= 30) {
            final View content = ((ViewGroup) decor.findViewById(android.R.id.content)).getChildAt(0);
            if (content != null) {
                final int base = content.getPaddingBottom();
                decor.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                    @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                        int nav = in.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                        content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), base + nav);
                        return in;
                    }
                });
                decor.requestApplyInsets();
            }
        }
    }

    static LinearLayout container(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 22), dp(a, 10), dp(a, 22), dp(a, 22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        float r = dp(a, 26);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        box.setBackground(bg);
        return box;
    }

    static View grab(Activity a) {
        View g = new View(a);
        GradientDrawable gb = new GradientDrawable(); gb.setColor(Color.parseColor("#D7DDE8")); gb.setCornerRadius(dp(a, 3));
        g.setBackground(gb);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, 42), dp(a, 5));
        lp.gravity = Gravity.CENTER_HORIZONTAL; lp.bottomMargin = dp(a, 14);
        g.setLayoutParams(lp);
        return g;
    }

    static ImageView icon(Activity a, int res, String color, int sizeDp) {
        ImageView v = new ImageView(a);
        v.setImageResource(res);
        v.setColorFilter(Color.parseColor(color));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(a, sizeDp), dp(a, sizeDp)));
        return v;
    }

    static FrameLayout bigIcon(Activity a, int res, String fg, String bg, int box, int ic) {
        FrameLayout f = new FrameLayout(a);
        GradientDrawable d = new GradientDrawable(); d.setShape(GradientDrawable.OVAL); d.setColor(Color.parseColor(bg));
        f.setBackground(d);
        ImageView v = icon(a, res, fg, ic);
        f.addView(v, new FrameLayout.LayoutParams(dp(a, ic), dp(a, ic), Gravity.CENTER));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, box), dp(a, box));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        f.setLayoutParams(lp);
        return f;
    }

    static TextView text(Activity a, String s, float size, String color, boolean bold, int gravity) {
        TextView t = new TextView(a);
        t.setText(s); t.setTextSize(size); t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(gravity);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static TextView button(Activity a, String s, boolean primary) {
        TextView b = text(a, s, 15, primary ? "#FFFFFF" : "#1B2178", true, Gravity.CENTER);
        GradientDrawable d = new GradientDrawable(); d.setCornerRadius(dp(a, 14));
        d.setColor(Color.parseColor(primary ? "#1B2178" : "#EEF3FF"));
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(a, 52));
        lp.topMargin = dp(a, 10);
        b.setLayoutParams(lp);
        return b;
    }

    private int iconFor(String k) { return CAMERA.equals(k) ? R.drawable.ic_perm_camera : MIC.equals(k) ? R.drawable.ic_perm_mic : R.drawable.ic_perm_notif; }

    private String titleFor(String k) {
        if (CAMERA.equals(k)) return host.tr("Kamera", "Caméra", "Camera");
        if (MIC.equals(k)) return host.tr("Mikwo", "Micro", "Microphone");
        return host.tr("Notifikasyon", "Notifications", "Notifications");
    }

    private String askTitle(String k) {
        if (CAMERA.equals(k)) return host.tr("Otorize kamera a", "Autorisez la caméra", "Allow the camera");
        if (MIC.equals(k)) return host.tr("Otorize mikwo a", "Autorisez le micro", "Allow the microphone");
        return host.tr("Otorize notifikasyon yo", "Autorisez les notifications", "Allow notifications");
    }

    private String why(String k) {
        if (CAMERA.equals(k)) return host.tr(
                "• Pran foto pyès idantite ou ak yon selfi pou KYC UpTop.\n• Verifikasyon idantite pou Kat Vityèl ou.\n• Voye foto: prèv peman, kapti pou sipò.\n\nKamera a louvri SÈLMAN lè ou peze yon bouton pou sa. UpTop pa janm pran foto oswa filme w san ou pa konnen.",
                "• Photo de votre pièce d'identité et selfie pour le KYC UpTop.\n• Vérification d'identité pour votre Carte virtuelle.\n• Envoi de photos : preuve de paiement, captures pour le support.\n\nLa caméra s'ouvre UNIQUEMENT quand vous appuyez sur un bouton prévu pour cela.",
                "• Photo of your ID and a selfie for UpTop KYC.\n• Identity verification for your Virtual card.\n• Sending photos: payment proof, screenshots for support.\n\nThe camera opens ONLY when you tap a button for it. UpTop never takes photos or films you without your knowledge.");
        if (MIC.equals(k)) return host.tr(
                "• Voye mesaj vokal bay ekip sipò a (tikè).\n• Mesaj vokal nan chat jwèt yo ak chat ekip la.\n• Kèk etap verifikasyon idantite ka mande l.\n\nMikwo a limen SÈLMAN pandan w ap anrejistre. Anyen pa anrejistre san ou pa peze bouton an.",
                "• Messages vocaux au support (tickets).\n• Messages vocaux dans les chats de jeux et d'équipe.\n• Certaines étapes de vérification d'identité peuvent l'exiger.\n\nLe micro s'active UNIQUEMENT pendant l'enregistrement.",
                "• Voice messages to the support team (tickets).\n• Voice messages in game and team chats.\n• Some identity verification steps may need it.\n\nThe microphone is on ONLY while you record.");
        return host.tr(
                "• Konfimasyon depo, retrè ak transfè ou yo.\n• Alèt sekirite: koneksyon sou yon lòt aparèy, chanjman PIN.\n• Kat Vityèl ou pare, repons sipò.\n\nSe konsa ou konnen touswit lè gen yon mouvman sou kont ou.",
                "• Confirmation de vos dépôts, retraits et transferts.\n• Alertes de sécurité : connexion sur un autre appareil, changement de PIN.\n• Carte virtuelle prête, réponses du support.\n\nVous êtes prévenu immédiatement de tout mouvement sur votre compte.",
                "• Confirmation of your deposits, withdrawals and transfers.\n• Security alerts: sign-in on another device, PIN change.\n• Virtual card ready, support replies.\n\nYou know right away about any activity on your account.");
    }

    private String shortDesc(String k) {
        if (CAMERA.equals(k)) return host.tr("Pou foto pyès idantite ou ak selfi KYC a.", "Pour la photo de votre pièce d'identité et le selfie KYC.", "For your ID photo and KYC selfie.");
        if (MIC.equals(k)) return host.tr("Pou voye mesaj vokal.", "Pour envoyer des messages vocaux.", "To send voice messages.");
        return host.tr("Pou alèt depo, retrè, transfè ak sekirite.", "Pour les alertes de dépôts, retraits, transferts et sécurité.", "For deposit, withdrawal, transfer and security alerts.");
    }

    /** Yon liy ak tit + toggle. onTurnOn: aksyon lè moun nan limen l. Etenn: pa posib (obligatwa). */
    private LinearLayout toggleRow(final String key, String label, boolean withIcon, final Runnable onTurnOn) {
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(12), dp(12), dp(12));
        GradientDrawable rb = new GradientDrawable(); rb.setCornerRadius(dp(16)); rb.setColor(Color.parseColor("#F6F8FD")); rb.setStroke(dp(1), Color.parseColor("#E3E9F5"));
        r.setBackground(rb);
        if (withIcon) {
            FrameLayout ic = new FrameLayout(act);
            GradientDrawable ib = new GradientDrawable(); ib.setCornerRadius(dp(12)); ib.setColor(Color.parseColor("#EEF3FF"));
            ic.setBackground(ib);
            ic.addView(icon(act, iconFor(key), "#1F5EFF", 22), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(42), dp(42)); ilp.rightMargin = dp(12);
            r.addView(ic, ilp);
        }
        r.addView(text(act, label, 15, "#0F172A", true, Gravity.START), new LinearLayout.LayoutParams(0, -2, 1f));
        final android.widget.Switch sw = new android.widget.Switch(act);
        final boolean on = sysGranted(act, key);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                if (checked && !sysGranted(act, key)) {
                    onTurnOn.run(); // fenèt la rekonstwi (refresh) lè Android reponn: toggle la pran vrè eta a
                } else if (!checked && sysGranted(act, key)) {
                    android.widget.Toast.makeText(act, host.tr("Otorizasyon sa a obligatwa.", "Cette autorisation est obligatoire.", "This permission is required."), android.widget.Toast.LENGTH_SHORT).show();
                    sw.setOnCheckedChangeListener(null); sw.setChecked(true); sw.setOnCheckedChangeListener(this);
                }
            }
        });
        r.addView(sw);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { sw.toggle(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        r.setLayoutParams(lp);
        return r;
    }

    /** Moun nan te refize "pou tout tan" (oswa notifikasyon etenn nan Android): fòk li ale nan paramèt yo. */
    private boolean blocked(String key) {
        String p = androidPerm(key);
        if (p == null) return !sysGranted(act, key);
        return !sysGranted(act, key) && Prefs.permAsked(act, key) && !act.shouldShowRequestPermissionRationale(p);
    }

    private void render() {
        if (body == null) return;
        body.removeAllViews();
        java.util.List<String> all = keys(), miss = missing();
        if (!wizard || miss.isEmpty()) { renderOverview(all); return; }
        String k = miss.get(0);
        if (focus != null && miss.contains(focus)) k = focus;
        final String key = k;

        LinearLayout v = new LinearLayout(act);
        v.setOrientation(LinearLayout.VERTICAL);

        // Etap: pwen yo + "Etap X / Y"
        LinearLayout dots = new LinearLayout(act);
        dots.setOrientation(LinearLayout.HORIZONTAL); dots.setGravity(Gravity.CENTER);
        for (String s : all) {
            View d = new View(act);
            boolean ok = sysGranted(act, s), cur = s.equals(key);
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(4));
            g.setColor(Color.parseColor(ok ? "#16A34A" : cur ? "#1F5EFF" : "#DCE3EE"));
            d.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(cur ? 26 : 10), dp(8));
            lp.leftMargin = dp(3); lp.rightMargin = dp(3);
            dots.addView(d, lp);
        }
        v.addView(dots);
        View gap = new View(act);
        v.addView(gap, new LinearLayout.LayoutParams(1, dp(18)));

        v.addView(bigIcon(act, iconFor(key), "#1F5EFF", "#EEF3FF", 76, 36));
        TextView t = text(act, askTitle(key), 20, "#0F172A", true, Gravity.CENTER);
        t.setPadding(0, dp(14), 0, dp(6));
        v.addView(t);

        TextView ds = text(act, shortDesc(key), 14, "#64748B", false, Gravity.CENTER);
        ds.setPadding(dp(6), 0, dp(6), dp(16));
        v.addView(ds);

        // Toggle olye bouton: limen = mande Android otorizasyon an (oswa louvri paramèt yo si li bloke)
        final boolean isBlocked = blocked(key);
        v.addView(toggleRow(key, titleFor(key), false, new Runnable() { @Override public void run() { ask(key); } }));

        if (key.equals(deniedKey) || isBlocked) {
            TextView warn = text(act, isBlocked
                    ? host.tr("Android bloke l. Limen toggle la pou ouvri paramèt yo, epi otorize " + titleFor(key) + ".",
                              "Bloqué par Android. Activez l'interrupteur pour ouvrir les paramètres et autoriser : " + titleFor(key) + ".",
                              "Blocked by Android. Turn the switch on to open settings and allow " + titleFor(key) + ".")
                    : host.tr("Ou dwe otorize l pou w kontinye.", "Vous devez l'autoriser pour continuer.", "You must allow it to continue."),
                    12.5f, "#B91C1C", false, Gravity.CENTER);
            warn.setPadding(0, dp(10), 0, 0);
            v.addView(warn);
        }
        body.addView(v);
    }

    private void ask(String key) {
        String p = androidPerm(key);
        if (p == null || blocked(key)) { settingsOpened = true; openAppSettings(key); return; }
        Prefs.setPermAsked(act, key);
        deniedKey = key; // si li refize, mesaj wouj la ap parèt
        host.permRequest(new String[]{p}, REQ);
    }

    private void renderDone() {
        if (body == null) return;
        body.removeAllViews();
        LinearLayout v = new LinearLayout(act);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(0, dp(10), 0, dp(6));
        v.addView(bigIcon(act, R.drawable.ic_perm_check, "#16A34A", "#DCFCE7", 76, 40));
        TextView t = text(act, host.tr("Tout otorizasyon yo bon!", "Toutes les autorisations sont accordées !", "All permissions granted!"), 19, "#0F172A", true, Gravity.CENTER);
        t.setPadding(0, dp(14), 0, dp(4));
        v.addView(t);
        v.addView(text(act, host.tr("Mèsi. Ou ka itilize tout sèvis UpTop yo.", "Merci. Vous pouvez utiliser tous les services UpTop.", "Thank you. You can use every UpTop service."), 13.5f, "#64748B", false, Gravity.CENTER));
        TextView ok = button(act, host.tr("Kontinye", "Continuer", "Continue"), true);
        ok.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { dismiss(); } });
        v.addView(ok);
        body.addView(v);
        dialog.setCancelable(true);
        body.postDelayed(new Runnable() { @Override public void run() { dismiss(); } }, 1600);
    }

    private void renderOverview(java.util.List<String> all) {
        LinearLayout v = new LinearLayout(act);
        v.setOrientation(LinearLayout.VERTICAL);
        FrameLayout head = new FrameLayout(act);
        head.addView(text(act, host.tr("Otorizasyon app la", "Autorisations de l'app", "App permissions"), 19, "#0F172A", true, Gravity.START),
                new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.START));
        FrameLayout x = new FrameLayout(act);
        GradientDrawable xb = new GradientDrawable(); xb.setShape(GradientDrawable.OVAL); xb.setColor(Color.parseColor("#EEF2F7"));
        x.setBackground(xb);
        x.setContentDescription(host.tr("Fèmen", "Fermer", "Close"));
        x.addView(icon(act, R.drawable.ic_perm_close, "#334155", 18), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        x.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View z) { dismiss(); } });
        head.addView(x, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER_VERTICAL | Gravity.END));
        v.addView(head);
        TextView sub = text(act, host.tr("Men otorizasyon app la itilize yo, ak poukisa.", "Voici les autorisations utilisées par l'app, et pourquoi.", "These are the permissions the app uses, and why."), 13, "#64748B", false, Gravity.START);
        sub.setPadding(0, dp(6), 0, dp(12));
        v.addView(sub);

        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        for (String k : all) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(12), dp(12), dp(12));
            GradientDrawable rb = new GradientDrawable(); rb.setCornerRadius(dp(16)); rb.setColor(Color.WHITE); rb.setStroke(dp(1), Color.parseColor("#E3E9F5"));
            row.setBackground(rb);
            final String kk = k;
            LinearLayout top = toggleRow(k, titleFor(k), true, new Runnable() { @Override public void run() { ask(kk); } });
            GradientDrawable tb = new GradientDrawable(); tb.setColor(Color.TRANSPARENT);
            top.setBackground(tb); top.setPadding(0, 0, 0, 0);
            row.addView(top);
            TextView wh = text(act, host.tr("Poukisa nou bezwen l?", "Pourquoi en avons-nous besoin ?", "Why do we need it?"), 13, "#0F172A", true, Gravity.START);
            wh.setPadding(dp(2), dp(12), dp(2), 0);
            row.addView(wh);
            TextView w = text(act, why(k), 12.5f, "#475569", false, Gravity.START);
            w.setPadding(dp(2), dp(4), dp(2), 0);
            row.addView(w);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(10);
            list.addView(row, lp);
        }
        ScrollView sc = new ScrollView(act);
        sc.addView(list);
        int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.55f);
        v.addView(sc, new LinearLayout.LayoutParams(-1, -2));
        sc.post(new Runnable() { @Override public void run() { if (sc.getHeight() > maxH) { sc.getLayoutParams().height = maxH; sc.requestLayout(); } } });

        LinearLayout sys = new LinearLayout(act);
        sys.setOrientation(LinearLayout.HORIZONTAL); sys.setGravity(Gravity.CENTER);
        sys.setPadding(0, dp(10), 0, dp(2));
        sys.addView(icon(act, R.drawable.ic_perm_settings, "#1F5EFF", 16));
        TextView st = text(act, host.tr("Paramèt Android app la", "Paramètres Android de l'app", "Android app settings"), 13, "#1F5EFF", true, Gravity.CENTER);
        st.setPadding(dp(6), 0, 0, 0);
        sys.addView(st);
        sys.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View z) { openAppSettings(null); } });
        v.addView(sys);
        TextView done = button(act, host.tr("Fini", "Terminé", "Done"), true);
        done.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View z) { dismiss(); } });
        v.addView(done);
        body.addView(v);
    }

    void openAppSettings(String key) {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 26 && NOTIF.equals(key)) {
                i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, act.getPackageName());
            } else {
                i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.getPackageName()));
            }
            act.startActivity(i);
        } catch (Exception ignored) { }
    }

    /* ---------------------------------------------- App ki pa soti nan Play Store */

    /** Fenèt anba: "Vèsyon sa a pa soti nan Play Store". then: aksyon apre li fèmen. */
    static void showInstallHint(final Activity a, Host h, final Runnable then) {
        final Dialog d = sheet(a, true);
        LinearLayout box = container(a);
        box.setPadding(dp(a, 24), dp(a, 10), dp(a, 24), dp(a, 20));
        box.addView(grab(a));

        // Ikòn: kare awondi ak degrade vèt -> ble, ak yon ti lonbraj
        FrameLayout ic = new FrameLayout(a);
        GradientDrawable ib = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#22C55E"), Color.parseColor("#2563EB")});
        ib.setCornerRadius(dp(a, 22));
        ic.setBackground(ib);
        if (Build.VERSION.SDK_INT >= 21) ic.setElevation(dp(a, 6));
        ic.addView(icon(a, R.drawable.ic_perm_store, "#FFFFFF", 34), new FrameLayout.LayoutParams(dp(a, 34), dp(a, 34), Gravity.CENTER));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(a, 68), dp(a, 68));
        ilp.gravity = Gravity.CENTER_HORIZONTAL; ilp.topMargin = dp(a, 4);
        box.addView(ic, ilp);

        TextView t = text(a, h.tr("Telechaje UpTop sou Play Store", "Téléchargez UpTop sur le Play Store", "Get UpTop on the Play Store"), 20, "#0F172A", true, Gravity.CENTER);
        t.setPadding(0, dp(a, 18), 0, dp(a, 8));
        box.addView(t);
        TextView ds = text(a, h.tr("Vèsyon sa a pa soti sou Play Store. Enstale l la pou w toujou gen dènye mizajou yo ak plis sekirite.",
                "Cette version ne vient pas du Play Store. Installez-la depuis le Play Store pour avoir les dernières mises à jour et plus de sécurité.",
                "This version did not come from the Play Store. Install it there to always get the latest updates and better security."), 14.5f, "#64748B", false, Gravity.CENTER);
        ds.setPadding(dp(a, 6), 0, dp(a, 6), 0);
        box.addView(ds);

        TextView play = button(a, h.tr("Louvri Play Store", "Ouvrir le Play Store", "Open Play Store"), true);
        GradientDrawable pb = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#1B2178"), Color.parseColor("#2563EB")});
        pb.setCornerRadius(dp(a, 16));
        android.graphics.drawable.Drawable sd = a.getResources().getDrawable(R.drawable.ic_perm_store).mutate();
        sd.setColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN);
        sd.setBounds(0, 0, dp(a, 20), dp(a, 20));
        play.setCompoundDrawables(sd, null, null, null);
        play.setCompoundDrawablePadding(dp(a, 8));
        play.setPadding(dp(a, 16), 0, dp(a, 16), 0);
        // Bouton an pran tout lajè men ikòn ak tèks rete ansanm nan mitan
        LinearLayout pw = new LinearLayout(a);
        pw.setGravity(Gravity.CENTER);
        pw.setBackground(pb);
        play.setBackground(null);
        pw.addView(play, new LinearLayout.LayoutParams(-2, -1));
        LinearLayout.LayoutParams pwl = new LinearLayout.LayoutParams(-1, dp(a, 54));
        pwl.topMargin = dp(a, 24);
        pw.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + a.getPackageName()))); }
                catch (Exception e) {
                    try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + a.getPackageName()))); } catch (Exception ignored) { }
                }
                d.dismiss();
            }
        });
        box.addView(pw, pwl);

        TextView later = text(a, h.tr("Pita", "Plus tard", "Later"), 15, "#64748B", true, Gravity.CENTER);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, dp(a, 48));
        llp.topMargin = dp(a, 6);
        later.setLayoutParams(llp);
        later.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { d.dismiss(); } });
        box.addView(later);
        d.setContentView(box);
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface x) { if (then != null) then.run(); }
        });
        d.show();
        fit(d);
    }
}
