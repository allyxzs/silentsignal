package com.silentsignal.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CryptoTest {

    @Test
    void roundTrip() {
        String encrypted = Crypto.encrypt("segredo com acento", "chave");
        assertEquals("segredo com acento", Crypto.decrypt(encrypted, "chave"));
    }

    @Test
    void notDeterministicAnymore() {
        // AES-ECB da 1.0.0 gerava sempre o mesmo texto cifrado.
        assertNotEquals(Crypto.encrypt("mesma mensagem", "chave"),
                Crypto.encrypt("mesma mensagem", "chave"));
    }

    @Test
    void longPasswordsDoNotCollideByTruncation() {
        // Na 1.0.0 a senha era truncada em 16 bytes: estas duas eram a mesma chave.
        String encrypted = Crypto.encrypt("x", "1234567890123456AAAA");
        assertThrows(Crypto.CryptoException.class,
                () -> Crypto.decrypt(encrypted, "1234567890123456BBBB"));
    }

    @Test
    void emptyPasswordRejected() {
        assertThrows(IllegalArgumentException.class, () -> Crypto.encrypt("x", ""));
        assertThrows(IllegalArgumentException.class, () -> Crypto.encrypt("x", "   "));
        assertThrows(IllegalArgumentException.class, () -> Crypto.encrypt("x", null));
        assertThrows(IllegalArgumentException.class, () -> new AudioEncoder(true, ""));
    }

    @Test
    void wrongPasswordAndTamperingFail() {
        byte[] encrypted = Crypto.encryptBytes("dados".getBytes(), "certa");
        assertThrows(Crypto.CryptoException.class,
                () -> Crypto.decryptBytes(encrypted, "errada"));
        byte[] tampered = encrypted.clone();
        tampered[tampered.length - 1] ^= 1;
        assertThrows(Crypto.CryptoException.class,
                () -> Crypto.decryptBytes(tampered, "certa"));
    }

    @Test
    void legacyOrGarbageRejected() {
        assertThrows(Crypto.CryptoException.class,
                () -> Crypto.decryptBytes(new byte[64], "chave"));
        assertThrows(Crypto.CryptoException.class,
                () -> Crypto.decrypt("não é base64!!", "chave"));
    }
}
