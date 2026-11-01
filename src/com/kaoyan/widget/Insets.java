package com.kaoyan.widget;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.webkit.WebView;

/**
 * Android 15+ 强制 edge-to-edge 适配（targetSdk 36 起连 opt-out 都没有了）。
 *
 * 原则：**只在一处**扣系统栏高度，避免重复加边距
 * （第一版既设了 WebView 的 margin，又在 CSS 里写 padding-top，顶上多出一大块空白）。
 *
 * 最终做法：
 *  · WebView 铺满整屏（不加 margin / padding），深色背景才能一直垫到屏幕边缘；
 *  · 系统栏透明，内容延伸到状态栏 / 导航栏底下 —— 这才是 edge-to-edge 的本意；
 *  · 把量到的真实像素高度写进 CSS 变量 --inset-top / --inset-bottom，
 *    页面自己用 calc() 让位（body 的 padding、#dock 的 bottom）；
 *  · 同时按深浅色切换状态栏图标明暗，否则黑图标压在深色背景上看不见。
 *
 * 为什么不用 env(safe-area-inset-*)：那是 iOS Safari 的概念，
 * Android WebView 上恒为 0，写了也白写。
 */
public class Insets {

    /** 最近一次量到的系统栏高度，供页面重新加载后补发（页面没加载完时 JS 静默失败）。 */
    private static int lastTop = 0, lastBottom = 0;

    /** 初始化：系统栏透明 + 监听 insets 变化。 */
    static void apply(final Activity act, final WebView web) {
        try {
            Window w = act.getWindow();
            w.setStatusBarColor(0x00000000);
            w.setNavigationBarColor(0x00000000);

            web.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                    try {
                        int t, b;
                        if (Build.VERSION.SDK_INT >= 30) {
                            android.graphics.Insets sb =
                                in.getInsets(WindowInsets.Type.systemBars());
                            t = sb.top;
                            b = sb.bottom;
                        } else {
                            t = in.getSystemWindowInsetTop();
                            b = in.getSystemWindowInsetBottom();
                        }
                        inject(web, t, b);
                    } catch (Throwable e) { }
                    return in;
                }
            });
            web.requestApplyInsets();
        } catch (Throwable t) { }
    }

    /**
     * 把系统栏高度写进页面的 CSS 变量。
     *
     * 关键：{@link WindowInsets} 给的是**设备像素**，而 CSS 的 px 是 dp 单位。
     * 直接把 139 写进 CSS 会变成 139dp ≈ 487 设备像素（本机 density 3.5），
     * 顶部会多出一大块空白 —— 这是第一版的实际踩坑。必须除以 density 换算。
     */
    static void inject(WebView web, int topPx, int bottomPx) {
        lastTop = topPx;
        lastBottom = bottomPx;
        try {
            if (web == null) return;
            float d = web.getResources().getDisplayMetrics().density;
            if (d <= 0) d = 1f;
            int top = Math.round(topPx / d);
            int bottom = Math.round(bottomPx / d);
            String js = "(function(){var r=document.documentElement;if(!r)return;"
                    + "r.style.setProperty('--inset-top','" + top + "px');"
                    + "r.style.setProperty('--inset-bottom','" + bottom + "px');})()";
            web.evaluateJavascript(js, null);
        } catch (Throwable t) { }
    }

    /** 页面每次重载后调用：DOM 是新建的，缓存的高度要重新写进去。 */
    static void reinject(WebView web) {
        inject(web, lastTop, lastBottom);
    }

    /**
     * 状态栏 / 导航栏图标明暗：深色页面 -> 浅色图标，浅色页面 -> 深色图标。
     * edge-to-edge 后内容铺到系统栏底下，不调这个会出现黑图标压深色背景看不见。
     */
    static void syncBarIcons(Activity act, boolean dark) {
        try {
            Window w = act.getWindow();
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = w.getInsetsController();
                if (c == null) return;
                // APPEARANCE_LIGHT_STATUS_BARS = 8, APPEARANCE_LIGHT_NAVIGATION_BARS = 16
                int light = 8 | 16;
                c.setSystemBarsAppearance(dark ? 0 : light, light);
            } else {
                View dv = w.getDecorView();
                int flags = dv.getSystemUiVisibility();
                // SYSTEM_UI_FLAG_LIGHT_STATUS_BAR = 0x2000 (API 23)
                // SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR = 0x10 (API 26)
                if (dark) flags &= ~(0x2000 | 0x10);
                else      flags |=  (0x2000 | 0x10);
                dv.setSystemUiVisibility(flags);
            }
        } catch (Throwable t) { }
    }
}
