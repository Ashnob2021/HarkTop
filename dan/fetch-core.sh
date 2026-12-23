#!/usr/bin/env bash
# Fetches DAN's prebuilt native parts. Nothing here is committed (dan/libs/ is ignored).
#
#   * The Aether core release for Android arm64 (AGPL-3.0, CluvexStudio; built from
#     the patterniha/Aether fork, which carries the fixes after v2.5.0):
#     checked against the .sha256 published beside it AND against the hash pinned
#     below, then `aether` and `pt/psiphon-tunnel-core` are installed as
#     libs/jniLibs/arm64-v8a/libaether.so and libpsiphon.so. Packaged as native
#     libraries (extracted on install), they land in nativeLibraryDir, the one
#     place Android 10+ still lets an app execve() a file of its own.
#     pt/lyrebird (Tor) is deliberately not shipped.
#   * hev-socks5-tunnel's own Android AAR (MIT, heiher), pinned by hash.
set -euo pipefail
cd "$(dirname "$0")"

CORE_REPO="patterniha/Aether"
CORE_VERSION="v2.5.4"
CORE_ASSET="aether-android-arm64.tar.gz"
CORE_SHA256="6e39bf29d07fe5da5424a0a3ce804a830989cc69badacb49c49b346dd1a7ee0a"
HEV_VERSION="2.21.0"
HEV_SHA256="1bbdf035cf1185bcff63a3c8396b4949cff8cf385023d3f4d16dff786902ad34"

CORE_URL="https://github.com/${CORE_REPO}/releases/download/${CORE_VERSION}/${CORE_ASSET}"
HEV_URL="https://github.com/heiher/hev-socks5-tunnel/releases/download/${HEV_VERSION}/hev-socks5-tunnel.aar"

fail() { echo "fetch-core: $*" >&2; exit 1; }
fetch() { curl -fsSL --retry 4 --retry-delay 3 -o "$2" "$1" || fail "download failed: $1"; }

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

fetch "$CORE_URL" "$tmp/core.tar.gz"
fetch "$CORE_URL.sha256" "$tmp/core.tar.gz.sha256"
published="$(awk '{print $1}' "$tmp/core.tar.gz.sha256")"
actual="$(sha256sum "$tmp/core.tar.gz" | awk '{print $1}')"
[ "$actual" = "$published" ] || fail "core checksum does not match its .sha256 ($actual vs $published)"
[ "$actual" = "$CORE_SHA256" ] || fail "core checksum does not match the pinned one ($actual)"
echo "core ${CORE_VERSION}: sha256 ok ($actual)"

mkdir -p "$tmp/x"
tar -xzf "$tmp/core.tar.gz" -C "$tmp/x" aether pt/psiphon-tunnel-core
out="libs/jniLibs/arm64-v8a"
rm -rf libs/jniLibs
mkdir -p "$out"
install -m 0755 "$tmp/x/aether" "$out/libaether.so"
install -m 0755 "$tmp/x/pt/psiphon-tunnel-core" "$out/libpsiphon.so"
# Both must be aarch64 ELF executables (e_machine 0xB7 at offset 18).
for f in "$out/libaether.so" "$out/libpsiphon.so"; do
  [ "$(head -c 4 "$f" | od -An -tx1 | tr -d ' \n')" = "7f454c46" ] || fail "$f is not ELF"
  [ "$(od -An -j18 -N2 -tx1 "$f" | tr -d ' \n')" = "b700" ] || fail "$f is not aarch64"
done
ls -l "$out"

fetch "$HEV_URL" "$tmp/hev.aar"
actual="$(sha256sum "$tmp/hev.aar" | awk '{print $1}')"
[ "$actual" = "$HEV_SHA256" ] || fail "hev-socks5-tunnel.aar checksum mismatch ($actual)"
install -m 0644 "$tmp/hev.aar" libs/hev-socks5-tunnel.aar
echo "hev-socks5-tunnel ${HEV_VERSION}: sha256 ok"
