## v1.4 · 单词详情浮层 + 读音

> 本版同时包含 **v1.3.3 的 Android 16 适配**（那一版当时攒着没发，一并进这个包）。

### ✨ 新功能：单词详情浮层（issue #2）

- **点「今日单词」列表里任意一行**，弹出一个详情浮层：
  **单词 / 音标 / 英文释义 / 中文释义**。
- 音标右侧有**一个 ▶ 播放按钮**，点了才**用设备本机的离线 TTS 合成并播放单词读音**，
  不联网、不上传任何内容。
- 合成结果按内容 md5 缓存到 `filesDir/tts/`，同一个词第二次点是**瞬间出声**（缓存命中）；
  缓存上限 200 个文件 / 20 MB，超了按最久未用删。
- **关闭方式两种**：点浮层外的空白处，或按系统返回键。（没有右上角关闭按钮 —— 两种方式够用。）
- **关闭后主页滚动位置一像素不差**：浮层是页内 `position:fixed` 的 DOM，全程不重载页面。
  这点很关键——`MainActivity.load()` 里有 `web.scrollTo(0,0)`，
  任何「重载页面」的写法都会把位置清零。

### 📚 详细释义数据

新增 `assets/detail.jsonl`（1.12 MB，APK 内不压缩存储），
释义来自 [ECDICT](https://github.com/skywind3000/ECDICT)（MIT 协议，与本项目许可兼容），
只打包词库里实际存在的 **5392 个词头**，命中 5391 个。

- **中文释义以词库原释义为准**（更贴考研考点），ECDICT 中文只作补充；
- **英文释义**最多留 4 条义项，丢掉 `[经]`/`[化]`/`[医]` 这类领域标记行；
- 生成脚本见 `tools/gen_detail.py`，可随时用新版 ECDICT 重新生成。

### 🛠 实现

- 新增 `Tts.java`：设备离线 TTS 合成 + md5 缓存 + LRU 清理 + 8 秒超时兜底。
- 新增 `Detail.java`：`detail.jsonl` 首次用到才读（约 120 ms），之后常驻内存。
- `MainActivity.java`：加 `WebViewClient.shouldInterceptRequest`，把
  `https://appassets.local/tts/<md5>.wav` 映射到本地文件流。
- `HtmlView.java`：单词行加 `onclick`，新增浮层 DOM / CSS / JS。
- `Bridge.java`：新增 `say(text, lang, token)`、`detail(word)`、`sheet(open)`。
- `AndroidManifest.xml`：加 `<queries>` 声明 `TTS_SERVICE`。

### ⚠️ 踩过的四个坑（都写进文档了，免得以后重踩）

1. **不加 `<queries>` 声明 TTS_SERVICE，TTS 直接哑掉**（targetSdk ≥ 30 的包可见性限制）。
   `OnInitListener` 回调 `status = -1`，引擎名为 `null`，**不崩不报错**，最难查。
2. **WebView 播不了 `file://` 音频**。默认 `allowFileAccess = false`，
   `new Audio('file:///...')` 报 `MEDIA_ERR_SRC_NOT_SUPPORTED`（code=4）。必须自造 origin。
3. **拦截响应必须带 `Content-Length`**，否则 Chromium 拿到的 `duration = Infinity`。
4. **旧版 d8 吃 JDK 21 编译出的 class 会内部 NPE**。`build.sh` 已改成优先选 JDK 17。

### 🔄 收回的功能：多音标不再各配一个按钮

开发中曾做成「每个音标后各一个播放按钮」，实测后**撤回成一个**，原因：
本机离线引擎只有 `usa` 一种英语口音（`setLanguage(Locale.UK)` 返回 `-2` 不支持），
两个「英文男声 / 英文女声」`setVoice` 都返回成功但**生成的文件 md5 完全相同**（同一个模型换名字）。

还试过「让引擎直接按音标读」，四种做法全失败：
SSML `<phoneme>` 被逐字念出来；直接喂 IPA 文本时 `siː` 与 `si` 输出 **md5 完全相同**
（`ː` 被剥掉当字母念），`knight` 与 `naɪt` 则完全不同。
决定性对照：`see` / `siː` / `si` 三个完全相同，若引擎真能按音标读则不该如此。
结论是这个引擎没有音素级输入接口。**留多个按钮只会误导，所以只留一个。**

---

## v1.3.3 · Android 16（targetSdk 34 → 36）适配

（本版一并发布，此前未单独发。）

- **预测性返回**：Android 16 起系统不再调用 `onBackPressed()`、也不分发 `KEYCODE_BACK`，
  原「设置页按返回退回主页」会整条失效。改用 `OnBackInvokedCallback`（API 33+），低版本兜底。
- **edge-to-edge 强制生效**，连 opt-out 都没了。新增 `Insets.java` 把系统栏真实像素高度
  **除以 density** 换算成 dp 写进 CSS 变量（直接写设备像素会多出一大块空白）。
- **`BotService` 去掉 `dataSync` 类型**，规避 Android 15+ 的 6 小时累计配额崩溃。
- 构建脚本 `zipalign` 加 `-P 16`（16KB 页对齐）。

> 关于 arm64-v8a：**无需适配**。本 APK 是纯 `classes.dex` + 资源，一个 `.so` 都没有，
> 系统实测 `primaryCpuAbi = null`。ABI 适配只对含原生库的 APK 有意义。

---

### 📦 安装

```bash
pm install -r -d kaoyan-widget-v1.4.apk
```

覆盖安装即可，`state.json` / 历史记录 / 自定义词库都会保留。

### 💡 说明

- **读音质量取决于手机自带的 TTS 引擎**，不同品牌音色不一样。
  参考机型（OPPO / ColorOS）自带 Breeno 离线引擎，英文可用。
  若手机没有可用引擎，点播放会提示「本机没有可用的语音引擎」。
- 本版**不区分英式 / 美式**（见上面的实测说明）。想听真英美差别，
  可以自己装支持多口音的引擎（如 MultiTTS）并导入语音包。
- APK 从 308 KB 增至 **1.49 MB**，增量几乎全是 `detail.jsonl`。
