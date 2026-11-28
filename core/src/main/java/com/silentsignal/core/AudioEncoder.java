package com.silentsignal.core;

import javax.sound.sampled.*;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Codifica mensagens em ondas sonoras utilizando FSK (Frequency Shift Keying).
 * Cada bit é representado por uma frequência distinta.
 */
public class AudioEncoder {

    public static final int SAMPLE_RATE = 44100;
    public static final int BIT_DURATION_MS = 50;
    public static final double FREQ_0 = 1200.0;
    public static final double FREQ_1 = 2200.0;
    public static final int AMPLITUDE = 8000;

    private final boolean encryptionEnabled;
    private final String key;

    public AudioEncoder(boolean encryptionEnabled, String key) {
        this.encryptionEnabled = encryptionEnabled;
        this.key = key;
    }

    /**
     * Codifica uma mensagem de texto em bytes de áudio PCM.
     */
    public byte[] encode(String message) {
        String payload = encryptionEnabled ? Crypto.encrypt(message, key) : message;
        byte[] bits = toBits(payload.getBytes());
        // CRC32 de integridade
        long crc = Checksum.crc32(payload.getBytes());
        byte[] crcBits = toBits(ByteBuffer.allocate(4).putInt((int) crc).array());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // preamble (sincronização)
        out.write(generateTone(800, 200), 0, generateTone(800, 200).length);
        for (byte b : concat(bits, crcBits)) {
            double freq = (b == 1) ? FREQ_1 : FREQ_0;
            byte[] tone = generateTone(freq, BIT_DURATION_MS);
            out.write(tone, 0, tone.length);
        }
        return out.toByteArray();
    }

    private byte[] generateTone(double freq, int durationMs) {
        int samples = (int) (SAMPLE_RATE * durationMs / 1000.0);
        byte[] data = new byte[samples * 2]; // 16-bit
        for (int i = 0; i < samples; i++) {
            double angle = 2.0 * Math.PI * freq * i / SAMPLE_RATE;
            short value = (short) (AMPLITUDE * Math.sin(angle));
            data[i * 2] = (byte) (value & 0xFF);
            data[i * 2 + 1] = (byte) ((value >> 8) & 0xFF);
        }
        return data;
    }

    private byte[] toBits(byte[] data) {
        byte[] bits = new byte[data.length * 8];
        for (int i = 0; i < data.length; i++) {
            for (int j = 0; j < 8; j++) {
                bits[i * 8 + j] = (byte) ((data[i] >> (7 - j)) & 1);
            }
        }
        return bits;
    }

    private byte[] concat(byte[] a, byte[] b) {
        byte[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}