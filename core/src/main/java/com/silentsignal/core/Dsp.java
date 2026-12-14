package com.silentsignal.core;

/**
 * Utilitários de DSP puros (sem dependências): Goertzel para detectar os tons
 * do FSK e FFT radix-2 para o analisador de espectro.
 */
final class Dsp {

    private Dsp() {}

    /**
     * Potência do tom {@code freq} no trecho {@code samples[offset..offset+length)},
     * com remoção de DC e janela de Hann. Normalizada pelo quadrado do tamanho
     * da janela, então valores são comparáveis entre trechos de mesmo tamanho.
     */
    static double goertzelPower(double[] samples, int offset, int length, double freq,
                                int sampleRate) {
        if (length <= 0 || offset < 0 || offset + length > samples.length) {
            return 0.0;
        }
        double mean = 0.0;
        for (int i = 0; i < length; i++) {
            mean += samples[offset + i];
        }
        mean /= length;
        double omega = 2.0 * Math.PI * freq / sampleRate;
        double coeff = 2.0 * Math.cos(omega);
        double sPrev = 0.0;
        double sPrev2 = 0.0;
        for (int i = 0; i < length; i++) {
            double window = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (length - 1));
            double s = (samples[offset + i] - mean) * window + coeff * sPrev - sPrev2;
            sPrev2 = sPrev;
            sPrev = s;
        }
        double power = sPrev * sPrev + sPrev2 * sPrev2 - coeff * sPrev * sPrev2;
        return Math.max(0.0, power) / ((double) length * length);
    }

    static double rms(double[] samples, int offset, int length) {
        if (length <= 0) {
            return 0.0;
        }
        double sum = 0.0;
        for (int i = 0; i < length; i++) {
            double v = samples[offset + i];
            sum += v * v;
        }
        return Math.sqrt(sum / length);
    }

    static double toDbfs(double amplitude) {
        if (amplitude <= 0.0) {
            return -120.0;
        }
        return 20.0 * Math.log10(amplitude);
    }

    /**
     * Magnitudes da FFT (janela de Hann) de um trecho; {@code size} precisa ser
     * potência de 2. Retorna {@code size/2} magnitudes normalizadas (seno de
     * amplitude 1 na frequência exata do bin ≈ 0,5).
     */
    static double[] fftMagnitudes(double[] samples, int offset, int size) {
        if (Integer.bitCount(size) != 1 || size < 16) {
            throw new IllegalArgumentException("Tamanho da FFT deve ser potência de 2 >= 16");
        }
        double[] re = new double[size];
        double[] im = new double[size];
        double mean = 0.0;
        int available = Math.min(size, Math.max(0, samples.length - offset));
        for (int i = 0; i < available; i++) {
            mean += samples[offset + i];
        }
        if (available > 0) {
            mean /= available;
        }
        for (int i = 0; i < available; i++) {
            double window = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (size - 1));
            re[i] = (samples[offset + i] - mean) * window;
        }
        // bit-reversal
        for (int i = 1, j = 0; i < size; i++) {
            int bit = size >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= size; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            double wRe = Math.cos(ang);
            double wIm = Math.sin(ang);
            for (int i = 0; i < size; i += len) {
                double curRe = 1.0;
                double curIm = 0.0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k;
                    int b = i + k + len / 2;
                    double bRe = re[b] * curRe - im[b] * curIm;
                    double bIm = re[b] * curIm + im[b] * curRe;
                    re[b] = re[a] - bRe;
                    im[b] = im[a] - bIm;
                    re[a] += bRe;
                    im[a] += bIm;
                    double nextRe = curRe * wRe - curIm * wIm;
                    curIm = curRe * wIm + curIm * wRe;
                    curRe = nextRe;
                }
            }
        }
        double[] magnitudes = new double[size / 2];
        for (int i = 0; i < magnitudes.length; i++) {
            magnitudes[i] = Math.hypot(re[i], im[i]) / size;
        }
        return magnitudes;
    }
}
