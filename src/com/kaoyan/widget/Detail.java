package com.kaoyan.widget;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;

/**
 * 详细释义（英文 / 中文），来自 `assets/detail.jsonl`。
 *
 * 词库里每行只有一条考研短释义（中位 16 字），没有英文释义。
 * 二级界面的「English」块就是从这个文件取的，来源 ECDICT（MIT），
 * 覆盖率 5391/5392 词头，文件 1.2 MB（APK 里不压缩存储）。
 *
 * 加载策略：**首次用到才读，读完常驻内存**。
 * 1.2 MB 的 JSON 解析一次约 120 ms，放启动路径会拖慢首屏，
 * 所以第一次点单词时才 load（此时用户已经预期有一次界面切换）。
 */
public class Detail {

    /** 词头（小写） -> [英文释义, 中文释义]。 */
    private static Map<String, String[]> cache = null;

    /** 只加载一次；多线程安全。 */
    static synchronized void ensure(Context ctx) {
        if (cache != null) return;
        Map<String, String[]> m = new HashMap<String, String[]>();
        InputStream in = null;
        BufferedReader br = null;
        try {
            in = ctx.getAssets().open("detail.jsonl");
            br = new BufferedReader(new InputStreamReader(in, "UTF-8"), 8192);
            String line;
            while ((line = br.readLine()) != null) {
                if (line.length() < 5) continue;
                try {
                    JSONObject o = new JSONObject(line);
                    String w = o.optString("w", "");
                    if (w.length() == 0) continue;
                    m.put(w, new String[]{o.optString("en", ""), o.optString("cn", "")});
                } catch (Exception e) {
                    // 单行坏掉不影响整份数据
                }
            }
        } catch (Throwable e) {
            // 词库文件缺失 / 被清掉：返回空表，界面退回只显示词库短释义
        } finally {
            try { if (br != null) br.close(); } catch (Exception e) { }
            try { if (in != null) in.close(); } catch (Exception e) { }
        }
        cache = m;
    }

    /**
     * 取英文释义；没有则返回空串。
     * 词头大小写不敏感（词库里 April / March 这类大写开头也能命中）。
     */
    static String en(Context ctx, String word) {
        String[] v = get(ctx, word);
        return v == null ? "" : v[0];
    }

    /** 取 ECDICT 中文释义（词库短释义优先由调用方处理）；没有返回空串。 */
    static String cn(Context ctx, String word) {
        String[] v = get(ctx, word);
        return v == null ? "" : v[1];
    }

    private static String[] get(Context ctx, String word) {
        if (word == null) return null;
        ensure(ctx);
        Map<String, String[]> m = cache;
        if (m == null) return null;
        String k = word.trim().toLowerCase();
        String[] v = m.get(k);
        if (v != null) return v;
        // 词库里 `oˈclock` 这种带重音符号的脏词头，去掉非 ASCII 再查一次
        String ascii = k.replaceAll("[^a-z0-9'\\-]", "");
        return ascii.length() > 0 && !ascii.equals(k) ? m.get(ascii) : null;
    }

    /** 已加载的条目数（设置页 / 调试用）。 */
    static int size() {
        return cache == null ? 0 : cache.size();
    }

    /**
     * 给前端用：返回 `{"en":"…","cn":"…"}`。
     * 由 {@code App.detail(word)} 直接同步返回，前端 JSON.parse 后填进浮层。
     *
     * 走 JS 接口而不是在 build HTML 时一次性内联，是因为整份 detail.jsonl 有 1.1 MB，
     * 构造页面的路径上解析它会给每次首屏加约 120 ms；放到「点开某个词」时才读，
     * 用户此时已经预期有一次展开，感知上反而更轻。
     */
    static String json(Context ctx, String word) {
        String e = en(ctx, word);
        String c = cn(ctx, word);
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("en", e);
            o.put("cn", c);
            return o.toString();
        } catch (Throwable t) {
            return "{\"en\":\"\",\"cn\":\"\"}";
        }
    }
}
