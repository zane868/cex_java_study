package com.zood.cex.asset.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

@Component
public final class Aes256PrivateKeyCipher {
    private static final int AES_256_BYTES = 32;
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final SecureRandom secureRandom = new SecureRandom();
    private final SecretKey key;
    private final String keyVersion;

    public Aes256PrivateKeyCipher(
            @Value("${app.wallet.aes-key-base64:}") String configuredKey,
            @Value("${app.wallet.key-version:dev-v1}") String keyVersion,
            @Value("${app.supabase.project-ref:youtiao-cex}") String projectRef
    ) {
        this.key = new SecretKeySpec(resolveKey(configuredKey, projectRef), "AES");
        this.keyVersion = keyVersion;
    }

    public EncryptedSecret encrypt(String privateKeyHex) {
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(privateKeyHex.getBytes(StandardCharsets.UTF_8));
            return new EncryptedSecret(
                    Base64.getEncoder().encodeToString(ciphertext),
                    Base64.getEncoder().encodeToString(iv),
                    keyVersion
            );
        } catch (Exception exception) {
            throw new IllegalStateException("failed to encrypt custodial wallet private key", exception);
        }
    }

    public String decrypt(EncryptedSecret secret) {
        try {
            byte[] iv = Base64.getDecoder().decode(secret.ivBase64());
            byte[] ciphertext = Base64.getDecoder().decode(secret.ciphertextBase64());
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to decrypt custodial wallet private key", exception);
        }
    }

    private static byte[] resolveKey(String configuredKey, String projectRef) {
        if (configuredKey != null && !configuredKey.isBlank()) {
            byte[] decoded = Base64.getDecoder().decode(configuredKey.trim());
            if (decoded.length != AES_256_BYTES) {
                throw new IllegalArgumentException("app.wallet.aes-key-base64 must decode to exactly 32 bytes");
            }
            return decoded;
        }
        try {
            // 教学项目允许零配置启动；真实部署务必通过 WALLET_AES_KEY_BASE64 提供独立 32 字节密钥。
            return MessageDigest.getInstance("SHA-256")
                    .digest(("dev-custodial-wallet-key:" + projectRef).getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException("failed to derive development wallet key", exception);
        }
    }

    public record EncryptedSecret(String ciphertextBase64, String ivBase64, String keyVersion) {
    }
}
