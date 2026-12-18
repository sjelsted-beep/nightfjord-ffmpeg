# ffmpeg-modul (LGPL)

Software-afkodning med FFmpeg 6.0 til det, enheden ikke selv kan:

- Lyd: DTS (core), TrueHD/MLP, AC-3, E-AC-3, MP2/MP3, FLAC, ALAC, Vorbis, Opus
  (Media3's `FfmpegAudioRenderer`, kun når enhedens egen dekoder mangler).
- Video: MPEG-4 Part 2 (Xvid/DivX), MS-MPEG4 v1–3, H.263 (førstevalg) og MPEG-1/2
  (kun når enheden mangler en dekoder) via vores egen `FfmpegVideoRenderer`.

## Licenser

- FFmpeg: LGPL 2.1 eller nyere. Bygget **uden** `--enable-gpl`/`--enable-nonfree`
  (scriptet stopper, hvis `CONFIG_GPL` ikke er 0). Linket ind i `libffmpegJNI.so`,
  som er et separat, udskifteligt bibliotek.
- `androidx/media3/decoder/ffmpeg/*`, `native/ffmpeg_jni.cc`, `native/CMakeLists.txt`,
  `native/build_ffmpeg.sh`: fra AndroidX Media3 1.6.1 (Apache 2.0), med ændringer markeret.
- `dk/frontlineapps/nightfjord/ffmpeg/*`, `native/nightfjord_video_jni.cc`: Nightfjord.

Før udgivelse: LGPL kræver, at FFmpeg-kildekoden og vores ændringer/byggeskript kan fås.
Appen skriver det under Indstillinger › Licenser.

## Byg de færdige .so-filer igen

```
tools/build_ffmpeg_android.sh
```

Kræver NDK 26.1.10909125 + cmake 3.22.1. Almindelige app-builds bruger de færdige filer i
`src/main/jniLibs` og kræver ingen NDK.

## Test mod rigtige filer (på en Linux-maskine)

Testene i `src/test` kører de rigtige dekodere via en værts-udgave af biblioteket og springes
ellers over: sæt `FFMPEG_HOST_LIB_DIR` (mappe med `libffmpegJNI.so` bygget til værten) og
`NIGHTFJORD_AVI`, `NIGHTFJORD_MPEG2` (mp4), `NIGHTFJORD_DTS` (mp4).
