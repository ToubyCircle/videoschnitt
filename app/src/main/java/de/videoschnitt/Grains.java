package de.videoschnitt;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.DataReader;
import androidx.media3.common.Format;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.TrackOutput;
import androidx.media3.extractor.wav.WavExtractor;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Liest WAV in Stuecken von 10 ms statt 100 ms. Media3 beginnt und beendet einen Ausschnitt immer mit einem ganzen Stueck;
 * mit Zeiten auf volle 10 ms setzt ein Lied deshalb genau ein und laesst sich ohne Luecke wiederholen.
 */
final class Grains implements ExtractorsFactory {
    static final int MS = 10;
    private final ExtractorsFactory all;

    Grains(ExtractorsFactory all) { this.all = all; }

    static long round(long ms) { return Math.round(ms / (double) MS) * MS; }

    @Override public Extractor[] createExtractors() { return wrap(all.createExtractors()); }
    @Override public Extractor[] createExtractors(Uri uri, Map<String, List<String>> headers) { return wrap(all.createExtractors(uri, headers)); }

    private static Extractor[] wrap(Extractor[] in) {
        Extractor[] out = new Extractor[in.length]; // in selbst kann ein engeres Feld sein
        for (int i = 0; i < in.length; i++) out[i] = in[i] instanceof WavExtractor ? new Wav(in[i]) : in[i];
        return out;
    }

    private static final class Wav implements Extractor {
        private final Extractor in;
        Wav(Extractor in) { this.in = in; }
        @Override public boolean sniff(ExtractorInput input) throws IOException { return in.sniff(input); }
        @Override public int read(ExtractorInput input, PositionHolder seek) throws IOException { return in.read(input, seek); }
        @Override public void seek(long position, long timeUs) { in.seek(position, timeUs); }
        @Override public void release() { in.release(); }
        @Override public void init(ExtractorOutput output) {
            in.init(new ExtractorOutput() {
                private Track track;
                @Override public TrackOutput track(int id, int type) { if (track == null) track = new Track(output.track(id, type)); return track; }
                @Override public void endTracks() { output.endTracks(); }
                @Override public void seekMap(SeekMap map) { output.seekMap(map); }
            });
        }
    }

    private static final class Track implements TrackOutput {
        private final TrackOutput out;
        private int rate, frame;
        Track(TrackOutput out) { this.out = out; }
        @Override public void format(Format f) {
            rate = f.sampleRate;
            frame = f.pcmEncoding == C.ENCODING_PCM_16BIT ? 2 * f.channelCount : 0;
            out.format(f);
        }
        @Override public int sampleData(DataReader input, int length, boolean allowEnd, int part) throws IOException { return out.sampleData(input, length, allowEnd, part); }
        @Override public void sampleData(ParsableByteArray data, int length, int part) { out.sampleData(data, length, part); }
        @Override public void sampleMetadata(long timeUs, int flags, int size, int offset, CryptoData crypto) {
            int step = frame * (rate % 100 == 0 ? rate / 100 : Math.round(rate / 25f));
            if (step <= 0) { out.sampleMetadata(timeUs, flags, size, offset, crypto); return; }
            for (int at = 0; at < size; at += step) {
                int part = Math.min(step, size - at);
                out.sampleMetadata(timeUs + at / frame * 1_000_000L / rate, flags, part, offset + size - at - part, crypto);
            }
        }
    }
}
