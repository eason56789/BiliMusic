#!/usr/bin/env bash
# assembleDebug 打包脚本（低内存 VM 适配：单 JVM + in-process 编译 + 2 worker）
set -uo pipefail
cd "$(dirname "$0")"

export JAVA_HOME=/home/user/toolchain/jdk17
export ANDROID_HOME=/home/user/toolchain/android-sdk
export ANDROID_SDK_ROOT=/home/user/toolchain/android-sdk
export GRADLE_OPTS="-Dorg.gradle.daemon=false"

LOG=".build-logs/assemble-$(date +%H%M%S).log"
mkdir -p .build-logs

echo "[start] $(date -Is) log=$LOG" | tee -a .build-logs/assemble-index.txt

./gradlew \
  --no-daemon --console=plain \
  --max-workers=2 \
  -Dorg.gradle.jvmargs="-Xmx2560m -XX:MaxMetaspaceSize=640m -Dfile.encoding=UTF-8" \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Pkotlin.daemon.jvmargs="-Xmx512m" \
  "$@" assembleDebug > "$LOG" 2>&1

CODE=$?
echo "[exit=$CODE] $(date -Is)" | tee -a .build-logs/assemble-index.txt
tail -40 "$LOG"
exit $CODE