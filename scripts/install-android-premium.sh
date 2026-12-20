#!/usr/bin/env bash
# 一键编译并安装三端 Android 强制会员授权 Debug 包（StepToday / Speedometer / MyTracks）
#
# 变体说明（均仅在 Debug 生效，保留完整离线诊断日志，不污染正式 Release）：
#   - StepToday:   devDebug + -PFORCE_PREMIUM=true  -> BuildConfig.FORCE_PREMIUM_DEBUG = true
#   - Speedometer: devDebug                         -> forceDevPremium = true
#   - MyTracks:    freeDebug                        -> BuildConfig.PREMIUM_UNLOCKED = true
#
# 用法：
#   bash scripts/install-android-premium.sh                 # 编译并安装全部 3 端
#   bash scripts/install-android-premium.sh --build-only    # 仅编译 APK，不安装
#   bash scripts/install-android-premium.sh -s <serial>     # 指定 adb 设备序列号
#   bash scripts/install-android-premium.sh steptoday       # 仅安装指定应用（可选：steptoday / speedometer / mytracks）

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORKSPACE_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

ADB_BIN="${ADB_BIN:-$(command -v adb || true)}"
if [[ -z "$ADB_BIN" && -x "$HOME/Library/Android/sdk/platform-tools/adb" ]]; then
  ADB_BIN="$HOME/Library/Android/sdk/platform-tools/adb"
fi

BUILD_ONLY=0
SERIAL=""
TARGETS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --build-only)
      BUILD_ONLY=1
      shift
      ;;
    -s|--serial)
      SERIAL="${2:-}"
      if [[ -z "$SERIAL" ]]; then
        echo "错误: $1 需要指定设备序列号" >&2
        exit 1
      fi
      shift 2
      ;;
    -h|--help)
      sed -n '2,15p' "$0"
      exit 0
      ;;
    steptoday|speedometer|mytracks)
      TARGETS+=("$1")
      shift
      ;;
    *)
      echo "未知参数: $1（支持 --build-only / -s <serial> / steptoday / speedometer / mytracks）" >&2
      exit 1
      ;;
  esac
done

if [[ ${#TARGETS[@]} -eq 0 ]]; then
  TARGETS=(steptoday speedometer mytracks)
fi

ADB_ARGS=()
if [[ "$BUILD_ONLY" -eq 0 ]]; then
  if [[ -z "$ADB_BIN" || ! -x "$ADB_BIN" ]]; then
    echo "错误: 未找到 adb，请配置 PATH 或设置 ADB_BIN" >&2
    exit 1
  fi
  if [[ -n "$SERIAL" ]]; then
    ADB_ARGS=(-s "$SERIAL")
  else
    DEVICE_COUNT=$("$ADB_BIN" devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')
    if [[ "$DEVICE_COUNT" -eq 0 ]]; then
      echo "错误: 未检测到已连接的 Android 设备，请连接 USB 并开启调试（或传 --build-only 仅编译）" >&2
      exit 1
    elif [[ "$DEVICE_COUNT" -gt 1 ]]; then
      echo "错误: 检测到多台 Android 设备，请通过 -s <serial> 指定目标设备：" >&2
      "$ADB_BIN" devices
      exit 1
    fi
  fi
  echo "==> 目标 Android 设备: $("$ADB_BIN" ${ADB_ARGS[@]+"${ADB_ARGS[@]}"} get-serialno)"
fi

install_app() {
  local label="$1"
  local project_dir="$2"
  local gradle_task="$3"
  local apk_rel="$4"
  shift 4
  local extra_gradle_args=("$@")

  echo ""
  echo "============================================================"
  echo "==> [$label] 编译强制会员授权 Debug 包 ($gradle_task ${extra_gradle_args[*]:-})"
  echo "============================================================"
  (
    cd "$project_dir"
    ./gradlew "$gradle_task" ${extra_gradle_args[@]+"${extra_gradle_args[@]}"}
  )

  local apk_path="$project_dir/$apk_rel"
  if [[ ! -f "$apk_path" ]]; then
    echo "错误: 未找到构建产物 $apk_path" >&2
    exit 1
  fi
  echo "    APK: $apk_path"

  if [[ "$BUILD_ONLY" -eq 0 ]]; then
    echo "==> [$label] 安装到 Android 设备..."
    "$ADB_BIN" ${ADB_ARGS[@]+"${ADB_ARGS[@]}"} install -r -d "$apk_path"
    echo "==> [$label] 安装成功"
  fi
}

for target in "${TARGETS[@]}"; do
  case "$target" in
    steptoday)
      install_app \
        "StepToday (Android)" \
        "$WORKSPACE_ROOT/StepToday" \
        ":app:assembleDevDebug" \
        "app/build/outputs/apk/dev/debug/app-dev-debug.apk" \
        "-PFORCE_PREMIUM=true"
      ;;
    speedometer)
      install_app \
        "Speedometer (Android)" \
        "$WORKSPACE_ROOT/Speedometer/SpeedometerAndroid" \
        ":app:assembleDevDebug" \
        "app/build/outputs/apk/dev/debug/app-dev-debug.apk"
      ;;
    mytracks)
      install_app \
        "MyTracks (Android)" \
        "$WORKSPACE_ROOT/MyTracks/MyTracksAndroid" \
        ":app:assembleFreeDebug" \
        "app/build/outputs/apk/free/debug/app-free-debug.apk"
      ;;
  esac
done

echo ""
if [[ "$BUILD_ONLY" -eq 1 ]]; then
  echo "✅ Android 强制会员授权版编译完成: ${TARGETS[*]}"
else
  echo "✅ Android 强制会员授权版安装完成: ${TARGETS[*]}"
fi
