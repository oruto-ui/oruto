package org.glavo.oruto.widgets.document;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable address pointing to a UTF-16 inline offset inside a leaf block of a {@link RichDocument}.
@NotNullByDefault
public final class DocumentPosition {
    /// Tree path to the owning leaf block (defensively cloned on construction and access).
    private final int @Unmodifiable [] blockPath;
    /// UTF-16 code-unit offset inside the leaf block's flattened text (`0..length`).
    private final int inlineOffset;

    /// Creates a position copying {@code blockPath} defensively.
    public DocumentPosition(int @Unmodifiable [] blockPath, int inlineOffset) {
        if (blockPath.length == 0) {
            throw new IllegalArgumentException("blockPath must not be empty");
        }
        if (inlineOffset < 0) {
            throw new IllegalArgumentException("inlineOffset must be non-negative: " + inlineOffset);
        }
        this.blockPath = blockPath.clone();
        this.inlineOffset = inlineOffset;
    }

    /// Convenience factory addressing top-level block {@code blockIndex}.
    public static DocumentPosition topLevel(int blockIndex, int inlineOffset) {
        return new DocumentPosition(new int[]{blockIndex}, inlineOffset);
    }

    /// Returns a defensive copy of the owning block path.
    public int @Unmodifiable [] blockPath() {
        return blockPath.clone();
    }

    /// Returns the UTF-16 inline offset inside the owning block.
    public int inlineOffset() {
        return inlineOffset;
    }

    /// Returns the top-level block index.
    public int rootIndex() {
        return blockPath[0];
    }

    /// Returns {@code true} when this position targets the same block path as {@code other}.
    public boolean sameBlock(DocumentPosition other) {
        return Arrays.equals(blockPath, other.blockPath);
    }

    @Override public boolean equals(@Nullable Object obj) {
        return this == obj || obj instanceof DocumentPosition other
                && inlineOffset == other.inlineOffset
                && Arrays.equals(blockPath, other.blockPath);
    }

    @Override public int hashCode() {
        return 31 * Arrays.hashCode(blockPath) + inlineOffset;
    }

    @Override public String toString() {
        return Arrays.toString(blockPath) + ":" + inlineOffset;
    }
}
