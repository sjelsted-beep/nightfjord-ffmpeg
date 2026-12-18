package dk.frontlineapps.nightfjord.ffmpeg;

import androidx.media3.common.C;
import androidx.media3.common.DataReader;
import androidx.media3.common.Format;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.extractor.DefaultExtractorInput;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.TrackOutput;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pulls samples out of a media file with a Media3 extractor (for host decoder tests). */
public final class TestMedia {

  public static final class Sample {
    public final byte[] data;
    public final long timeUs;
    public final int flags;

    Sample(byte[] data, long timeUs, int flags) {
      this.data = data;
      this.timeUs = timeUs;
      this.flags = flags;
    }
  }

  public static final class Track {
    public Format format;
    public final List<Sample> samples = new ArrayList<>();
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
  }

  /** Native test library dir, or null when the host FFmpeg build is not available. */
  public static String hostLibDir() {
    String dir = System.getenv("FFMPEG_HOST_LIB_DIR");
    return dir != null && new File(dir, "libffmpegJNI.so").exists() ? dir : null;
  }

  public static Map<Integer, Track> extract(Extractor extractor, File file) throws IOException {
    Map<Integer, Track> tracks = new HashMap<>();
    extractor.init(
        new ExtractorOutput() {
          @Override
          public TrackOutput track(int id, int type) {
            Track t = new Track();
            tracks.put(type, t);
            return new TrackOutput() {
              @Override
              public void format(Format format) {
                t.format = format;
              }

              @Override
              public int sampleData(
                  DataReader input, int length, boolean allowEndOfInput, int sampleDataPart)
                  throws IOException {
                byte[] buf = new byte[length];
                int read = input.read(buf, 0, length);
                if (read == C.RESULT_END_OF_INPUT) {
                  if (allowEndOfInput) return C.RESULT_END_OF_INPUT;
                  throw new IOException("EOF");
                }
                t.pending.write(buf, 0, read);
                return read;
              }

              @Override
              public void sampleData(ParsableByteArray data, int length, int sampleDataPart) {
                byte[] buf = new byte[length];
                data.readBytes(buf, 0, length);
                t.pending.write(buf, 0, length);
              }

              @Override
              public void sampleMetadata(
                  long timeUs, int flags, int size, int offset, CryptoData cryptoData) {
                byte[] all = t.pending.toByteArray();
                int end = all.length - offset;
                byte[] sample = new byte[size];
                System.arraycopy(all, end - size, sample, 0, size);
                t.samples.add(new Sample(sample, timeUs, flags));
                t.pending.reset();
                t.pending.write(all, end, offset);
              }
            };
          }

          @Override
          public void endTracks() {}

          @Override
          public void seekMap(SeekMap seekMap) {}
        });
    try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
      long length = raf.length();
      PositionHolder holder = new PositionHolder();
      long position = 0;
      while (true) {
        raf.seek(position);
        DataReader reader =
            (buffer, offset, len) -> {
              int n = raf.read(buffer, offset, len);
              return n < 0 ? C.RESULT_END_OF_INPUT : n;
            };
        DefaultExtractorInput input = new DefaultExtractorInput(reader, position, length);
        int result;
        do {
          result = extractor.read(input, holder);
        } while (result == Extractor.RESULT_CONTINUE);
        if (result == Extractor.RESULT_END_OF_INPUT) break;
        position = holder.position;
      }
    }
    return tracks;
  }

  private TestMedia() {}
}
