package dk.frontlineapps.nightfjord.ffmpeg;

import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.PriorityQueue;

/**
 * Software video decoder backed by Nightfjord's LGPL FFmpeg build. Used for old formats (Xvid,
 * DivX, MPEG-2 …) that the device's own decoders cannot play.
 */
@UnstableApi
final class FfmpegVideoDecoder
    extends SimpleDecoder<DecoderInputBuffer, VideoDecoderOutputBuffer, DecoderException> {

  // Shared with nightfjord_video_jni.cc.
  private static final int RESULT_OK = 0;
  private static final int RESULT_NO_FRAME = 1;
  private static final int RESULT_ERROR = -1;
  private static final int RESULT_AGAIN = 2;
  private static final int RESULT_SKIPPED = 3; // damaged packet, ignored

  private final String codecName;
  private final long context;
  private volatile @C.VideoOutputMode int outputMode = C.VIDEO_OUTPUT_MODE_NONE;

  /**
   * Timestamps of packets sent to FFmpeg but not yet returned as pictures. Pictures come out in
   * display order, so each one gets the smallest pending timestamp. This also works for AVI, where
   * the timestamps follow file order rather than display order (B-frames).
   */
  private final PriorityQueue<Long> pendingTimes = new PriorityQueue<>();

  private static final int MAX_PENDING_TIMES = 32;

  FfmpegVideoDecoder(
      int numInputBuffers, int numOutputBuffers, int initialInputBufferSize, Format format, int threads)
      throws DecoderException {
    super(new DecoderInputBuffer[numInputBuffers], new VideoDecoderOutputBuffer[numOutputBuffers]);
    if (!FfmpegLibrary.isAvailable()) {
      throw new DecoderException("FFmpeg library not available");
    }
    String name = FfmpegLibrary.getCodecName(Objects.requireNonNull(format.sampleMimeType));
    if (name == null) {
      throw new DecoderException("Unsupported format: " + format.sampleMimeType);
    }
    codecName = name;
    byte[] extraData = format.initializationData.isEmpty() ? null : format.initializationData.get(0);
    context = nInit(name, extraData, threads, format.width, format.height);
    if (context == 0) {
      throw new DecoderException("Could not open FFmpeg decoder " + name);
    }
    setInitialInputBufferSize(initialInputBufferSize);
  }

  @Override
  public String getName() {
    return "ffmpeg-" + codecName;
  }

  @Override
  protected DecoderInputBuffer createInputBuffer() {
    return new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT);
  }

  @Override
  protected VideoDecoderOutputBuffer createOutputBuffer() {
    return new VideoDecoderOutputBuffer(this::releaseOutputBuffer);
  }

  @Override
  protected DecoderException createUnexpectedDecodeException(Throwable error) {
    return new DecoderException("Unexpected decode error", error);
  }

  @Override
  @Nullable
  protected DecoderException decode(
      DecoderInputBuffer inputBuffer, VideoDecoderOutputBuffer outputBuffer, boolean reset) {
    if (reset) {
      nFlush(context);
      pendingTimes.clear();
    }
    ByteBuffer data = Objects.requireNonNull(inputBuffer.data);
    int size = data.limit();
    outputBuffer.init(inputBuffer.timeUs, outputMode, /* supplementalData= */ null);
    outputBuffer.format = inputBuffer.format;

    boolean haveFrame = false;
    int sent = nSend(context, data, size, inputBuffer.timeUs);
    if (sent == RESULT_AGAIN) {
      // The decoder holds a finished picture: take it out first, then feed the packet again.
      int received = receive(outputBuffer);
      if (received == RESULT_ERROR) {
        return new DecoderException("Decode error (" + codecName + ")");
      }
      haveFrame = received == RESULT_OK;
      sent = nSend(context, data, size, inputBuffer.timeUs);
    }
    if (sent == RESULT_ERROR) {
      return new DecoderException("Decode error (" + codecName + ")");
    }
    if (sent == RESULT_OK) {
      pendingTimes.add(inputBuffer.timeUs);
      if (pendingTimes.size() > MAX_PENDING_TIMES) {
        pendingTimes.poll();
      }
    }
    if (!haveFrame) {
      int received = receive(outputBuffer);
      if (received == RESULT_ERROR) {
        return new DecoderException("Decode error (" + codecName + ")");
      }
      haveFrame = received == RESULT_OK;
    }
    if (!haveFrame || !isAtLeastOutputStartTimeUs(outputBuffer.timeUs)) {
      outputBuffer.shouldBeSkipped = true;
    }
    return null;
  }

  private int receive(VideoDecoderOutputBuffer outputBuffer) {
    int received = nReceive(context, outputBuffer, outputMode != C.VIDEO_OUTPUT_MODE_NONE);
    if (received == RESULT_OK) {
      Long time = pendingTimes.poll();
      if (time != null) {
        outputBuffer.timeUs = time;
      }
    }
    return received;
  }

  @Override
  public void release() {
    super.release();
    nClose(context);
  }

  void setOutputMode(@C.VideoOutputMode int outputMode) {
    this.outputMode = outputMode;
  }

  void renderToSurface(VideoDecoderOutputBuffer outputBuffer, Surface surface)
      throws DecoderException {
    if (outputBuffer.data == null || outputBuffer.yuvStrides == null) {
      return;
    }
    int result =
        nRender(
            context,
            surface,
            outputBuffer.data,
            outputBuffer.width,
            outputBuffer.height,
            outputBuffer.yuvStrides[0],
            outputBuffer.yuvStrides[1]);
    if (result == RESULT_ERROR) {
      throw new DecoderException("Could not draw frame");
    }
  }

  private native long nInit(
      String codecName, @Nullable byte[] extraData, int threads, int width, int height);

  private native int nSend(long context, ByteBuffer data, int size, long timeUs);

  private native int nReceive(long context, VideoDecoderOutputBuffer outputBuffer, boolean copy);

  private native void nFlush(long context);

  private native void nClose(long context);

  private native int nRender(
      long context,
      Surface surface,
      ByteBuffer data,
      int width,
      int height,
      int yStride,
      int uvStride);
}
