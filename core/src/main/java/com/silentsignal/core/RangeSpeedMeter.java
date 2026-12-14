package com.silentsignal.core;

/**
 * Medição de velocidade de transmissão e estimativas do protocolo.
 * A 1.0.0 lançava NullPointerException se {@code finish()} viesse antes de
 * {@code start()} e aceitava contagens negativas.
 */
public class RangeSpeedMeter {

    private long startNanos = -1;
    private long bytesSent;

    public synchronized void start() {
        startNanos = System.nanoTime();
        bytesSent = 0;
    }

    public synchronized void count(long bytes) {
        if (startNanos < 0) {
            throw new IllegalStateException("Chame start() antes de count()");
        }
        if (bytes < 0) {
            throw new IllegalArgumentException("Bytes não pode ser negativo: " + bytes);
        }
        bytesSent += bytes;
    }

    public synchronized Report finish() {
        if (startNanos < 0) {
            throw new IllegalStateException("Chame start() antes de finish()");
        }
        double seconds = (System.nanoTime() - startNanos) / 1_000_000_000.0;
        double bps = seconds > 0 ? bytesSent / seconds : 0.0;
        startNanos = -1;
        return new Report(bytesSent, seconds, bps);
    }

    public record Report(long bytes, double seconds, double bytesPerSecond) {}

    /** Segundos estimados para transmitir {@code messageBytes} de texto UTF-8. */
    public static double estimateSeconds(int messageBytes, boolean encrypted) {
        if (messageBytes < 0) {
            throw new IllegalArgumentException("Bytes não pode ser negativo: " + messageBytes);
        }
        return AudioEncoder.estimateSecondsForPayloadBytes(
                messageBytes + (encrypted ? Crypto.OVERHEAD_BYTES : 0));
    }

    /** Taxa útil teórica em bytes/s (quadro e Hamming já descontados). */
    public static double theoreticalBytesPerSecond() {
        return AudioEncoder.payloadBytesPerSecond();
    }

    /**
     * Alcance prático esperado em ambiente silencioso, em metros. É uma
     * estimativa grosseira a partir do ruído medido — alto-falante, microfone
     * e reverberação mandam mais que qualquer fórmula.
     */
    public static double estimateRangeMeters(InterferenceTester.Report noise) {
        if (noise == null) {
            throw new IllegalArgumentException("Relatório de ruído é obrigatório");
        }
        return switch (noise.level()) {
            case SILENCIO -> 5.0;
            case BAIXO -> 3.0;
            case MODERADO -> 1.5;
            case ALTO -> 0.5;
        };
    }
}
