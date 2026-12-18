package dk.frontlineapps.nightfjord.ffmpeg;

import android.content.Context;
import android.os.Handler;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Renderers for Nightfjord: the device's own decoders first, with FFmpeg (LGPL) as a fallback for
 * audio such as DTS/TrueHD/AC-3, and as the first choice for MPEG-4 Part 2 video (Xvid/DivX), which
 * many devices claim to support but decode badly.
 */
@UnstableApi
public final class NightfjordRenderersFactory extends DefaultRenderersFactory {

  /** Old MPEG-4 family: FFmpeg is preferred over the device decoder. */
  private static final Set<String> PREFERRED_VIDEO =
      new HashSet<>(
          Arrays.asList(
              MimeTypes.VIDEO_MP4V,
              MimeTypes.VIDEO_DIVX,
              MimeTypes.VIDEO_MP42,
              MimeTypes.VIDEO_MP43,
              MimeTypes.VIDEO_H263));

  /** Used only when the device has no decoder of its own. */
  private static final Set<String> FALLBACK_VIDEO =
      new HashSet<>(Arrays.asList(MimeTypes.VIDEO_MPEG2, MimeTypes.VIDEO_MPEG));

  public NightfjordRenderersFactory(Context context) {
    super(context);
    // Adds FfmpegAudioRenderer after the platform audio renderer.
    setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON);
    setEnableDecoderFallback(true);
  }

  /** Whether the FFmpeg library could be loaded on this device. */
  public static boolean isAvailable() {
    return FfmpegLibrary.isAvailable();
  }

  @Override
  protected void buildVideoRenderers(
      Context context,
      @ExtensionRendererMode int extensionRendererMode,
      MediaCodecSelector mediaCodecSelector,
      boolean enableDecoderFallback,
      Handler eventHandler,
      VideoRendererEventListener eventListener,
      long allowedVideoJoiningTimeMs,
      ArrayList<Renderer> out) {
    out.add(
        new FfmpegVideoRenderer(
            PREFERRED_VIDEO,
            allowedVideoJoiningTimeMs,
            eventHandler,
            eventListener,
            MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY));
    super.buildVideoRenderers(
        context,
        extensionRendererMode,
        mediaCodecSelector,
        enableDecoderFallback,
        eventHandler,
        eventListener,
        allowedVideoJoiningTimeMs,
        out);
    out.add(
        new FfmpegVideoRenderer(
            FALLBACK_VIDEO,
            allowedVideoJoiningTimeMs,
            eventHandler,
            eventListener,
            MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY));
  }
}
