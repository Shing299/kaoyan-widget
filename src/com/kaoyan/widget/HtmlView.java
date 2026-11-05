package com.kaoyan.widget;

import android.content.Context;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public class HtmlView {

    /** 由侧边栏「设置」触发，强制显示设置页。 */
    public static boolean FORCE_SETUP = false;

    /** 本次页面加载是否显示「每日首次打开」的开屏动画（由 MainActivity 在 load 前设置）。 */
    public static boolean SPLASH = false;

    public static String build(Context ctx) {
        JSONObject st = Store.loadState(ctx);
        Engine.ensureState(st);
        String exam = st.optString("exam", "");
        String today = Engine.today();
        if (FORCE_SETUP || exam.length() < 10) return setupPage(ctx, exam, today);
        boolean splash = SPLASH;

        JSONArray all = Store.readHistory(ctx, 0);
        List<JSONObject> todays = new ArrayList<JSONObject>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject r = all.optJSONObject(i);
            if (r == null) continue;
            if (r.optString("ts", "").startsWith(today)) todays.add(r);
        }
        if (todays.isEmpty()) {
            for (int i = Math.max(0, all.length() - 8); i < all.length(); i++) {
                JSONObject r = all.optJSONObject(i);
                if (r != null) todays.add(r);
            }
        }
        // 从新到旧排序
        for (int i = 1; i < todays.size(); i++) {
            JSONObject cur = todays.get(i);
            String cts = cur.optString("ts", "");
            int j = i - 1;
            while (j >= 0 && todays.get(j).optString("ts", "").compareTo(cts) < 0) {
                todays.set(j + 1, todays.get(j)); j--;
            }
            todays.set(j + 1, cur);
        }

        int total = 0;
        for (JSONObject r : todays) {
            JSONArray l = r.optJSONArray("lines");
            if (l != null) total += l.length();
        }

        int dl = Engine.daysLeft(st, today);
        // v1.3.2：单词列表的显示模式（both=中英双语 / en=仅英文 / cn=仅中文），默认双语
        String vm = viewMode(st);

        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><html");
        String htmlCls = (isDark(ctx) ? "dk " : "") + ("both".equals(vm) ? "" : "vm-" + vm);
        if (htmlCls.trim().length() > 0) h.append(" class='").append(htmlCls.trim()).append("'");
        h.append("><head><meta charset='utf-8'>");
        h.append("<meta name='viewport' content='width=device-width,initial-scale=1'>");
        h.append("<title>考研单词·今日</title><style>");
        h.append("body{font-family:-apple-system,'Noto Sans SC',sans-serif;margin:0;padding:16px;padding-top:calc(16px + var(--inset-top));background:#faf7ff;color:#2b2340}");
        h.append("h1{font-size:20px;margin:0 0 4px}");
        h.append(".hrow{display:flex;align-items:baseline;justify-content:space-between;gap:10px;margin:0 0 4px}");
        h.append(".hrow h1{margin:0}");
        h.append(".cd{flex:0 0 auto;font-style:italic;font-size:13px;color:#9a8fb5}");
        h.append("html.dk .cd{color:#a99fc4}");
        h.append("p.sub{color:#8a7fa8;font-size:13px;margin:0 0 16px}");
        h.append(".batch{background:#fff;border-radius:14px;padding:12px 14px;margin-bottom:12px;box-shadow:0 2px 8px rgba(120,90,200,.08)}");
        h.append(".bt{font-size:13px;color:#7a5cc0;font-weight:600;margin-bottom:6px}");
        h.append(".w{display:flex;gap:8px;padding:7px 0;border-top:1px dashed #eee;font-size:15px;line-height:1.5;align-items:baseline}");
        h.append(".w:first-of-type{border-top:none}");
        h.append(".tag{flex:0 0 auto;font-size:12px;color:#fff;background:#8b6fd6;border-radius:6px;padding:1px 6px}");
        h.append(".tag.rev{background:#e08a3c}");
        h.append(".en{font-weight:700}.ph{color:#9a8fb5;font-size:13px}");
        h.append(".cn{color:#4a4066}");
        // 显示模式：仅英文时藏起中文释义；仅中文时连音标一起藏掉，只留中文
        h.append("html.vm-en .cn{display:none}");
        h.append("html.vm-cn .en,html.vm-cn .ph{display:none}");
        // v1.4：单词行可点，给一点可点反馈
        h.append(".w{cursor:pointer;-webkit-tap-highlight-color:transparent}");
        h.append(".w:active{background:#f6f2ff;border-radius:8px}");
        h.append("html.dk .w:active{background:#2a2440}");
        appendSheetCss(h);
        appendDockCss(h);
        h.append("html.dk{color-scheme:dark}");
        h.append("html.dk body{background:#151221;color:#e7e3f5}");
        h.append("html.dk p.sub{color:#a99fc4}");
        h.append("html.dk .batch{background:#211c33;box-shadow:none}");
        h.append("html.dk .w{border-top-color:#2e2745}");
        h.append("html.dk .bt{color:#b9a4ec}");
        h.append("html.dk .en{color:#fff}");
        h.append("html.dk .ph{color:#9a8fb5}");
        h.append("html.dk .cn{color:#d6d0e8}");
        h.append("</style></head><body>");
        // 标题行：左边「今日单词」，最右侧用斜体显示初试倒计时
        h.append("<div class='hrow'><h1>今日单词</h1><span class='cd'>初试 剩 ")
         .append(dl).append(" 天</span></div>");
        h.append("<p class='sub'>更新 ").append(Engine.nowTs())
         .append(" ｜ 共 ").append(todays.size()).append(" 批 / ").append(total).append(" 词</p>");
        // v1.3.3：老记录里「单词释义」粘连的行按词库反查还原用的词表（第一次用到才加载）
        java.util.List<Words.W> glueDict = null;
        // v1.4：详情浮层用的词条数据。每行一个下标，点击时按下标取，
        // 避免把中文 / 音标塞进 data-* 属性里跟引号、尖括号搏斗。
        JSONArray wd = new JSONArray();
        for (JSONObject r : todays) {
            // 批次标题：历史数据里存的是「考研单词 D25 120/170」，
            // 列表卡片头去掉「考研单词」四个字（v1.3.1 用户要求，见 2026-10-25 截图圈注）
            String bt = r.optString("title", "");
            if (bt.startsWith("考研单词 ")) bt = bt.substring("考研单词 ".length());
            else if (bt.startsWith("考研单词")) bt = bt.substring("考研单词".length()).trim();
            h.append("<div class='batch'><div class='bt'>").append(esc(r.optString("ts", "")))
             .append(" ｜ ").append(esc(bt)).append("</div>");
            JSONArray lines = r.optJSONArray("lines");
            if (lines != null) for (int i = 0; i < lines.length(); i++) {
                String ln = lines.optString(i, "");
                boolean isRev = ln.contains("[复]");
                String body = ln.indexOf(' ') >= 0 ? ln.substring(ln.indexOf(' ') + 1) : ln;
                body = body.replace("[复]", "").replace("[新]", "").trim();
                // v1.3.3：音标本身可能带空格（pretend[prɪ'tend, priː-] 这种两个读音），
                // 老实现直接按空白切单词，会切在音标中间 —— 单词带走半截音标、释义带走另一半，
                // 加粗/隐藏（仅英文/仅中文）全串位。改成先按 '[' 定界再吃满到 ']'。
                String[] pw = splitWordLine(body);
                // v1.3.3：≤v1.3.2 推出去的记录里，没音标的词是「单词+释义」直接粘着的
                // （approximatea.近似的）：整行既没有空格也没有 '['，切不开。按当前词库反查前缀，
                // 老记录不用等下一次推送就能显示正常；查不到就原样显示。
                if (body.indexOf('[') < 0) {
                    if (glueDict == null) glueDict = Words.load(ctx);
                    String[] fx = repairGlued(body, glueDict);
                    if (fx != null) pw = fx;
                }
                String en = pw[0], ph = pw[1], cn = pw[2];
                String tag = isRev ? "<span class='tag rev'>复</span>" : "<span class='tag'>新</span>";
                int idx = wd.length();
                JSONObject item = new JSONObject();
                try { item.put("w", en); item.put("p", ph); item.put("m", cn); } catch (Exception e) { }
                wd.put(item);
                h.append("<div class='w' data-i='").append(idx).append("' onclick='openSheet(")
                 .append(idx).append(")'>").append(tag).append("<span><span class='en'>")
                 .append(esc(en)).append("</span> <span class='ph'>")
                 .append(ph.length() > 0 ? esc("[" + ph + "]") : "").append("</span> <span class='cn'>")
                 .append(esc(cn)).append("</span></span></div>");
            }
            h.append("</div>");
        }
        h.append(dockBar(false));
        // 「回到顶部」上方的显示模式圆钮（设置页没有单词列表，不插）
        h.append(viewModeButton(vm));
        // v1.4：单词详情浮层（页内 DOM，不重载页面，所以滚动位置天然保持）
        h.append(sheetHtml());
        // 每日首次打开：开屏动画（距初试天数 + 今日随机 2 个单词）
        if (splash) h.append(SplashView.build(dl, pickSplashWords(ctx, st, today), isDark(ctx)));
        h.append("<script>");
        h.append("var WD=").append(jsonForScript(wd)).append(";");
        appendScrollJs(h);
        appendViewModeJs(h);
        appendSheetJs(h);
        h.append("</script>");
        h.append("</body></html>");
        return h.toString();
    }

    /**
     * 开屏动画用：从「今日单词清单」（当天的 plan）里随机抽 2 个词。
     * 若今天还没生成计划，就先按与推送相同的逻辑生成一份
     * （只在「当天还没有计划」时才会重排，plan_pos 归零不影响当天进度）。
     */
    static String[][] pickSplashWords(Context ctx, JSONObject st, String today) {
        try {
            List<Words.W> all = Words.load(ctx);
            if (all.isEmpty()) return null;
            if (!today.equals(st.optString("day", ""))) {
                Engine.buildPlan(st, all.size(), today);
                Store.saveState(ctx, st);
            }
            JSONArray plan = st.optJSONArray("plan");
            if (plan == null || plan.length() == 0) return null;
            List<Integer> idx = new ArrayList<Integer>();
            for (int i = 0; i < plan.length(); i++) {
                JSONArray it = plan.optJSONArray(i);
                if (it == null || it.length() == 0) continue;
                int w = it.optInt(0, -1);
                if (w >= 0 && w < all.size()) idx.add(w);
            }
            if (idx.isEmpty()) return null;
            // Fisher–Yates 洗牌后取前两个（每次打开都不一样）
            java.util.Random r = new java.util.Random();
            for (int i = idx.size() - 1; i > 0; i--) {
                int j = r.nextInt(i + 1);
                Integer t = idx.get(i);
                idx.set(i, idx.get(j));
                idx.set(j, t);
            }
            int n = Math.min(2, idx.size());
            String[][] out = new String[n][];
            for (int i = 0; i < n; i++) {
                Words.W w = all.get(idx.get(i));
                out[i] = new String[]{w.word, w.ph, w.mean};
            }
            return out;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 把历史里存的一行「单词[音标] 释义」拆成 {单词, 音标, 释义}。
     *
     * 关键是**不能按空白切单词**：音标允许带空格，例如
     * `pretend[prɪ'tend, priː-]`（英/美两个读音）这类「逗号 + 空格」的音标
     * 内置词库里就有 552 条。老实现切在第一个空格上，结果单词变成
     * `pretend[prɪ'tend,`、释义变成 `priː-] v.假装…`，
     * 加粗范围和「仅英文/仅中文」的隐藏都跟着串位。
     *
     * 现在的规则：单词取到 '[' 为止；音标从 '[' 吃满到 ']'（中间的空白原样保留）；
     * 剩下的才算释义。没有 '[' 时退回按空白切（兼容只存「单词 释义」的老数据），
     * 也兼容「单词 [音标] 释义」这种中间带空格的写法。
     */
    static String[] splitWordLine(String body) {
        int n = body.length();
        int i = 0;
        while (i < n && Character.isWhitespace(body.charAt(i))) i++;
        int j = i;
        while (j < n && !Character.isWhitespace(body.charAt(j))) j++;
        String first = body.substring(i, j);
        String en, rest;
        int br = first.indexOf('[');
        if (br >= 0) {
            en = first.substring(0, br);
            rest = body.substring(i + br);          // 从 '[' 开始，含音标内部的空格
        } else {
            en = first;
            rest = (j < n ? body.substring(j) : "").trim();
        }
        String ph = "";
        if (rest.startsWith("[")) {
            int e = rest.indexOf(']');
            if (e > 0) { ph = rest.substring(1, e).trim(); rest = rest.substring(e + 1).trim(); }
        }
        return new String[]{en, ph, rest.trim()};
    }

    /**
     * 还原 ≤v1.3.2 推送的「单词释义」粘连行（approximatea.近似的）。
     *
     * 老 fmt() 对没有音标的词是 word + mean 直接拼，行里既没有空格也没有 '['，
     * splitWordLine 只能整串当单词。这里拿当前词库按词头前缀反查：
     * 命中就返回 {词头, 音标, 释义}，没命中返回 null（调用方原样显示）。
     * 只在这一批数据里真的出现无 '[' 行时才扫词表，不影响正常渲染开销。
     */
    static String[] repairGlued(String body, java.util.List<Words.W> dict) {
        if (dict == null || body == null) return null;
        String s = body.trim();
        if (s.length() == 0) return null;
        for (Words.W w : dict) {
            String wd = w.word;
            if (wd == null || wd.length() == 0 || s.length() <= wd.length()) continue;
            if (!s.startsWith(wd)) continue;
            String tail = s.substring(wd.length()).trim();
            if (tail.length() == 0) continue;
            if (tail.equals(w.mean)) return new String[]{wd, w.ph, w.mean};
        }
        return null;
    }

    /** 首次设置页：初试日期 + 词库管理。 */
    static String setupPage(Context ctx, String exam, String today) {
        JSONObject pst = Store.loadState(ctx);
        Engine.ensureState(pst);
        String pstart = Engine.fmtHM(Engine.pushStartMin(pst));
        String pend = Engine.fmtHM(Engine.pushEndMin(pst));
        boolean dOn = "1".equals(pst.optString("danmaku_on", "0"));
        boolean ov = false;
        try { ov = Settings.canDrawOverlays(ctx); } catch (Exception e) { }
        double rateOn = pst.optDouble("danmaku_rate_on", 0.02);
        double rateOff = pst.optDouble("danmaku_rate_off", 0.0);
        String dSize = String.valueOf(pst.optInt("danmaku_size", 18));
        String dColor = pst.optString("danmaku_color", "#FFFFFF");
        String dFont = pst.optString("danmaku_font", "sans");
        String dBold = pst.optString("danmaku_bold", "1");
        int wc = Words.load(ctx).size();
        String src = Words.sourceName(ctx);
        String val = (exam != null && exam.length() >= 10) ? exam.substring(0, 10) : "2027-12-20";
        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><html").append(isDark(ctx) ? " class='dk'" : "").append("><head><meta charset='utf-8'>");
        h.append("<meta name='viewport' content='width=device-width,initial-scale=1'>");
        h.append("<title>设置</title><style>");
        h.append("body{font-family:-apple-system,'Noto Sans SC',sans-serif;margin:0;padding:22px 18px;padding-top:calc(22px + var(--inset-top));background:#faf7ff;color:#2b2340}");
        h.append("h1{font-size:22px;margin:0 0 6px}");
        h.append("p.sub{color:#8a7fa8;font-size:13px;margin:0 0 22px;line-height:1.6}");
        h.append(".lb{display:block;font-size:13px;color:#7a5cc0;font-weight:600;margin:0 0 8px}");
        h.append("input[type=date]{width:100%;box-sizing:border-box;font-size:17px;padding:12px;border:1px solid #e3dbf5;border-radius:12px;background:#fff;color:#2b2340}");
        h.append(".calc{margin:12px 0 20px;font-size:14px;color:#5b4a92;background:#f1ecfb;border-radius:10px;padding:12px;line-height:1.5}");
        h.append(".btn{width:100%;border:none;border-radius:12px;background:#8b6fd6;color:#fff;font-size:16px;font-weight:700;padding:14px;cursor:pointer}");
        h.append(".card{background:#fff;border-radius:14px;padding:16px;margin-top:20px;box-shadow:0 2px 8px rgba(120,90,200,.08)}");
        h.append(".ct{font-size:15px;font-weight:700;margin-bottom:8px}");
        h.append(".wc{font-size:13px;color:#6a5f8c;margin-bottom:14px;line-height:1.5}");
        h.append(".btn2{width:100%;border:1px solid #d8ccf2;border-radius:10px;background:#fff;color:#5b4a92;font-size:15px;padding:12px;margin-top:10px;cursor:pointer}");
        h.append("input[type=time]{width:100%;box-sizing:border-box;font-size:17px;padding:12px;border:1px solid #e3dbf5;border-radius:12px;background:#fff;color:#2b2340}");
        h.append("input[type=number]{width:100%;box-sizing:border-box;font-size:17px;padding:12px;border:1px solid #e3dbf5;border-radius:12px;background:#fff;color:#2b2340}");
        h.append(".row{display:flex;gap:10px;align-items:center}");
        h.append(".chip{display:inline-block;width:32px;height:32px;border-radius:9px;border:1px solid #ded4f2;cursor:pointer}");
        h.append(".srow{display:flex;align-items:center;gap:10px;margin-top:6px}");
        h.append(".slb{flex:0 0 auto;min-width:34px;font-size:13px;color:#7a5cc0;font-weight:600}");
        h.append(".sld{flex:1;height:30px;accent-color:#8b6fd6}");
        h.append(".sval{flex:0 0 auto;min-width:74px;text-align:right;font-size:12px;color:#5b4a92}");
        h.append(".ticks{display:flex;justify-content:space-between;font-size:10px;color:#b3aacb;margin:0 84px 12px 44px}");
        h.append(".ticks .on{color:#7a5cc0;font-weight:700}");
        h.append("html.dk{color-scheme:dark}");
        h.append("html.dk body{background:#151221;color:#e7e3f5}");
        h.append("html.dk h1{color:#f0ecff}");
        h.append("html.dk p.sub{color:#a99fc4}");
        h.append("html.dk .card{background:#211c33;box-shadow:none}");
        h.append("html.dk .wc{color:#b3aacb}");
        h.append("html.dk .lb{color:#b9a4ec}");
        h.append("html.dk .calc{background:#241d3b;color:#cfc6e8}");
        h.append("html.dk .btn2{background:#211c33;border-color:#3a3157;color:#cfc6e8}");
        h.append("html.dk input[type=date],html.dk input[type=time],html.dk input[type=number],html.dk input[type=text]{background:#1b1730;border-color:#3a3157;color:#e7e3f5}");
        h.append("html.dk .chip{border-color:#4a4066}");
        h.append("html.dk .slb{color:#b9a4ec}");
        h.append("html.dk .sval{color:#cfc6e8}");
        h.append("html.dk .ticks{color:#6f6690}");
        h.append("html.dk .ticks .on{color:#b9a4ec}");
        appendDockCss(h);
        h.append("</style></head><body>");
        // 设置页现在是底部 Dock 的一个 tab，不再是「首次使用向导」，
        // 标题直接用「设置」，原来那段欢迎语/说明去掉。
        h.append("<h1 style='margin-bottom:18px'>设置</h1>");
        h.append("<label class='lb'>初试日期</label>");
        h.append("<input id='exam' type='date' value='").append(val).append("'>");
        h.append("<div id='calc' class='calc'></div>");
        h.append("<button class='btn' onclick='saveExam()'>保存并开始</button>");
        h.append("<div class='card'><div class='ct'>词库</div>");
        h.append("<div class='wc'>当前 <b>").append(wc).append("</b> 词（").append(src).append("）<br>默认内置考研词表，可导入自己的 txt 覆盖。</div>");
        h.append("<button class='btn2' onclick='App.pickWords()'>📂 导入自定义词库（txt）</button>");
        h.append("<button class='btn2' onclick='App.resetWords()'>↩️ 恢复内置考研词库</button></div>");
        h.append("<div class='card'><div class='ct'>每日推送时段</div>");
        h.append("<div class='wc'>单词会在该时段内分批推送（每批 ").append(Engine.WORDS_PER_PUSH).append(" 个）。默认 08:00–22:00。</div>");
        h.append("<div class='row'><input id='pstart' type='time' value='").append(pstart).append("'>");
        h.append("<span>—</span><input id='pend' type='time' value='").append(pend).append("'></div>");
        h.append("<button class='btn2' onclick='savePush()'>保存推送时间</button></div>");
        h.append("<div class='card'><div class='ct'>学习弹幕</div>");
        h.append("<div class='wc'>开启后，使用手机时会不时从屏幕右侧向左划过一条「单词 + 释义」。<b>全天生效，不受上面的推送时段限制。</b>频率可自定义（亮屏 / 熄屏独立；熄屏默认 0 = 不弹）。需要「悬浮窗」权限。</div>");
        h.append("<div class='wc'>每次推送一批单词时，<b>这一批词也会按同样顺序以弹幕划过</b>（比日常频率略快）；其余时间按上面的频率随机弹。通知栏只保留一条常驻通知。</div>");
        h.append("<div class='wc'>当前：<b>").append(dOn ? "已开启" : "已关闭").append("</b>｜悬浮窗权限：<b>").append(ov ? "已授予" : "未授予").append("</b></div>");
        h.append("<button class='btn2' onclick='App.toggleDanmaku()'>").append(dOn ? "关闭弹幕" : "开启弹幕").append("</button>");
        h.append("<button class='btn2' onclick='App.requestOverlay()'>授予「悬浮窗」权限</button>");
        h.append("<div class='wc' style='margin-top:14px'>弹出频率（拖动滑条；0 = 不弹）</div>");
        h.append(rateSlider("on", "亮屏", rateOn));
        h.append(rateSlider("off", "熄屏", rateOff));
        h.append("<div class='wc' style='margin-top:14px'>样式</div>");
        h.append("<div class='row'><span class='wc' style='margin:0;flex:0 0 auto'>字体</span>");
        h.append("<button type='button' class='btn2' style='margin-top:0;flex:1' onclick=\"setFont('sans')\">默认</button>");
        h.append("<button type='button' class='btn2' style='margin-top:0;flex:1' onclick=\"setFont('serif')\">衬线</button>");
        h.append("<button type='button' class='btn2' style='margin-top:0;flex:1' onclick=\"setFont('mono')\">等宽</button></div>");
        h.append("<button type='button' class='btn2' id='dboldBtn' onclick='toggleBold()'>加粗：").append("1".equals(dBold) ? "开" : "关").append("</button>");
        h.append("<div class='row' style='margin-top:8px'><span class='wc' style='margin:0;flex:0 0 auto'>字号</span><input id='dsize' type='number' min='8' max='80' value='").append(dSize).append("'><span class='wc' style='margin:0;flex:0 0 auto'>sp</span></div>");
        h.append("<div class='row' style='margin-top:8px'><span class='wc' style='margin:0;flex:0 0 auto'>颜色</span><input id='dcolor' type='text' value='").append(dColor).append("'></div>");
        h.append("<div class='row' style='margin-top:8px;flex-wrap:wrap;gap:8px'>");
        h.append("<span class='chip' style='background:#FFFFFF' onclick=\"pickColor('#FFFFFF')\"></span>");
        h.append("<span class='chip' style='background:#FFE066' onclick=\"pickColor('#FFE066')\"></span>");
        h.append("<span class='chip' style='background:#7CFFB2' onclick=\"pickColor('#7CFFB2')\"></span>");
        h.append("<span class='chip' style='background:#66E0FF' onclick=\"pickColor('#66E0FF')\"></span>");
        h.append("<span class='chip' style='background:#FF9ED2' onclick=\"pickColor('#FF9ED2')\"></span>");
        h.append("<span class='chip' style='background:#B79BFF' onclick=\"pickColor('#B79BFF')\"></span>");
        h.append("<span class='chip' style='background:#222222' onclick=\"pickColor('#222222')\"></span>");
        h.append("</div>");
        h.append("<button class='btn2' onclick='saveDm()'>保存弹幕设置</button>");
        h.append("<input type='hidden' id='dfont' value='").append(dFont).append("'>");
        h.append("<input type='hidden' id='dbold' value='").append(dBold).append("'></div>");
        // 原侧边栏里的两个动作项，现在挂在「设置」页
        h.append("<div class='card'><div class='ct'>快捷操作</div>");
        h.append("<div class='wc'>「立即推送一批」会立刻发通知，并把这一批词以弹幕划过。</div>");
        h.append("<button class='btn2' onclick='App.pushNow()'>⚡ 立即推送一批</button>");
        h.append("<button class='btn2' onclick='App.reload()'>🔄 刷新数据</button></div>");
        h.append(dockBar(true));
        h.append("<script>");
        h.append("var WC=").append(wc).append(";");
        h.append("function calc(){var ex=document.getElementById('exam');var v=ex.value;var c=document.getElementById('calc');");
        h.append("if(!v){c.innerText='请选择日期';return;}");
        h.append("var d=new Date(v+'T00:00:00');var n=new Date('").append(today).append("T00:00:00');");
        h.append("var days=Math.round((d-n)/86400000);if(isNaN(days)){c.innerText='日期无效';return;}if(days<1)days=1;");
        h.append("var per=Math.max(1,Math.ceil(WC/days));");
        h.append("c.innerText='距离初试 '+days+' 天｜每日约需新学 '+per+' 个单词（约 '+Math.ceil(per/5)+' 批/天）';}");
        h.append("var ex=document.getElementById('exam');ex.addEventListener('input',calc);ex.addEventListener('change',calc);");
        h.append("function saveExam(){var v=ex.value;if(!v){return;}App.setExam(v);}");
        h.append("function savePush(){var s=document.getElementById('pstart').value;var e=document.getElementById('pend').value;if(!s||!e){return;}if(e<=s){alert('结束时间需晚于开始时间');return;}App.setPushTime(s,e);alert('已保存推送时段：'+s+' – '+e);}");
        h.append("function setFont(f){document.getElementById('dfont').value=f;alert('字体已选：'+f+'（点「保存弹幕设置」生效）');}");
        h.append("function toggleBold(){var b=document.getElementById('dbold');b.value=(b.value==='1'?'0':'1');document.getElementById('dboldBtn').innerText='加粗：'+(b.value==='1'?'开':'关');}");
        h.append("function pickColor(c){document.getElementById('dcolor').value=c;}");
        h.append("var STOPS=[0,0.05,0.1,0.2,0.5,1,2];");
        h.append("function stopText(v){return v===0?'不弹':v+' 个/秒';}");
        h.append("function onRate(k){var r=document.getElementById('dr'+k+'R');var i=parseInt(r.value,10);");
        h.append("var v=STOPS[i];document.getElementById('dr'+k).value=v;");
        h.append("document.getElementById('dr'+k+'V').innerText=stopText(v);");
        h.append("var ts=document.getElementById('dr'+k+'R').parentNode.nextSibling;");
        h.append("if(ts&&ts.children){for(var j=0;j<ts.children.length;j++){ts.children[j].className=(j===i?'on':'');}}}");
        h.append("function saveDm(){var a=document.getElementById('dron').value;var b=document.getElementById('droff').value;var s=document.getElementById('dsize').value;var c=document.getElementById('dcolor').value;var f=document.getElementById('dfont').value;var bd=document.getElementById('dbold').value;App.setDanmakuCfg(a,b,s,c,f,bd);alert('已保存弹幕设置');}");
        h.append("calc();");
        appendScrollJs(h);
        h.append("</script>");
        h.append("</body></html>");
        return h.toString();
    }

    /** 是否处于系统深色模式。 */
    static boolean isDark(Context ctx) {
        try {
            int m = ctx.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return m == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Exception e) { return false; }
    }

    /**
     * 底部 Dock（今日单词 / 设置）与「回到顶部」按钮的样式，两个页面共用。
     * 原侧边栏（topbar + scrim + drawer）已整体移除。
     */
    static void appendDockCss(StringBuilder h) {
        // v1.3.3：Android 15+ 强制 edge-to-edge 后页面会铺到导航栏底下。
        // env(safe-area-inset-*) 在 Android WebView 上恒为 0，靠不住；
        // 改由原生 Insets 量出系统栏真实像素高度，写进这两个 CSS 变量。
        h.append(":root{--inset-top:0px;--inset-bottom:0px}");
        h.append("body{padding-bottom:calc(80px + var(--inset-bottom))}");
        h.append("#dock{position:fixed;left:0;right:0;bottom:0;z-index:40;display:flex;");
        h.append("background:rgba(255,255,255,.97);border-top:1px solid #efeaf8;");
        h.append("box-shadow:0 -2px 12px rgba(120,90,200,.07);");
        h.append("padding-bottom:var(--inset-bottom)}");
        h.append(".di{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;");
        h.append("gap:2px;height:58px;font-size:11px;color:#8a7fa8;cursor:pointer;");
        h.append("-webkit-tap-highlight-color:transparent;user-select:none}");
        h.append(".di .ico{font-size:19px;line-height:1}");
        h.append(".di.active{color:#7a5cc0;font-weight:700}");
        h.append(".di:active{background:#f1ecfb}");
        h.append("#toTop{position:fixed;right:14px;bottom:calc(76px + var(--inset-bottom));z-index:41;width:44px;height:44px;");
        h.append("border-radius:50%;background:#8b6fd6;color:#fff;font-size:20px;line-height:44px;");
        h.append("text-align:center;box-shadow:0 3px 10px rgba(120,90,200,.35);display:none;cursor:pointer}");
        // v1.3.2：显示模式圆钮，叠在「回到顶部」正上方。只写一个字，尺寸与「回到顶部」一致（44×44）。
        h.append("#vmBtn{position:fixed;right:14px;bottom:calc(128px + var(--inset-bottom));z-index:41;width:44px;height:44px;");
        h.append("padding:0;border-radius:50%;border:1px solid #d8ccf2;background:#fff;color:#7a5cc0;");
        h.append("font-family:inherit;font-size:16px;font-weight:700;line-height:42px;text-align:center;");
        h.append("box-shadow:0 2px 8px rgba(120,90,200,.22);cursor:pointer;outline:none;");
        h.append("-webkit-appearance:none;-webkit-tap-highlight-color:transparent;user-select:none}");
        h.append("#vmBtn:active{background:#f1ecfb}");
        h.append("html.dk #vmBtn{background:#241d3b;color:#cfc6e8;border-color:#3a3157;box-shadow:none}");
        h.append("html.dk #vmBtn:active{background:#2a2440}");
        h.append("html.dk #dock{background:rgba(29,24,48,.97);border-top-color:#2a2440}");
        h.append("html.dk .di{color:#a99fc4}");
        h.append("html.dk .di.active{color:#b9a4ec}");
        h.append("html.dk .di:active{background:#2a2440}");
    }

    /**
     * Dock 栏 + 「回到顶部」按钮。
     * @param setupActive true 表示当前在设置页（此时「设置」高亮，「今日单词」回主页）
     */
    static String dockBar(boolean setupActive) {
        StringBuilder b = new StringBuilder();
        b.append("<div id='toTop' onclick='goTop()'>&#8593;</div>");
        b.append("<nav id='dock'>");
        if (setupActive) {
            b.append("<a class='di' role='button' onclick='App.openHome()'><span class='ico'>&#127968;</span><span>今日单词</span></a>");
            b.append("<a class='di active' role='button' aria-current='page'><span class='ico'>&#9881;</span><span>设置</span></a>");
        } else {
            b.append("<a class='di active' role='button' aria-current='page' onclick='goTop()'><span class='ico'>&#127968;</span><span>今日单词</span></a>");
            b.append("<a class='di' role='button' onclick='App.openSetup()'><span class='ico'>&#9881;</span><span>设置</span></a>");
        }
        b.append("</nav>");
        return b.toString();
    }

    /** 显示模式：both = 中英双语（默认）/ en = 仅英文 / cn = 仅中文。 */
    static String viewMode(JSONObject st) {
        String v = st.optString("view_mode", "both");
        return ("en".equals(v) || "cn".equals(v)) ? v : "both";
    }

    /** 圆钮上显示的那个字（只占一个字的位置）。 */
    static String viewModeLabel(String vm) {
        return "en".equals(vm) ? "英" : ("cn".equals(vm) ? "中" : "双");
    }

    /** 读屏 / 无障碍用的完整模式名。 */
    static String viewModeName(String vm) {
        return "en".equals(vm) ? "仅英文" : ("cn".equals(vm) ? "仅中文" : "双语");
    }

    /**
     * 「回到顶部」按钮上方的显示模式圆钮（只在主页插入）。
     * 点一下切一档：双语 → 仅英文 → 仅中文 → 双语；推送 / 通知 / 弹幕 / 小组件不受影响。
     */
    static String viewModeButton(String vm) {
        return "<button type='button' id='vmBtn' data-vm='" + vm + "' aria-label='显示模式："
            + viewModeName(vm) + "（点按切换）' onclick='vmNext()'>" + viewModeLabel(vm) + "</button>";
    }

    /**
     * 显示模式切换脚本：只改 <html> 上的 vm-en / vm-cn 类（CSS 立刻生效，不重载页面），
     * 同时通过 App.setViewMode() 写进 state.json，下次打开 / 切页后仍保持。
     */
    static void appendViewModeJs(StringBuilder h) {
        h.append("var VM_SEQ=['both','en','cn'];");
        h.append("var VM_TXT={both:'双',en:'英',cn:'中'};");
        h.append("var VM_NAME={both:'双语',en:'仅英文',cn:'仅中文'};");
        h.append("function vmNext(){var b=document.getElementById('vmBtn');if(!b)return;");
        h.append("var cur=b.getAttribute('data-vm')||'both';var i=VM_SEQ.indexOf(cur);");
        h.append("var nx=VM_SEQ[(i+1)%VM_SEQ.length];b.setAttribute('data-vm',nx);");
        h.append("b.innerText=VM_TXT[nx];b.setAttribute('aria-label','显示模式：'+VM_NAME[nx]+'（点按切换）');");
        h.append("var r=document.documentElement;r.classList.remove('vm-en','vm-cn');");
        h.append("if(nx!=='both')r.classList.add('vm-'+nx);");
        h.append("try{App.setViewMode(nx);}catch(e){}}");
    }

    /**
     * 回到顶部按钮的滚动逻辑：**只在不在顶部时显示**（SCROLL_MIN 以下视为顶部）。
     * 两个页面共用。
     */
    static void appendScrollJs(StringBuilder h) {
        h.append("function goTop(){window.scrollTo({top:0,behavior:'smooth'});}");
        // 滚动位置：不同 WebView 版本下 scrollY / pageYOffset / documentElement 各有取值，
        // 取第一个非 0 的（都为 0 就是真在顶部）
        h.append("function curY(){return window.pageYOffset||window.scrollY");
        h.append("||document.documentElement.scrollTop||document.body.scrollTop||0;}");
        h.append("function updateTop(){var b=document.getElementById('toTop');if(!b)return;");
        h.append("b.style.display=(curY()>8)?'inline-block':'none';}");
        h.append("window.addEventListener('scroll',updateTop);");
        h.append("window.addEventListener('load',updateTop);");
        h.append("updateTop();");
    }

    /** 弹出频率的档位（个/秒）。0 = 不弹。滑条按这个表分档。 */
    static final double[] RATE_STOPS = {0, 0.05, 0.1, 0.2, 0.5, 1, 2};

    /** 当前频率对应的档位下标（取最接近的一档）。 */
    static int rateIndex(double v) {
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < RATE_STOPS.length; i++) {
            double d = Math.abs(RATE_STOPS[i] - v);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    /** 档位对应的显示文本。 */
    static String stopText(int i) {
        double v = RATE_STOPS[i];
        return v == 0 ? "不弹" : fmtRate(v) + " 个/秒";
    }

    /**
     * 分档滑条控件：滑条 + 实时数值 + 刻度标签 + 同名隐藏字段。
     * 隐藏字段（dron / droff）保存时仍由原来的 saveDm() 读取，所以 Bridge 侧不用改。
     */
    static String rateSlider(String id, String label, double cur) {
        int idx = rateIndex(cur);
        StringBuilder b = new StringBuilder();
        b.append("<div class='srow'><span class='slb'>").append(label).append("</span>");
        b.append("<input id='dr").append(id).append("R' class='sld' type='range' min='0' max='")
         .append(RATE_STOPS.length - 1).append("' step='1' value='").append(idx)
         .append("' oninput=\"onRate('").append(id).append("')\">");
        b.append("<span id='dr").append(id).append("V' class='sval'>")
         .append(stopText(idx)).append("</span></div>");
        b.append("<div class='ticks'>");
        for (int i = 0; i < RATE_STOPS.length; i++) {
            double v = RATE_STOPS[i];
            b.append("<span").append(i == idx ? " class='on'" : "").append(">")
             .append(v == 0 ? "0" : fmtRate(v)).append("</span>");
        }
        b.append("</div>");
        b.append("<input type='hidden' id='dr").append(id).append("' value='")
         .append(fmtRate(RATE_STOPS[idx])).append("'>");
        return b.toString();
    }

    /** 频率显示：整数去掉小数点。 */
    static String fmtRate(double v) {
        if (v == Math.rint(v) && !Double.isInfinite(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    // ------------------------------------------------------------------
    // v1.4：单词详情浮层
    //
    // 需求：点单词行 -> 浮层显示「单词 / 音标 / 英文释义 / 中文释义」，
    //       英文块和中文块前面各有一个 ▶ 按钮，点了才合成、才播放；
    //       点浮层外的空白处关闭，回到主页**原来的滚动位置**。
    //
    // 为什么必须是页内浮层而不是新页面：MainActivity.load() 里有 web.scrollTo(0,0)，
    // 任何一次重新 load 都会把滚动位置清零。做成 fixed 定位的 DOM，全程不重载，
    // 位置天然保持（记 scrollY 再恢复那种写法，一遇到字体/图片延迟加载就会偏）。
    // ------------------------------------------------------------------

    /** 浮层的 DOM 骨架（空的，打开时才填内容）。 */
    static String sheetHtml() {
        StringBuilder b = new StringBuilder();
        b.append("<div id='sheet' aria-hidden='true' onclick='sheetCloseExternal(event)'>");
        b.append("<div class='sh-card' role='dialog'>");
        // 标题行：只有单词。**故意不放关闭按钮**——点浮层外的空白处就能关，
        // 系统返回键也关，再摆一个 × 是多余的（用户明确要求去掉）。
        b.append("<div class='sh-head'><span class='sh-word' id='shWord'></span></div>");
        // 音标行：音标文本 + 单个播放按钮（只读单词本身）。
        // 曾经做成「每个音标一个按钮」，但实测本机离线引擎只有 usa 一种口音，
        // 多读音词的几个按钮走的是同一段文本、同一个模型，生成的文件 md5 完全一样，
        // 点哪个都没区别 —— 留多个按钮只是误导，所以收回成一个。
        b.append("<div class='sh-phs'><span class='sh-phi' id='shPh'></span>");
        b.append("<button type='button' class='sh-play' id='shPlay' aria-label='朗读单词' onclick='sheetSay()'>&#9654;</button></div>");
        b.append("<div class='sh-sec'><div class='sh-body'>");
        b.append("<div class='sh-lb'>English</div><div class='sh-tx en' id='shEn'></div>");
        b.append("<div class='sh-lb' style='margin-top:12px'>Chinese</div><div class='sh-tx zh' id='shZh'></div>");
        b.append("</div></div>");
        b.append("</div></div>");
        return b.toString();
    }

    /** 浮层样式。z-index 要盖过 Dock(40) 和 toTop / vmBtn(41)。 */
    static void appendSheetCss(StringBuilder h) {
        h.append("#sheet{position:fixed;left:0;right:0;top:0;bottom:0;z-index:50;display:none;");
        h.append("align-items:center;justify-content:center;padding:20px;");
        h.append("background:rgba(30,22,50,.42);-webkit-tap-highlight-color:transparent}");
        h.append("#sheet.on{display:flex}");
        h.append(".sh-card{width:100%;max-width:520px;max-height:76vh;display:flex;flex-direction:column;");
        h.append("background:#fff;border-radius:18px;padding:18px 18px 16px;");
        h.append("box-shadow:0 12px 40px rgba(40,20,80,.28);overflow:hidden}");
        h.append(".sh-head{display:block}");
        h.append(".sh-word{display:block;font-size:26px;font-weight:800;color:#2b2340;word-break:break-word}");
        // 音标行：音标文本 + 右侧一个播放钮
        h.append(".sh-phs{display:flex;align-items:center;gap:10px;margin:4px 0 14px}");
        h.append(".sh-phi{flex:1;min-width:0;font-size:14px;color:#9a8fb5;word-break:break-word}");
        h.append(".sh-sec{padding:12px 0;border-top:1px dashed #eee;min-height:0}");
        h.append(".sh-play{flex:0 0 auto;width:30px;height:30px;padding:0;border:none;border-radius:50%;");
        h.append("background:#8b6fd6;color:#fff;font-size:11px;line-height:30px;text-align:center;");
        h.append("cursor:pointer;transition:background .15s}");
        h.append(".sh-play:active{background:#6f52c0}");
        // 合成中 / 播放中：转圈 + 换色，顺手防连点
        h.append(".sh-play.loading{background:#c9bde8;color:transparent;position:relative}");
        h.append(".sh-play.loading:after{content:'';position:absolute;left:9px;top:9px;width:8px;height:8px;");
        h.append("border:2px solid #fff;border-top-color:transparent;border-radius:50%;");
        h.append("animation:shspin .7s linear infinite}");
        h.append(".sh-play.playing{background:#e08a3c}");
        h.append("@keyframes shspin{to{transform:rotate(360deg)}}");
        h.append(".sh-body{flex:1;min-width:0;overflow-y:auto;max-height:44vh}");
        h.append(".sh-lb{font-size:11px;font-weight:700;letter-spacing:.04em;color:#a99fc4;margin-bottom:3px}");
        h.append(".sh-tx{font-size:15px;line-height:1.55;color:#3b3155;word-break:break-word}");
        h.append(".sh-tx.zh{color:#4a4066}");
        h.append(".sh-tx.empty{color:#b3aacb;font-style:italic}");
        h.append("html.dk .sh-card{background:#211c33}");
        h.append("html.dk .sh-word{color:#f0ecff}");
        h.append("html.dk .sh-sec{border-top-color:#2e2745}");
        h.append("html.dk .sh-lb{color:#8b81ab}");
        h.append("html.dk .sh-tx{color:#d6d0e8}");
        h.append("html.dk .sh-tx.zh{color:#cfc6e8}");
        h.append("html.dk .sh-tx.empty{color:#6f6690}");
    }

    /** 浮层脚本：开 / 关 / 朗读 / 播放回调。 */
    static void appendSheetJs(StringBuilder h) {
        h.append("var SH={i:-1,tok:null,audio:null};");
        // 打开：填内容。**全程不碰 scrollY**，关闭后才不会跳。
        h.append("function openSheet(i){if(!window.WD||!WD[i])return;var w=WD[i];SH.i=i;");
        h.append("document.getElementById('shWord').textContent=w.w;");
        h.append("document.getElementById('shPh').textContent=w.p?('['+w.p+']'):'';");
        h.append("var zh=w.m||'',en='';");
        // 详细释义走 App.detail()：首次会解析 1.1 MB 的 detail.jsonl（约 120 ms）
        h.append("try{var s=App.detail(w.w);if(s){var d=JSON.parse(s);en=d.en||'';");
        h.append("if(d.cn&&d.cn.length>zh.length)zh=d.cn;}}catch(e){}");
        h.append("var eb=document.getElementById('shEn'),zb=document.getElementById('shZh');");
        h.append("eb.textContent=en||'（暂无英文释义）';eb.className='sh-tx'+(en?'':' empty');");
        h.append("zb.textContent=zh||'（暂无中文释义）';zb.className='sh-tx zh'+(zh?'':' empty');");
        h.append("setBtn('','&#9654;');");
        h.append("var s=document.getElementById('sheet');s.classList.add('on');s.setAttribute('aria-hidden','false');");
        h.append("try{App.sheet(true);}catch(e){}");
        h.append("}");
        h.append("function closeSheet(){var s=document.getElementById('sheet');");
        h.append("if(!s.classList.contains('on'))return;");
        h.append("s.classList.remove('on');s.setAttribute('aria-hidden','true');");
        h.append("SH.i=-1;SH.tok=null;try{App.sheet(false);}catch(e){}");
        h.append("if(SH.audio){try{SH.audio.pause();}catch(e){}SH.audio=null;}");
        h.append("setBtn('','&#9654;');}");
        // 点浮层外的空白处关闭：只有点在遮罩本身（不是卡片内部）才算外部
        h.append("function sheetCloseExternal(e){if(e&&e.target&&e.target.id==='sheet')closeSheet();}");
        h.append("function setBtn(cls,txt){var b=document.getElementById('shPlay');if(!b)return;");
        h.append("b.className='sh-play'+(cls?(' '+cls):'');b.innerHTML=txt||'&#9654;';}");
        // 点播放：先标 loading，再把任务交给原生（合成 -> 缓存 -> 回调 URL）
        h.append("function sheetSay(){if(SH.i<0||!window.WD||!WD[SH.i])return;");
        h.append("var txt=WD[SH.i].w;if(!txt)return;");
        h.append("if(SH.audio){try{SH.audio.pause();}catch(e){}SH.audio=null;}");
        h.append("var tok='p'+SH.i+'_'+Date.now();SH.tok=tok;");
        h.append("setBtn('loading','');");
        h.append("try{App.say(txt,'en',tok);}catch(e){setBtn('','&#9654;');}}");
        // 原生回调：拿到可播地址
        h.append("function sheetAudioReady(tok,url){if(tok!==SH.tok)return;");
        h.append("try{var a=new Audio(url);SH.audio=a;");
        h.append("a.onended=function(){setBtn('','&#9654;');SH.audio=null;};");
        h.append("a.onerror=function(){setBtn('','&#9654;');};");
        h.append("var p=a.play();if(p&&p.then){p.then(function(){setBtn('playing','&#10074;&#10074;');})");
        h.append(".catch(function(){setBtn('','&#9654;');});}");
        h.append("}catch(e){setBtn('','&#9654;');}}");
        h.append("function sheetAudioFail(tok,why){if(tok!==SH.tok)return;setBtn('','&#9654;');");
        h.append("try{var b=document.getElementById('shPlay');");
        h.append("if(b)b.title=(why==='no_engine')?'本机没有可用的语音引擎':'朗读失败，请重试';}catch(e){}}");
        // 返回键：原生 handleBack() 会调它
        h.append("function sheetBack(){var s=document.getElementById('sheet');");
        h.append("if(s&&s.classList.contains('on')){closeSheet();return true;}return false;}");
    }

    /**
     * JSONArray -> 安全的 JS 字面量。
     * 直接 toString() 会带出 `&lt;/script&gt;` 和 U+2028/2029，把内联脚本截断。
     */
    static String jsonForScript(JSONArray arr) {
        if (arr == null) return "[]";
        String s = arr.toString();
        return s.replace("</", "<\\/")
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
