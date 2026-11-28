package com.silentsignal.core;

/**
 * Correção de erros simplificada (paridade + repetição).
 * Em produção usar Reed-Solomon (ex: zxing reed-solomon).
 */
public class ErrorCorrection {

    /**
     * Adiciona bit de paridade par a cada byte.
     */
    public static byte[] addParity(byte[] data) {
        byte[] out = new byte[data.length * 9];
        for (int i = 0; i < data.length; i++) {
            int b = data[i] & 0xFF;
            int parity = Integer.bitCount(b) % 2;
            out[i * 9] = (byte) parity;
            System.arraycopy(new byte[]{(byte) (b >> 7 & 1), (byte) (b >> 6 & 1), (byte) (b >> 5 & 1),
                    (byte) (b >> 4 & 1), (byte) (b >> 3 & 1), (byte) (b >> 2 & 1),
                    (byte) (b >> 1 & 1), (byte) (b & 1)}, 0, out, i * 9 + 1, 8);
        }
        return out;
    }

    /**
     * Remove paridade e detecta erro de bit único.
     */
    public static byte[] removeParity(byte[] bits) throws CorruptionException {
        int bytes = bits.length / 9;
        byte[] out = new byte[bytes];
        for (int i = 0; i < bytes; i++) {
            byte parity = bits[i * 9];
            byte[] byteBits = new byte[8];
            System.arraycopy(bits, i * 9 + 1, byteBits, 0, 8);
            int calcParity = 0;
            for (byte b : byteBits) calcParity ^= b;
            if (calcParity != parity) throw new CorruptionException("Erro de paridade no byte " + i);
            int val = 0;
            for (byte b : byteBits) val = (val << 1) | b;
            out[i] = (byte) val;
        }
        return out;
    }

    public static class CorruptionException extends Exception {
        public CorruptionException(String msg) { super(msg); }
    }
}