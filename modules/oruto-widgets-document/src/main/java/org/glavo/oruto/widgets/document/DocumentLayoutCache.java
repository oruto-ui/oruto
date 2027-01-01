package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scroll.VariableExtentIndex;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Incremental per-block layout cache backed by a Fenwick {@link VariableExtentIndex}
/// for O(visible + log N) scroll lookup and culling across multi-hundred-page documents.
@NotNullByDefault
final class DocumentLayoutCache {
    /// Cached shaping result paired with the layout parameters that produced it.
    private record CacheEntry(
            DocumentBlock sourceBlock,
            float availableWidth,
            @Nullable String listOrdinal,
            @Nullable DocumentBlockLayouter.ActivePreedit preedit,
            int envSignature,
            LaidOutBlock laidOut
    ) {}

    /// Shaping worker (rebound lazily to the host runtime's text layout engine).
    private final DocumentBlockLayouter layouter = new DocumentBlockLayouter();

    /// Rebinds the block layouter to the host runtime's shared text layout engine.
    void useEngine(org.glavo.oruto.text.TextLayoutEngine engine) {
        layouter.useEngine(engine);
    }
    /// Cached laid-out root blocks keyed by stable {@link DocumentNodeId}.
    private final Map<DocumentNodeId, CacheEntry> entries = new HashMap<>();
    /// Current ordered list of laid-out root blocks aligned with {@link #extentIndex}.
    private List<LaidOutBlock> rootBlocks = List.of();
    /// Fenwick prefix sum index over root block heights.
    private VariableExtentIndex extentIndex = VariableExtentIndex.EMPTY;
    /// Cumulative number of cache hits recorded (exposed for tests and profiling).
    private int lastPassCacheHits;
    /// Cumulative number of blocks shaped during the last pass.
    private int lastPassShapedCount;
    /// Last environment signature used to detect global theme/font/scale changes.
    private int lastEnvSignature;

    /// Invalidates explicitly modified block IDs so the next pass reshapes only those blocks.
    void invalidate(Set<DocumentNodeId> dirtyIds) {
        for (var id : dirtyIds) {
            entries.remove(id);
        }
    }

    /// Clears all cached entries (for example, on theme, font, or writing-mode change).
    void clear() {
        entries.clear();
        lastPassCacheHits = 0;
        lastPassShapedCount = 0;
    }

    /// Synchronizes cached root blocks and Fenwick extents against {@code document}.
    void layoutRootBlocks(
            RichDocument document,
            float availableWidth,
            Theme theme,
            Environment env,
            FieldResolver fields,
            @Nullable DocumentBlockLayouter.ActivePreedit preedit
    ) {
        int envSig = computeEnvSignature(theme, env);
        if (envSig != lastEnvSignature) {
            entries.clear();
            lastEnvSignature = envSig;
        }
        var docBlocks = document.blocks();
        var nextList = new ArrayList<LaidOutBlock>(docBlocks.size());
        var keys = new ArrayList<DocumentNodeId>(docBlocks.size());
        var ordinals = computeListOrdinals(docBlocks);
        int hits = 0;
        int shaped = 0;
        var seenIds = new java.util.HashSet<DocumentNodeId>(docBlocks.size());

        for (int i = 0; i < docBlocks.size(); i++) {
            var block = docBlocks.get(i);
            seenIds.add(block.id());
            keys.add(block.id());
            @Nullable String ordinal = ordinals[i];
            @Nullable var blockPreedit = (preedit != null && preedit.blockPath()[0] == i) ? preedit : null;
            @Nullable var cached = entries.get(block.id());
            if (cached != null
                    && cached.sourceBlock().equals(block)
                    && Math.abs(cached.availableWidth() - availableWidth) < 0.01f
                    && Objects.equals(cached.listOrdinal(), ordinal)
                    && Objects.equals(cached.preedit(), blockPreedit)
                    && cached.envSignature() == envSig
                    && cached.laidOut().blockPath()[0] == i) {
                nextList.add(cached.laidOut());
                hits++;
                continue;
            }
            var laid = layouter.layout(
                    block, new int[]{i}, availableWidth, theme, env,
                    document.revision(), ordinal, fields, blockPreedit, List.of());
            entries.put(block.id(), new CacheEntry(block, availableWidth, ordinal, blockPreedit, envSig, laid));
            nextList.add(laid);
            shaped++;
        }
        // Evict entries belonging to deleted blocks.
        entries.keySet().retainAll(seenIds);
        this.rootBlocks = List.copyOf(nextList);
        this.lastPassCacheHits = hits;
        this.lastPassShapedCount = shaped;

        var heights = new float[nextList.size()];
        for (int i = 0; i < nextList.size(); i++) {
            heights[i] = nextList.get(i).height();
        }
        this.extentIndex = VariableExtentIndex.rebuild(
                keys, k -> k, 24f,
                k -> {
                    var c = entries.get(k);
                    return c != null ? c.laidOut().height() : 24f;
                },
                null);
    }

    /// Computes sequential ordinals for contiguous ordered list items across sibling blocks.
    private static @Nullable String[] computeListOrdinals(List<DocumentBlock> blocks) {
        var result = new @Nullable String[blocks.size()];
        int[] counters = new int[9];
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i) instanceof DocumentBlock.ListItemBlock li) {
                if (li.kind() == DocumentBlock.ListKind.ORDERED) {
                    int lvl = li.indentLevel();
                    counters[lvl]++;
                    for (int deeper = lvl + 1; deeper < counters.length; deeper++) counters[deeper] = 0;
                    result[i] = DocumentBlockLayouter.formatOrdinal(counters[lvl], lvl);
                } else {
                    Arrays.fill(counters, li.indentLevel(), counters.length, 0);
                }
            } else {
                Arrays.fill(counters, 0);
            }
        }
        return result;
    }

    /// Hashes theme, font scale, locale, and writing-mode parameters affecting shaping output.
    private static int computeEnvSignature(Theme theme, Environment env) {
        return Objects.hash(
                System.identityHashCode(theme),
                theme.palette().textPrimary(),
                theme.palette().accent(),
                Float.floatToRawIntBits(env.get(Environment.TEXT_SCALE)),
                env.get(Environment.LOCALE),
                env.get(Environment.WRITING_MODE),
                env.get(Environment.TEXT_DIRECTION),
                System.identityHashCode(env.get(Environment.FONT_MANAGER)));
    }

    /// Ordered laid-out root blocks from the most recent layout pass.
    List<LaidOutBlock> rootBlocks() { return rootBlocks; }

    /// Fenwick tree index aligned with {@link #rootBlocks()}.
    VariableExtentIndex extentIndex() { return extentIndex; }

    /// Total document height across all root blocks.
    double totalHeight() { return extentIndex.totalExtent(); }

    /// Cache hits achieved during the latest layout pass.
    int lastPassCacheHits() { return lastPassCacheHits; }

    /// Blocks freshly shaped during the latest layout pass.
    int lastPassShapedCount() { return lastPassShapedCount; }

    /// Resolves a block path to its laid-out block and document-space top-left origin.
    @Nullable LocatedBlock locate(int[] path) {
        if (path.length == 0 || path[0] < 0 || path[0] >= rootBlocks.size()) return null;
        var root = rootBlocks.get(path[0]);
        float y = (float) extentIndex.top(path[0]);
        return locateIn(root, 0f, y, path);
    }

    /// Recursively descends into laid-out blockquotes and tables to locate {@code path}.
    private static @Nullable LocatedBlock locateIn(LaidOutBlock current, float x, float y, int[] target) {
        if (Arrays.equals(current.blockPath(), target)) {
            return new LocatedBlock(current, x, y);
        }
        if (current instanceof LaidOutBlock.LaidOutBlockquote q) {
            for (int i = 0; i < q.children().size(); i++) {
                var child = q.children().get(i);
                var hit = locateIn(child, x + q.indentX(), y + q.childY()[i], target);
                if (hit != null) return hit;
            }
        } else if (current instanceof LaidOutBlock.LaidOutTable t) {
            for (var cell : t.cells()) {
                for (int bi = 0; bi < cell.blocks().size(); bi++) {
                    var child = cell.blocks().get(bi);
                    var hit = locateIn(child,
                            x + cell.rect().x() + DocumentBlockLayouter.CELL_PAD_X,
                            y + cell.rect().y() + cell.blockY()[bi],
                            target);
                    if (hit != null) return hit;
                }
            }
        }
        return null;
    }

    /// Pair of a laid-out block and its absolute document-space origin.
    record LocatedBlock(LaidOutBlock block, float originX, float originY) {}
}
