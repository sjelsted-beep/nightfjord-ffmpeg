package androidx.media3.decoder.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import androidx.media3.common.C;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoderOutputBuffer;
import androidx.media3.extractor.mp4.Mp4Extractor;
import dk.frontlineapps.nightfjord.ffmpeg.TestMedia;
import java.io.File;
import org.junit.Test;

/** Decodes a DTS 5.1 sample with the host FFmpeg build (NIGHTFJORD_DTS); skipped otherwise. */
@SuppressWarnings("deprecation")
public class FfmpegAudioDecoderHostTest {

  @Test
  public void decodesDts51() throws Exception {
    String path = System.getenv("NIGHTFJORD_DTS");
    assumeTrue(TestMedia.hostLibDir() != null && path != null && new File(path).exists());
    TestMedia.Track audio =
        TestMedia.extract(new Mp4Extractor(), new File(path)).get(C.TRACK_TYPE_AUDIO);
    assertTrue(FfmpegLibrary.supportsFormat(audio.format.sampleMimeType));
    FfmpegAudioDecoder decoder = new FfmpegAudioDecoder(audio.format, 16, 16, 1 << 16, false);
    long bytes = 0;
    int next = 0;
    while (true) {
      if (next < audio.samples.size()) {
        DecoderInputBuffer in = decoder.dequeueInputBuffer();
        if (in != null) {
          TestMedia.Sample s = audio.samples.get(next++);
          in.ensureSpaceForWrite(s.data.length);
          in.data.put(s.data);
          in.data.flip();
          in.timeUs = s.timeUs;
          decoder.queueInputBuffer(in);
        }
      }
      SimpleDecoderOutputBuffer out = decoder.dequeueOutputBuffer();
      if (out != null) {
        if (!out.shouldBeSkipped) bytes += out.data.limit();
        out.release();
      } else if (next >= audio.samples.size()) {
        Thread.sleep(20);
        if (decoder.dequeueOutputBuffer() == null) break;
      }
    }
    assertEquals(6, decoder.getChannelCount());
    // ~8 s of 48 kHz, 6 channels, 16 bit.
    assertTrue("decoded only " + bytes + " bytes", bytes > 48_000L * 6 * 2 * 7);
    decoder.release();
  }
}
