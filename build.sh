#!/bin/bash
# 编译黄金矿工 TV 版 debug APK（个人自用）
# 用法：bash build.sh
# 依赖：tools/ 下的 JDK 17、Gradle 8.5、android-sdk（均已就地安装，无需 apt）
set -e
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/tools/jdk-17.0.21.1+2"
export ANDROID_HOME="$PWD/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"

# 代理：Gradle 需要走本机出口代理。凭据只从当前环境变量读取，不写进任何文件、不回显。
if [ -n "$https_proxy" ]; then
  P="${https_proxy#http://}"; U="${P%%:*}"; REST="${P#*:}"; PW="${REST%%@*}"; HP="${REST#*@}"
  export GRADLE_OPTS="-Dhttps.proxyHost=${HP%%:*} -Dhttps.proxyPort=${HP##*:} -Dhttps.proxyUser=$U -Dhttps.proxyPassword=$PW -Dhttp.proxyHost=${HP%%:*} -Dhttp.proxyPort=${HP##*:} -Dhttp.proxyUser=$U -Dhttp.proxyPassword=$PW"
  unset P U REST PW HP
fi

./tools/gradle-8.5/bin/gradle :app:assembleDebug --stacktrace
echo "----"
ls -lh app/build/outputs/apk/debug/*.apk
