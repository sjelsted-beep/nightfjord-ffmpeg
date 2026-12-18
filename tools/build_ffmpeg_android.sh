#!/usr/bin/env bash
# Bygger ffmpeg/src/main/jniLibs/<abi>/libffmpegJNI.so (FFmpeg 6.0, LGPL-2.1, ingen --enable-gpl).
# Kræver Android NDK 26.1.10909125 og cmake 3.22.1 i $ANDROID_HOME (eller ~/android-sdk).
# Brug: tools/build_ffmpeg_android.sh [arbejdsmappe]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/android-sdk}"
NDK="$SDK/ndk/26.1.10909125"
CMAKE="$SDK/cmake/3.22.1/bin"
WORK="${1:-/tmp/nightfjord-ffmpeg}"
FFMPEG_REF="573f2b81ebd97da81def2ba762e81b0328547004"   # release/6.0
DECODERS="ac3 eac3 dca truehd mlp mp3 mp2 flac alac vorbis opus mpeg4 msmpeg4v1 msmpeg4v2 msmpeg4v3 h263 mpeg2video mpeg1video"
ABIS="arm64-v8a armeabi-v7a"

mkdir -p "$WORK"
if [ ! -d "$WORK/ffmpeg" ]; then
  git clone --branch release/6.0 --depth 50 https://github.com/FFmpeg/FFmpeg.git "$WORK/ffmpeg"
fi
git -C "$WORK/ffmpeg" checkout -q "$FFMPEG_REF"

# Media3's build_ffmpeg.sh (Apache-2.0), i vores udgave kun for ARM.
mkdir -p "$WORK/jni"
cp "$ROOT/ffmpeg/native/build_ffmpeg.sh" "$WORK/jni/build_ffmpeg.sh"
ln -sfn "$WORK/ffmpeg" "$WORK/jni/ffmpeg"
(cd "$WORK/jni" && bash build_ffmpeg.sh "$WORK" "$NDK" linux-x86_64 23 $DECODERS)
grep -q "define CONFIG_GPL 0" "$WORK/ffmpeg/config.h" || { echo "FFmpeg er bygget med GPL – stop"; exit 1; }

for abi in $ABIS; do
  out="$WORK/cmake-$abi"
  rm -rf "$out"
  "$CMAKE/cmake" -S "$ROOT/ffmpeg/native" -B "$out" -G Ninja -DCMAKE_MAKE_PROGRAM="$CMAKE/ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM=android-23 -DCMAKE_BUILD_TYPE=Release -Dffmpeg_location="$WORK/ffmpeg"
  "$CMAKE/cmake" --build "$out"
  mkdir -p "$ROOT/ffmpeg/src/main/jniLibs/$abi"
  "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
    -o "$ROOT/ffmpeg/src/main/jniLibs/$abi/libffmpegJNI.so" "$out/libffmpegJNI.so"
done
ls -la "$ROOT"/ffmpeg/src/main/jniLibs/*/
