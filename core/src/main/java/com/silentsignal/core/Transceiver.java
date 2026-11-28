package com.silentsignal.core;

import javax.sound.sampled.*;

/**
 * Transceptor de sinais acústicos: coordena codificação, transmissão,
 * recepção e decodificação entre dispositivos.
 */
public class Transceiver {

    private final AudioEncoder encoder;
    private final AudioDecoder decoder;
    private SourceDataLine line;

    public Transceiver(boolean encryptionEnabled, String key) {
        this.encoder = new AudioEncoder(encryptionEnabled, key);
        this.decoder = new AudioDecoder();
    }

    public void transmit(String message, int durationMs) throws LineUnavailableException {
        byte[] audio = encoder.encode(message);
        AudioFormat format = new AudioFormat(AudioEncoder.SAMPLE_RATE, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        line = (SourceDataLine) AudioSystem.getLine(info);
        line.open(format);
        line.start();
        int offset = 0;
        while (offset < audio.length) {
            int n = Math.min(1024, audio.length - offset);
            line.write(audio, offset, n);
            offset += n;
        }
        line.drain();
        line.stop();
        line.close();
    }

    public void setDecoderListener(AudioDecoder.Listener listener) {
        decoder.setListener(listener);
    }

    public void startListening() {
        decoder.start();
    }

    public void stopListening() {
        decoder.stop();
    }
}