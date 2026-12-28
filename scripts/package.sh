#!/bin/sh
# Compila y firma el APK para publicar.
# Uso: KEYSTORE=ruta KEYSTORE_PASS_FILE=ruta scripts/package.sh destino.apk
set -eu
: "${KEYSTORE:?}" "${KEYSTORE_PASS_FILE:?}" "${ANDROID_HOME:?}"
out=$1
cd "$(dirname "$0")/.."
./gradlew -q assembleRelease
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
"$tools/apksigner" sign --min-sdk-version 28 --rotation-min-sdk-version 28 --lineage signing/lineage \
    --v1-signing-enabled false --v2-signing-enabled false \
    --ks "$KEYSTORE" --ks-pass "file:$KEYSTORE_PASS_FILE" \
    --out "$out" app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify --min-sdk-version 28 --print-certs "$out"
