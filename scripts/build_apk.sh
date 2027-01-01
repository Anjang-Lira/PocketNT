#!/usr/bin/env bash
# Builds the PocketNT Android app without Gradle: aapt2, javac, d8, apksigner.
# Packages build/android/pocketnt as lib/arm64-v8a/libpocketnt.so, or build/android-x64/pocketnt as
# lib/x86_64/libpocketnt.so with CPU=x64 for a phone with an Intel or AMD processor (docs/android-x64.md), and pntgpu, which draws for it
# with Vulkan, as libpntgpu.so, and pntsound, which has Android's audio, as libpntsound.so,
# and pntsetup, which unpacks the Windows image, as libpntsetup.so. The Windows
# programs of our own, the shell, the graphics driver and the audio library, are
# assets: the app puts them into its root, so an update brings them along. They need zig.
# POCKETNT_APP_ID=com.pocketnt.app.test makes an app that can be installed beside the usual one.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)"
ANDROID_JAR="$PLATFORM/android.jar"
if [[ -z "${JAVA_HOME:-}" && -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"

OUT="$ROOT/build-apk"
# The processor the app is for: the one the kernel was built for, and the folder Android takes its programs from.
# CPU=x64 is a phone with an Intel or AMD processor (docs/android-x64.md).
case ${CPU:-arm64} in
  arm64) KERNEL_DIR="$ROOT/build/android" ABI=arm64-v8a ;;
  x64) KERNEL_DIR="$ROOT/build/android-x64" ABI=x86_64 ;;
  *) echo "CPU is arm64 or x64" >&2; exit 1 ;;
esac
KERNEL="$KERNEL_DIR/pocketnt"
"$ROOT/scripts/build_kernel.sh"
if command -v zig >/dev/null; then
  "$ROOT/scripts/build_shell.sh"
  "$ROOT/scripts/build_driver.sh"
else
  echo "[apk] zig is not installed: the shell and the graphics driver are left out unless they are built" >&2
fi

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/classes" "$OUT/dex" "$OUT/apk/lib/$ABI" "$OUT/apk/assets"

ID="${POCKETNT_APP_ID:-com.pocketnt.app}"
RES="$ROOT/app/res"
if [ "$ID" != "com.pocketnt.app" ]; then
  # A build beside the usual one says so in its name.
  cp -r "$ROOT/app/res" "$OUT/resrc"
  sed -E "s/(<string name=\"app_name\"[^>]*>)[^<]*/\1PocketNT dev/" "$RES/values/strings.xml" > "$OUT/resrc/values/strings.xml"  # -i differs on a Mac
  RES="$OUT/resrc"
fi
sed -E "s/com\.pocketnt\.app\.(files|documents)\"/$ID.\1\"/" "$ROOT/app/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
"$BT/aapt2" compile --dir "$RES" -o "$OUT/res/compiled.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" --rename-manifest-package "$ID" --java "$OUT/gen" \
  $([[ -n "${POCKETNT_RELEASE:-}" ]] || echo --debug-mode) \
  "$OUT/res/compiled.zip"

"$JAVAC" --release 17 -nowarn -classpath "$ANDROID_JAR" -d "$OUT/classes" \
  $(find "$ROOT/app/src" "$OUT/gen" -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')
[[ ! -f "$PLATFORM/data/api-versions.xml" ]] ||
  "$ROOT/scripts/check_api.py" "$BT/dexdump" "$PLATFORM/data/api-versions.xml" "$OUT/dex/classes.dex"

cp "$KERNEL" "$OUT/apk/lib/$ABI/libpocketnt.so"
cp "$KERNEL_DIR/pntgpu" "$OUT/apk/lib/$ABI/libpntgpu.so"
cp "$KERNEL_DIR/pntvk" "$OUT/apk/lib/$ABI/libpntvk.so"
[[ -f "$KERNEL_DIR/libpntbuf.so" ]] && cp "$KERNEL_DIR/libpntbuf.so" "$OUT/apk/lib/$ABI/libpntbuf.so"
cp "$KERNEL_DIR/pntvideo" "$OUT/apk/lib/$ABI/libpntvideo.so"
cp "$KERNEL_DIR/pntsound" "$OUT/apk/lib/$ABI/libpntsound.so"
cp "$KERNEL_DIR/pntsetup" "$OUT/apk/lib/$ABI/libpntsetup.so"
for f in pntshell.exe pnt{d3d,audio,sxs,ui,gl,vk,video}{,64,32}.dll; do
  [[ -f "$ROOT/build/guest/$f" ]] && cp "$ROOT/build/guest/$f" "$OUT/apk/assets/"
done
[[ -f "$ROOT/driver/vulkan/pntvk.json" ]] && cp "$ROOT/driver/vulkan/pntvk.json" "$OUT/apk/assets/"
# Everything Windows runs on a Windows for x64 is x64 code: the shell, because it is started as a program, and the
# drivers, because the kernel loads the one named in System32 by name (dxgk.cpp, registry.cpp) and not only through
# the import a 64-bit program is sent to. The files beside them with "64" in their names are the same x64 code, so
# that the import of a 64-bit program lands on the right one; those with "32" go to SysWOW64 and stay as built.
if [[ "$ABI" = x86_64 ]]; then
  for f in pntd3d pntaudio pntgl pntvk pntsxs pntui pntvideo; do
    if [[ -f "$ROOT/build/guest/x64/$f.dll" ]]; then
      cp "$ROOT/build/guest/x64/$f.dll" "$OUT/apk/assets/$f.dll"
      cp "$ROOT/build/guest/x64/$f.dll" "$OUT/apk/assets/${f}64.dll"
    fi
  done
  [[ -f "$ROOT/build/guest/pntshell64.exe" ]] && cp "$ROOT/build/guest/pntshell64.exe" "$OUT/apk/assets/pntshell.exe"
fi
# Without what only a debugger needs; the files in build/android keep it.
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1)}"
STRIP="$(ls "$NDK"/toolchains/llvm/prebuilt/*/bin/llvm-strip 2>/dev/null | head -1 || true)"
[[ -n "$STRIP" ]] && "$STRIP" --strip-debug "$OUT"/apk/lib/"$ABI"/*.so
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -X "$OUT/unsigned.apk" classes.dex)
(cd "$OUT/apk" && zip -q -X -r "$OUT/unsigned.apk" lib assets)

"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS="${POCKETNT_KEYSTORE:-$HOME/.android/debug.keystore}"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:${POCKETNT_KS_PASS:-android}" \
  --out "$OUT/PocketNT.apk" "$OUT/aligned.apk"
echo "[apk] $OUT/PocketNT.apk"
