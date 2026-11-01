package com.kaoyan.widget;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private boolean showingSetup = false;
    private boolean examSet = false;
    /** 本次启动是否要显示「每日首次打开」的开屏动画。 */
    private boolean splashPending = false;
    static final int REQ_WORDS = 1001;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // v1.3.3：Android 15+ 强制 edge-to-edge（targetSdk 36 后无法 opt-out），
        // 内容会顶到状态栏/导航栏底下。这里给 WebView 铺上系统栏高度的 padding，
        // WebView 内的 CSS 再吃 safe-area（env() 在 Android WebView 上不可靠，
        // 所以由原生这边把实际像素高度通过 CSS 变量传给页面）。
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                // 页面每次重载都会重建 DOM，系统栏高度要重新写进新文档
                Insets.reinject(v);
            }
        });
        web.addJavascriptInterface(new Bridge(this), "App");
        web.setBackgroundColor(0xFFFAF7FF);
        setContentView(web);
        Insets.apply(this, web);
        setupBack();
        splashPending = shouldShowSplash();
        load();
        // 启动唯一的前台服务（推送调度 + 学习弹幕）并确保调度
        BotService.sync(this);
        try { Scheduler.schedule(this); } catch (Exception e) { }
        // 首次安装后申请通知权限 + 引导自启动 / 电池优化
        try { Perms.firstRun(this); } catch (Exception e) { }
    }

    /** 通知权限申请结果：无论允许与否，随后弹出后台运行 / 自启动引导。 */
    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == Perms.REQ_NOTIF) {
            try { Perms.afterNotif(this); } catch (Exception e) { }
        }
    }

    void load() {
        try {
            examSet = Store.loadState(this).optString("exam", "").length() >= 10;
            HtmlView.SPLASH = splashPending;
            String html = HtmlView.build(this);
            showingSetup = HtmlView.FORCE_SETUP || !examSet;
            // edge-to-edge 后内容铺到系统栏底下，状态栏图标的明暗要跟着页面深浅色走
            Insets.syncBarIcons(this, HtmlView.isDark(this));
            web.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
            web.clearHistory();
            web.scrollTo(0, 0);
        } catch (Exception e) { }
    }

    /** 从通知/小组件再次进入时复用同一实例，刷新到最新推送。 */
    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        HtmlView.FORCE_SETUP = false;
        load();
    }

    /** 打开系统文件选择器，导入自定义词库。 */
    void pickWordFile() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("text/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_WORDS);
        } catch (Exception e) { }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_WORDS && res == RESULT_OK && data != null && data.getData() != null) {
            try {
                java.io.InputStream in = getContentResolver().openInputStream(data.getData());
                java.io.FileOutputStream out = new java.io.FileOutputStream(Words.customFile(this));
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
            } catch (Exception e) { }
            load();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
        // 开屏动画只属于「本次启动的第一次进入」：onCreate 那次 load 会被紧跟的
        // onResume 覆盖，真正显示出来的是这一次；之后刷新页面不再弹。
        splashPending = false;
        syncService();
    }

    /**
     * 每日首次打开：今天还没弹过开屏动画就弹，并立刻把日期记进 state.json。
     * （先记日期再显示：即使动画没播完 App 就被杀掉，今天也不会反复弹。）
     */
    boolean shouldShowSplash() {
        try {
            JSONObject st = Store.loadState(this);
            Engine.ensureState(st);
            if (st.optString("exam", "").length() < 10) return false;
            String today = Engine.today();
            if (today.equals(st.optString("splash_day", ""))) return false;
            st.put("splash_day", today);
            Store.saveState(this, st);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 确保前台服务在跑（推送调度与弹幕都由它负责）。 */
    void syncService() { BotService.sync(this); }

    /** 系统深浅色切换时即时刷新界面。 */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        load();
    }

    /**
     * v1.3.3（targetSdk 36）：预测性返回默认开启后，系统**不再调用 onBackPressed()**，
     * 也不分发 KEYCODE_BACK。原「设置页按返回退回主页」的逻辑会整条失效，
     * 变成按返回直接退出 App。这里改用 OnBackInvokedCallback 注册真实回调，
     * 低版本（API < 33）继续走 onBackPressed。
     */
    private Object backCallback;

    @Override
    public void onBackPressed() {
        if (!handleBack()) super.onBackPressed();
    }

    /** @return true 表示已自行处理（留在 App 内），false 表示交给系统退出。 */
    private boolean handleBack() {
        // 在设置页按返回 -> 退回主页；主页按返回 -> 直接回桌面，不再翻 WebView 旧历史
        if (showingSetup && examSet) {
            HtmlView.FORCE_SETUP = false;
            load();
            return true;
        }
        return false;
    }

    /** 注册预测性返回回调（API 33+）；低版本由 onBackPressed 兜底。 */
    @SuppressWarnings("NewApi")
    private void setupBack() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                android.window.OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
                android.window.OnBackInvokedCallback cb = new android.window.OnBackInvokedCallback() {
                    @Override public void onBackInvoked() {
                        if (!handleBack()) finish();
                    }
                };
                d.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
                backCallback = cb;
            }
        } catch (Throwable e) { }
    }
}