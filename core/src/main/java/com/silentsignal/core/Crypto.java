package com.silentsignal.core;

import org.bouncycastle.jce.provider.BouncyCastleProvider;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.security.Security;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Criptografia opcional AES-128 para mensagens.
 */
public class Crypto {

    static {
        Security.addProvider(new BouncyCastleProvider());
    }

    public static String encrypt(String message, String key) {
        try {
            byte[] keyBytes = padKey(key);
            SecretKeySpec spec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding", "BC");
            cipher.init(Cipher.ENCRYPT_MODE, spec);
            byte[] encrypted = cipher.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            throw new RuntimeException("Falha na criptografia", e);
        }
    }

    public static String decrypt(String encrypted, String key) {
        try {
            byte[] keyBytes = padKey(key);
            SecretKeySpec spec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding", "BC");
            cipher.init(Cipher.DECRYPT_MODE, spec);
            byte[] decoded = Base64.getDecoder().decode(encrypted);
            return new String(cipher.doFinal(decoded), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException("Falha na descriptografia", e);
        }
    }

    private static byte[] padKey(String key) {
        byte[] k = key.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[16];
        System.arraycopy(k, 0, out, 0, Math.min(k.length, 16));
        return out;
    }
}