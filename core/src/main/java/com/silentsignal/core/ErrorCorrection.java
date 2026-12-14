package com.silentsignal.core;

import java.util.Objects;

/**
 * Correção de erros do protocolo: Hamming(7,4) por nibble — corrige qualquer
 * bit invertido isolado em cada grupo de 7 e conta quantos corrigiu. Erros
 * maiores são detectados pelo CRC32 do quadro.
 *
 * <p>Os métodos de paridade da 1.0.0 continuam disponíveis (agora validando a
 * entrada), mas o protocolo 2.0.0 usa Hamming.
 */
public final class ErrorCorrection {

    private ErrorCorrection() {}

    public record HammingResult(byte[] data, int correctedErrors) {}

    public static class CorruptionException extends Exception {
        public CorruptionException(String msg) { super(msg); }
    }

    // ---------------------------------------------------------------- Hamming

    /** Codifica bytes em bits (0/1): 14 bits por byte (2 nibbles × 7). */
    public static byte[] hammingEncode(byte[] data) {
        Objects.requireNonNull(data, "data");
        byte[] bits = new byte[data.length * 14];
        for (int i = 0; i < data.length; i++) {
            encodeNibble((data[i] >> 4) & 0xF, bits, i * 14);
            encodeNibble(data[i] & 0xF, bits, i * 14 + 7);
        }
        return bits;
    }

    private static void encodeNibble(int nibble, byte[] out, int offset) {
        int d1 = (nibble >> 3) & 1, d2 = (nibble >> 2) & 1;
        int d3 = (nibble >> 1) & 1, d4 = nibble & 1;
        out[offset]     = (byte) (d1 ^ d2 ^ d4); // p1
        out[offset + 1] = (byte) (d1 ^ d3 ^ d4); // p2
        out[offset + 2] = (byte) d1;
        out[offset + 3] = (byte) (d2 ^ d3 ^ d4); // p3
        out[offset + 4] = (byte) d2;
        out[offset + 5] = (byte) d3;
        out[offset + 6] = (byte) d4;
    }

    /** Decodifica bits Hamming(7,4) corrigindo 1 bit por grupo de 7. */
    public static HammingResult hammingDecode(byte[] bits) throws CorruptionException {
        Objects.requireNonNull(bits, "bits");
        if (bits.length % 14 != 0) {
            throw new CorruptionException(
                    "Quantidade de bits Hamming inválida: " + bits.length + " (esperado múltiplo de 14)");
        }
        byte[] out = new byte[bits.length / 14];
        int corrected = 0;
        for (int i = 0; i < out.length; i++) {
            int[] hi = decodeNibble(bits, i * 14);
            int[] lo = decodeNibble(bits, i * 14 + 7);
            corrected += hi[1] + lo[1];
            out[i] = (byte) ((hi[0] << 4) | lo[0]);
        }
        return new HammingResult(out, corrected);
    }

    /** Retorna {nibble, corrigiu?1:0}. */
    private static int[] decodeNibble(byte[] bits, int offset) throws CorruptionException {
        int[] c = new int[7];
        for (int i = 0; i < 7; i++) {
            int b = bits[offset + i];
            if (b != 0 && b != 1) {
                throw new CorruptionException("Bit inválido (" + b + ") na posição " + (offset + i));
            }
            c[i] = b;
        }
        int s1 = c[0] ^ c[2] ^ c[4] ^ c[6];
        int s2 = c[1] ^ c[2] ^ c[5] ^ c[6];
        int s3 = c[3] ^ c[4] ^ c[5] ^ c[6];
        int syndrome = s1 + (s2 << 1) + (s3 << 2); // posição 1..7 do bit errado, 0 = íntegro
        int corrected = 0;
        if (syndrome != 0) {
            c[syndrome - 1] ^= 1;
            corrected = 1;
        }
        int nibble = (c[2] << 3) | (c[4] << 2) | (c[5] << 1) | c[6];
        return new int[]{nibble, corrected};
    }

    // ---------------------------------------------------------------- paridade (legado)

    /** Adiciona bit de paridade par a cada byte (9 bits por byte). */
    public static byte[] addParity(byte[] data) {
        Objects.requireNonNull(data, "data");
        byte[] out = new byte[data.length * 9];
        for (int i = 0; i < data.length; i++) {
            int b = data[i] & 0xFF;
            out[i * 9] = (byte) (Integer.bitCount(b) % 2);
            for (int j = 0; j < 8; j++) {
                out[i * 9 + 1 + j] = (byte) ((b >> (7 - j)) & 1);
            }
        }
        return out;
    }

    /** Remove a paridade detectando erro de bit único. Valida tamanho e bits. */
    public static byte[] removeParity(byte[] bits) throws CorruptionException {
        Objects.requireNonNull(bits, "bits");
        if (bits.length % 9 != 0) {
            throw new CorruptionException(
                    "Quantidade de bits de paridade inválida: " + bits.length + " (esperado múltiplo de 9)");
        }
        byte[] out = new byte[bits.length / 9];
        for (int i = 0; i < out.length; i++) {
            int calc = 0;
            int val = 0;
            for (int j = 0; j < 9; j++) {
                int b = bits[i * 9 + j];
                if (b != 0 && b != 1) {
                    throw new CorruptionException("Bit inválido (" + b + ") na posição " + (i * 9 + j));
                }
                if (j > 0) {
                    calc ^= b;
                    val = (val << 1) | b;
                }
            }
            if (calc != bits[i * 9]) {
                throw new CorruptionException("Erro de paridade no byte " + i);
            }
            out[i] = (byte) val;
        }
        return out;
    }
}
