package me.sshcrack.live_voice_translate;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AudioResamplerTest {

    @Test
    void littleEndianRoundTrip() {
        short[] samples = {0, 1, -1, Short.MAX_VALUE, Short.MIN_VALUE, 0x1234};
        byte[] bytes = AudioResampler.shortsToLittleEndianBytes(samples);
        assertEquals(0x34, bytes[10]);
        assertEquals(0x12, bytes[11]);
        assertArrayEquals(samples, AudioResampler.littleEndianBytesToShorts(bytes));
    }

    @Test
    void resampleLengths() {
        assertEquals(320, AudioResampler.resample(new short[960], 48000, 16000).length);
        assertEquals(960, AudioResampler.resample(new short[480], 24000, 48000).length);
        short[] same = new short[10];
        assertSame(same, AudioResampler.resample(same, 48000, 48000));
    }

    @Test
    void mixClampsAndScalesOriginal() {
        short[] mixed = AudioResampler.mixAudio(new short[]{1000, 30000}, new short[]{100, 30000, 5}, 0.5f);
        assertArrayEquals(new short[]{600, Short.MAX_VALUE, 5}, mixed);
    }

    private static short[] tone(double hz, int samples) {
        short[] t = new short[samples];
        for (int i = 0; i < samples; i++) t[i] = (short) (Math.sin(2 * Math.PI * hz * i / 48000) * 10000);
        return t;
    }

    private static double rms(short[] s, int from) {
        double sum = 0;
        for (int i = from; i < s.length; i++) sum += (double) s[i] * s[i];
        return Math.sqrt(sum / (s.length - from));
    }

    @Test
    void decimatorKeepsSpeechAndRemovesWhatWouldFoldIntoIt() {
        AudioResampler.Decimator speech = new AudioResampler.Decimator();
        short[] out = speech.process(tone(1000, 48000));
        assertEquals(16000, out.length);
        assertEquals(10000 / Math.sqrt(2), rms(out, 100), 300, "1 kHz passes");
        AudioResampler.Decimator high = new AudioResampler.Decimator();
        // 10 kHz would alias to 6 kHz with plain decimation
        assertTrue(rms(high.process(tone(10000, 48000)), 100) < 10000 / Math.sqrt(2) / 30, "10 kHz is filtered out (> 30 dB)");
    }

    @Test
    void decimatorGivesTheSameResultFrameByFrame() {
        short[] all = tone(3000, 4800);
        short[] whole = new AudioResampler.Decimator().process(all);
        AudioResampler.Decimator d = new AudioResampler.Decimator();
        short[] joined = new short[0];
        int[] sizes = {960, 961, 959, 1000, 920};
        int off = 0;
        for (int n : sizes) {
            short[] part = d.process(java.util.Arrays.copyOfRange(all, off, off + n));
            off += n;
            short[] j = java.util.Arrays.copyOf(joined, joined.length + part.length);
            System.arraycopy(part, 0, j, joined.length, part.length);
            joined = j;
        }
        assertArrayEquals(whole, joined);
    }
}
