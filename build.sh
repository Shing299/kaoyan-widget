#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# kaoyan-widget —— 构建脚本
#
# 依赖（Termux + android-sdk / aapt2 / d8 / zipalign / apksigner）：
#   - Android SDK 的 android.jar（默认取 $HOME/sdk/ex/android-34/android.jar）
#   - 一个签名用 keystore（.jks），通过下面环境变量传入，仓库中不包含密钥
#
# 用法：
#   ANDROID_JAR=/path/to/android.jar \
#   KS=release.jks KS_PASS=你的密码 KEY_PASS=你的密码 \
#   bash build.sh
#
# 产物：out/app.apk
# ---------------------------------------------------------------------------
set -u

HERE="$(cd "$(dirname "$0")" && pwd)"

ANDROID_JAR="${ANDROID_JAR:-$HOME/sdk/ex/android-34/android.jar}"
# aapt2 link 需要带资源表（resources.arsc）的框架包；有些环境只有「纯 class」的 android.jar，
# 直接拿来 link 会报 Theme.Material.Light.NoActionBar not found。检测不到资源表就回退到系统框架包。
AAPT_I="${AAPT_I:-$ANDROID_JAR}"
if [ -f "$AAPT_I" ] && ! python3 -c "import zipfile,sys;sys.exit(0 if 'resources.arsc' in zipfile.ZipFile(sys.argv[1]).namelist() else 1)" "$AAPT_I" 2>/dev/null; then
  if [ -f /system/framework/framework-res.apk ]; then
    AAPT_I=/system/framework/framework-res.apk
    echo "  [framework] android.jar 无资源表，aapt2 link 改用 $AAPT_I"
  fi
fi
KS="${KS:-keystore.jks}"
KS_PASS="${KS_PASS:-changeit}"
KEY_PASS="${KEY_PASS:-$KS_PASS}"

OUT="$HERE/out"

# javac / java 有时不在 PATH 里（例如 Termux 里 $PREFIX/bin/javac 是坏软链），显式找一次 JDK。
# **优先 JDK 17，不要用 JDK 21**：本项目用的 d8（R8 3.3.20）在吃 JDK 21 编译出的 class 时
# 会内部 NPE 崩掉（"Cannot invoke String.length() because <parameter1> is null"，
# origin 是 Xxx$1.class），换成 JDK 17 编译就正常。这个坑排查起来很费劲，先固定顺序。
if ! command -v javac >/dev/null 2>&1 || ! javac -version 2>&1 | grep -q ' 17\.'; then
  for cand in "${PREFIX:-/data/data/com.termux/files/usr}"/lib/jvm/java-17-openjdk \
              "${PREFIX:-/data/data/com.termux/files/usr}"/lib/jvm/java-*-openjdk \
              "${JAVA_HOME:-/nonexistent}"; do
    if [ -x "$cand/bin/javac" ]; then
      JAVA_HOME="$cand"
      PATH="$cand/bin:$PATH"
      export JAVA_HOME PATH
      case "$cand" in
        *java-17*) break ;;
      esac
    fi
  done
fi

if ! command -v javac >/dev/null 2>&1; then
  echo "找不到 javac：请安装 JDK，或把它的 bin 目录加进 PATH / 设置 JAVA_HOME"
  exit 1
fi

if [ ! -f "$ANDROID_JAR" ]; then
  echo "android.jar 不存在: $ANDROID_JAR"
  echo "请通过环境变量 ANDROID_JAR 指定路径"
  exit 1
fi

# 清理上一次的中间产物（避免脏 dex）
python3 -c "import shutil;shutil.rmtree('$OUT/c',ignore_errors=True);shutil.rmtree('$OUT/dx',ignore_errors=True)"

mkdir -p "$OUT/gen" "$OUT/c" "$OUT/dx"

echo "--- aapt2 compile ---"
aapt2 compile --dir "$HERE/res" -o "$OUT/res.zip" || exit 2

echo "--- aapt2 link ---"
# -0 .jsonl：detail.jsonl 不压缩存进 APK。释义是首次进详情页时整份读进内存的，
# 保持 stored（method=0）可以直接 mmap/流式读，不用先解压出一个 1.2 MB 的中间 buffer。
aapt2 link -A "$HERE/assets" -0 .jsonl -o "$OUT/base.apk" -I "$AAPT_I" \
  --manifest "$HERE/AndroidManifest.xml" --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 36 "$OUT/res.zip" || exit 3

echo "--- javac ---"
javac -source 8 -target 8 -nowarn -cp "$ANDROID_JAR" -d "$OUT/c" \
  "$OUT/gen/com/kaoyan/widget/R.java" "$HERE"/src/com/kaoyan/widget/*.java || exit 4

echo "--- d8 ---"
d8 --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dx" \
  "$OUT"/c/com/kaoyan/widget/*.class || exit 5

echo "--- inject classes.dex ---"
HERE="$HERE" python3 - <<'PY'
import zipfile, shutil, os
here = os.environ['HERE']
out = os.path.join(here, 'out')
base = os.path.join(out, 'base.apk')
dex = os.path.join(out, 'dx', 'classes.dex')
wd = os.path.join(out, 'withdex.apk')
if os.path.exists(wd):
    os.remove(wd)
shutil.copyfile(base, wd)
zf = zipfile.ZipFile(wd, 'a', zipfile.ZIP_DEFLATED)
zf.write(dex, 'classes.dex')
zf.close()
print('injected', os.path.getsize(wd))
PY

echo "--- zipalign ---"
# -P 16：让未压缩的 .so 按 16KB 页对齐（Android 15+ 的 16 KB page size 要求，
# Google Play 自 2025-11-01 起强制）。本 APK 目前没有原生库，这条是给将来加 .so 铺路，
# 对纯 dex 包没有副作用。
zipalign -f -P 16 4 "$OUT/withdex.apk" "$OUT/aligned.apk" || \
  zipalign -f 4 "$OUT/withdex.apk" "$OUT/aligned.apk" || exit 6

echo "--- sign ---"
apksigner sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KEY_PASS" \
  --out "$OUT/app.apk" "$OUT/aligned.apk" || exit 7
apksigner verify --print-certs "$OUT/app.apk" | head -2 || exit 8

ls -l "$OUT/app.apk"
echo "BUILD_DONE"
