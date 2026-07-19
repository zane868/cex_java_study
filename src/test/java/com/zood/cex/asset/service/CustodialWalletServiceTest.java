package com.zood.cex.asset.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustodialWalletServiceTest {
    private final Aes256PrivateKeyCipher cipher = new Aes256PrivateKeyCipher("", "test-v1", "wallet-test");
    private final CustodialWalletService service = new CustodialWalletService(cipher);

    @Test
    void generatesRealEvmCustodialWallet() {
        CustodialWalletService.GeneratedWallet wallet = service.generate("ETH", "EVM", "SEPOLIA");

        String privateKeyHex = decrypt(wallet);

        assertEquals("EVM_SECP256K1_CUSTODIAL", wallet.walletScheme());
        assertTrue(wallet.address().matches("0x[0-9a-fA-F]{40}"));
        assertTrue(privateKeyHex.matches("[0-9a-f]{64}"));
    }

    @Test
    void generatesRealSolanaCustodialWallet() {
        CustodialWalletService.GeneratedWallet wallet = service.generate("SOL", "SOLANA", "DEVNET");

        String privateKeyMaterial = decrypt(wallet);

        assertEquals("SOLANA_ED25519_CUSTODIAL", wallet.walletScheme());
        assertEquals(32, Base58.decode(wallet.address()).length);
        assertNotNull(SolanaKeyUtils.decodePrivateKeyMaterial(privateKeyMaterial));
    }

    @Test
    void generatesRealTronCustodialWallet() {
        CustodialWalletService.GeneratedWallet wallet = service.generate("TRX", "TRON", "NILE");

        String privateKeyHex = decrypt(wallet);

        assertEquals("TRON_SECP256K1_CUSTODIAL", wallet.walletScheme());
        assertEquals(21, TronKeyUtils.decodeBase58Check(wallet.address()).length);
        assertTrue(privateKeyHex.matches("[0-9a-f]{64}"));
    }

    private String decrypt(CustodialWalletService.GeneratedWallet wallet) {
        return cipher.decrypt(new Aes256PrivateKeyCipher.EncryptedSecret(
                wallet.encryptedPrivateKey(),
                wallet.encryptionIv(),
                wallet.encryptionKeyVersion()
        ));
    }
}
