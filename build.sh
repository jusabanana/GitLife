#!/usr/bin/env bash
set -euo pipefail

BUILD_MODE="${1:-debug}"
if [[ "$BUILD_MODE" != "debug" && "$BUILD_MODE" != "release" ]]; then
    echo "Usage: ./build.sh [debug|release]" >&2
    exit 1
fi

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

findSdk() {
    if [[ -n "${ANDROID_SDK_ROOT:-}" && -d "$ANDROID_SDK_ROOT" ]]; then
        echo "$ANDROID_SDK_ROOT"
        return 0
    fi
    if [[ -n "${ANDROID_HOME:-}" && -d "$ANDROID_HOME" ]]; then
        echo "$ANDROID_HOME"
        return 0
    fi
    local candidates=(
        "$HOME/Android/Sdk"
        "$HOME/android-sdk"
        "/root/android-sdk"
        "/opt/android-sdk"
    )
    for dir in "${candidates[@]}"; do
        if [[ -d "$dir" ]]; then
            echo "$dir"
            return 0
        fi
    done
    return 1
}

SDK_DIR="$(findSdk || true)"
if [[ -z "$SDK_DIR" ]]; then
    echo "Android SDK not found. Set ANDROID_SDK_ROOT or ANDROID_HOME." >&2
    exit 1
fi

if [[ ! -f "$ROOT_DIR/local.properties" ]]; then
    printf "sdk.dir=%s
" "$SDK_DIR" > "$ROOT_DIR/local.properties"
fi

GRADLE_TASK="assembleDebug"
if [[ "$BUILD_MODE" == "release" ]]; then
    GRADLE_TASK="assembleRelease"

    read -r -p "Would you like to ovewrite the contents of app/stable with the contents of app/debug? [y/n/yes/no] (no): " mdts
    
    case "${reply,,}" in
        y|yes)
            echo "Overwriting app/stable..."
            rm -rf "$ROOT_DIR/app/stable/*"
            cp -r "$ROOT_DIR/app/debug/*" "$ROOT_DIR/app/stable/"
            echo "Done"
            ;;
        ""|n|no|*)
            echo "Skipped overwrite"
            ;;
    esac

    if [[ ! -f "$ROOT_DIR/keystore.properties" ]]; then
        if [[ -f "$ROOT_DIR/../keystore.properties" ]]; then
            cp "$ROOT_DIR/../keystore.properties" "$ROOT_DIR/keystore.properties"
        fi
    fi
fi

"$ROOT_DIR/gradlew" "$GRADLE_TASK" --max-workers=1

if [[ -f "$ROOT_DIR/keystore.properties" ]]; then
  mv "$ROOT_DIR/keystore.properties" "$ROOT_DIR/../keystore.properties"
fi
