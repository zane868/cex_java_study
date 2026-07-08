package com.zood.cex.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public final class SchemaMigrationRunner implements ApplicationRunner {
    private static final Pattern MIGRATION_FILENAME_PATTERN = Pattern.compile("^V(\\d+)([A-Za-z]*)__.*\\.sql$");
    private final JdbcTemplate jdbcTemplate;
    private final boolean enabled;

    public SchemaMigrationRunner(JdbcTemplate jdbcTemplate, @Value("${app.schema-migration.enabled:true}") boolean enabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) {
            return;
        }
        jdbcTemplate.execute("""
                create table if not exists schema_migrations (
                    version text primary key,
                    applied_at timestamptz not null default now()
                )
                """);

        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath:db/migration/*.sql");
        Arrays.sort(resources, Comparator.comparing(Resource::getFilename, SchemaMigrationRunner::compareMigrationFilenames));
        for (Resource resource : resources) {
            String filename = resource.getFilename();
            if (filename == null || alreadyApplied(filename)) {
                continue;
            }
            String sql = resource.getContentAsString(StandardCharsets.UTF_8);
            for (String statement : splitStatements(sql)) {
                if (!statement.isBlank()) {
                    jdbcTemplate.execute(statement);
                }
            }
            jdbcTemplate.update("insert into schema_migrations(version) values (?)", filename);
        }
    }

    static int compareMigrationFilenames(String left, String right) {
        if (left == null && right == null) {
            return 0;
        }
        if (left == null) {
            return 1;
        }
        if (right == null) {
            return -1;
        }
        MigrationVersion leftVersion = migrationVersion(left);
        MigrationVersion rightVersion = migrationVersion(right);
        int majorCompare = Integer.compare(leftVersion.major(), rightVersion.major());
        if (majorCompare != 0) {
            return majorCompare;
        }
        int suffixCompare = leftVersion.suffix().compareTo(rightVersion.suffix());
        if (suffixCompare != 0) {
            return suffixCompare;
        }
        return left.compareTo(right);
    }

    private static MigrationVersion migrationVersion(String filename) {
        Matcher matcher = MIGRATION_FILENAME_PATTERN.matcher(filename);
        if (!matcher.matches()) {
            return new MigrationVersion(Integer.MAX_VALUE, filename);
        }
        return new MigrationVersion(Integer.parseInt(matcher.group(1)), matcher.group(2));
    }

    private boolean alreadyApplied(String filename) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from schema_migrations where version = ?",
                Integer.class,
                filename
        );
        return count != null && count > 0;
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inLineComment = false;
        for (int i = 0; i < sql.length(); i++) {
            char currentChar = sql.charAt(i);
            char nextChar = i + 1 < sql.length() ? sql.charAt(i + 1) : '\0';

            if (!inSingleQuote && currentChar == '-' && nextChar == '-') {
                inLineComment = true;
            }
            if (inLineComment) {
                if (currentChar == '\n') {
                    inLineComment = false;
                }
                current.append(currentChar);
                continue;
            }
            if (currentChar == '\'' && nextChar == '\'') {
                current.append(currentChar).append(nextChar);
                i++;
                continue;
            }
            if (currentChar == '\'') {
                inSingleQuote = !inSingleQuote;
            }
            if (currentChar == ';' && !inSingleQuote) {
                statements.add(current.toString().trim());
                current.setLength(0);
                continue;
            }
            current.append(currentChar);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString().trim());
        }
        return statements;
    }

    private record MigrationVersion(int major, String suffix) {
    }
}
