package com.silentsignal.core;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * Criptografia opcional das mensagens: AES-256-GCM com chave derivada da senha
 * via PBKDF2-HMAC-SHA256 (sal aleatório por mensagem, IV aleatório, tag de
 * autenticação). Substitui o AES-128-ECB da 1.0.0, que era determinístico,
 * sem autenticação e truncava/preenchia a senha com zeros em silêncio.
 *
 * <p>Formato dos bytes: {@code "SS2" | sal(16) | iv(12) | texto cifrado+tag(16)}.
 */
public final class Crypto {

    static final byte[] MAGIC = {'S', 'S', '2'};
    static final int SALT_BYTES = 16;
    static final int IV_BYTES = 12;
    static final int TAG_BITS = 128;
    static final int KEY_BITS = 256;
    static final int PBKDF2_ITERATIONS = 600_000;
    /** Sobrecarga fixa sobre o texto puro, em bytes. */
    public static final int OVERHEAD_BYTES = MAGIC.length + SALT_BYTES + IV_BYTES + TAG_BITS / 8;

    private static final SecureRandom RANDOM = new SecureRandom();

    private Crypto() {}

    public static class CryptoException extends RuntimeException {
        public CryptoException(String msg) { super(msg); }
        public CryptoException(String msg, Throwable cause) { super(msg, cause); }
    }

    public static byte[] encryptBytes(byte[] plain, String password) {
        Objects.requireNonNull(plain, "plain");
        requirePassword(password);
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt),
                    new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherText = cipher.doFinal(plain);
            byte[] out = new byte[MAGIC.length + SALT_BYTES + IV_BYTES + cipherText.length];
            System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
            System.arraycopy(salt, 0, out, MAGIC.length, SALT_BYTES);
            System.arraycopy(iv, 0, out, MAGIC.length + SALT_BYTES, IV_BYTES);
            System.arraycopy(cipherText, 0, out, MAGIC.length + SALT_BYTES + IV_BYTES,
                    cipherText.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Falha na criptografia", e);
        }
    }

    public static byte[] decryptBytes(byte[] encrypted, String password) {
        Objects.requireNonNull(encrypted, "encrypted");
        requirePassword(password);
        if (encrypted.length < OVERHEAD_BYTES
                || !Arrays.equals(MAGIC, Arrays.copyOf(encrypted, MAGIC.length))) {
            throw new CryptoException("Dados criptografados inválidos ou de versão antiga (pré-2.0.0)");
        }
        byte[] salt = Arrays.copyOfRange(encrypted, MAGIC.length, MAGIC.length + SALT_BYTES);
        byte[] iv = Arrays.copyOfRange(encrypted, MAGIC.length + SALT_BYTES,
                MAGIC.length + SALT_BYTES + IV_BYTES);
        byte[] cipherText = Arrays.copyOfRange(encrypted,
                MAGIC.length + SALT_BYTES + IV_BYTES, encrypted.length);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt),
                    new GCMParameterSpec(TAG_BITS, iv));
            return cipher.doFinal(cipherText);
        } catch (AEADBadTagException e) {
            throw new CryptoException("Senha incorreta ou mensagem adulterada", e);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Falha na descriptografia", e);
        }
    }

    /** Conveniência em texto: Base64 do formato binário acima. */
    public static String encrypt(String message, String password) {
        Objects.requireNonNull(message, "message");
        return Base64.getEncoder().encodeToString(
                encryptBytes(message.getBytes(StandardCharsets.UTF_8), password));
    }

    public static String decrypt(String encryptedBase64, String password) {
        Objects.requireNonNull(encryptedBase64, "encryptedBase64");
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(encryptedBase64);
        } catch (IllegalArgumentException e) {
            throw new CryptoException("Texto criptografado não é Base64 válido", e);
        }
        return new String(decryptBytes(raw, password), StandardCharsets.UTF_8);
    }

    static void requirePassword(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Senha de criptografia vazia");
        }
    }

    private static SecretKeySpec deriveKey(String password, byte[] salt)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt,
                PBKDF2_ITERATIONS, KEY_BITS);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            return new SecretKeySpec(key, "AES");
        } finally {
            spec.clearPassword();
        }
    }
}
