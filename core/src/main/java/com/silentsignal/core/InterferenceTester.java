package com.silentsignal.core;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import java.util.Objects;

/**
 * Mede o ruído de fundo de verdade (RMS/pico em dBFS) antes de transmitir.
 * A 1.0.0 devolvia {@code Math.random() * 100} sem tocar no microfone.
 */
public class InterferenceTester {

    public enum Level {
        SILENCIO("Silêncio — ambiente ideal"),
        BAIXO("Ruído baixo — transmissão tranquila"),
        MODERADO("Ruído moderado — aproxime os aparelhos"),
        ALTO("Ruído alto — a decodificação pode falhar");

        private final String description;

        Level(String description) {
            this.description = description;
        }

        public String description() {
            return description;
        }
    }

    public record Report(double rmsDbfs, double peakDbfs, Level level) {
        public boolean suitableForTransmission() {
            return level != Level.ALTO;
        }
    }

    public interface ResultListener {
        void onResult(Report report);
        default void onError(String error) {}
    }

    /** Analisa amostras normalizadas [-1, 1) já capturadas. */
    public static Report analyze(double[] samples) {
        Objects.requireNonNull(samples, "samples");
        if (samples.length == 0) {
            return new Report(-120.0, -120.0, Level.SILENCIO);
        }
        double rms = Dsp.rms(samples, 0, samples.length);
        double peak = 0.0;
        for (double s : samples) {
            peak = Math.max(peak, Math.abs(s));
        }
        double rmsDbfs = Dsp.toDbfs(rms);
        Level level;
        if (rmsDbfs < -60.0) {
            level = Level.SILENCIO;
        } else if (rmsDbfs < -45.0) {
            level = Level.BAIXO;
        } else if (rmsDbfs < -32.0) {
            level = Level.MODERADO;
        } else {
            level = Level.ALTO;
        }
        return new Report(rmsDbfs, Dsp.toDbfs(peak), level);
    }

    public static Report analyzePcm(byte[] pcm16Mono) {
        return analyze(WavFile.pcm16ToSamples(pcm16Mono));
    }

    /**
     * Captura o microfone padrão por {@code ms} milissegundos em uma thread e
     * entrega o relatório ao listener (ou {@code onError} se não houver mic).
     */
    public void measureMicrophone(int ms, ResultListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (ms < 100 || ms > 10_000) {
            throw new IllegalArgumentException("Duração da medição deve ficar entre 100 e 10000 ms");
        }
        Thread thread = new Thread(() -> {
            try {
                listener.onResult(measureMicrophoneBlocking(ms));
            } catch (Exception e) {
                listener.onError(e.getMessage() != null ? e.getMessage() : e.toString());
            }
        }, "silentsignal-interference");
        thread.setDaemon(true);
        thread.start();
    }

    public Report measureMicrophoneBlocking(int ms) throws LineUnavailableException {
        if (ms < 100 || ms > 10_000) {
            throw new IllegalArgumentException("Duração da medição deve ficar entre 100 e 10000 ms");
        }
        AudioFormat format = new AudioFormat(AudioEncoder.SAMPLE_RATE, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
        if (!AudioSystem.isLineSupported(info)) {
            throw new LineUnavailableException("Nenhum microfone compatível (44,1 kHz mono) encontrado");
        }
        int wantedBytes = AudioEncoder.SAMPLE_RATE * ms / 1000 * 2;
        byte[] captured = new byte[wantedBytes];
        try (TargetDataLine line = (TargetDataLine) AudioSystem.getLine(info)) {
            line.open(format);
            line.start();
            int read = 0;
            while (read < wantedBytes) {
                int n = line.read(captured, read, wantedBytes - read);
                if (n <= 0) {
                    break;
                }
                read += n;
            }
            line.stop();
            return analyzePcm(java.util.Arrays.copyOf(captured, read - (read % 2)));
        }
    }
}
