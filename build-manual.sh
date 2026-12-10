#!/bin/bash
# 不用 Gradle，直接用 aapt2 + javac + d8 + zipalign + apksigner 打 APK。
# 适配 Windows(Git Bash) / Linux / macOS：优先用环境变量，找不到再探测常见路径。
# 用法：bash build-manual.sh
set -e
cd "$(dirname "$0")"

# ---- 1) JDK 17 ----
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  :
elif [ -x "/d/jdk-17.0.1/bin/javac" ]; then
  export JAVA_HOME="/d/jdk-17.0.1"
elif [ -x "$HOME/jdk-17.0.1/bin/javac" ]; then
  export JAVA_HOME="$HOME/jdk-17.0.1"
else
  echo "ERROR: 找不到 JDK 17，请设置 JAVA_HOME（需要 javac 17）" >&2
  exit 1
fi
export PATH="$JAVA_HOME/bin:$PATH"

# ---- 2) Android SDK ----
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  for d in "$HOME/AppData/Local/Android/Sdk" "/c/Users/$USER/AppData/Local/Android/Sdk" "$HOME/Android/Sdk" "/d/android-sdk"; do
    if [ -d "$d" ]; then SDK="$d"; break; fi
  done
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "ERROR: 找不到 Android SDK，请设置 ANDROID_HOME（需要 platforms/android-34）" >&2
  exit 1
fi

# ---- 3) build-tools：优先 36.0.0，否则取版本号最大的 ----
BT="$SDK/build-tools/36.0.0"
if [ ! -x "$BT/aapt2" ] && [ ! -x "$BT/aapt2.exe" ]; then
  BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)"
fi
if [ -z "$BT" ] || [ ! -d "$BT" ]; then
  echo "ERROR: 找不到 build-tools，请检查 $SDK/build-tools" >&2
  exit 1
fi
AJ="$SDK/platforms/android-34/android.jar"
if [ ! -f "$AJ" ]; then
  echo "ERROR: 找不到 $AJ（需要 platforms/android-34）" >&2
  exit 1
fi

# ---- 4) 清理中间产物 ----
rm -rf build-manual/gen build-manual/classes build-manual/dex
mkdir -p build-manual/gen build-manual/classes build-manual/dex

# ---- 5) 资源 + Java + dex ----
"$BT/aapt2" compile --dir app/src/main/res -o build-manual/compiled-res.zip
"$BT/aapt2" link -o build-manual/base.apk -I "$AJ" \
  --manifest app/src/main/AndroidManifest.xml \
  --java build-manual/gen --auto-add-overlay \
  -A app/src/main/assets build-manual/compiled-res.zip

javac -encoding UTF-8 -source 17 -target 17 -cp "$AJ" -d build-manual/classes \
  app/src/main/java/com/xuxiake/goldminer/tv/MainActivity.java \
  build-manual/gen/com/xuxiake/goldminer/tv/R.java

"$BT/d8" --lib "$AJ" --output build-manual/dex $(find build-manual/classes -name "*.class")

# 把 classes.dex 塞进 base.apk（不依赖 zip 命令，用 Python zipfile）
PYTHON="${PYTHON:-python}"
if ! command -v "$PYTHON" >/dev/null 2>&1; then
  echo "ERROR: 找不到 python，请设置 PYTHON" >&2
  exit 1
fi
"$PYTHON" - <<'PY'
import shutil, zipfile
src = 'build-manual/base.apk'
dst = 'build-manual/unsigned.apk'
shutil.copyfile(src, dst)
with zipfile.ZipFile(dst, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write('build-manual/dex/classes.dex', 'classes.dex')
print('dex packed into', dst)
PY

# ---- 6) 对齐 + 签名 ----
"$BT/zipalign" -f -p 4 build-manual/unsigned.apk build-manual/aligned.apk
if [ ! -f build-manual/debug.keystore ]; then
  keytool -genkeypair -keystore build-manual/debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=GoldMinerTV Debug, O=Personal" -noprompt
fi
OUT="gold-miner-tv-webgl3-swf2js.apk"
"$BT/apksigner" sign --ks build-manual/debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out "$OUT" build-manual/aligned.apk
"$BT/apksigner" verify "$OUT"
ls -lh "$OUT"
sha256sum "$OUT"
