package com.zood.cex.matching.infrastructure.wal;

import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.marketmaker.MarketMakerExecution;
import com.zood.cex.matching.vo.ModifyOrderRequest;
import com.zood.cex.matching.vo.OrderRequest;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.CRC32;

public final class FileMatchingWriteAheadLog implements MatchingWriteAheadLog {
    private static final String VERSION = "v1";
    private static final String NULL_PRICE = "-";

    private final Path path;
    private final RandomAccessFile file;
    private final AtomicLong walSequences;

    public FileMatchingWriteAheadLog(Path path) {
        this.path = Objects.requireNonNull(path, "path");
        try {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            this.file = new RandomAccessFile(path.toFile(), "rw");
            this.file.seek(this.file.length());
            this.walSequences = new AtomicLong(readLastSequence(path));
        } catch (IOException exception) {
            throw new IllegalStateException("failed to open matching wal " + path, exception);
        }
    }

    @Override
    public synchronized void appendSubmit(OrderRequest request) {
        Objects.requireNonNull(request, "request");
        long walSequence = walSequences.incrementAndGet();
        append(body(
                walSequence,
                MatchingWalOperation.SUBMIT.name(),
                encode(request.clientOrderId()),
                encode(request.userId()),
                encode(request.symbol()),
                request.side().name(),
                request.type().name(),
                request.timeInForce().name(),
                request.price() == null ? NULL_PRICE : request.price().toPlainString(),
                request.quantity().toPlainString()
        ));
    }

    @Override
    public synchronized void appendCancel(long orderId) {
        if (orderId <= 0) {
            throw new IllegalArgumentException("orderId must be positive");
        }
        long walSequence = walSequences.incrementAndGet();
        append(body(walSequence, MatchingWalOperation.CANCEL.name(), Long.toString(orderId)));
    }

    @Override
    public synchronized void appendModify(ModifyOrderRequest request) {
        Objects.requireNonNull(request, "request");
        long walSequence = walSequences.incrementAndGet();
        append(body(
                walSequence,
                MatchingWalOperation.MODIFY.name(),
                encode(request.userId()),
                encode(request.symbol()),
                Long.toString(request.orderId()),
                request.newPrice().toPlainString(),
                request.newQuantity().toPlainString()
        ));
    }

    @Override
    public synchronized void appendExternalRoute(MarketMakerExecution execution) {
        Objects.requireNonNull(execution, "execution");
        long walSequence = walSequences.incrementAndGet();
        append(body(
                walSequence,
                MatchingWalOperation.EXTERNAL_ROUTE.name(),
                Long.toString(execution.request().orderId()),
                encode(execution.request().userId()),
                encode(execution.request().symbol()),
                encode(execution.request().marketMakerId()),
                execution.request().price().toPlainString(),
                execution.request().quantity().toPlainString(),
                Long.toString(execution.request().quoteSeq()),
                encode(execution.request().clientRequestId())
        ));
    }

    @Override
    public synchronized void appendExternalFill(MarketMakerExecution execution) {
        Objects.requireNonNull(execution, "execution");
        long walSequence = walSequences.incrementAndGet();
        append(body(
                walSequence,
                MatchingWalOperation.EXTERNAL_FILL.name(),
                Long.toString(execution.request().orderId()),
                encode(execution.request().symbol()),
                encode(execution.response().externalOrderId()),
                encode(execution.response().marketMakerId()),
                execution.response().fillPrice().toPlainString(),
                execution.response().fillQuantity().toPlainString(),
                execution.response().fee().toPlainString()
        ));
    }

    @Override
    public synchronized void appendExternalReject(MarketMakerExecution execution) {
        Objects.requireNonNull(execution, "execution");
        long walSequence = walSequences.incrementAndGet();
        append(body(
                walSequence,
                MatchingWalOperation.EXTERNAL_REJECT.name(),
                Long.toString(execution.request().orderId()),
                encode(execution.request().symbol()),
                encode(execution.request().marketMakerId()),
                encode(execution.request().clientRequestId()),
                encode(nullToEmpty(execution.response().rejectCode())),
                encode(nullToEmpty(execution.response().rejectReason()))
        ));
    }

    @Override
    public synchronized void appendExternalTimeout(MarketMakerExecution execution) {
        Objects.requireNonNull(execution, "execution");
        long walSequence = walSequences.incrementAndGet();
        append(body(
                walSequence,
                MatchingWalOperation.EXTERNAL_TIMEOUT.name(),
                Long.toString(execution.request().orderId()),
                encode(execution.request().symbol()),
                encode(execution.request().marketMakerId()),
                encode(execution.request().clientRequestId()),
                Long.toString(execution.response().latencyMs())
        ));
    }

    @Override
    public synchronized List<MatchingWalRecord> readAll() {
        try {
            return readRecords(path);
        } catch (IOException exception) {
            throw new IllegalStateException("failed to read matching wal " + path, exception);
        }
    }

    @Override
    public synchronized void close() {
        try {
            file.close();
        } catch (IOException exception) {
            throw new IllegalStateException("failed to close matching wal " + path, exception);
        }
    }

    private void append(String body) {
        try {
            String line = body + "\t" + checksum(body) + "\n";
            file.write(line.getBytes(StandardCharsets.UTF_8));
            file.getFD().sync();
        } catch (IOException exception) {
            throw new IllegalStateException("failed to append matching wal " + path, exception);
        }
    }

    private static long readLastSequence(Path path) throws IOException {
        List<MatchingWalRecord> records = readRecords(path);
        if (records.isEmpty()) {
            return 0;
        }
        return records.getLast().walSequence();
    }

    private static List<MatchingWalRecord> readRecords(Path path) throws IOException {
        if (!Files.exists(path) || Files.size(path) == 0) {
            return List.of();
        }

        String content = Files.readString(path, StandardCharsets.UTF_8);
        String[] lines = content.split("\n", -1);
        int readableLines = content.endsWith("\n") ? lines.length - 1 : lines.length - 1;
        List<MatchingWalRecord> records = new ArrayList<>();

        for (int index = 0; index < readableLines; index++) {
            String line = stripCarriageReturn(lines[index]);
            if (!line.isBlank()) {
                records.add(parseLine(line, index + 1));
            }
        }
        return List.copyOf(records);
    }

    private static MatchingWalRecord parseLine(String line, int lineNumber) {
        int checksumSeparator = line.lastIndexOf('\t');
        if (checksumSeparator < 0) {
            throw malformed(lineNumber, "missing checksum");
        }

        String body = line.substring(0, checksumSeparator);
        String expectedChecksum = line.substring(checksumSeparator + 1);
        if (!checksum(body).equals(expectedChecksum)) {
            throw malformed(lineNumber, "checksum mismatch");
        }

        String[] parts = body.split("\t", -1);
        if (parts.length < 3 || !VERSION.equals(parts[0])) {
            throw malformed(lineNumber, "unsupported wal record");
        }

        long walSequence = Long.parseLong(parts[1]);
        MatchingWalOperation operation = MatchingWalOperation.valueOf(parts[2]);
        return switch (operation) {
            case SUBMIT -> parseSubmit(walSequence, parts, lineNumber);
            case CANCEL -> parseCancel(walSequence, parts, lineNumber);
            case MODIFY -> parseModify(walSequence, parts, lineNumber);
            case EXTERNAL_ROUTE -> MatchingWalRecord.external(walSequence, operation);
            case EXTERNAL_FILL -> MatchingWalRecord.external(walSequence, operation);
            case EXTERNAL_REJECT -> MatchingWalRecord.external(walSequence, operation);
            case EXTERNAL_TIMEOUT -> MatchingWalRecord.external(walSequence, operation);
        };
    }

    private static MatchingWalRecord parseSubmit(long walSequence, String[] parts, int lineNumber) {
        if (parts.length != 10 && parts.length != 11) {
            throw malformed(lineNumber, "submit record must have 10 or 11 columns");
        }
        OrderTimeInForce timeInForce = parts.length == 11 ? OrderTimeInForce.valueOf(parts[8]) : null;
        int priceIndex = parts.length == 11 ? 9 : 8;
        int quantityIndex = parts.length == 11 ? 10 : 9;
        BigDecimal price = NULL_PRICE.equals(parts[priceIndex]) ? null : new BigDecimal(parts[priceIndex]);
        OrderRequest request = new OrderRequest(
                decode(parts[3]),
                decode(parts[4]),
                decode(parts[5]),
                Side.valueOf(parts[6]),
                OrderType.valueOf(parts[7]),
                timeInForce,
                price,
                new BigDecimal(parts[quantityIndex]),
                null
        );
        return MatchingWalRecord.submit(walSequence, request);
    }

    private static MatchingWalRecord parseCancel(long walSequence, String[] parts, int lineNumber) {
        if (parts.length != 4) {
            throw malformed(lineNumber, "cancel record must have 4 columns");
        }
        return MatchingWalRecord.cancel(walSequence, Long.parseLong(parts[3]));
    }

    private static MatchingWalRecord parseModify(long walSequence, String[] parts, int lineNumber) {
        if (parts.length != 8) {
            throw malformed(lineNumber, "modify record must have 8 columns");
        }
        ModifyOrderRequest request = new ModifyOrderRequest(
                decode(parts[3]),
                decode(parts[4]),
                Long.parseLong(parts[5]),
                new BigDecimal(parts[6]),
                new BigDecimal(parts[7])
        );
        return MatchingWalRecord.modify(walSequence, request);
    }

    private static String body(long walSequence, String operation, String... fields) {
        StringBuilder builder = new StringBuilder(VERSION)
                .append('\t')
                .append(walSequence)
                .append('\t')
                .append(operation);
        for (String field : fields) {
            builder.append('\t').append(field);
        }
        return builder.toString();
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String checksum(String value) {
        CRC32 crc32 = new CRC32();
        crc32.update(value.getBytes(StandardCharsets.UTF_8));
        return Long.toUnsignedString(crc32.getValue(), 16);
    }

    private static String stripCarriageReturn(String value) {
        return value.endsWith("\r") ? value.substring(0, value.length() - 1) : value;
    }

    private static IllegalStateException malformed(int lineNumber, String reason) {
        return new IllegalStateException("malformed matching wal at line " + lineNumber + ": " + reason);
    }
}
