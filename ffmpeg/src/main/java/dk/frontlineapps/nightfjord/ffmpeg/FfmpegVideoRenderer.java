package dk.frontlineapps.nightfjord.ffmpeg;

import android.os.Handler;
import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.video.DecoderVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import java.util.Set;

/** Video renderer for the formats in {@code mimeTypes}, decoded in software by FFmpeg. */
@UnstableApi
public final class FfmpegVideoRenderer extends DecoderVideoRenderer {

  private static final int DEFAULT_INPUT_BUFFER_SIZE = 1024 * 1024;

  private final Set<String> mimeTypes;
  private final int threads;
  @Nullable private FfmpegVideoDecoder decoder;

  public FfmpegVideoRenderer(
      Set<String> mimeTypes,
      long allowedJoiningTimeMs,
      @Nullable Handler eventHandler,
      @Nullable VideoRendererEventListener eventListener,
      int maxDroppedFramesToNotify) {
    super(allowedJoiningTimeMs, eventHandler, eventListener, maxDroppedFramesToNotify);
    this.mimeTypes = mimeTypes;
    this.threads = Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), 4));
  }

  @Override
  public String getName() {
    return "NightfjordFfmpegVideoRenderer";
  }

  @Override
  public @Capabilities int supportsFormat(Format format) {
    String mime = format.sampleMimeType;
    if (mime == null || !mimeTypes.contains(mime) || !FfmpegLibrary.supportsFormat(mime)) {
      return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
    }
    if (format.cryptoType != C.CRYPTO_TYPE_NONE) {
      return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_DRM);
    }
    return RendererCapabilities.create(
        C.FORMAT_HANDLED, ADAPTIVE_NOT_SEAMLESS, TUNNELING_NOT_SUPPORTED);
  }

  @Override
  protected FfmpegVideoDecoder createDecoder(Format format, @Nullable CryptoConfig cryptoConfig)
      throws DecoderException {
    int inputSize =
        format.maxInputSize != Format.NO_VALUE ? format.maxInputSize : DEFAULT_INPUT_BUFFER_SIZE;
    FfmpegVideoDecoder created =
        new FfmpegVideoDecoder(
            /* numInputBuffers= */ 8, /* numOutputBuffers= */ 8, inputSize, format, threads);
    decoder = created;
    return created;
  }

  @Override
  protected void renderOutputBufferToSurface(VideoDecoderOutputBuffer outputBuffer, Surface surface)
      throws DecoderException {
    FfmpegVideoDecoder current = decoder;
    if (current == null) {
      throw new DecoderException("Decoder not initialized");
    }
    current.renderToSurface(outputBuffer, surface);
    outputBuffer.release();
  }

  @Override
  protected void setDecoderOutputMode(@C.VideoOutputMode int outputMode) {
    FfmpegVideoDecoder current = decoder;
    if (current != null) {
      current.setOutputMode(outputMode);
    }
  }

  @Override
  protected DecoderReuseEvaluation canReuseDecoder(
      String decoderName, Format oldFormat, Format newFormat) {
    boolean same =
        oldFormat.sampleMimeType != null
            && oldFormat.sampleMimeType.equals(newFormat.sampleMimeType)
            && oldFormat.initializationDataEquals(newFormat);
    return new DecoderReuseEvaluation(
        decoderName,
        oldFormat,
        newFormat,
        same
            ? DecoderReuseEvaluation.REUSE_RESULT_YES_WITHOUT_RECONFIGURATION
            : DecoderReuseEvaluation.REUSE_RESULT_NO,
        same ? 0 : DecoderReuseEvaluation.DISCARD_REASON_INITIALIZATION_DATA_CHANGED);
  }
}
