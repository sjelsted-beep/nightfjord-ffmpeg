package dk.frontlineapps.nightfjord.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import androidx.media3.common.C;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.avi.AviExtractor;
import androidx.media3.extractor.mp4.Mp4Extractor;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * Runs the real FFmpeg video decoder (host build) on sample files. Needs FFMPEG_HOST_LIB_DIR and
 * the sample paths in NIGHTFJORD_AVI / NIGHTFJORD_MPEG2; skipped otherwise.
 */
@SuppressWarnings("deprecation")
public class FfmpegVideoDecoderHostTest {

  @Test
  public void decodesXvidAvi() throws Exception {
    run(System.getenv("NIGHTFJORD_AVI"), new AviExtractor(), 720, 400);
  }

  @Test
  public void decodesMpeg2() throws Exception {
    run(System.getenv("NIGHTFJORD_MPEG2"), new Mp4Extractor(), 720, 576);
  }

  private static void run(String path, Extractor extractor, int width, int height)
      throws Exception {
    assumeTrue(TestMedia.hostLibDir() != null && path != null && new File(path).exists());
    assertTrue(FfmpegLibrary.isAvailable());
    TestMedia.Track video =
        TestMedia.extract(extractor, new File(path)).get(C.TRACK_TYPE_VIDEO);
    assertNotNull(video);
    assertTrue(FfmpegLibrary.supportsFormat(video.format.sampleMimeType));

    FfmpegVideoDecoder decoder = new FfmpegVideoDecoder(8, 8, 1 << 20, video.format, 4);
    decoder.setOutputMode(C.VIDEO_OUTPUT_MODE_YUV);
    List<Long> times = new ArrayList<>();
    int next = 0;
    long brightSum = 0;
    long deadline = System.currentTimeMillis() + 120_000;
    while (System.currentTimeMillis() < deadline) {
      if (next <= video.samples.size()) {
        DecoderInputBuffer in = decoder.dequeueInputBuffer();
        if (in != null) {
          if (next == video.samples.size()) {
            in.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
          } else {
            TestMedia.Sample s = video.samples.get(next);
            in.ensureSpaceForWrite(s.data.length);
            in.data.put(s.data);
            in.data.flip();
            in.timeUs = s.timeUs;
            in.setFlags(s.flags);
          }
          decoder.queueInputBuffer(in);
          next++;
        }
      }
      VideoDecoderOutputBuffer out = decoder.dequeueOutputBuffer();
      if (out == null) {
        Thread.sleep(1);
        continue;
      }
      if (out.isEndOfStream()) {
        out.release();
        break;
      }
      if (!out.shouldBeSkipped) {
        assertEquals(width, out.width);
        assertEquals(height, out.height);
        times.add(out.timeUs);
        if (times.size() == 50) {
          // Draws through the (fake) native window; an overflow would crash the test JVM.
          decoder.renderToSurface(out, new android.view.Surface((android.graphics.SurfaceTexture) null));
          for (int i = 0; i < out.yuvStrides[0] * out.height; i += 97) {
            brightSum += out.yuvPlanes[0].get(i) & 0xff;
          }
        }
      }
      out.release();
    }
    decoder.release();
    System.out.println(
        path + ": " + video.samples.size() + " samples, " + times.size() + " frames out");
    assertTrue("too few frames: " + times.size(), times.size() >= video.samples.size() * 0.9);
    for (int i = 1; i < times.size(); i++) {
      assertTrue("timestamps out of order at " + i, times.get(i) > times.get(i - 1));
    }
    assertTrue("picture is black", brightSum > 0);
  }
}
