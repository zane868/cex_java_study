package com.zood.cex.asset.service;

import org.springframework.stereotype.Service;

import java.security.SecureRandom;

@Service
public final class CustodialWalletService {
    private final SecureRandom secureRandom = new SecureRandom();
    private final Aes256PrivateKeyCipher cipher;

    public CustodialWalletService(Aes256PrivateKeyCipher cipher) {
        this.cipher = cipher;
    }

    public GeneratedWallet generate(String asset, String chain, String network) {
        return switch (chain) {
            case "EVM" -> generateEvmWallet(asset, chain, network);
            case "SOLANA" -> generateSolanaWallet(asset, chain, network);
            case "TRON" -> generateTronWallet(asset, chain, network);
            default -> throw new IllegalArgumentException("unsupported custodial wallet chain: " + chain);
        };
    }

    private GeneratedWallet generateEvmWallet(String asset, String chain, String network) {
        EvmKeyUtils.EvmKeyPair keyPair = EvmKeyUtils.generate(secureRandom);
        Aes256PrivateKeyCipher.EncryptedSecret encrypted = cipher.encrypt(keyPair.privateKeyHex());
        return new GeneratedWallet(
                asset,
                chain,
                network,
                keyPair.address(),
                encrypted.ciphertextBase64(),
                encrypted.ivBase64(),
                encrypted.keyVersion(),
                "EVM_SECP256K1_CUSTODIAL"
        );
    }

    private GeneratedWallet generateSolanaWallet(String asset, String chain, String network) {
        SolanaKeyUtils.SolanaKeyPair keyPair = SolanaKeyUtils.generate(secureRandom);
        Aes256PrivateKeyCipher.EncryptedSecret encrypted = cipher.encrypt(keyPair.privateKeyMaterial());
        return new GeneratedWallet(
                asset,
                chain,
                network,
                keyPair.address(),
                encrypted.ciphertextBase64(),
                encrypted.ivBase64(),
                encrypted.keyVersion(),
                "SOLANA_ED25519_CUSTODIAL"
        );
    }

    private GeneratedWallet generateTronWallet(String asset, String chain, String network) {
        TronKeyUtils.TronKeyPair keyPair = TronKeyUtils.generate(secureRandom);
        Aes256PrivateKeyCipher.EncryptedSecret encrypted = cipher.encrypt(keyPair.privateKeyHex());
        return new GeneratedWallet(
                asset,
                chain,
                network,
                keyPair.address(),
                encrypted.ciphertextBase64(),
                encrypted.ivBase64(),
                encrypted.keyVersion(),
                "TRON_SECP256K1_CUSTODIAL"
        );
    }

    public record GeneratedWallet(
            String asset,
            String chain,
            String network,
            String address,
            String encryptedPrivateKey,
            String encryptionIv,
            String encryptionKeyVersion,
            String walletScheme
    ) {
    }
}
