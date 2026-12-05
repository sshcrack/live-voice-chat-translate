package me.sshcrack.live_voice_translate;

public class AudioResampler {

    /**
     * 48 kHz to 16 kHz for one continuous stream (e.g. one speaker): a low-pass filter first, so sound above 8 kHz
     * (voice chat is full band) doesn't fold into the speech band, then every third sample. Keeps its state between
     * frames, so a stream fed in 20 ms pieces comes out exactly as if processed at once.
     */
    public static final class Decimator {
        private static final int FACTOR = 3;
        private static final double[] TAPS = lowPass(63, 7000.0 / 48000.0);
        private final double[] history = new double[TAPS.length - 1];
        /** Index in the next input of the next sample that produces an output. */
        private int phase;

        public short[] process(short[] in) {
            int h = history.length;
            double[] buf = new double[h + in.length];
            System.arraycopy(history, 0, buf, 0, h);
            for (int i = 0; i < in.length; i++) buf[h + i] = in[i];
            int count = in.length > phase ? (in.length - phase + FACTOR - 1) / FACTOR : 0;
            short[] out = new short[count];
            for (int o = 0; o < count; o++) {
                int idx = h + phase + o * FACTOR;
                double sum = 0;
                for (int k = 0; k < TAPS.length; k++) sum += TAPS[k] * buf[idx - k];
                out[o] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sum)));
            }
            phase = phase + count * FACTOR - in.length;
            System.arraycopy(buf, buf.length - h, history, 0, h);
            return out;
        }

        /** Windowed-sinc (Blackman) low-pass, cutoff as a fraction of the sample rate, unity gain. */
        private static double[] lowPass(int taps, double cutoff) {
            double[] t = new double[taps];
            int m = taps - 1;
            double sum = 0;
            for (int i = 0; i < taps; i++) {
                double x = i - m / 2.0;
                double sinc = x == 0 ? 2 * cutoff : Math.sin(2 * Math.PI * cutoff * x) / (Math.PI * x);
                double w = 0.42 - 0.5 * Math.cos(2 * Math.PI * i / m) + 0.08 * Math.cos(4 * Math.PI * i / m);
                t[i] = sinc * w;
                sum += t[i];
            }
            for (int i = 0; i < taps; i++) t[i] /= sum;
            return t;
        }
    }

    public static short[] resample(short[] input, int fromHz, int toHz) {
        if (fromHz == toHz) {
            return input;
        }
        double ratio = (double) fromHz / toHz;
        int outputLength = (int) Math.ceil(input.length / ratio);
        short[] output = new short[outputLength];
        for (int i = 0; i < outputLength; i++) {
            double srcIdx = i * ratio;
            int lo = (int) srcIdx;
            int hi = Math.min(lo + 1, input.length - 1);
            double frac = srcIdx - lo;
            output[i] = (short) (input[lo] * (1.0 - frac) + input[hi] * frac);
        }
        return output;
    }

    public static byte[] shortsToLittleEndianBytes(short[] samples) {
        byte[] bytes = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            bytes[i * 2] = (byte) (samples[i] & 0xFF);
            bytes[i * 2 + 1] = (byte) ((samples[i] >> 8) & 0xFF);
        }
        return bytes;
    }

    public static short[] littleEndianBytesToShorts(byte[] bytes) {
        short[] samples = new short[bytes.length / 2];
        for (int i = 0; i < samples.length; i++) {
            int low = bytes[i * 2] & 0xFF;
            int high = bytes[i * 2 + 1] << 8;
            samples[i] = (short) (low | high);
        }
        return samples;
    }

    public static short[] mixAudio(short[] original, short[] translated, float volume) {
        int maxLen = Math.max(original.length, translated.length);
        short[] mixed = new short[maxLen];
        for (int i = 0; i < maxLen; i++) {
            int t = i < translated.length ? translated[i] : 0;
            int o = i < original.length ? (int) (original[i] * volume) : 0;
            int sum = t + o;
            if (sum > Short.MAX_VALUE) sum = Short.MAX_VALUE;
            else if (sum < Short.MIN_VALUE) sum = Short.MIN_VALUE;
            mixed[i] = (short) sum;
        }
        return mixed;
    }
}
