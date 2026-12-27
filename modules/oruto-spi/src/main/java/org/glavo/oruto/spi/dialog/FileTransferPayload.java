package org.glavo.oruto.spi.dialog;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable byte payload transferred across a path-independent file open or save boundary.
@NotNullByDefault
@SuppressWarnings("exports")
public final class FileTransferPayload {
    /// Display or suggested file name without embedded null characters.
    private final String fileName;
    /// Media type describing the payload contents.
    private final String mimeType;
    /// Defensively copied payload bytes.
    private final byte @Unmodifiable [] bytes;

    /// Validates metadata and defensively copies `bytes`.
    public FileTransferPayload(String fileName, String mimeType, byte[] bytes) {
        this.fileName = requireText(fileName, "fileName");
        this.mimeType = requireText(mimeType, "mimeType");
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
    }

    /// Rejects null, blank, or null-byte-containing strings.
    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || value.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid " + field);
        }
        return value;
    }

    /// Returns the file name.
    public String fileName() { return fileName; }

    /// Returns the MIME media type.
    public String mimeType() { return mimeType; }

    /// Returns the payload size in bytes.
    public int byteLength() { return bytes.length; }

    /// Returns a fresh mutable copy of the payload bytes.
    public byte[] copyBytes() { return bytes.clone(); }

    /// Returns a read-only heap [MemorySegment] view over the immutable payload without copying.
    public MemorySegment asReadOnlySegment() {
        return MemorySegment.ofArray(bytes).asReadOnly();
    }

    /// Compares file name, MIME type, and payload bytes.
    @Override public boolean equals(@Nullable Object other) {
        return other instanceof FileTransferPayload payload
                && fileName.equals(payload.fileName)
                && mimeType.equals(payload.mimeType)
                && Arrays.equals(bytes, payload.bytes);
    }

    /// Computes a content-based hash code.
    @Override public int hashCode() {
        return Objects.hash(fileName, mimeType, Arrays.hashCode(bytes));
    }

    /// Summarizes the payload without printing its raw bytes.
    @Override public String toString() {
        return "FileTransferPayload[fileName=" + fileName + ", mimeType=" + mimeType
                + ", byteLength=" + bytes.length + "]";
    }
}
