package net.uptop.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.content.Intent;
import android.provider.Settings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Locale;
import android.graphics.Insets;
import android.view.Gravity;
import android.view.WindowInsets;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.view.View;
import android.view.ViewGroup;
import android.app.DownloadManager;
import android.os.Environment;
import android.webkit.URLUtil;
import android.widget.Toast;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Ekran prensipal: WebView UpTop + splash + paj san koneksyon + pon JavaScript pou notifikasyon. */
public class MainActivity extends Activity {
    private static final int REQ_FILE = 41;
    private static final int REQ_NOTIF = 42;
    private static final int REQ_MIC = 43;
    private static final int REQ_FILECAM = 44;
    private PermissionRequest pendingMic;
    private String[] pendingRes;
    private PermSheet perms;
    private boolean startupPermChecked = false;

    private PermSheet perms() {
        if (perms == null) perms = new PermSheet(this, new PermSheet.Host() {
            @Override public void permRequest(String[] p, int code) { ignoreNextResume = true; requestPermissions(p, code); }
            @Override public boolean permVisible(String key) {
                if (PermSheet.CAMERA.equals(key)) return RemoteConfig.perm(MainActivity.this, "camera", true);
                if (PermSheet.MIC.equals(key)) return RemoteConfig.perm(MainActivity.this, "mic", true);
                return true;
            }
            @Override public String tr(String ht, String fr, String en) { return L3(ht, fr, en); }
        });
        return perms;
    }

    /** Lè app la louvri: fenèt Otorizasyon an parèt si kamera/mikwo (obligatwa) manke, oswa notifikasyon (1 fwa/24 è). */
    private void maybeStartupPerms() {
        if (startupPermChecked) return;
        startupPermChecked = true;
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing() || perms().isShowing()) return;
                // Kamera/mikwo obligatwa: fenèt la parèt chak fwa app la louvri toutotan yo pa otorize.
                // Notifikasyon (opsyonèl): maks 1 fwa chak 24 è.
                if (!perms().missingRequired()) {
                    if (!perms().anyOff()) return;
                    if (System.currentTimeMillis() - Prefs.permSheetAt(MainActivity.this) < 24L * 3600 * 1000) return;
                }
                perms().show(null, null);
            }
        }, 1200);
    }
    private java.io.File captureFile;
    private boolean pendingCaptureOnly;

    private WebView web;
    private FrameLayout root;
    private View splash;
    private WebView offline;
    private long pausedAt = 0L;
    private boolean ignoreNextResume = false;
    private ConnectivityManager.NetworkCallback netCb;
    private ValueCallback<Uri[]> fileCb;
    private boolean splashDone = false;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Notifier.channels(this);
        CaptureProvider.cleanup(this);
        CrashLog.install(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(RemoteConfig.color(this, "status_bg", R.color.splash_bg));

        // Kèk telefòn (Android 9-12) kenbe ansyen pwosesis app la tankou "zonbi" pandan yon ti moman: WebView
        // refize demare paske kadna dosye done li a toujou kenbe. Olye app la fèmen (crash), nou tann epi eseye ankò.
        try {
            web = new WebView(this);
        } catch (RuntimeException e) {
            if (!isWebViewLockError(e)) throw e;
            startCreate = state;
            showWebViewWait();
            retryWebView(1);
            return;
        }
        finishCreate(state);
    }

    private Bundle startCreate;
    private static final int WV_MAX_TRIES = 8;

    private static boolean isWebViewLockError(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String m = String.valueOf(t.getMessage());
            if (m.contains("data directory") || m.contains("558377") || m.contains("AwDataDirLock") || m.contains("lock owner")) return true;
        }
        return false;
    }

    /** Ekran tann (splash) pandan nou ap eseye demare WebView ankò. */
    private void showWebViewWait() {
        root.removeAllViews();
        splash = buildSplash();
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
    }

    private void retryWebView(final int attempt) {
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing()) return;
                try {
                    web = new WebView(MainActivity.this);
                } catch (RuntimeException e) {
                    web = null;
                    if (attempt < WV_MAX_TRIES) { retryWebView(attempt + 1); return; }
                    showWebViewFailed();
                    return;
                }
                root.removeAllViews();
                finishCreate(startCreate);
                ui.removeCallbacks(fgPoll);
                ui.post(fgPoll);
            }
        }, Math.min(2500, 400L * attempt));
    }

    /** Si WebView toujou pa ka demare: eksplike kliyan an, epi ba l yon bouton pou fèmen app la nèt. */
    private void showWebViewFailed() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = (int) (28 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        box.setBackgroundColor(Color.parseColor("#F3F6F5"));
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText("App la poko ka louvri. Peze bouton anba a pou fèmen l nèt, epi louvri l ankò. Si sa pa mache, rekòmanse telefòn ou.");
        t.setTextColor(Color.parseColor("#0F172A"));
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        android.widget.Button b = new android.widget.Button(this);
        b.setText("Fèmen app la");
        b.setAllCaps(false);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                finishAndRemoveTask();
                ui.postDelayed(new Runnable() { @Override public void run() { android.os.Process.killProcess(android.os.Process.myPid()); } }, 250);
            }
        });
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = pad;
        box.addView(b, lp);
        root.removeAllViews();
        root.addView(box, new FrameLayout.LayoutParams(-1, -1));
    }

    private void finishCreate(Bundle state) {
        web.setBackgroundColor(Color.parseColor("#F3F6F5"));
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        offline = buildOffline();
        offline.setVisibility(View.GONE);
        root.addView(offline, new FrameLayout.LayoutParams(-1, -1));

        splash = buildSplash();
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        applyStatusBar();
        // Android 15+ (targetSdk 35/36): app la desinen anba ba sistèm yo; nou kite plas pou yo ak pou klavye a.
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                    Insets s = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    v.setPadding(s.left, s.top, s.right, s.bottom);
                    return WindowInsets.CONSUMED;
                }
            });
        }
        // Bouton retou (Android 13+ ak "predictive back" Android 16)
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, new OnBackInvokedCallback() {
                @Override public void onBackInvoked() { handleBack(); }
            });
        }

        setupWeb();
        // Aparans a distans: telechaje dènye koulè yo (yo aplike touswit sou ba estati a, epi splash la pwochen fwa).
        new Thread(new Runnable() {
            @Override public void run() {
                CrashLog.upload(getApplicationContext());
                if (RemoteConfig.refresh(getApplicationContext())) ui.post(new Runnable() { @Override public void run() { applyStatusBar(); } });
            }
        }).start();
        String start = Api.base(this) + getString(R.string.start_path);
        String open = trustedOpenUrl(getIntent());
        if (state != null) web.restoreState(state);
        else {
            String first = resolve(open, start);
            // Lè app la louvri, kliyan ki gen aparèy konfyans lan wè paj "Bonjou, antre PIN ou" dirèkteman.
            web.loadUrl(needsLock() ? unlockUrl(first) : first);
        }
        watchNetwork();

        // Splash la disparèt apre tan minimòm lan, menm si paj la poko fin chaje (maksimòm 6 s).
        ui.postDelayed(new Runnable() { @Override public void run() { hideSplash(); } }, 6000);
        if (!Prefs.token(this).isEmpty()) { NotifyJob.schedule(this); RealtimeService.sync(this); }
        ui.postDelayed(new Runnable() { @Override public void run() { checkInstallSource(); } }, 5000);
    }

    /**
     * App ki enstale andeyò Play Store (APK sit la / admin) siyen ak yon lòt kle pase vèsyon Play Store la
     * (Google resiyen app yo). Android refize mete l ajou depi Play Store → fòk moun nan dezenstale l YON SÈL FWA.
     * Nou eksplike sa yon sèl fwa, epi nou voye l sou Play Store.
     */
    @SuppressWarnings("deprecation")
    private void checkInstallSource() {
        try {
            if (isFinishing()) return;
            android.content.SharedPreferences p = getSharedPreferences("uptop_install", MODE_PRIVATE);
            if (p.getBoolean("play_hint_shown", false)) return;
            String inst = null;
            try {
                if (Build.VERSION.SDK_INT >= 30) inst = getPackageManager().getInstallSourceInfo(getPackageName()).getInstallingPackageName();
                else inst = getPackageManager().getInstallerPackageName(getPackageName());
            } catch (Exception ignored) {}
            if ("com.android.vending".equals(inst) || "com.google.android.feedback".equals(inst)) { p.edit().putBoolean("play_hint_shown", true).apply(); return; }
            p.edit().putBoolean("play_hint_shown", true).apply();
            new AlertDialog.Builder(this)
                .setTitle(L3("Enstale UpTop nan Play Store", "Installez UpTop depuis le Play Store", "Install UpTop from the Play Store"))
                .setMessage(L3("Vèsyon UpTop sa a pa soti nan Play Store, kidonk Play Store p ap ka mete l ajou.\n\nPou tout mizajou yo enstale otomatikman: dezenstale app sa a yon sèl fwa, epi enstale UpTop nan Play Store. Kont ou ak lajan ou pa chanje, ou jis bezwen konekte ankò.",
                    "Cette version d’UpTop ne vient pas du Play Store, donc le Play Store ne pourra pas la mettre à jour.\n\nPour que toutes les mises à jour s’installent automatiquement : désinstallez cette application une seule fois, puis installez UpTop depuis le Play Store. Votre compte et votre argent ne changent pas, vous devrez seulement vous reconnecter.",
                    "This version of UpTop did not come from the Play Store, so the Play Store cannot update it.\n\nTo get every update automatically: uninstall this app once, then install UpTop from the Play Store. Your account and your money stay the same, you just need to log in again."))
                .setPositiveButton(L3("Louvri Play Store", "Ouvrir le Play Store", "Open Play Store"), (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + getPackageName()))); }
                    catch (Exception e) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + getPackageName()))); } catch (Exception ignored) {}
                    }
                })
                .setNegativeButton(L3("Pita", "Plus tard", "Later"), null)
                .show();
        } catch (Exception ignored) {}
    }

    /** Koulè ba estati a (ak ba navigasyon an) soti nan konfig a distans lan. */
    @SuppressWarnings("deprecation")
    private void applyStatusBar() {
        try { applyStatusBarUnsafe(); } catch (Throwable t) { CrashLog.save(this, t, "applyStatusBar"); }
    }

    @SuppressWarnings("deprecation")
    private void applyStatusBarUnsafe() {
        getWindow().getDecorView();   // kreye "decor" a anvan getInsetsController() (sinon NullPointerException)
        int c = RemoteConfig.color(this, "status_bg", R.color.splash_bg);
        if (root != null) root.setBackgroundColor(c);
        boolean darkIcons = RemoteConfig.darkStatusIcons(this);
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(c);
            getWindow().setNavigationBarColor(c);
        }
        if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
            int m = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(darkIcons ? m : 0, m);
        } else if (Build.VERSION.SDK_INT >= 26) {
            View d = getWindow().getDecorView();
            int f = d.getSystemUiVisibility();
            f = darkIcons ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                          : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            d.setSystemUiVisibility(f);
        }
    }

    /** Rele yon fonksyon JS (non an verifye) ak agiman JSON. */
    private void jsCallback(final String cb, final boolean ok, final String value, final String error) {
        if (cb == null || !cb.matches("^[A-Za-z_$][A-Za-z0-9_$]{0,40}$")) return;
        final String js = "(function(){var f=window['" + cb + "'];if(typeof f==='function')f(" + ok + "," + org.json.JSONObject.quote(value == null ? "" : value)
                + "," + org.json.JSONObject.quote(error == null ? "" : error) + ");})()";
        ui.post(new Runnable() { @Override public void run() { web.evaluateJavascript(js, null); } });
    }

    private boolean onOwnPage() {
        String u = web.getUrl();
        return u != null && isOwnUrl(u);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private View buildSplash() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(RemoteConfig.color(this, "splash_bg", R.color.splash_bg));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.splash_logo);
        logo.setAdjustViewBounds(true);
        l.addView(logo, new LinearLayout.LayoutParams(dp(120), dp(120)));
        TextView name = new TextView(this);
        name.setText(R.string.app_name);
        name.setTextColor(RemoteConfig.color(this, "splash_text_color", R.color.splash_text));
        name.setTextSize(26);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(18);
        l.addView(name, lp);
        TextView tag = new TextView(this);
        tag.setText(RemoteConfig.text(this, "splash_text", getString(R.string.splash_text)));
        tag.setTextColor(RemoteConfig.color(this, "splash_text_color", R.color.splash_text));
        tag.setAlpha(0.75f);
        tag.setTextSize(14);
        tag.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-2, -2);
        lp2.topMargin = dp(6);
        l.addView(tag, lp2);
        logo.setScaleX(0.85f); logo.setScaleY(0.85f); logo.setAlpha(0f);
        logo.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600).start();
        return l;
    }

    /** Paj san koneksyon: HTML lokal (app/src/main/assets/offline.html) ak animasyon, nan lang itilizatè a. */
    private WebView buildOffline() {
        WebView w = new WebView(this);
        w.setBackgroundColor(Color.parseColor("#F3F6F5"));
        w.getSettings().setJavaScriptEnabled(true);
        w.getSettings().setAllowContentAccess(false);
        w.getSettings().setAllowFileAccessFromFileURLs(false);
        w.getSettings().setAllowUniversalAccessFromFileURLs(false);
        w.addJavascriptInterface(new OfflineBridge(), "ZoOffline");
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        return w;
    }

    private String L3(String ht, String fr, String en) { String l = userLang(); return "fr".equals(l) ? fr : "en".equals(l) ? en : ht; }

    private String userLang() {
        String l = Prefs.lang(this);
        if (!l.isEmpty()) return l;
        String d = Locale.getDefault().getLanguage();
        return d.equals("fr") ? "fr" : d.equals("en") ? "en" : "ht";
    }

    private String hex(int color) { return String.format("%%23%06X", 0xFFFFFF & color); }

    private void showOffline() {
        if (offline.getVisibility() == View.VISIBLE) return;
        offline.loadUrl("file:///android_asset/offline.html?lang=" + userLang() + "&brand=" + hex(RemoteConfig.color(this, "brand", R.color.brand))
                + "&accent=" + hex(RemoteConfig.color(this, "notif_color", R.color.notif_color)) + "&name=" + Uri.encode(getString(R.string.app_name)));
        offline.setAlpha(0f);
        offline.setVisibility(View.VISIBLE);
        offline.animate().alpha(1f).setDuration(250).start();
        hideSplash();
    }

    private void retryOnline() {
        if (offline.getVisibility() != View.VISIBLE) return;
        offline.animate().cancel();
        offline.setVisibility(View.GONE);
        String u = web.getUrl();
        if (u == null || u.startsWith("about:") || u.startsWith("data:")) web.loadUrl(Api.base(this) + getString(R.string.start_path));
        else web.reload();
    }

    /** Lè entènèt la tounen, nou rechaje paj la otomatikman. */
    private void watchNetwork() {
        if (Build.VERSION.SDK_INT < 24) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) {
                    ui.postDelayed(new Runnable() { @Override public void run() {
                        if (offline.getVisibility() == View.VISIBLE) offline.evaluateJavascript("window.zoBack&&zoBack()", null);
                    } }, 600);
                }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Exception ignored) { }
    }

    /* ---------- Verifikasyon PIN (aparèy konfyans) ---------- */
    private boolean needsLock() { return Prefs.lockSeconds(this) >= 0 && !Prefs.token(this).isEmpty(); }

    private String unlockUrl(String next) {
        String path = "/frontend/dashboard.php";
        try {
            Uri n = Uri.parse(next);
            if (n.getPath() != null && n.getPath().contains("/frontend/")) path = n.getEncodedPath() + (n.getEncodedQuery() != null ? "?" + n.getEncodedQuery() : "");
        } catch (Exception ignored) { }
        return Api.base(this) + "/frontend/unlock.php?lock=1&next=" + Uri.encode(path);
    }

    private boolean isOwnPage(String url) {
        if (url == null) return false;
        Uri u = Uri.parse(url), b = Uri.parse(Api.base(this));
        return u.getHost() != null && u.getHost().equalsIgnoreCase(b.getHost());
    }

    private void maybeLock() {
        if (!needsLock() || pausedAt == 0L) return;
        long away = (SystemClock.elapsedRealtime() - pausedAt) / 1000L;
        if (away < Math.max(5, Prefs.lockSeconds(this))) return;
        String cur = web.getUrl();
        if (!isOwnPage(cur)) return;
        if (cur.matches(".*/frontend/(unlock|login|register|forgot-pin|terms|privacy|refund|verify-email|complete-email|logout|change-pin)\\.php.*")) return;
        web.loadUrl(unlockUrl(cur));
    }

    private void hideSplash() {
        if (splashDone) return;
        splashDone = true;
        splash.animate().alpha(0f).setDuration(350).withEndAction(new Runnable() {
            @Override public void run() { splash.setVisibility(View.GONE); }
        }).start();
    }

    /**
     * Sekirite (Cross-App Scripting): MainActivity louvri lè lòt app voye l yon Intent.
     * Nou aksepte "open_url" sèlman si se notifikasyon pa nou ki kreye l (siyati HMAC ak kle sekrè aparèy la).
     */
    private String trustedOpenUrl(Intent in) {
        if (in == null) return null;
        String url;
        String sig;
        try {
            url = in.getStringExtra("open_url");
            sig = in.getStringExtra("open_sig");
        } catch (Exception e) {
            return null;   // Bundle move fòm
        }
        if (url == null || url.isEmpty() || sig == null || sig.isEmpty()) return null;
        String want = Notifier.sign(this, url);
        if (want.isEmpty() || !java.security.MessageDigest.isEqual(want.getBytes(), sig.getBytes())) return null;
        return isOwnUrl(resolve(url, null)) ? url : null;
    }

    /** Vre sèlman pou https://<domèn UpTop la>/... (pa javascript:, file:, content:, intent:, lòt sit). */
    private boolean isOwnUrl(String u) {
        if (u == null) return false;
        try {
            Uri a = Uri.parse(u);
            Uri b = Uri.parse(Api.base(this));
            if (!"https".equalsIgnoreCase(a.getScheme())) return false;
            if (a.getHost() == null || !a.getHost().equalsIgnoreCase(b.getHost())) return false;
            if (a.getPort() != b.getPort()) return false;
            if (a.getUserInfo() != null) return false;
            String bp = b.getPath() == null ? "" : b.getPath();
            String ap = a.getPath() == null ? "" : a.getPath();
            return bp.isEmpty() || bp.equals("/") || ap.startsWith(bp.endsWith("/") ? bp : bp + "/") || ap.equals(bp);
        } catch (Exception e) {
            return false;
        }
    }

    private String resolve(String url, String fallback) {
        if (url == null || url.isEmpty()) return fallback;
        String r;
        if (url.startsWith("https://")) r = url;
        else if (url.matches("^[A-Za-z][A-Za-z0-9+.-]*:.*")) return fallback;   // javascript:, file:, intent:, http:, elatriye
        else if (url.startsWith("//")) return fallback;
        else r = Api.base(this) + "/" + (url.startsWith("/") ? url.substring(1) : url);
        return isOwnUrl(r) ? r : fallback;
    }

    private void setupWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);   // kenbe CSS/JS/imaj an cache pou paj yo louvri pi vit
        s.setOffscreenPreRaster(true);
        s.setUserAgentString(s.getUserAgentString() + " UpTopApp/" + BuildConfigHelper.version(this));
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Bridge(), "UpTopApp");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return handleUrl(req.getUrl());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                // Pa gen ba chajman: paj la parèt dirèkteman.
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                if (isOwnUrl(url) && !url.contains("unlock") && !url.contains("login")) maybeStartupPerms();
                final long min = getResources().getInteger(R.integer.splash_ms);
                ui.postDelayed(new Runnable() { @Override public void run() { hideSplash(); } }, min);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) showOffline();
            }
        });

        // Telechajman (egz. mesaj vokal tikè / chat): sere fichye a nan Downloads ak sesyon itilizatè a
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return;
                String name = URLUtil.guessFileName(url, contentDisposition, mimeType);
                DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(url));
                String ck = CookieManager.getInstance().getCookie(url);
                if (ck != null) rq.addRequestHeader("Cookie", ck);
                if (userAgent != null) rq.addRequestHeader("User-Agent", userAgent);
                if (mimeType != null && !mimeType.isEmpty()) rq.setMimeType(mimeType);
                rq.setTitle(name);
                rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                else rq.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, name);
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm != null) { dm.enqueue(rq); Toast.makeText(this, L3("Ap telechaje ", "Téléchargement de ", "Downloading ") + name + "...", Toast.LENGTH_SHORT).show(); }
            } catch (Exception e) {
                Toast.makeText(this, L3("Telechajman an pa mache. Eseye ankò.", "Le téléchargement a échoué. Réessayez.", "The download failed. Try again."), Toast.LENGTH_SHORT).show();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            /** Kamera (KYC UpTop + verifikasyon Tranzak) ak mikwo (mesaj vokal). Admin an kontwole sa ki pèmèt. */
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                ui.post(new Runnable() {
                    @Override public void run() { handleMediaRequest(req); }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (!RemoteConfig.perm(MainActivity.this, "files", true)) return false;
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                boolean wantsImage = true;
                try {
                    String[] acc = params.getAcceptTypes();
                    if (acc != null && acc.length > 0 && !(acc.length == 1 && acc[0].isEmpty())) {
                        wantsImage = false;
                        for (String a : acc) if (a.isEmpty() || a.startsWith("image") || a.equals("*/*")) wantsImage = true;
                    }
                } catch (Exception ignored) { }
                boolean cam = wantsImage && RemoteConfig.perm(MainActivity.this, "camera", true);
                pendingCaptureOnly = cam && params.isCaptureEnabled();
                if (cam && !PermSheet.usable(MainActivity.this, PermSheet.CAMERA)) {
                    // Kamera poko otorize: fenèt Otorizasyon an monte; apre li fèmen nou louvri galri/kamera a.
                    perms().show(PermSheet.CAMERA, new Runnable() {
                        @Override public void run() { if (fileCb != null) openChooser(PermSheet.usable(MainActivity.this, PermSheet.CAMERA)); }
                    });
                    return true;
                }
                return openChooser(cam);
            }
        });
    }

    /** Ki pèmisyon Android yon resous WebView bezwen. */
    private static String androidPerm(String res) {
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) return Manifest.permission.CAMERA;
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res)) return Manifest.permission.RECORD_AUDIO;
        return null;
    }

    private void handleMediaRequest(PermissionRequest req) {
        Uri o = req.getOrigin();
        String origin = o == null ? "" : o.toString();
        boolean own = !origin.isEmpty() && isOwnUrl(origin.replaceAll("/$", "") + "/");
        boolean trusted = own || (origin.startsWith("https://") && RemoteConfig.cameraHost(this, o.getHost()));
        java.util.ArrayList<String> ok = new java.util.ArrayList<>();
        java.util.ArrayList<String> need = new java.util.ArrayList<>();
        boolean ask = false; String focusKey = null;
        for (String r : req.getResources()) {
            boolean allow = false;
            String key = null;
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) { allow = trusted && RemoteConfig.perm(this, "camera", true); key = PermSheet.CAMERA; }
            else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) { allow = trusted && RemoteConfig.perm(this, "mic", true); key = PermSheet.MIC; }
            if (!allow) continue;
            ok.add(r);
            if (!PermSheet.usable(this, key)) { ask = true; if (focusKey == null || PermSheet.CAMERA.equals(key)) focusKey = key; }
        }
        if (ok.isEmpty()) { req.deny(); return; }
        if (!ask) { req.grant(ok.toArray(new String[0])); return; }
        // Yon paj mande kamera/mikwo men li poko otorize (oswa kliyan an etenn li): fenèt Otorizasyon an monte anba.
        if (pendingMic != null) pendingMic.deny();
        pendingMic = req;
        pendingRes = ok.toArray(new String[0]);
        perms().show(focusKey, new Runnable() { @Override public void run() { finishMediaRequest(); } });
    }

    /** Apre fenèt Otorizasyon an fèmen: nou bay paj la sa ki otorize, nou refize rès la. */
    private void finishMediaRequest() {
        PermissionRequest req = pendingMic; String[] res = pendingRes;
        pendingMic = null; pendingRes = null;
        if (req == null) return;
        java.util.ArrayList<String> ok = new java.util.ArrayList<>();
        for (String r : res == null ? new String[0] : res) {
            String key = PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r) ? PermSheet.CAMERA : PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r) ? PermSheet.MIC : null;
            if (key != null && PermSheet.usable(this, key)) ok.add(r);
        }
        try { if (ok.isEmpty()) req.deny(); else req.grant(ok.toArray(new String[0])); } catch (Exception ignored) { }
    }

    /** Louvri galri a (ak kamera a si li pèmèt). Foto kamera a rete nan kach prive app la. */
    private boolean openChooser(boolean withCamera) {
        Intent camI = null;
        if (withCamera && PermSheet.usable(this, PermSheet.CAMERA)) {
            try {
                java.io.File dir = new java.io.File(getCacheDir(), "capture");
                if (!dir.isDirectory()) dir.mkdirs();
                captureFile = new java.io.File(dir, "kyc_" + System.currentTimeMillis() + ".jpg");
                Uri out = CaptureProvider.uri(this, captureFile.getName());
                camI = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
                camI.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, out);
                camI.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                camI.setClipData(android.content.ClipData.newRawUri("", out));
            } catch (Exception e) { camI = null; captureFile = null; }
        } else captureFile = null;
        Intent launch;
        if (camI != null && pendingCaptureOnly) launch = camI;
        else {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("image/*");
            launch = Intent.createChooser(pick, null);
            if (camI != null) launch.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camI});
        }
        try {
            ignoreNextResume = true;
            startActivityForResult(launch, REQ_FILE);
        } catch (ActivityNotFoundException e) {
            // Nou deja reponn WebView la (null): retounen true pou li pa rele callback la de fwa
            if (fileCb != null) fileCb.onReceiveValue(null);
            fileCb = null;
            captureFile = null;
        }
        return true;
    }

    /** true = nou jere lyen an deyò WebView la. */
    private boolean handleUrl(Uri u) {
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
        boolean external = !(scheme.equals("http") || scheme.equals("https"))
                || host.equals("wa.me") || host.endsWith("whatsapp.com") || host.equals("play.google.com")
                || host.endsWith("maps.google.com")
                || (RemoteConfig.perm(this, "kyc_external", false) && RemoteConfig.cameraHost(this, host));
        if (!external) return false;
        try {
            Intent i = scheme.equals("intent") ? Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) : new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) { }
        return true;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            Uri[] result = null;
            if (res == RESULT_OK && data != null && data.getData() != null) result = new Uri[]{data.getData()};
            else if (res == RESULT_OK && captureFile != null && captureFile.length() > 0) result = new Uri[]{CaptureProvider.uri(this, captureFile.getName())};
            fileCb.onReceiveValue(result);
            fileCb = null;
            captureFile = null;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (web == null) return;
        String open = trustedOpenUrl(intent);
        if (open != null) web.loadUrl(resolve(open, Api.base(this)));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web == null || offline == null) return;
        web.onResume();
        if (perms != null) perms.refresh();
        if (ignoreNextResume) ignoreNextResume = false; else maybeLock();
        pausedAt = 0L;
        // Lè app la louvri, nou tcheke notifikasyon yo tousuit, epi chak kèk segonn pandan li rete louvri.
        ui.removeCallbacks(fgPoll);
        ui.post(fgPoll);
    }

    private final Runnable fgPoll = new Runnable() {
        @Override public void run() {
            if (!Prefs.token(MainActivity.this).isEmpty()) {
                new Thread(new Runnable() { @Override public void run() { Api.poll(getApplicationContext()); } }).start();
            }
            ui.postDelayed(this, Math.max(15, Prefs.interval(MainActivity.this)) * 1000L);
        }
    };

    @Override
    protected void onPause() {
        pausedAt = SystemClock.elapsedRealtime();
        ui.removeCallbacks(fgPoll);
        if (web != null && offline != null) { web.onPause(); CookieManager.getInstance().flush(); }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (perms != null) perms.dismiss();
        try {
            if (netCb != null && Build.VERSION.SDK_INT >= 24) ((ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb);
        } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() { handleBack(); }

    private void handleBack() {
        if (web == null || offline == null) { finish(); return; }
        if (offline.getVisibility() == View.VISIBLE) { finish(); return; }
        web.evaluateJavascript("(function(){if(window.upKpClose&&window.upKpClose())return 'closed';var o=document.querySelector('.up-lang-ov.on,.upcf-ov.on');if(o){o.click();return 'closed'}var lo=document.getElementById('upLogoutSheet');if(lo&&!lo.hidden){lo.hidden=true;document.body.style.overflow='';return 'closed'}var m=[].slice.call(document.querySelectorAll('.modal-overlay,.modal-backdrop,.ttt-modal-backdrop,.inapp-modal-overlay,.up-modal-overlay,.quiz-modal,.contact-modal-overlay,.ticket-modal-overlay,.msg-modal-overlay')).filter(function(x){var c=getComputedStyle(x);return c.display!=='none'&&c.visibility!=='hidden'&&x.getClientRects().length>0});if(m.length){var t=m[m.length-1],c=t.querySelector('[data-close],.modal-close,.close-btn,.btn-close,.close,[onclick*=lose]');if(c){c.click();return 'closed'}}return ''})()", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                if (v != null && v.contains("closed")) return;
                if (web.canGoBack()) web.goBack(); else finish();
            }
        });
    }

    private void showMicSettingsDialog(boolean camera) {
        try {
            new AlertDialog.Builder(this)
                .setTitle(camera ? L3("Kamera a bloke", "Caméra bloquée", "Camera blocked") : L3("Mikwo a bloke", "Micro bloqué", "Microphone blocked"))
                .setMessage(camera
                    ? L3("Pou fè verifikasyon KYC ou, pèmèt UpTop itilize kamera a nan paramèt telefòn ou.", "Pour faire votre vérification KYC, autorisez UpTop à utiliser la caméra dans les paramètres de votre téléphone.", "To complete your KYC check, allow UpTop to use the camera in your phone settings.")
                    : L3("Pou voye mesaj vokal, pèmèt UpTop itilize mikwo a nan paramèt telefòn ou.", "Pour envoyer des messages vocaux, autorisez UpTop à utiliser le micro dans les paramètres de votre téléphone.", "To send voice messages, allow UpTop to use the microphone in your phone settings."))
                .setPositiveButton(L3("Louvri paramèt", "Ouvrir les paramètres", "Open settings"), (d, w) -> {
                    try {
                        ignoreNextResume = true;
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                    } catch (Exception ignored) {}
                })
                .setNegativeButton(L3("Pita", "Plus tard", "Later"), null)
                .show();
        } catch (Exception ignored) {}
    }

    private void askNotifPermission() {
        // Notifikasyon poko otorize: fenèt Otorizasyon an (pa fenèt Android la dirèkteman). Si kliyan an etenn yo, nou respekte sa.
        if (!PermSheet.sysGranted(this, PermSheet.NOTIF) && Prefs.permOn(this, PermSheet.NOTIF) && !perms().isShowing()) perms().show(PermSheet.NOTIF, null);
    }

    /** Bouton "Eseye ankò" paj san koneksyon an. */
    private class OfflineBridge {
        @JavascriptInterface
        public void retry() { ui.post(new Runnable() { @Override public void run() { retryOnline(); } }); }
    }

    /** Fonksyon sit la ka rele: window.UpTopApp.setToken(...) */
    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == PermSheet.REQ) { if (this.perms != null) this.perms.refresh(); return; }
        if (code == REQ_MIC && pendingMic != null) {
            java.util.ArrayList<String> ok = new java.util.ArrayList<>();
            boolean blocked = false;
            String blockedPerm = null;
            for (String r : pendingRes == null ? new String[0] : pendingRes) {
                String ap = androidPerm(r);
                if (ap == null || checkSelfPermission(ap) == PackageManager.PERMISSION_GRANTED) ok.add(r);
                else if (!shouldShowRequestPermissionRationale(ap)) { blocked = true; blockedPerm = ap; }
            }
            if (ok.isEmpty()) pendingMic.deny(); else pendingMic.grant(ok.toArray(new String[0]));
            // Si moun nan te refize "pou tout tan", Android pa montre fenèt la ankò: ofri l louvri paramèt app la
            if (blocked) showMicSettingsDialog(Manifest.permission.CAMERA.equals(blockedPerm));
            pendingMic = null;
            pendingRes = null;
        } else if (code == REQ_FILECAM) {
            boolean granted = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
            if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) showMicSettingsDialog(true);
            if (fileCb != null) openChooser(granted);
        }
    }

    private class Bridge {
        @JavascriptInterface
        public void setToken(final String token) {
            if (token == null || token.length() < 20) return;
            if (token.equals(Prefs.token(MainActivity.this))) return;
            Prefs.setToken(MainActivity.this, token);
            ui.post(new Runnable() {
                @Override public void run() {
                    askNotifPermission();
                    NotifyJob.schedule(MainActivity.this);
                    new Thread(new Runnable() { @Override public void run() { Api.poll(getApplicationContext()); RealtimeService.sync(getApplicationContext()); } }).start();
                }
            });
        }

        @JavascriptInterface
        public void clearToken() {
            Prefs.setToken(MainActivity.this, "");
            ui.post(new Runnable() {
                @Override public void run() {
                    NotifyJob.cancel(MainActivity.this);
                    RealtimeService.sync(MainActivity.this);
                }
            });
        }

        @JavascriptInterface
        public void setLang(String l) { Prefs.setLang(MainActivity.this, l); }

        @JavascriptInterface
        public void setLock(int seconds) { Prefs.setLockSeconds(MainActivity.this, seconds); }

        @JavascriptInterface
        public String hasToken() { return Prefs.token(MainActivity.this).isEmpty() ? "0" : "1"; }

        @JavascriptInterface
        public String version() { return BuildConfigHelper.version(MainActivity.this); }

        /** Meni Paramèt sit la: louvri fenèt Otorizasyon app la. */
        @JavascriptInterface
        public void openPermissions() { ui.post(new Runnable() { @Override public void run() { perms().show(null, null); } }); }

        @JavascriptInterface
        public String permSummary() { return perms().summaryJson(); }

        @JavascriptInterface
        public void requestNotifications() { ui.post(new Runnable() { @Override public void run() { askNotifPermission(); } }); }

        /* ---------- Sekirite avanse (biometrik) ---------- */
        @JavascriptInterface
        public String bioStatus() {
            return Biometric.availability(MainActivity.this) + (Biometric.enrolled(MainActivity.this) ? ":on" : ":off");
        }

        @JavascriptInterface
        public void bioEnable(final String token, final String title, final String sub, final String cb) {
            if (token == null || token.length() < 32 || token.length() > 200) { jsCallback(cb, false, "", "bad_token"); return; }
            ui.post(new Runnable() {
                @Override public void run() {
                    if (!onOwnPage()) return;
                    Biometric.enable(MainActivity.this, token, title, sub, new Biometric.Result() {
                        @Override public void done(boolean ok, String v, String err) { jsCallback(cb, ok, "", err); }
                    });
                }
            });
        }

        @JavascriptInterface
        public void bioUnlock(final String title, final String sub, final String cb) {
            ui.post(new Runnable() {
                @Override public void run() {
                    if (!onOwnPage()) return;
                    Biometric.unlock(MainActivity.this, title, sub, new Biometric.Result() {
                        @Override public void done(boolean ok, String v, String err) { jsCallback(cb, ok, v, err); }
                    });
                }
            });
        }

        @JavascriptInterface
        public void bioClear() { Biometric.clear(MainActivity.this); }
    }
}
