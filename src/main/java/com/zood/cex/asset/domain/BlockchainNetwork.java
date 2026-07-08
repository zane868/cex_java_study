package com.zood.cex.asset.domain;

import java.util.Locale;
import java.util.regex.Pattern;

public enum BlockchainNetwork {
    ETHEREUM_SEPOLIA("ETHEREUM", "SEPOLIA", Pattern.compile("^0x[a-fA-F0-9]{40}$")),
    SOLANA_DEVNET("SOLANA", "DEVNET", Pattern.compile("^[1-9A-HJ-NP-Za-km-z]{32,44}$")),
    TRON_NILE("TRON", "NILE", Pattern.compile("^T[1-9A-HJ-NP-Za-km-z]{33}$"));

    private final String chain;
    private final String network;
    private final Pattern addressPattern;

    BlockchainNetwork(String chain, String network, Pattern addressPattern) {
        this.chain = chain;
        this.network = network;
        this.addressPattern = addressPattern;
    }

    public String chain() {
        return chain;
    }

    public String network() {
        return network;
    }

    public String chainKey() {
        return chain + ":" + network;
    }

    public void validateAddress(String address) {
        if (address == null || !addressPattern.matcher(address).matches()) {
            throw new IllegalArgumentException("invalid " + chainKey() + " address");
        }
    }

    public static BlockchainNetwork fromChainKey(String chainKey) {
        String normalized = chainKey.toUpperCase(Locale.ROOT).replace("-", "_").replace(":", "_");
        for (BlockchainNetwork network : values()) {
            if (network.name().equals(normalized)
                    || network.chainKey().replace(":", "_").equals(normalized)
                    || network.network().equals(normalized)) {
                return network;
            }
        }
        throw new IllegalArgumentException("unsupported blockchain network: " + chainKey);
    }
}
