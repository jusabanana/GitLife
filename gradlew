#!/usr/bin/env sh
set -eu

GRADLE_VERSION="8.10.2"
APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
GRADLE_BASE="${HOME:-/tmp}/.cache/gitlife"
GRADLE_DIR="$GRADLE_BASE/gradle-$GRADLE_VERSION"
GRADLE_BIN="$GRADLE_DIR/bin/gradle"

if [ -x "/opt/gradle-$GRADLE_VERSION/bin/gradle" ]; then
    exec "/opt/gradle-$GRADLE_VERSION/bin/gradle" -p "$APP_HOME" "$@"
fi

if [ ! -x "$GRADLE_BIN" ]; then
    mkdir -p "$GRADLE_BASE"
    ARCHIVE="$GRADLE_BASE/gradle-$GRADLE_VERSION-bin.zip"
    curl -fsSL "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -o "$ARCHIVE"
    unzip -q -o "$ARCHIVE" -d "$GRADLE_BASE"
    rm -f "$ARCHIVE"
fi

exec "$GRADLE_BIN" -p "$APP_HOME" "$@"
