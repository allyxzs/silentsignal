package com.silentsignal.core;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.zip.CRC32;

/**
 * Verificação de integridade: CRC32 (quadro do protocolo) e SHA-256 (impressão digital).
 */
public final class Checksum {

    private Checksum() {}

    public static long crc32(byte[] data) {
        Objects.requireNonNull(data, "data");
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue();
    }

    public static long crc32(byte[] data, int offset, int length) {
        Objects.requireNonNull(data, "data");
        CRC32 crc = new CRC32();
        crc.update(data, offset, length);
        return crc.getValue();
    }

    public static boolean verifyCrc32(byte[] data, long expected) {
        return crc32(data) == expected;
    }

    public static String sha256Hex(byte[] data) {
        Objects.requireNonNull(data, "data");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível nesta JVM", e);
        }
    }
}
