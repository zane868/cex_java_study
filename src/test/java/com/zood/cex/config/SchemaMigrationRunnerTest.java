package com.zood.cex.config;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SchemaMigrationRunnerTest {
    @Test
    void sortsNumericMigrationVersionsBeforeLexicographicNames() {
        List<String> filenames = new ArrayList<>(List.of(
                "V10__document_chain_wallet_schemes.sql",
                "V2__users_wallets_assets.sql",
                "V9a__hide_wallet_private_key_columns.sql",
                "V1__matching_order_events.sql",
                "V12__chain_tokens.sql",
                "V9__custodial_wallets_and_chain_scanner.sql"
        ));

        filenames.sort(SchemaMigrationRunner::compareMigrationFilenames);

        assertEquals(List.of(
                "V1__matching_order_events.sql",
                "V2__users_wallets_assets.sql",
                "V9__custodial_wallets_and_chain_scanner.sql",
                "V9a__hide_wallet_private_key_columns.sql",
                "V10__document_chain_wallet_schemes.sql",
                "V12__chain_tokens.sql"
        ), filenames);
    }
}
