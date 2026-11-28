package com.silentsignal.core;

import java.time.Duration;
import java.time.Instant;

/**
 * Medição de alcance e velocidade de transmissão.
 */
public class RangeSpeedMeter {

    private Instant start;
    private long bytesSent;

    public void start() {
        start = Instant.now();
        bytesSent = 0;
    }

    public void count(long bytes) {
        bytesSent += bytes;
    }

    public Report finish() {
        Duration d = Duration.between(start, Instant.now());
        double seconds = d.toMillis() / 1000.0;
        double bps = seconds > 0 ? bytesSent / seconds : 0;
        return new Report(bytesSent, seconds, bps);
    }

    public record Report(long bytes, double seconds, double bytesPerSecond) {}
}