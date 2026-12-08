#!/usr/bin/env bash
# Builds resolver/libs/noizdns.aar (Go package noizdns/mobile) with gomobile.
# Needs Go, the Android SDK (ANDROID_HOME) and NDK (ANDROID_NDK_HOME).
# Same targets and flags as SlipNet's gomobile-build/Makefile, ABI-limited
# to real phones (arm, arm64).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="$here/../libs/noizdns.aar"
mkdir -p "$(dirname "$out")"
cd "$here/gomobile"
go install golang.org/x/mobile/cmd/gomobile golang.org/x/mobile/cmd/gobind
gomobile init
gomobile bind -trimpath -target android/arm,android/arm64 -androidapi 21 \
  -ldflags '-s -w -checklinkname=0 -extldflags -Wl,-z,max-page-size=16384,-z,common-page-size=16384' \
  -o "$out" noizdns/mobile
rm -f "${out%.aar}-sources.jar"
ls -la "$out"
