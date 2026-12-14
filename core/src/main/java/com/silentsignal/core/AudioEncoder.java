package com.silentsignal.core;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Codifica mensagens em áudio PCM 16-bit mono 44,1 kHz usando FSK
 * (Frequency Shift Keying) com fase contínua.
 *
 * <p>Protocolo 2.0.0:
 * <pre>
 * [preâmbulo 700 Hz, 300 ms] [sync 0xD391, 16 símbolos]
 * [quadro em Hamming(7,4): versão|flags|tamanho(2)|payload|CRC32(4)]
 * [silêncio 120 ms]
 * </pre>
 * Bit 0 = 1200 Hz, bit 1 = 2200 Hz, símbolo de 50 ms (20 baud). O payload é
 * UTF-8 ou, com criptografia, os bytes AES-256-GCM de {@link Crypto}.
 * A 1.0.0 não tinha tamanho, sync nem correção aplicada, e o decodificador
 * contava um bit por callback de pitch — os dois nunca se entenderam.
 */
public class AudioEncoder {

    public static final int SAMPLE_RATE = 44100;
    public static final int BIT_DURATION_MS = 50;
    public static final int SAMPLES_PER_SYMBOL = SAMPLE_RATE * BIT_DURATION_MS / 1000;
    public static final double FREQ_0 = 1200.0;
    public static final double FREQ_1 = 2200.0;
    public static final double FREQ_PREAMBLE = 700.0;
    public static final int PREAMBLE_MS = 300;
    public static final int TRAILING_SILENCE_MS = 120;
    public static final int AMPLITUDE = 12000;
    public static final int PROTOCOL_VERSION = 2;
    public static final int SYNC_WORD = 0xD391;
    public static final int SYNC_BITS = 16;
    /** Limite da mensagem em bytes UTF-8 (a 20 baud, 512 bytes levam ~6 min). */
    public static final int MAX_MESSAGE_BYTES = 512;

    static final int FLAG_ENCRYPTED = 0x01;
    static final int HEADER_BYTES = 4; // versão, flags, tamanho(2)
    static final int CRC_BYTES = 4;

    private final boolean encryptionEnabled;
    private final String key;

    public AudioEncoder(boolean encryptionEnabled, String key) {
        if (encryptionEnabled) {
            Crypto.requirePassword(key);
        }
        this.encryptionEnabled = encryptionEnabled;
        this.key = key;
    }

    public boolean isEncryptionEnabled() {
        return encryptionEnabled;
    }

    /** Codifica a mensagem em PCM 16-bit little-endian mono. */
    public byte[] encode(String message) {
        Objects.requireNonNull(message, "message");
        byte[] utf8 = message.getBytes(StandardCharsets.UTF_8);
        if (utf8.length == 0) {
            throw new IllegalArgumentException("Mensagem vazia");
        }
        if (utf8.length > MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException("Mensagem com " + utf8.length
                    + " bytes UTF-8; o limite é " + MAX_MESSAGE_BYTES
                    + " (a 20 baud ela já levaria minutos)");
        }
        byte[] payload = encryptionEnabled ? Crypto.encryptBytes(utf8, key) : utf8;
        byte[] frame = buildFrame(payload, encryptionEnabled);
        byte[] bits = ErrorCorrection.hammingEncode(frame);

        int preambleSamples = SAMPLE_RATE * PREAMBLE_MS / 1000;
        int toneSamples = preambleSamples + (SYNC_BITS + bits.length) * SAMPLES_PER_SYMBOL;
        int silenceSamples = SAMPLE_RATE * TRAILING_SILENCE_MS / 1000;
        byte[] pcm = new byte[(toneSamples + silenceSamples) * 2];

        double phase = 0.0;
        int pos = 0;
        // Preâmbulo
        for (int i = 0; i < preambleSamples; i++) {
            phase += 2.0 * Math.PI * FREQ_PREAMBLE / SAMPLE_RATE;
            pos = writeSample(pcm, pos, phase, envelope(i, toneSamples));
        }
        // Sync + quadro, fase contínua entre símbolos (sem cliques)
        for (int s = 0; s < SYNC_BITS + bits.length; s++) {
            int bit = s < SYNC_BITS
                    ? (SYNC_WORD >> (SYNC_BITS - 1 - s)) & 1
                    : bits[s - SYNC_BITS];
            double freq = bit == 1 ? FREQ_1 : FREQ_0;
            for (int i = 0; i < SAMPLES_PER_SYMBOL; i++) {
                phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
                int index = preambleSamples + s * SAMPLES_PER_SYMBOL + i;
                pos = writeSample(pcm, pos, phase, envelope(index, toneSamples));
            }
        }
        // Silêncio final já é zero no array.
        return pcm;
    }

    static byte[] buildFrame(byte[] payload, boolean encrypted) {
        ByteBuffer frame = ByteBuffer.allocate(HEADER_BYTES + payload.length + CRC_BYTES);
        frame.put((byte) PROTOCOL_VERSION);
        frame.put((byte) (encrypted ? FLAG_ENCRYPTED : 0));
        frame.putShort((short) payload.length);
        frame.put(payload);
        long crc = Checksum.crc32(frame.array(), 0, HEADER_BYTES + payload.length);
        frame.putInt((int) crc);
        return frame.array();
    }

    /** Duração estimada da transmissão, em segundos, para o texto dado. */
    public double estimateSeconds(String message) {
        Objects.requireNonNull(message, "message");
        int utf8 = message.getBytes(StandardCharsets.UTF_8).length;
        return estimateSecondsForPayloadBytes(
                utf8 + (encryptionEnabled ? Crypto.OVERHEAD_BYTES : 0));
    }

    public static double estimateSecondsForPayloadBytes(int payloadBytes) {
        int frameBytes = HEADER_BYTES + payloadBytes + CRC_BYTES;
        int symbols = SYNC_BITS + frameBytes * 14;
        return (PREAMBLE_MS + TRAILING_SILENCE_MS) / 1000.0
                + symbols * BIT_DURATION_MS / 1000.0;
    }

    /** Taxa útil teórica do protocolo, em bytes de payload por segundo. */
    public static double payloadBytesPerSecond() {
        // 20 símbolos/s ÷ 14 símbolos por byte do quadro
        return (1000.0 / BIT_DURATION_MS) / 14.0;
    }

    private static double envelope(int index, int totalToneSamples) {
        int fade = SAMPLE_RATE * 8 / 1000; // 8 ms nas pontas
        if (index < fade) {
            return 0.5 - 0.5 * Math.cos(Math.PI * index / fade);
        }
        int fromEnd = totalToneSamples - 1 - index;
        if (fromEnd < fade) {
            return 0.5 - 0.5 * Math.cos(Math.PI * fromEnd / fade);
        }
        return 1.0;
    }

    private static int writeSample(byte[] pcm, int pos, double phase, double envelope) {
        short value = (short) Math.round(AMPLITUDE * envelope * Math.sin(phase));
        pcm[pos] = (byte) (value & 0xFF);
        pcm[pos + 1] = (byte) ((value >> 8) & 0xFF);
        return pos + 2;
    }
}
