# Nightfjord FFmpeg module

This repository contains the FFmpeg-based decoder module used by the **Nightfjord** media player
for Android, published to meet the GNU Lesser General Public License (LGPL) v2.1 for FFmpeg.

The Nightfjord app ships `libffmpegJNI.so`, a separate, replaceable shared library that contains
FFmpeg 6.0 plus a thin JNI layer. It decodes audio (DTS, TrueHD/MLP, AC-3, E-AC-3, MP2/MP3, FLAC,
ALAC, Vorbis, Opus) and older video formats (MPEG-4 Part 2 / Xvid / DivX, MS-MPEG4 v1-3, H.263,
MPEG-1/2) that a device cannot decode itself.

## FFmpeg source

- FFmpeg, unmodified, from https://github.com/FFmpeg/FFmpeg, branch `release/6.0`,
  commit `573f2b81ebd97da81def2ba762e81b0328547004`.
- Configured **without** `--enable-gpl` and `--enable-nonfree`. The build script stops if
  `CONFIG_GPL` is not 0.
- Exact configure flags: `ffmpeg/native/build_ffmpeg.sh`. Enabled decoders: see
  `tools/build_ffmpeg_android.sh`.

## Rebuild the library

Requires Android NDK 26.1.10909125 and CMake 3.22.1 (from the Android SDK).

```
ANDROID_HOME=/path/to/android-sdk tools/build_ffmpeg_android.sh
```

The script clones FFmpeg at the commit above, builds it for `arm64-v8a` and `armeabi-v7a`, and
writes `ffmpeg/src/main/jniLibs/<abi>/libffmpegJNI.so`. The prebuilt files in that folder are the
ones shipped in the app.

## Replacing the library in the app

`libffmpegJNI.so` is loaded at runtime by name. You can build a modified FFmpeg with this script
and replace `lib/<abi>/libffmpegJNI.so` in the APK (then re-sign it) to run Nightfjord with your
own build. The JNI interface is defined in `ffmpeg/native/*.cc` and the Java classes in
`ffmpeg/src/main/java`.

## Licenses

| Files | Origin | License |
|---|---|---|
| FFmpeg (downloaded by the build script) | FFmpeg project | LGPL 2.1 or later, see `COPYING.LGPLv2.1` |
| `ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/*`, `ffmpeg/native/ffmpeg_jni.cc`, `ffmpeg/native/CMakeLists.txt`, `ffmpeg/native/build_ffmpeg.sh` | AndroidX Media3 1.6.1, with changes marked | Apache 2.0, see `LICENSE.Apache-2.0` |
| `ffmpeg/src/main/java/dk/frontlineapps/nightfjord/ffmpeg/*`, `ffmpeg/native/nightfjord_video_jni.cc`, `ffmpeg/src/test/*`, `tools/build_ffmpeg_android.sh` | Nightfjord | LGPL 2.1 or later, see `COPYING.LGPLv2.1` |

`ffmpeg/README.md` is the module's original (Danish) developer note.
