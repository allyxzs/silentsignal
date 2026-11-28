package com.silentsignal.core;

import java.util.zip.CRC32;

/**
 * Verificação de integridade via CRC32.
 */
public class Checksum {
    public static long crc32(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue();
    }
}