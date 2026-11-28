package com.silentsignal.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EncoderDecoderTest {

    @Test
    void encodeProducesBytes() {
        AudioEncoder enc = new AudioEncoder(false, "");
        byte[] audio = enc.encode("oi");
        assertTrue(audio.length > 0);
    }

    @Test
    void encryptionWorks() {
        String enc = Crypto.encrypt("segredo", "chave");
        String dec = Crypto.decrypt(enc, "chave");
        assertEquals("segredo", dec);
    }

    @Test
    void checksumIsDeterministic() {
        long c1 = Checksum.crc32("teste".getBytes());
        long c2 = Checksum.crc32("teste".getBytes());
        assertEquals(c1, c2);
    }
}