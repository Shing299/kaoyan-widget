package com.kaoyan.widget;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * 设备端离线 TTS：**点播放按钮才合成**，合成结果落到 `filesDir/tts/<md5>.wav`，
 * 再由 {@link MainActivity} 的 WebViewClient 以 `https://appassets.local/tts/` 提供给页面播放。
 *
 * 为什么不预生成全部词：词库 5398 个词、每条 wav 约 50 KB，全量约 257 MB；
 * 而本机引擎实测 90 ms/词，点一下 200–330 ms 就出声，按需合成 + 磁盘缓存完全够用。
 *
 * 三个必须注意的点（都实测过）：
 *  · Manifest 里不加 {@code <queries>} 声明 TTS_SERVICE，Android 11+ 拿不到引擎，
 *    onInit 直接回调 ERROR，且不崩不报错 —— 最难查的一个坑；
 *  · 引擎初始化约 100–200 ms，**不能放启动路径**，第一次点播放时才 init；
 *  · 某些引擎的 synthesizeToFile 回调可能不触发，必须有超时兜底，否则页面永远转圈。
 */
public class Tts {

    /** 合成结果回调（都在主线程）。 */
    public interface Cb {
        /** 合成完成且文件可读；file 是缓存里的绝对路径。 */
        void onReady(String token, String file, String mime);

        /** 失败原因（无引擎 / 超时 / 写入失败），前端据此提示并复位按钮。 */
        void onFail(String token, String reason);
    }

    private static final long TIMEOUT_MS = 8000;
    private static final String MIME = "audio/wav";

    private static TextToSpeech engine;
    private static boolean initing = false;
    private static boolean available = false;
    /** 本机确实没有可用引擎时置 true，避免每次进来都白试一遍。 */
    private static boolean dead = false;
    private static Cb cb;

    private static Context app;
    private static String pendText, pendLang, pendToken;
    private static String flightToken;
    private static File flightFile;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void setCb(Context ctx, Cb c) {
        app = ctx.getApplicationContext();
        cb = c;
    }

    /** 语言是否可用；引擎还没起来时也返回 false。 */
    static boolean available() { return available; }

    /** Activity 销毁时调用。下次用到会重新 init。 */
    static void release() {
        cb = null;
        try { if (engine != null) engine.shutdown(); } catch (Throwable e) { }
        engine = null;
        initing = false;
        available = false;
        pendText = pendLang = pendToken = null;
        flightToken = null;
        flightFile = null;
    }

    /**
     * 请求朗读一段文本。
     *
     * @param ctx   Context（只用于定位缓存目录）
     * @param text  要朗读的原文；中文释义会先按 {@link #sanitizeZh} 净化
     * @param lang  "en" / "zh"
     * @param token 前端生成的请求号，回调用同一个号找回按钮
     */
    static void say(Context ctx, String text, String lang, String token) {
        if (app == null) app = ctx.getApplicationContext();
        if (token == null) return;
        if (text == null || text.trim().length() == 0) { fail(token, "empty"); return; }
        if (dead) { fail(token, "no_engine"); return; }

        boolean zh = "zh".equals(lang);
        String spoken = zh ? sanitizeZh(text) : text.trim();
        if (spoken.length() == 0) { fail(token, "empty"); return; }

        String lg = zh ? "zh" : "en";
        File f = cacheFile(spoken, lg);
        if (f.exists() && f.length() > 512) {
            // 缓存命中：不用等引擎，直接播
            ready(token, f);
            return;
        }

        pendText = spoken;
        pendLang = lg;
        pendToken = token;

        if (engine == null) initEngine();
        else if (!available) { if (!initing) fail(token, "no_engine"); }
        else doSynth();
    }

    private static void initEngine() {
        if (initing) return;
        initing = true;
        try {
            engine = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    initing = false;
                    available = status == TextToSpeech.SUCCESS && engine != null;
                    if (!available) {
                        dead = true;
                        String t = pendToken;
                        pendToken = null;
                        fail(t, "no_engine");
                        return;
                    }
                    try { engine.setOnUtteranceProgressListener(new Progress()); } catch (Throwable e) { }
                    if (pendToken != null) doSynth();
                }
            });
        } catch (Throwable e) {
            initing = false;
            dead = true;
            String t = pendToken;
            pendToken = null;
            fail(t, "no_engine");
            return;
        }
        // init 卡住也要兜底（正常 100–200 ms）
        final String t = pendToken;
        if (t != null) MAIN.postDelayed(new Runnable() {
            @Override public void run() {
                if (initing && t.equals(pendToken)) {
                    initing = false;
                    dead = true;
                    pendToken = null;
                    fail(t, "no_engine");
                }
            }
        }, TIMEOUT_MS);
    }

    private static void applyLang(String lang) {
        try {
            if ("zh".equals(lang)) engine.setLanguage(Locale.SIMPLIFIED_CHINESE);
            else engine.setLanguage(Locale.US);
        } catch (Throwable e) { }
    }

    private static void doSynth() {
        String token = pendToken, lang = pendLang, text = pendText;
        pendToken = pendText = pendLang = null;
        if (token == null || text == null) return;
        if (engine == null) { fail(token, "no_engine"); return; }

        File f;
        try {
            applyLang(lang);
            f = cacheFile(text, lang);
            trimCache(f.getParentFile(), 200, 20L * 1024 * 1024);
        } catch (Throwable e) { fail(token, "io"); return; }

        flightToken = token;
        flightFile = f;

        int r;
        try {
            r = engine.synthesizeToFile(text, null, f, token);
        } catch (Throwable e) { r = TextToSpeech.ERROR; }

        if (r != TextToSpeech.SUCCESS) {
            flightToken = null;
            flightFile = null;
            fail(token, "synth_failed");
            return;
        }
        armTimeout(token);
    }

    private static final class Progress extends UtteranceProgressListener {
        @Override public void onStart(String id) { }

        @Override public void onDone(String id) { finish(id, true); }

        @Override public void onError(String id) { finish(id, false); }
    }

    private static void finish(String id, final boolean ok) {
        final String token = flightToken != null ? flightToken : id;
        final File f = flightFile;
        flightToken = null;
        flightFile = null;
        MAIN.post(new Runnable() {
            @Override public void run() {
                if (ok && f != null && f.exists() && f.length() > 512) ready(token, f);
                else fail(token, "synth_failed");
            }
        });
    }

    /** 超时兜底：某些引擎的 onDone/onError 都不回调，不清掉就会永远转圈。 */
    private static void armTimeout(final String token) {
        MAIN.postDelayed(new Runnable() {
            @Override public void run() {
                if (token.equals(flightToken)) {
                    flightToken = null;
                    flightFile = null;
                    fail(token, "timeout");
                }
            }
        }, TIMEOUT_MS);
    }

    private static void ready(String token, File f) {
        Cb c = cb;
        if (c != null && token != null) c.onReady(token, f.getAbsolutePath(), MIME);
    }

    private static void fail(String token, String reason) {
        Cb c = cb;
        if (c != null && token != null) c.onFail(token, reason);
    }

    /** 缓存文件名：md5(语言 + 文本)。同一段文本永远落到同一个文件。 */
    static File cacheFile(String text, String lang) {
        File d = new File(app.getFilesDir(), "tts");
        if (!d.exists()) d.mkdirs();
        return new File(d, md5(lang + "\u0000" + text) + ".wav");
    }

    /**
     * 缓存清理：超过 maxFiles 或 maxBytes 时按「最后修改时间」删最旧的。
     * 一条 wav 约 50 KB，200 条约 10 MB，够覆盖最近几天的复习。
     */
    private static void trimCache(File dir, int maxFiles, long maxBytes) {
        if (dir == null) return;
        try {
            File[] fs = dir.listFiles();
            if (fs == null || fs.length == 0) return;
            long total = 0;
            for (File f : fs) total += f.length();
            if (fs.length <= maxFiles && total <= maxBytes) return;

            java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
                @Override public int compare(File a, File b) {
                    long x = a.lastModified(), y = b.lastModified();
                    return x < y ? -1 : (x > y ? 1 : 0);
                }
            });
            for (int i = 0; i < fs.length; i++) {
                if (fs.length - i <= maxFiles && total <= maxBytes) break;
                total -= fs[i].length();
                fs[i].delete();
            }
        } catch (Throwable e) { }
    }

    static String md5(String s) {
        try {
            MessageDigest d = MessageDigest.getInstance("MD5");
            byte[] b = d.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(32);
            for (byte x : b) {
                int v = x & 0xFF;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (Throwable e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /**
     * 中文释义朗读前净化。
     *
     * 词库里的释义形如 `vt.离弃,丢弃;遗弃,抛弃;放弃`、`ad.(…)点钟(与1至12数字连用)`，
     * 直接丢给 TTS 会把「v t 点」「括号省略号」一起念出来。处理：
     *  · 去掉开头的词性标记（n. / vt. / v./n. / a. …）；
     *  · 去掉纯英文的括注 `(for)`、`(…)`；
     *  · `;` `、` `…` 一律换成逗号，让 TTS 断句正常；
     *  · 去掉方括号标记 `[复]` `[新]`。
     */
    static String sanitizeZh(String s) {
        if (s == null) return "";
        String t = s.trim();
        t = t.replace("[复]", "").replace("[新]", "");
        t = t.replaceAll("^(?:[a-zA-Z]{1,5}\\.\\s*)+", "");
        t = t.replaceAll("\\([A-Za-z.…\\s]*\\)", "");
        t = t.replaceAll("\\[.*?\\]", "");
        t = t.replace(';', '，').replace('、', '，').replace('…', '，');
        t = t.replaceAll("\\s+", "");
        t = t.replaceAll("，{2,}", "，");
        t = t.replaceAll("^[，,。.]+", "").replaceAll("[，,]+$", "");
        return t.trim();
    }
}
