/*
 * Nightfjord: software video decoding with FFmpeg (LGPL build) for older
 * formats that many phones and TV boxes cannot decode themselves
 * (MPEG-4 Part 2 / Xvid / DivX, MS-MPEG4, H.263, MPEG-1/2).
 *
 * Decoded frames are copied into the Media3 VideoDecoderOutputBuffer as I420
 * and drawn on the player's Surface as YV12 through ANativeWindow.
 */
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <stdint.h>
#include <string.h>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/error.h>
#include <libavutil/pixfmt.h>
}

#define LOG_TAG "nightfjord_video"
#define LOGE(...) \
  ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))

#define VIDEO_FUNC(RETURN_TYPE, NAME, ...)                                  \
  extern "C" {                                                              \
  JNIEXPORT RETURN_TYPE                                                     \
      Java_dk_frontlineapps_nightfjord_ffmpeg_FfmpegVideoDecoder_##NAME(    \
          JNIEnv *env, jobject thiz, ##__VA_ARGS__);                        \
  }                                                                         \
  JNIEXPORT RETURN_TYPE                                                     \
      Java_dk_frontlineapps_nightfjord_ffmpeg_FfmpegVideoDecoder_##NAME(    \
          JNIEnv *env, jobject thiz, ##__VA_ARGS__)

// Result codes, shared with FfmpegVideoDecoder.java.
static const int RESULT_OK = 0;
static const int RESULT_NO_FRAME = 1;
static const int RESULT_ERROR = -1;
static const int RESULT_AGAIN = 2;
static const int RESULT_SKIPPED = 3;

// android.graphics.ImageFormat.YV12
static const int kImageFormatYV12 = 0x32315659;

// VideoDecoderOutputBuffer.COLORSPACE_*
static const int kColorspaceUnknown = 0;
static const int kColorspaceBT601 = 1;
static const int kColorspaceBT709 = 2;
static const int kColorspaceBT2020 = 3;

struct VideoContext {
  AVCodecContext *codec = nullptr;
  AVPacket *packet = nullptr;
  AVFrame *frame = nullptr;
  ANativeWindow *window = nullptr;
  jobject surface = nullptr;  // global ref
  int windowWidth = 0;
  int windowHeight = 0;
};

static jmethodID initForYuvFrame = nullptr;
static jfieldID dataField = nullptr;
static jfieldID timeUsField = nullptr;

static inline int align16(int v) { return (v + 15) & ~15; }

static void logError(const char *what, int code) {
  char buf[128];
  av_strerror(code, buf, sizeof(buf));
  LOGE("%s: %s (%d)", what, buf, code);
}

VIDEO_FUNC(jlong, nInit, jstring codecName, jbyteArray extraData, jint threads,
           jint width, jint height) {
  if (initForYuvFrame == nullptr) {
    jclass cls = env->FindClass("androidx/media3/decoder/VideoDecoderOutputBuffer");
    initForYuvFrame = env->GetMethodID(cls, "initForYuvFrame", "(IIIII)Z");
    dataField = env->GetFieldID(cls, "data", "Ljava/nio/ByteBuffer;");
    jclass base = env->FindClass("androidx/media3/decoder/DecoderOutputBuffer");
    timeUsField = env->GetFieldID(base, "timeUs", "J");
    if (env->ExceptionCheck() || !initForYuvFrame || !dataField || !timeUsField) {
      return 0;
    }
  }
  const char *name = env->GetStringUTFChars(codecName, nullptr);
  const AVCodec *codec = avcodec_find_decoder_by_name(name);
  env->ReleaseStringUTFChars(codecName, name);
  if (!codec) {
    LOGE("Decoder not found");
    return 0;
  }
  VideoContext *ctx = new VideoContext();
  ctx->codec = avcodec_alloc_context3(codec);
  ctx->packet = av_packet_alloc();
  ctx->frame = av_frame_alloc();
  if (!ctx->codec || !ctx->packet || !ctx->frame) {
    LOGE("Out of memory");
    avcodec_free_context(&ctx->codec);
    av_packet_free(&ctx->packet);
    av_frame_free(&ctx->frame);
    delete ctx;
    return 0;
  }
  if (extraData) {
    jsize size = env->GetArrayLength(extraData);
    if (size > 0) {
      ctx->codec->extradata = (uint8_t *)av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
      env->GetByteArrayRegion(extraData, 0, size, (jbyte *)ctx->codec->extradata);
      ctx->codec->extradata_size = size;
    }
  }
  if (width > 0 && height > 0) {
    ctx->codec->width = width;
    ctx->codec->height = height;
  }
  ctx->codec->thread_count = threads > 0 ? threads : 1;
  ctx->codec->pkt_timebase = AVRational{1, 1000000};
  // Keep going on small stream errors (common in old AVI files) instead of failing.
  ctx->codec->err_recognition = 0;
  int result = avcodec_open2(ctx->codec, codec, nullptr);
  if (result < 0) {
    logError("avcodec_open2", result);
    avcodec_free_context(&ctx->codec);
    av_packet_free(&ctx->packet);
    av_frame_free(&ctx->frame);
    delete ctx;
    return 0;
  }
  return (jlong)ctx;
}

VIDEO_FUNC(jint, nSend, jlong jctx, jobject data, jint size, jlong timeUs) {
  VideoContext *ctx = (VideoContext *)jctx;
  uint8_t *bytes = (uint8_t *)env->GetDirectBufferAddress(data);
  if (!bytes) return RESULT_ERROR;
  AVPacket *packet = ctx->packet;
  packet->data = bytes;
  packet->size = size;
  packet->pts = timeUs;
  packet->dts = AV_NOPTS_VALUE;
  int result = avcodec_send_packet(ctx->codec, packet);
  packet->data = nullptr;
  packet->size = 0;
  if (result == AVERROR(EAGAIN)) return RESULT_AGAIN;
  if (result == AVERROR_INVALIDDATA) {
    // A damaged packet: skip it rather than stopping playback.
    return RESULT_SKIPPED;
  }
  if (result < 0) {
    logError("avcodec_send_packet", result);
    return RESULT_ERROR;
  }
  return RESULT_OK;
}

static int colorspaceOf(const AVFrame *f) {
  switch (f->colorspace) {
    case AVCOL_SPC_BT470BG:
    case AVCOL_SPC_SMPTE170M:
      return kColorspaceBT601;
    case AVCOL_SPC_BT709:
      return kColorspaceBT709;
    case AVCOL_SPC_BT2020_NCL:
    case AVCOL_SPC_BT2020_CL:
      return kColorspaceBT2020;
    default:
      return kColorspaceUnknown;
  }
}

// Receives one decoded frame (if any) and copies it as I420 into the output buffer.
VIDEO_FUNC(jint, nReceive, jlong jctx, jobject outputBuffer, jboolean copy) {
  VideoContext *ctx = (VideoContext *)jctx;
  AVFrame *f = ctx->frame;
  int result = avcodec_receive_frame(ctx->codec, f);
  if (result == AVERROR(EAGAIN) || result == AVERROR_EOF) return RESULT_NO_FRAME;
  if (result < 0) {
    logError("avcodec_receive_frame", result);
    return RESULT_ERROR;
  }
  int64_t pts = f->best_effort_timestamp;
  if (pts == AV_NOPTS_VALUE) pts = f->pts;
  if (pts != AV_NOPTS_VALUE) env->SetLongField(outputBuffer, timeUsField, (jlong)pts);

  if (!copy) {
    av_frame_unref(f);
    return RESULT_OK;
  }

  // Chroma subsampling of the source: 420 copies rows 1:1, 422 takes every
  // second row, 444 takes every second row and column.
  int rowStep, colStep;
  switch (f->format) {
    case AV_PIX_FMT_YUV420P:
    case AV_PIX_FMT_YUVJ420P:
      rowStep = 1;
      colStep = 1;
      break;
    case AV_PIX_FMT_YUV422P:
    case AV_PIX_FMT_YUVJ422P:
      rowStep = 2;
      colStep = 1;
      break;
    case AV_PIX_FMT_YUV444P:
    case AV_PIX_FMT_YUVJ444P:
      rowStep = 2;
      colStep = 2;
      break;
    default:
      LOGE("Unsupported pixel format %d", f->format);
      av_frame_unref(f);
      return RESULT_ERROR;
  }

  const int width = f->width;
  const int height = f->height;
  const int uvWidth = (width + 1) / 2;
  const int uvHeight = (height + 1) / 2;
  const int yStride = align16(width);
  const int uvStride = align16(uvWidth);
  jboolean ok = env->CallBooleanMethod(outputBuffer, initForYuvFrame, width, height,
                                       yStride, uvStride, colorspaceOf(f));
  if (env->ExceptionCheck() || !ok) {
    av_frame_unref(f);
    return RESULT_ERROR;
  }
  jobject dataObject = env->GetObjectField(outputBuffer, dataField);
  uint8_t *dst = (uint8_t *)env->GetDirectBufferAddress(dataObject);
  env->DeleteLocalRef(dataObject);
  if (!dst) {
    av_frame_unref(f);
    return RESULT_ERROR;
  }

  for (int y = 0; y < height; y++) {
    memcpy(dst + (size_t)y * yStride, f->data[0] + (size_t)y * f->linesize[0], width);
  }
  uint8_t *dstU = dst + (size_t)yStride * height;
  uint8_t *dstV = dstU + (size_t)uvStride * uvHeight;
  for (int y = 0; y < uvHeight; y++) {
    int srcRow = y * rowStep;
    if (rowStep == 2 && srcRow >= height) srcRow = height - 1;
    const uint8_t *srcU = f->data[1] + (size_t)srcRow * f->linesize[1];
    const uint8_t *srcV = f->data[2] + (size_t)srcRow * f->linesize[2];
    uint8_t *rowU = dstU + (size_t)y * uvStride;
    uint8_t *rowV = dstV + (size_t)y * uvStride;
    if (colStep == 1) {
      memcpy(rowU, srcU, uvWidth);
      memcpy(rowV, srcV, uvWidth);
    } else {
      for (int x = 0; x < uvWidth; x++) {
        rowU[x] = srcU[x * 2];
        rowV[x] = srcV[x * 2];
      }
    }
  }
  av_frame_unref(f);
  return RESULT_OK;
}

VIDEO_FUNC(void, nFlush, jlong jctx) {
  VideoContext *ctx = (VideoContext *)jctx;
  avcodec_flush_buffers(ctx->codec);
}

static void releaseWindow(JNIEnv *env, VideoContext *ctx) {
  if (ctx->window) {
    ANativeWindow_release(ctx->window);
    ctx->window = nullptr;
  }
  if (ctx->surface) {
    env->DeleteGlobalRef(ctx->surface);
    ctx->surface = nullptr;
  }
  ctx->windowWidth = 0;
  ctx->windowHeight = 0;
}

VIDEO_FUNC(void, nClose, jlong jctx) {
  VideoContext *ctx = (VideoContext *)jctx;
  releaseWindow(env, ctx);
  avcodec_free_context(&ctx->codec);
  av_packet_free(&ctx->packet);
  av_frame_free(&ctx->frame);
  delete ctx;
}

// Draws an I420 frame (as laid out by nReceive) on the Surface as YV12.
VIDEO_FUNC(jint, nRender, jlong jctx, jobject surface, jobject data, jint width,
           jint height, jint yStride, jint uvStride) {
  VideoContext *ctx = (VideoContext *)jctx;
  if (!ctx->surface || !env->IsSameObject(ctx->surface, surface)) {
    releaseWindow(env, ctx);
    ctx->window = ANativeWindow_fromSurface(env, surface);
    if (!ctx->window) return RESULT_NO_FRAME;
    ctx->surface = env->NewGlobalRef(surface);
  }
  if (ctx->windowWidth != width || ctx->windowHeight != height) {
    ANativeWindow_setBuffersGeometry(ctx->window, width, height, kImageFormatYV12);
    ctx->windowWidth = width;
    ctx->windowHeight = height;
  }
  const uint8_t *src = (const uint8_t *)env->GetDirectBufferAddress(data);
  if (!src) return RESULT_ERROR;
  ANativeWindow_Buffer buffer;
  if (ANativeWindow_lock(ctx->window, &buffer, nullptr) != 0 || !buffer.bits) {
    return RESULT_ERROR;
  }
  const int rows = height < buffer.height ? height : buffer.height;
  const int cols = width < buffer.width ? width : buffer.width;
  uint8_t *dst = (uint8_t *)buffer.bits;
  for (int y = 0; y < rows; y++) {
    memcpy(dst + (size_t)y * buffer.stride, src + (size_t)y * yStride, cols);
  }
  // YV12: Y plane, then V (Cr), then U (Cb). Chroma stride is 16-aligned.
  const int dstUvStride = align16(buffer.stride / 2);
  const int dstUvHeight = (buffer.height + 1) / 2;
  const int srcUvHeight = (height + 1) / 2;
  const int uvRows = srcUvHeight < dstUvHeight ? srcUvHeight : dstUvHeight;
  const int uvCols = (cols + 1) / 2;
  uint8_t *dstV = dst + (size_t)buffer.stride * buffer.height;
  uint8_t *dstU = dstV + (size_t)dstUvStride * dstUvHeight;
  const uint8_t *srcU = src + (size_t)yStride * height;
  const uint8_t *srcV = srcU + (size_t)uvStride * srcUvHeight;
  for (int y = 0; y < uvRows; y++) {
    memcpy(dstU + (size_t)y * dstUvStride, srcU + (size_t)y * uvStride, uvCols);
    memcpy(dstV + (size_t)y * dstUvStride, srcV + (size_t)y * uvStride, uvCols);
  }
  return ANativeWindow_unlockAndPost(ctx->window) == 0 ? RESULT_OK : RESULT_ERROR;
}
