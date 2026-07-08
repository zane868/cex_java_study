package com.zood.cex.matching.snapshot;

import com.zood.cex.matching.vo.BookLevel;
import com.zood.cex.matching.vo.OrderBookSnapshot;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class SnapshotManager {
    private static final String VERSION = "v1";

    private final Path snapshotDir;

    public SnapshotManager(Path snapshotDir) {
        this.snapshotDir = Objects.requireNonNull(snapshotDir, "snapshotDir");
        try {
            Files.createDirectories(snapshotDir);
        } catch (IOException exception) {
            throw new IllegalStateException("failed to create snapshot dir " + snapshotDir, exception);
        }
    }

    public Path save(MatchingSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        Path path = snapshotDir.resolve(snapshot.symbol() + "-" + snapshot.lastSequence() + ".snapshot");
        List<String> lines = new ArrayList<>();
        lines.add(VERSION);
        lines.add(snapshot.symbol());
        lines.add(Long.toString(snapshot.lastSequence()));
        lines.add(snapshot.createdAt().toString());
        appendLevels(lines, "BID", snapshot.orderBook().bids());
        appendLevels(lines, "ASK", snapshot.orderBook().asks());
        try {
            Files.write(path, lines, StandardCharsets.UTF_8);
            return path;
        } catch (IOException exception) {
            throw new IllegalStateException("failed to save snapshot " + path, exception);
        }
    }

    public Optional<MatchingSnapshot> loadLatest(String symbol) {
        String normalized = requireText(symbol, "symbol").toUpperCase();
        try (var paths = Files.list(snapshotDir)) {
            return paths
                    .filter(path -> path.getFileName().toString().startsWith(normalized + "-"))
                    .filter(path -> path.getFileName().toString().endsWith(".snapshot"))
                    .max((left, right) -> Long.compare(sequenceOf(left), sequenceOf(right)))
                    .map(this::load);
        } catch (IOException exception) {
            throw new IllegalStateException("failed to load latest snapshot for " + normalized, exception);
        }
    }

    private MatchingSnapshot load(Path path) {
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            if (lines.size() < 4 || !VERSION.equals(lines.get(0))) {
                throw new IllegalStateException("unsupported snapshot file " + path);
            }
            String symbol = lines.get(1);
            long lastSequence = Long.parseLong(lines.get(2));
            Instant createdAt = Instant.parse(lines.get(3));
            List<BookLevel> bids = new ArrayList<>();
            List<BookLevel> asks = new ArrayList<>();
            for (int index = 4; index < lines.size(); index++) {
                String[] parts = lines.get(index).split("\t", -1);
                if (parts.length != 3) {
                    throw new IllegalStateException("malformed snapshot level at line " + (index + 1));
                }
                BookLevel level = new BookLevel(new BigDecimal(parts[1]), new BigDecimal(parts[2]));
                if ("BID".equals(parts[0])) {
                    bids.add(level);
                } else if ("ASK".equals(parts[0])) {
                    asks.add(level);
                } else {
                    throw new IllegalStateException("unknown snapshot side at line " + (index + 1));
                }
            }
            return new MatchingSnapshot(symbol, lastSequence, new OrderBookSnapshot(symbol, List.copyOf(bids), List.copyOf(asks)), createdAt);
        } catch (IOException exception) {
            throw new IllegalStateException("failed to load snapshot " + path, exception);
        }
    }

    private static void appendLevels(List<String> lines, String side, List<BookLevel> levels) {
        for (BookLevel level : levels) {
            lines.add(side + "\t" + level.price().toPlainString() + "\t" + level.quantity().toPlainString());
        }
    }

    private static long sequenceOf(Path path) {
        String name = path.getFileName().toString();
        int dash = name.lastIndexOf('-');
        int dot = name.lastIndexOf(".snapshot");
        return Long.parseLong(name.substring(dash + 1, dot));
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
