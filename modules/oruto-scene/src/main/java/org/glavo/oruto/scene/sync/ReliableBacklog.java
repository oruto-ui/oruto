package org.glavo.oruto.scene.sync;

import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.ReliableRecordKind;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered control records for one delivery. Overflow uses a private, delete-on-close
/// scratch file so the producer can keep publishing without losing acknowledgments.
@NotNullByDefault
final class ReliableBacklog implements AutoCloseable {
    /// Records retained while the delivery fits in memory.
    private List<ReliableRecord> memory = new ArrayList<>();
    /// Estimated retained bytes, including string storage.
    private long bytes;
    /// Scratch storage is opened lazily on the first overflow.
    private @Nullable FileChannel file;
    /// Only the committed prefix may be read, even after a failed publication.
    private long end;
    /// Number of records in the committed file prefix.
    private int count;

    /// Estimates the memory charge of new records, including optional keys.
    static long estimate(List<ReliableRecord> records) {
        long total = 0;
        for (var record : records) {
            @Nullable String text = record.payload();
            total += 128L + (text == null ? 0 : 2L * text.length());
        }
        return total;
    }

    /// Returns the queued memory charge, excluding fixed file metadata.
    long bytes() {
        return bytes;
    }

    /// Stages fallible I/O before changing any frame leases. The returned action accepts
    /// the new prefix only after the caller has successfully acquired the next lease.
    Runnable stage(@Unmodifiable List<ReliableRecord> records, long cost, long budget) {
        if (end == 0 && cost <= budget - bytes) {
            return () -> {
                memory.addAll(records);
                bytes += cost;
            };
        }
        int nextCount = Math.addExact(Math.addExact(count, memory.size()), records.size());
        try {
            if (file == null) {
                var path = Files.createTempFile("oruto-session-", ".tmp");
                try {
                    file = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE,
                            StandardOpenOption.DELETE_ON_CLOSE);
                } catch (IOException failure) {
                    Files.deleteIfExists(path);
                    throw failure;
                }
            }
            file.position(end);
            var out = new DataOutputStream(new BufferedOutputStream(Channels.newOutputStream(file)));
            for (var record : memory) write(out, record);
            for (var record : records) write(out, record);
            out.flush();
            long nextEnd = file.position();
            return () -> {
                memory = List.of();
                bytes = 0;
                count = nextCount;
                end = nextEnd;
            };
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Preserves exact UTF-16 code units, including unpaired surrogates and long strings.
    private static void write(DataOutputStream out, ReliableRecord record) throws IOException {
        out.writeLong(record.sequenceNumber());
        out.writeByte(record.kind().ordinal());
        out.writeLong(record.commitVersion());
        @Nullable ResourceKey key = record.resourceKey();
        out.writeBoolean(key != null);
        if (key != null) {
            out.writeByte(key.kind().ordinal());
            out.writeLong(key.id());
        }
        @Nullable String text = record.payload();
        out.writeInt(text == null ? -1 : text.length());
        if (text != null) out.writeChars(text);
    }

    /// Materializes the immutable record list only when the receiver takes delivery.
    @Unmodifiable List<ReliableRecord> records() {
        if (file == null || end == 0) return List.copyOf(memory);
        var result = new ArrayList<ReliableRecord>(count);
        var kinds = ReliableRecordKind.values();
        var resources = ResourceKind.values();
        try {
            file.position(0);
            var in = new DataInputStream(new BufferedInputStream(Channels.newInputStream(file)));
            for (int i = 0; i < count; i++) {
                long sequence = in.readLong();
                var kind = kinds[in.readUnsignedByte()];
                long version = in.readLong();
                @Nullable ResourceKey key = in.readBoolean()
                        ? new ResourceKey(resources[in.readUnsignedByte()], in.readLong()) : null;
                int length = in.readInt();
                @Nullable String payload = null;
                if (length >= 0) {
                    var chars = new char[length];
                    for (int j = 0; j < length; j++) chars[j] = in.readChar();
                    payload = new String(chars);
                }
                result.add(new ReliableRecord(sequence, kind, version, key, payload));
            }
            return List.copyOf(result);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Drops the temporary storage when this delivery leaves the channel.
    @Override
    public void close() {
        try {
            if (file != null) file.close();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
