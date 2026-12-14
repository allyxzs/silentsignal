package com.silentsignal.core;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Visualização de frequências com FFT radix-2 própria (a 1.0.0 chamava de
 * "FFT" um detector de pitch do TarsosDSP e reportava amplitude sempre 0).
 */
public class SignalAnalyzer {

    public static final int FFT_SIZE = 2048;

    /** Espectro de um trecho: magnitudes por bin, frequência dominante e nível. */
    public record Spectrum(double[] magnitudesDb, double dominantFrequencyHz,
                           double rmsDbfs, int fftSize, int sampleRate) {
        public double binWidthHz() {
            return (double) sampleRate / fftSize;
        }

        /** Magnitude (dB) do bin mais próximo da frequência pedida. */
        public double magnitudeDbAt(double freqHz) {
            int bin = (int) Math.round(freqHz / binWidthHz());
            bin = Math.max(0, Math.min(magnitudesDb.length - 1, bin));
            return magnitudesDb[bin];
        }
    }

    public interface FrequencyListener {
        void onFrequency(double freq, double amplitude);
    }

    private final List<FrequencyListener> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean running;
    private TargetDataLine line;
    private Thread thread;

    public void addListener(FrequencyListener listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void removeListener(FrequencyListener listener) {
        listeners.remove(listener);
    }

    /** Analisa um trecho de amostras normalizadas a 44,1 kHz. */
    public static Spectrum analyze(double[] samples) {
        return analyze(samples, 0);
    }

    public static Spectrum analyze(double[] samples, int offset) {
        Objects.requireNonNull(samples, "samples");
        double[] magnitudes = Dsp.fftMagnitudes(samples, offset, FFT_SIZE);
        double[] db = new double[magnitudes.length];
        int dominantBin = 0;
        double dominantValue = -1;
        int minBin = Math.max(1, (int) Math.ceil(50.0 * FFT_SIZE / AudioEncoder.SAMPLE_RATE));
        for (int i = 0; i < magnitudes.length; i++) {
            // Seno de amplitude 1 no bin exato rende magnitude ~0,5 com Hann.
            db[i] = Dsp.toDbfs(magnitudes[i] * 2.0);
            if (i >= minBin && magnitudes[i] > dominantValue) {
                dominantValue = magnitudes[i];
                dominantBin = i;
            }
        }
        int available = Math.min(FFT_SIZE, Math.max(0, samples.length - offset));
        double rms = available > 0 ? Dsp.rms(samples, offset, available) : 0.0;
        double dominantHz = dominantValue > 1e-4
                ? dominantBin * (double) AudioEncoder.SAMPLE_RATE / FFT_SIZE
                : 0.0;
        return new Spectrum(db, dominantHz, Dsp.toDbfs(rms), FFT_SIZE, AudioEncoder.SAMPLE_RATE);
    }

    /** Começa a analisar o microfone padrão e avisar os listeners. */
    public synchronized void start() throws LineUnavailableException {
        if (running) {
            return;
        }
        AudioFormat format = new AudioFormat(AudioEncoder.SAMPLE_RATE, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
        if (!AudioSystem.isLineSupported(info)) {
            throw new LineUnavailableException("Nenhum microfone compatível (44,1 kHz mono) encontrado");
        }
        line = (TargetDataLine) AudioSystem.getLine(info);
        line.open(format);
        line.start();
        running = true;
        thread = new Thread(this::loop, "silentsignal-analyzer");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        if (line != null) {
            line.stop();
            line.close();
            line = null;
        }
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    public boolean isRunning() {
        return running;
    }

    private void loop() {
        byte[] chunk = new byte[FFT_SIZE * 2];
        while (running && line != null) {
            int read = 0;
            while (running && read < chunk.length) {
                int n = line.read(chunk, read, chunk.length - read);
                if (n <= 0) {
                    break;
                }
                read += n;
            }
            if (read < 2) {
                continue;
            }
            double[] samples = WavFile.pcm16ToSamples(
                    java.util.Arrays.copyOf(chunk, read - (read % 2)));
            Spectrum spectrum = analyze(samples);
            double amplitude = Math.pow(10.0, spectrum.rmsDbfs() / 20.0);
            for (FrequencyListener listener : listeners) {
                listener.onFrequency(spectrum.dominantFrequencyHz(), amplitude);
            }
        }
    }
}
