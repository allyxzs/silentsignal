package com.silentsignal.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Leitura e escrita de WAV (RIFF) sem dependências. Escreve PCM 16-bit mono;
 * lê PCM 8/16/24/32-bit e float32, qualquer número de canais (mistura para
 * mono) e reamostra linearmente para 44,1 kHz quando necessário — assim uma
 * gravação de celular a 48 kHz também decodifica.
 */
public final class WavFile {

    private WavFile() {}

    public record WavData(double[] samples, int sampleRate) {
        public double durationSeconds() {
            return sampleRate == 0 ? 0.0 : (double) samples.length / sampleRate;
        }
    }

    public static void write(Path path, byte[] pcm16Mono) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(pcm16Mono, "pcm16Mono");
        if (pcm16Mono.length % 2 != 0) {
            throw new IllegalArgumentException("PCM 16-bit com número ímpar de bytes");
        }
        int sampleRate = AudioEncoder.SAMPLE_RATE;
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        header.putInt(36 + pcm16Mono.length);
        header.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        header.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        header.putInt(16);               // tamanho do fmt
        header.putShort((short) 1);      // PCM
        header.putShort((short) 1);      // mono
        header.putInt(sampleRate);
        header.putInt(sampleRate * 2);   // byte rate
        header.putShort((short) 2);      // block align
        header.putShort((short) 16);     // bits por amostra
        header.put("data".getBytes(StandardCharsets.US_ASCII));
        header.putInt(pcm16Mono.length);
        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + pcm16Mono.length);
        out.write(header.array());
        out.write(pcm16Mono);
        Files.write(path, out.toByteArray());
    }

    public static WavData read(Path path) throws IOException {
        return parse(Files.readAllBytes(path));
    }

    static WavData parse(byte[] bytes) throws IOException {
        if (bytes.length < 44 || !isAscii(bytes, 0, "RIFF") || !isAscii(bytes, 8, "WAVE")) {
            throw new IOException("Arquivo não é um WAV (RIFF/WAVE) válido");
        }
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int audioFormat = -1;
        int channels = -1;
        int sampleRate = -1;
        int bitsPerSample = -1;
        int dataOffset = -1;
        int dataLength = 0;
        int pos = 12;
        while (pos + 8 <= bytes.length) {
            String chunkId = new String(bytes, pos, 4, StandardCharsets.US_ASCII);
            long chunkSize = buf.getInt(pos + 4) & 0xFFFFFFFFL;
            int chunkStart = pos + 8;
            if (chunkSize > bytes.length - chunkStart) {
                chunkSize = bytes.length - chunkStart; // tolera tamanho exagerado no último chunk
            }
            if (chunkId.equals("fmt ") && chunkSize >= 16) {
                audioFormat = buf.getShort(chunkStart) & 0xFFFF;
                channels = buf.getShort(chunkStart + 2) & 0xFFFF;
                sampleRate = buf.getInt(chunkStart + 4);
                bitsPerSample = buf.getShort(chunkStart + 14) & 0xFFFF;
                if (audioFormat == 0xFFFE && chunkSize >= 40) { // WAVE_FORMAT_EXTENSIBLE
                    audioFormat = buf.getShort(chunkStart + 24) & 0xFFFF;
                }
            } else if (chunkId.equals("data")) {
                dataOffset = chunkStart;
                dataLength = (int) chunkSize;
            }
            pos = chunkStart + (int) chunkSize + (int) (chunkSize % 2);
        }
        if (audioFormat < 0 || channels < 1 || sampleRate < 1000 || dataOffset < 0) {
            throw new IOException("WAV sem fmt/data utilizável");
        }
        if (audioFormat != 1 && audioFormat != 3) {
            throw new IOException("Formato WAV não suportado (código " + audioFormat
                    + "); use PCM ou float");
        }
        int bytesPerSample = bitsPerSample / 8;
        if (bytesPerSample < 1 || bytesPerSample > 4) {
            throw new IOException("Bits por amostra não suportados: " + bitsPerSample);
        }
        int frameSize = bytesPerSample * channels;
        int frames = dataLength / frameSize;
        double[] mono = new double[frames];
        for (int f = 0; f < frames; f++) {
            double sum = 0.0;
            for (int c = 0; c < channels; c++) {
                int off = dataOffset + f * frameSize + c * bytesPerSample;
                sum += readSample(buf, off, audioFormat, bitsPerSample);
            }
            mono[f] = sum / channels;
        }
        return new WavData(mono, sampleRate);
    }

    private static double readSample(ByteBuffer buf, int off, int format, int bits) {
        if (format == 3) { // float32
            return Math.max(-1.0, Math.min(1.0, buf.getFloat(off)));
        }
        return switch (bits) {
            case 8 -> ((buf.get(off) & 0xFF) - 128) / 128.0;
            case 16 -> buf.getShort(off) / 32768.0;
            case 24 -> {
                int v = (buf.get(off) & 0xFF) | ((buf.get(off + 1) & 0xFF) << 8)
                        | (buf.get(off + 2) << 16);
                yield v / 8388608.0;
            }
            case 32 -> buf.getInt(off) / 2147483648.0;
            default -> 0.0;
        };
    }

    /** Reamostragem linear simples para a taxa do protocolo. */
    public static double[] resampleToProtocolRate(WavData wav) {
        if (wav.sampleRate() == AudioEncoder.SAMPLE_RATE) {
            return wav.samples();
        }
        double ratio = (double) AudioEncoder.SAMPLE_RATE / wav.sampleRate();
        int outLength = (int) Math.round(wav.samples().length * ratio);
        double[] out = new double[outLength];
        for (int i = 0; i < outLength; i++) {
            double src = i / ratio;
            int idx = (int) Math.floor(src);
            double frac = src - idx;
            double a = wav.samples()[Math.min(idx, wav.samples().length - 1)];
            double b = wav.samples()[Math.min(idx + 1, wav.samples().length - 1)];
            out[i] = a + (b - a) * frac;
        }
        return out;
    }

    /** Converte PCM 16-bit little-endian mono em amostras normalizadas [-1, 1). */
    public static double[] pcm16ToSamples(byte[] pcm) {
        double[] samples = new double[pcm.length / 2];
        for (int i = 0; i < samples.length; i++) {
            int v = (pcm[i * 2] & 0xFF) | (pcm[i * 2 + 1] << 8);
            samples[i] = v / 32768.0;
        }
        return samples;
    }

    private static boolean isAscii(byte[] bytes, int offset, String expected) {
        for (int i = 0; i < expected.length(); i++) {
            if (bytes[offset + i] != (byte) expected.charAt(i)) {
                return false;
            }
        }
        return true;
    }
}
