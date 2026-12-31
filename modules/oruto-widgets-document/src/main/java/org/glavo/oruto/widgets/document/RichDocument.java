package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.widgets.document.codec.DocumentHTMLCodec;
import org.glavo.oruto.widgets.document.codec.DocumentMarkdownCodec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable root AST of a structured rich-text document.
///
/// Guarantees that {@link #blocks()} is never empty and provides tree addressing, in-order leaf traversal,
/// total position comparison, and plain-text extraction.
@NotNullByDefault
public record RichDocument(long revision, @Nullable String title, @Unmodifiable List<DocumentBlock> blocks) {
    /// Ensures at least one block is always present.
    public RichDocument {
        if (blocks.isEmpty()) {
            blocks = List.of(DocumentBlock.ParagraphBlock.empty());
        } else {
            blocks = List.copyOf(blocks);
        }
    }

    /// Creates a new document containing a single empty paragraph.
    public static RichDocument empty() {
        return new RichDocument(0L, null, List.of(DocumentBlock.ParagraphBlock.empty()));
    }

    /// Creates a document from the supplied blocks (falls back to one empty paragraph if empty).
    public static RichDocument of(DocumentBlock... blocks) {
        return new RichDocument(0L, null, List.of(blocks));
    }

    /// Creates a document splitting {@code text} on line breaks into paragraphs.
    public static RichDocument ofPlainText(String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) return empty();
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        var list = new ArrayList<DocumentBlock>(lines.length);
        for (String line : lines) {
            list.add(DocumentBlock.ParagraphBlock.ofText(line));
        }
        return new RichDocument(0L, null, list);
    }

    /// Decodes an HTML fragment into a {@link RichDocument} using {@link DocumentHTMLCodec}.
    public static RichDocument fromHTML(String html) {
        return DocumentHTMLCodec.decode(html);
    }

    /// Decodes a CommonMark/GFM subset string into a {@link RichDocument} using {@link DocumentMarkdownCodec}.
    public static RichDocument fromMarkdown(String markdown) {
        return DocumentMarkdownCodec.decode(markdown);
    }

    /// Returns a copy with incremented {@link #revision()} and {@code nextBlocks}.
    public RichDocument withBlocks(List<? extends DocumentBlock> nextBlocks) {
        return new RichDocument(revision + 1L, title, List.copyOf(nextBlocks));
    }

    /// Returns a copy with incremented {@link #revision()} and {@code nextTitle}.
    public RichDocument withTitle(@Nullable String nextTitle) {
        return new RichDocument(revision + 1L, nextTitle, blocks);
    }

    /// Resolves the block located at {@code blockPath}.
    ///
    /// Path encoding:
    /// - Top-level block: `[blockIndex]`
    /// - Child inside {@link DocumentBlock.BlockquoteBlock}: `[quotePath..., childIndex]`
    /// - Child inside {@link DocumentBlock.TableBlock}: `[tablePath..., rowIndex, cellIndex, blockIndex]`
    public DocumentBlock blockAt(int @Unmodifiable [] blockPath) {
        if (blockPath.length == 0) {
            throw new IllegalArgumentException("Empty blockPath");
        }
        DocumentBlock current = blocks.get(blockPath[0]);
        int i = 1;
        while (i < blockPath.length) {
            if (current instanceof DocumentBlock.BlockquoteBlock quote) {
                current = quote.children().get(blockPath[i]);
                i++;
            } else if (current instanceof DocumentBlock.TableBlock table) {
                if (i + 2 >= blockPath.length) {
                    throw new IllegalArgumentException("Incomplete table blockPath: " + Arrays.toString(blockPath));
                }
                var cell = table.rows().get(blockPath[i]).cells().get(blockPath[i + 1]);
                current = cell.blocks().get(blockPath[i + 2]);
                i += 3;
            } else {
                throw new IllegalArgumentException("Path descends into leaf block: " + Arrays.toString(blockPath));
            }
        }
        return current;
    }

    /// Returns the inline offset length of the block at {@code blockPath}.
    public int blockInlineLength(int @Unmodifiable [] blockPath) {
        return switch (blockAt(blockPath)) {
            case DocumentBlock.TextContainerBlock tc -> InlineNode.totalLength(tc.inlines());
            case DocumentBlock.CodeBlock code -> code.code().length();
            default -> 0;
        };
    }

    /// Returns all editable leaf block paths (text containers and code blocks) in reading order.
    public @Unmodifiable List<int[]> linearEditablePaths() {
        var result = new ArrayList<int[]>();
        collectEditablePaths(blocks, new int[0], result);
        return List.copyOf(result);
    }

    /// Recursively gathers editable leaf paths inside {@code list}.
    private static void collectEditablePaths(List<DocumentBlock> list, int[] prefix, List<int[]> out) {
        for (int idx = 0; idx < list.size(); idx++) {
            int[] path = append(prefix, idx);
            var block = list.get(idx);
            switch (block) {
                case DocumentBlock.TextContainerBlock _, DocumentBlock.CodeBlock _ -> out.add(path);
                case DocumentBlock.BlockquoteBlock quote -> collectEditablePaths(quote.children(), path, out);
                case DocumentBlock.TableBlock table -> {
                    for (int r = 0; r < table.rows().size(); r++) {
                        var cells = table.rows().get(r).cells();
                        for (int c = 0; c < cells.size(); c++) {
                            int[] cellPrefix = append(prefix, idx, r, c);
                            collectEditablePaths(cells.get(c).blocks(), cellPrefix, out);
                        }
                    }
                }
                case DocumentBlock.HorizontalRuleBlock _,
                     DocumentBlock.PageBreakBlock _,
                     DocumentBlock.ImageBlock _ -> {}
            }
        }
    }

    /// Appends one or more indices to {@code prefix} into a fresh array.
    static int[] append(int[] prefix, int... tail) {
        int[] out = Arrays.copyOf(prefix, prefix.length + tail.length);
        System.arraycopy(tail, 0, out, prefix.length, tail.length);
        return out;
    }

    /// Total order comparator between two positions in this document tree.
    public int comparePositions(DocumentPosition a, DocumentPosition b) {
        int[] pa = a.blockPath();
        int[] pb = b.blockPath();
        int len = Math.min(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int cmp = Integer.compare(pa[i], pb[i]);
            if (cmp != 0) return cmp;
        }
        int pathCmp = Integer.compare(pa.length, pb.length);
        if (pathCmp != 0) return pathCmp;
        return Integer.compare(a.inlineOffset(), b.inlineOffset());
    }

    /// Clamps {@code position} to a valid editable leaf path and valid inline offset.
    public DocumentPosition clampPosition(DocumentPosition position) {
        var paths = linearEditablePaths();
        if (paths.isEmpty()) {
            return new DocumentPosition(new int[]{0}, 0);
        }
        int[] target = position.blockPath();
        if (isValidEditablePath(target)) {
            int max = blockInlineLength(target);
            return new DocumentPosition(target, Math.clamp(position.inlineOffset(), 0, max));
        }
        int[] fallback = paths.getFirst();
        for (int[] p : paths) {
            if (comparePathArrays(p, target) <= 0) {
                fallback = p;
            } else {
                break;
            }
        }
        return new DocumentPosition(fallback, Math.clamp(position.inlineOffset(), 0, blockInlineLength(fallback)));
    }

    /// Checks whether {@code path} addresses an existing editable leaf block in this document.
    public boolean isValidEditablePath(int[] path) {
        if (path.length == 0) return false;
        try {
            var block = blockAt(path);
            return block instanceof DocumentBlock.TextContainerBlock || block instanceof DocumentBlock.CodeBlock;
        } catch (IndexOutOfBoundsException | IllegalArgumentException _) {
            return false;
        }
    }

    /// Compares two path arrays lexicographically.
    static int comparePathArrays(int[] a, int[] b) {
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int cmp = Integer.compare(a[i], b[i]);
            if (cmp != 0) return cmp;
        }
        return Integer.compare(a.length, b.length);
    }

    /// Exports the entire document as plain text separated by newlines.
    public String toPlainText() {
        var sb = new StringBuilder();
        var paths = linearEditablePaths();
        for (int i = 0; i < paths.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(blockPlainText(blockAt(paths.get(i))));
        }
        return sb.toString();
    }

    /// Extracts plain text covered by {@code selection} across one or more leaf blocks.
    public String extractPlainText(DocumentSelection selection) {
        if (selection.isCollapsed()) return "";
        var start = clampPosition(selection.start(this));
        var end = clampPosition(selection.end(this));
        var paths = linearEditablePaths();
        var sb = new StringBuilder();
        boolean started = false;
        for (int[] path : paths) {
            int cmpStart = comparePathArrays(path, start.blockPath());
            int cmpEnd = comparePathArrays(path, end.blockPath());
            if (cmpStart < 0) continue;
            if (cmpEnd > 0) break;
            if (started) sb.append('\n');
            started = true;
            String text = blockPlainText(blockAt(path));
            int lo = cmpStart == 0 ? Math.clamp(start.inlineOffset(), 0, text.length()) : 0;
            int hi = cmpEnd == 0 ? Math.clamp(end.inlineOffset(), lo, text.length()) : text.length();
            sb.append(text, lo, hi);
        }
        return sb.toString();
    }

    /// Returns flattened plain text of a single editable leaf block.
    static String blockPlainText(DocumentBlock block) {
        return switch (block) {
            case DocumentBlock.TextContainerBlock tc -> InlineNode.plainText(tc.inlines());
            case DocumentBlock.CodeBlock code -> code.code();
            default -> "";
        };
    }

    /// Returns the active {@link TextMarkStyle} at {@code position} in this document.
    public TextMarkStyle markAt(DocumentPosition position) {
        var clamped = clampPosition(position);
        var block = blockAt(clamped.blockPath());
        if (block instanceof DocumentBlock.TextContainerBlock tc) {
            return InlineNode.markAt(tc.inlines(), clamped.inlineOffset());
        }
        return TextMarkStyle.DEFAULT;
    }

    /// Finds the index of {@code blockPath} inside {@link #linearEditablePaths()}, or {@code -1} if absent.
    public int editablePathIndex(int[] blockPath) {
        var paths = linearEditablePaths();
        for (int i = 0; i < paths.size(); i++) {
            if (Arrays.equals(paths.get(i), blockPath)) return i;
        }
        return -1;
    }
}
