package me.sshcrack.live_voice_translate;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads 16-bit PCM WAV files (mono or stereo, any rate) as 48 kHz mono. */
public final class WavReader {

    private WavReader() {
    }

    public static short[] read48kMono(Path path) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.remaining() < 12) throw new IOException("not a WAV file: " + path);
        byte[] riff = new byte[4];
        buf.get(riff);
        if (!"RIFF".equals(new String(riff, StandardCharsets.US_ASCII))) throw new IOException("not a WAV file: " + path);
        buf.position(12);
        int channels = 0, rate = 0, bits = 0;
        while (buf.remaining() >= 8) {
            byte[] idBytes = new byte[4];
            buf.get(idBytes);
            String id = new String(idBytes, StandardCharsets.US_ASCII);
            int size = buf.getInt();
            if (id.equals("fmt ")) {
                int start = buf.position();
                buf.getShort();
                channels = buf.getShort();
                rate = buf.getInt();
                buf.getInt();
                buf.getShort();
                bits = buf.getShort();
                buf.position(start + size);
            } else if (id.equals("data")) {
                if (bits != 16 || channels < 1) throw new IOException("only 16-bit PCM WAV is supported: " + path);
                int frames = Math.min(size, buf.remaining()) / 2 / channels;
                short[] mono = new short[frames];
                for (int i = 0; i < frames; i++) {
                    int sum = 0;
                    for (int c = 0; c < channels; c++) sum += buf.getShort();
                    mono[i] = (short) (sum / channels);
                }
                return AudioResampler.resample(mono, rate, 48000);
            } else {
                buf.position(Math.min(buf.limit(), buf.position() + size + (size & 1)));
            }
        }
        throw new IOException("no audio data in " + path);
    }
}
