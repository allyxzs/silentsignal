package com.silentsignal.core;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Transceptor de sinais acústicos: toca a mensagem codificada no alto-falante
 * padrão e/ou ouve o microfone padrão decodificando o que chegar.
 */
public class Transceiver implements AutoCloseable {

    public record TransmissionReport(int audioBytes, double durationSeconds,
                                     double elapsedSeconds) {}

    private final AudioEncoder encoder;
    private final AudioDecoder decoder;
    private final AtomicBoolean transmitting = new AtomicBoolean(false);

    public Transceiver(boolean encryptionEnabled, String key) {
        this.encoder = new AudioEncoder(encryptionEnabled, key);
        this.decoder = new AudioDecoder();
        if (encryptionEnabled) {
            this.decoder.setKey(key);
        }
    }

    public AudioEncoder encoder() {
        return encoder;
    }

    public AudioDecoder decoder() {
        return decoder;
    }

    /**
     * Codifica e toca a mensagem (bloqueia até o áudio acabar). A 1.0.0 tinha
     * um parâmetro {@code durationMs} ignorado e vazava a linha de áudio se
     * algo falhasse no meio.
     */
    public TransmissionReport transmit(String message) throws LineUnavailableException {
        Objects.requireNonNull(message, "message");
        byte[] audio = encoder.encode(message);
        return playPcm(audio);
    }

    public TransmissionReport playPcm(byte[] pcm16Mono) throws LineUnavailableException {
        Objects.requireNonNull(pcm16Mono, "pcm16Mono");
        if (!transmitting.compareAndSet(false, true)) {
            throw new IllegalStateException("Já existe uma transmissão em andamento");
        }
        long started = System.nanoTime();
        try {
            AudioFormat format = new AudioFormat(AudioEncoder.SAMPLE_RATE, 16, 1, true, false);
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
            if (!AudioSystem.isLineSupported(info)) {
                throw new LineUnavailableException(
                        "Nenhum alto-falante compatível (44,1 kHz mono) encontrado");
            }
            try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info)) {
                line.open(format);
                line.start();
                int offset = 0;
                while (offset < pcm16Mono.length) {
                    int n = Math.min(8192, pcm16Mono.length - offset);
                    offset += line.write(pcm16Mono, offset, n);
                }
                line.drain();
                line.stop();
            }
            double duration = pcm16Mono.length / 2.0 / AudioEncoder.SAMPLE_RATE;
            double elapsed = (System.nanoTime() - started) / 1_000_000_000.0;
            return new TransmissionReport(pcm16Mono.length, duration, elapsed);
        } finally {
            transmitting.set(false);
        }
    }

    public boolean isTransmitting() {
        return transmitting.get();
    }

    public void setDecoderListener(AudioDecoder.Listener listener) {
        decoder.setListener(listener);
    }

    public void setKey(String key) {
        decoder.setKey(key);
    }

    public void startListening() throws LineUnavailableException {
        decoder.start();
    }

    public void stopListening() {
        decoder.stop();
    }

    public boolean isListening() {
        return decoder.isRunning();
    }

    @Override
    public void close() {
        decoder.stop();
    }
}
