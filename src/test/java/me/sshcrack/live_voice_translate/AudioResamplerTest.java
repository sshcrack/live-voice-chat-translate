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
}
