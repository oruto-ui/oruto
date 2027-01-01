package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.layout.BaselineKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// General-purpose 2D CSS-grade grid layout container supporting explicit and implicit tracks,
/// fractional sizing, spanning, dense/sparse auto-placement, baseline alignment, and logical
/// writing-mode / RTL mirroring.
///
/// Every direct child is measured via {@link LayoutContext#layout} strictly once per frame.
/// Track sizing queries {@link LayoutContext#intrinsic} prior to committing final cell bounds.
@NotNullByDefault
public final class GridWidget extends ContainerWidget {
    /// Explicit column track definitions.
    private @Unmodifiable List<GridTrack> columns = List.of();
    /// Explicit row track definitions.
    private @Unmodifiable List<GridTrack> rows = List.of();
    /// Track definition applied to implicit columns beyond {@link #columns}.
    private GridTrack autoColumns = GridTrack.AUTO;
    /// Track definition applied to implicit rows beyond {@link #rows}.
    private GridTrack autoRows = GridTrack.AUTO;
    /// Spacing between adjacent columns in logical units.
    private float columnGap;
    /// Spacing between adjacent rows in logical units.
    private float rowGap;
    /// Auto-placement progression and packing mode.
    private GridAutoFlow autoFlow = GridAutoFlow.ROW;
    /// Default inline-axis alignment for cells without an override.
    private GridCellAlign defaultHorizontalAlign = GridCellAlign.STRETCH;
    /// Default block-axis alignment for cells without an override.
    private GridCellAlign defaultVerticalAlign = GridCellAlign.STRETCH;

    /// Creates an empty grid container.
    public GridWidget() {}

    /// Creates an empty grid container.
    public static GridWidget create() {
        return new GridWidget();
    }

    /// Creates a grid configured with the given explicit column tracks.
    public static GridWidget of(GridTrack... columns) {
        return new GridWidget().columns(columns);
    }

    /// Creates a grid configured with the given explicit column tracks.
    public static GridWidget of(List<? extends GridTrack> columns) {
        return new GridWidget().columns(columns);
    }

    /// Sets explicit column track definitions.
    public GridWidget columns(GridTrack... tracks) {
        return columns(List.of(tracks));
    }

    /// Sets explicit column track definitions from a list snapshot.
    public GridWidget columns(List<? extends GridTrack> tracks) {
        checkMutation();
        columns = GridTrack.copyOf(tracks);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets explicit row track definitions.
    public GridWidget rows(GridTrack... tracks) {
        return rows(List.of(tracks));
    }

    /// Sets explicit row track definitions from a list snapshot.
    public GridWidget rows(List<? extends GridTrack> tracks) {
        checkMutation();
        rows = GridTrack.copyOf(tracks);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the track definition used for implicit columns.
    public GridWidget autoColumns(GridTrack track) {
        checkMutation();
        autoColumns = Objects.requireNonNull(track, "track");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the track definition used for implicit rows.
    public GridWidget autoRows(GridTrack track) {
        checkMutation();
        autoRows = Objects.requireNonNull(track, "track");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets spacing between adjacent columns in logical units.
    public GridWidget columnGap(float value) {
        checkMutation();
        columnGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets spacing between adjacent rows in logical units.
    public GridWidget rowGap(float value) {
        checkMutation();
        rowGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets both column and row gaps in logical units.
    public GridWidget gap(float value) {
        checkMutation();
        float valid = AdaptiveLayout.extent(value);
        columnGap = valid;
        rowGap = valid;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the auto-placement flow strategy.
    public GridWidget autoFlow(GridAutoFlow flow) {
        checkMutation();
        autoFlow = Objects.requireNonNull(flow, "flow");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the default inline-axis alignment applied when a cell does not override it.
    public GridWidget defaultHorizontalAlign(GridCellAlign align) {
        checkMutation();
        defaultHorizontalAlign = Objects.requireNonNull(align, "align");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the default block-axis alignment applied when a cell does not override it.
    public GridWidget defaultVerticalAlign(GridCellAlign align) {
        checkMutation();
        defaultVerticalAlign = Objects.requireNonNull(align, "align");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Appends a single child with an explicit {@link GridPlacement}.
    public GridWidget child(Widget child, GridPlacement placement) {
        checkMutation();
        Objects.requireNonNull(child, "child");
        Objects.requireNonNull(placement, "placement");
        placement.applyTo(child);
        var current = children();
        var next = new ArrayList<WidgetSource>(current.size() + 1);
        next.addAll(current);
        next.add(child);
        super.children(next);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Replaces direct children in document order.
    @Override
    public GridWidget children(WidgetSource... sources) {
        super.children(sources);
        return this;
    }

    /// Replaces direct children from a list snapshot.
    @Override
    public GridWidget children(List<? extends WidgetSource> sources) {
        super.children(sources);
        return this;
    }

    /// Resolves explicit or implicit track definition at {@code index}.
    private GridTrack trackAt(List<GridTrack> explicit, GridTrack implicit, int index) {
        return index < explicit.size() ? explicit.get(index) : implicit;
    }

    /// Builds an array of effective track definitions for {@code count} tracks.
    private GridTrack[] buildTracks(List<GridTrack> explicit, GridTrack implicit, int count) {
        var result = new GridTrack[count];
        for (int i = 0; i < count; i++) {
            result[i] = trackAt(explicit, implicit, i);
        }
        return result;
    }

    /// Initializes base and limit arrays for a set of tracks.
    private static void initTrackBounds(GridTrack[] tracks, float[] bases, float[] limits) {
        for (int i = 0; i < tracks.length; i++) {
            switch (tracks[i]) {
                case GridTrack.Fixed f -> {
                    bases[i] = f.size();
                    limits[i] = f.size();
                }
                case GridTrack.MinMax mm -> {
                    bases[i] = mm.minSize();
                    limits[i] = mm.minSize();
                }
                case GridTrack.MinMaxFr mmf -> {
                    bases[i] = mmf.minSize();
                    limits[i] = mmf.minSize();
                }
                case GridTrack.Auto _ -> {
                    bases[i] = 0f;
                    limits[i] = 0f;
                }
                case GridTrack.Fr _ -> {
                    bases[i] = 0f;
                    limits[i] = 0f;
                }
            }
        }
    }

    /// Applies a single content contribution to one track's base and limit.
    private static void growSingleTrack(
            GridTrack track,
            int index,
            float minContrib,
            float maxContrib,
            float[] bases,
            float[] limits,
            float[] flexFactors
    ) {
        switch (track) {
            case GridTrack.Fixed _ -> {}
            case GridTrack.Auto _ -> {
                bases[index] = Math.max(bases[index], minContrib);
                limits[index] = Math.max(limits[index], maxContrib);
            }
            case GridTrack.MinMax mm -> {
                bases[index] = Math.max(bases[index], Math.clamp(minContrib, mm.minSize(), mm.maxSize()));
                limits[index] = Math.max(limits[index], Math.clamp(maxContrib, mm.minSize(), mm.maxSize()));
            }
            case GridTrack.Fr fr -> flexFactors[index] = Math.max(flexFactors[index], maxContrib / fr.weight());
            case GridTrack.MinMaxFr mmf -> flexFactors[index] = Math.max(flexFactors[index], maxContrib / mmf.maxFr());
        }
    }

    /// Distributes excess spanning contribution evenly across non-fixed tracks in {@code [start, start + span)}.
    private static void distributeSpan(
            GridTrack[] tracks,
            int start,
            int span,
            float gap,
            float minNeeded,
            float maxNeeded,
            float[] bases,
            float[] limits,
            float[] flexFactors,
            boolean includeFr
    ) {
        float interiorGap = Math.max(0, span - 1) * gap;
        // Distribute base excess first.
        distributeOnePass(tracks, start, span, interiorGap, minNeeded, bases, true, includeFr);
        // Distribute limit excess for content-sized tracks.
        distributeOnePass(tracks, start, span, interiorGap, maxNeeded, limits, false, includeFr);
        if (includeFr) {
            float weightSum = 0f;
            float covered = interiorGap;
            for (int t = start; t < start + span; t++) {
                switch (tracks[t]) {
                    case GridTrack.Fr fr -> weightSum += fr.weight();
                    case GridTrack.MinMaxFr mmf -> weightSum += mmf.maxFr();
                    default -> covered += limits[t];
                }
            }
            if (weightSum > 0f && maxNeeded > covered) {
                float factor = (maxNeeded - covered) / weightSum;
                for (int t = start; t < start + span; t++) {
                    if (tracks[t] instanceof GridTrack.Fr || tracks[t] instanceof GridTrack.MinMaxFr) {
                        flexFactors[t] = Math.max(flexFactors[t], factor);
                    }
                }
            }
        }
    }

    /// Evenly distributes positive excess over eligible tracks while clamping {@link GridTrack.MinMax} limits.
    private static void distributeOnePass(
            GridTrack[] tracks,
            int start,
            int span,
            float interiorGap,
            float needed,
            float[] values,
            boolean basePass,
            boolean includeFr
    ) {
        float covered = interiorGap;
        int flexible = 0;
        for (int t = start; t < start + span; t++) {
            covered += values[t];
            if (isSpanExpandable(tracks[t], basePass, includeFr)) {
                flexible++;
            }
        }
        float excess = needed - covered;
        if (excess <= 0f || flexible == 0) {
            return;
        }
        boolean[] active = new boolean[span];
        for (int i = 0; i < span; i++) {
            active[i] = isSpanExpandable(tracks[start + i], basePass, includeFr);
        }
        float remaining = excess;
        while (remaining > 1e-4f) {
            int count = 0;
            for (boolean b : active) {
                if (b) count++;
            }
            if (count == 0) break;
            float share = remaining / count;
            boolean cappedAny = false;
            for (int i = 0; i < span; i++) {
                if (!active[i]) continue;
                int t = start + i;
                if (tracks[t] instanceof GridTrack.MinMax mm && Float.isFinite(mm.maxSize())) {
                    float room = mm.maxSize() - values[t];
                    if (room <= share) {
                        values[t] = mm.maxSize();
                        remaining -= Math.max(0f, room);
                        active[i] = false;
                        cappedAny = true;
                    }
                }
            }
            if (!cappedAny) {
                for (int i = 0; i < span; i++) {
                    if (active[i]) {
                        values[start + i] += share;
                    }
                }
                break;
            }
        }
    }

    /// Determines whether {@code track} can absorb spanning excess in the current pass.
    private static boolean isSpanExpandable(GridTrack track, boolean basePass, boolean includeFr) {
        return switch (track) {
            case GridTrack.Fixed _ -> false;
            case GridTrack.Auto _, GridTrack.MinMax _ -> true;
            case GridTrack.Fr _, GridTrack.MinMaxFr _ -> !basePass && includeFr;
        };
    }

    /// Resolves final track sizes given base sizes, content limits, optional unbounded flex factors,
    /// gap, and available container extent.
    private static float[] resolveTracks(
            GridTrack[] tracks,
            float[] bases,
            float[] limits,
            float[] flexFactors,
            float gap,
            float availableMax
    ) {
        int count = tracks.length;
        float[] sizes = new float[count];
        if (count == 0) {
            return sizes;
        }

        if (!Float.isFinite(availableMax)) {
            float maxFlex = 0f;
            for (int t = 0; t < count; t++) {
                maxFlex = Math.max(maxFlex, flexFactors[t]);
            }
            for (int t = 0; t < count; t++) {
                sizes[t] = switch (tracks[t]) {
                    case GridTrack.Fixed f -> f.size();
                    case GridTrack.Auto _ -> Math.max(bases[t], limits[t]);
                    case GridTrack.MinMax mm -> Math.clamp(Math.max(bases[t], limits[t]), mm.minSize(), mm.maxSize());
                    case GridTrack.Fr fr -> maxFlex * fr.weight();
                    case GridTrack.MinMaxFr mmf -> Math.max(mmf.minSize(), maxFlex * mmf.maxFr());
                };
            }
            return sizes;
        }

        float totalGap = Math.max(0, count - 1) * gap;
        float available = Math.max(0f, availableMax - totalGap);
        float baseSum = 0f;
        for (int t = 0; t < count; t++) {
            sizes[t] = bases[t];
            baseSum += bases[t];
        }

        // Expand content-fitted (Auto / MinMax) tracks toward their limits before allocating Fr space.
        float remaining = available - baseSum;
        if (remaining > 0f) {
            boolean[] expandable = new boolean[count];
            int expandableCount = 0;
            for (int t = 0; t < count; t++) {
                if ((tracks[t] instanceof GridTrack.Auto || tracks[t] instanceof GridTrack.MinMax)
                        && limits[t] > sizes[t]) {
                    expandable[t] = true;
                    expandableCount++;
                }
            }
            while (remaining > 1e-4f && expandableCount > 0) {
                float share = remaining / expandableCount;
                boolean filledAny = false;
                for (int t = 0; t < count; t++) {
                    if (!expandable[t]) continue;
                    float room = limits[t] - sizes[t];
                    if (room <= share) {
                        sizes[t] = limits[t];
                        remaining -= room;
                        expandable[t] = false;
                        expandableCount--;
                        filledAny = true;
                    }
                }
                if (!filledAny) {
                    for (int t = 0; t < count; t++) {
                        if (expandable[t]) {
                            sizes[t] += share;
                        }
                    }
                    remaining = 0f;
                    break;
                }
            }
        }

        // Distribute remaining free space across Fr / MinMaxFr tracks with iterative floor freezing.
        boolean hasFr = false;
        float nonFrSum = 0f;
        boolean[] frozen = new boolean[count];
        for (int t = 0; t < count; t++) {
            if (isFrTrack(tracks[t])) {
                hasFr = true;
            } else {
                frozen[t] = true;
                nonFrSum += sizes[t];
            }
        }
        if (hasFr) {
            float frSpace = Math.max(0f, available - nonFrSum);
            while (true) {
                float totalWeight = 0f;
                for (int t = 0; t < count; t++) {
                    if (!frozen[t]) {
                        totalWeight += frWeight(tracks[t]);
                    }
                }
                if (totalWeight <= 0f) break;
                float perFr = frSpace / totalWeight;
                boolean frozeAny = false;
                for (int t = 0; t < count; t++) {
                    if (!frozen[t] && tracks[t] instanceof GridTrack.MinMaxFr mmf) {
                        if (perFr * mmf.maxFr() < mmf.minSize()) {
                            sizes[t] = mmf.minSize();
                            frSpace = Math.max(0f, frSpace - mmf.minSize());
                            frozen[t] = true;
                            frozeAny = true;
                        }
                    }
                }
                if (!frozeAny) {
                    for (int t = 0; t < count; t++) {
                        if (!frozen[t]) {
                            sizes[t] = perFr * frWeight(tracks[t]);
                        }
                    }
                    break;
                }
            }
        }

        return sizes;
    }

    /// Returns whether {@code track} participates in proportional {@code fr} distribution.
    private static boolean isFrTrack(GridTrack track) {
        return track instanceof GridTrack.Fr || track instanceof GridTrack.MinMaxFr;
    }

    /// Extracts the positive weight of a fractional track.
    private static float frWeight(GridTrack track) {
        return switch (track) {
            case GridTrack.Fr fr -> fr.weight();
            case GridTrack.MinMaxFr mmf -> mmf.maxFr();
            default -> 0f;
        };
    }

    /// Computes cumulative track start offsets including gaps.
    private static float[] trackPositions(float[] sizes, float gap) {
        var pos = new float[sizes.length];
        float cursor = 0f;
        for (int i = 0; i < sizes.length; i++) {
            pos[i] = cursor;
            cursor += sizes[i] + gap;
        }
        return pos;
    }

    /// Computes total spanned extent across {@code [start, start + span)} including interior gaps.
    private static float spannedSize(float[] sizes, int start, int span, float gap) {
        float sum = Math.max(0, span - 1) * gap;
        for (int i = start; i < start + span; i++) {
            sum += sizes[i];
        }
        return sum;
    }

    /// Returns true if all spanned tracks are {@link GridTrack.Fixed}.
    private static boolean allFixed(GridTrack[] tracks, int start, int span) {
        for (int i = start; i < start + span; i++) {
            if (!(tracks[i] instanceof GridTrack.Fixed)) {
                return false;
            }
        }
        return true;
    }

    /// Measures each child strictly once using intrinsic probes for track resolution,
    /// then places children inside their resolved cells respecting writing mode and RTL.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var items = children();
        var mode = cx.writingMode();
        boolean vertical = mode.isVertical();
        if (items.isEmpty()) {
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }

        var occ = GridOccupancy.place(items, columns.size(), rows.size(), autoFlow);
        int colCount = occ.colCount;
        int rowCount = occ.rowCount;
        var colTracks = buildTracks(columns, autoColumns, colCount);
        var rowTracks = buildTracks(rows, autoRows, rowCount);

        float maxInline = constraints.maxInline(mode);
        float maxBlock = constraints.maxBlock(mode);
        boolean boundedInline = Float.isFinite(maxInline);
        boolean boundedBlock = Float.isFinite(maxBlock);

        // 1. Resolve column tracks via intrinsic queries (zero trial layout).
        float[] colBases = new float[colCount];
        float[] colLimits = new float[colCount];
        float[] colFlex = new float[colCount];
        initTrackBounds(colTracks, colBases, colLimits);

        // Single-column items first.
        for (int i = 0; i < items.size(); i++) {
            if (occ.colSpans[i] != 1) continue;
            int c = occ.cols[i];
            var track = colTracks[c];
            if (track instanceof GridTrack.Fixed) continue;
            if (boundedInline && isFrTrack(track)) continue;
            var child = items.get(i);
            float minW = track instanceof GridTrack.Fr || track instanceof GridTrack.MinMaxFr
                    ? 0f : cx.intrinsic(child, IntrinsicKind.MIN_INLINE, Float.POSITIVE_INFINITY);
            float maxW = cx.intrinsic(child, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
            growSingleTrack(track, c, minW, maxW, colBases, colLimits, colFlex);
        }

        // Multi-column spanning items distribute any deficit over non-fixed tracks.
        for (int i = 0; i < items.size(); i++) {
            int cs = occ.colSpans[i];
            if (cs <= 1) continue;
            int c = occ.cols[i];
            if (allFixed(colTracks, c, cs)) continue;
            boolean needContent = false;
            for (int t = c; t < c + cs; t++) {
                if (!boundedInline || !isFrTrack(colTracks[t])) {
                    if (!(colTracks[t] instanceof GridTrack.Fixed)) {
                        needContent = true;
                        break;
                    }
                }
            }
            if (!needContent) continue;
            var child = items.get(i);
            float minW = cx.intrinsic(child, IntrinsicKind.MIN_INLINE, Float.POSITIVE_INFINITY);
            float maxW = cx.intrinsic(child, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
            distributeSpan(colTracks, c, cs, columnGap, minW, maxW, colBases, colLimits, colFlex, !boundedInline);
        }

        float[] colSizes = resolveTracks(colTracks, colBases, colLimits, colFlex, columnGap, maxInline);

        // 2. Resolve row tracks while ensuring each child calls cx.layout strictly once.
        float[] rowBases = new float[rowCount];
        float[] rowLimits = new float[rowCount];
        float[] rowFlex = new float[rowCount];
        initTrackBounds(rowTracks, rowBases, rowLimits);

        boolean[] measured = new boolean[items.size()];
        float[] rowAbove = new float[rowCount];
        float[] rowBelow = new float[rowCount];
        var baselineKind = BaselineKind.defaultFor(mode);
        var placements = new GridPlacement[items.size()];
        for (int i = 0; i < items.size(); i++) {
            placements[i] = GridPlacement.get(items.get(i));
        }

        // Measure single-row items in Auto / MinMax rows without forcing track minB onto non-stretched items,
        // and defer final layout for STRETCH items until row heights settle.
        for (int i = 0; i < items.size(); i++) {
            if (occ.rowSpans[i] != 1) continue;
            int r = occ.rows[i];
            var track = rowTracks[r];
            if (!(track instanceof GridTrack.Auto) && !(track instanceof GridTrack.MinMax)) continue;
            var child = items.get(i);
            var p = placements[i];
            var hAlign = Objects.requireNonNullElse(p.horizontalAlign(), defaultHorizontalAlign);
            var vAlign = Objects.requireNonNullElse(p.verticalAlign(), defaultVerticalAlign);
            float cellW = spannedSize(colSizes, occ.cols[i], occ.colSpans[i], columnGap);
            float minI = hAlign == GridCellAlign.STRETCH ? cellW : 0f;
            float maxI = cellW;
            float maxB = track instanceof GridTrack.MinMax mm ? mm.maxSize() : Float.POSITIVE_INFINITY;
            boolean needBaseline = (vAlign == GridCellAlign.BASELINE && !vertical)
                    || (cx.parentUsesBaseline() && r == 0);
            float childB;
            if (vAlign == GridCellAlign.STRETCH) {
                childB = Math.min(maxB, cx.intrinsic(child, IntrinsicKind.MAX_BLOCK, cellW));
                if (needBaseline) {
                    var metrics = cx.layout(child, BoxConstraints.fromLogical(mode, minI, maxI, 0f, maxB), true);
                    childB = Math.max(childB, metrics.blockSize(mode));
                }
            } else {
                var metrics = cx.layout(child, BoxConstraints.fromLogical(mode, minI, maxI, 0f, maxB), needBaseline);
                measured[i] = true;
                childB = metrics.blockSize(mode);
                if (vAlign == GridCellAlign.BASELINE && !vertical) {
                    float b = metrics.hasBaseline(baselineKind) ? metrics.baseline(baselineKind) : childB;
                    rowAbove[r] = Math.max(rowAbove[r], b);
                    rowBelow[r] = Math.max(rowBelow[r], childB - b);
                    childB = Math.max(childB, rowAbove[r] + rowBelow[r]);
                }
            }
            growSingleTrack(track, r, childB, childB, rowBases, rowLimits, rowFlex);
        }

        // Probe intrinsic block heights for unmeasured items contributing to unbounded Fr or multi-row tracks.
        for (int i = 0; i < items.size(); i++) {
            if (measured[i]) continue;
            int r = occ.rows[i];
            int rs = occ.rowSpans[i];
            if (allFixed(rowTracks, r, rs)) continue;
            if (rs == 1 && boundedBlock && isFrTrack(rowTracks[r])) continue;
            float cellW = spannedSize(colSizes, occ.cols[i], occ.colSpans[i], columnGap);
            float h = cx.intrinsic(items.get(i), IntrinsicKind.MAX_BLOCK, cellW);
            if (rs == 1) {
                growSingleTrack(rowTracks[r], r, h, h, rowBases, rowLimits, rowFlex);
            } else {
                distributeSpan(rowTracks, r, rs, rowGap, h, h, rowBases, rowLimits, rowFlex, !boundedBlock);
            }
        }

        // Ensure baseline rows fit combined ascent and descent.
        for (int r = 0; r < rowCount; r++) {
            float blTotal = rowAbove[r] + rowBelow[r];
            if (blTotal > 0f && (rowTracks[r] instanceof GridTrack.Auto || rowTracks[r] instanceof GridTrack.MinMax)) {
                growSingleTrack(rowTracks[r], r, blTotal, blTotal, rowBases, rowLimits, rowFlex);
            }
        }

        float[] rowSizes = resolveTracks(rowTracks, rowBases, rowLimits, rowFlex, rowGap, maxBlock);

        // 3. Measure all remaining unmeasured items once with their final cell bounds.
        for (int i = 0; i < items.size(); i++) {
            if (measured[i]) continue;
            var child = items.get(i);
            var p = placements[i];
            int r = occ.rows[i];
            var hAlign = Objects.requireNonNullElse(p.horizontalAlign(), defaultHorizontalAlign);
            var vAlign = Objects.requireNonNullElse(p.verticalAlign(), defaultVerticalAlign);
            float cellW = spannedSize(colSizes, occ.cols[i], occ.colSpans[i], columnGap);
            float cellH = spannedSize(rowSizes, r, occ.rowSpans[i], rowGap);
            float minI = hAlign == GridCellAlign.STRETCH ? cellW : 0f;
            float minB = vAlign == GridCellAlign.STRETCH ? cellH : 0f;
            boolean needBaseline = (vAlign == GridCellAlign.BASELINE && !vertical)
                    || (cx.parentUsesBaseline() && r == 0);
            var metrics = cx.layout(child, BoxConstraints.fromLogical(mode, minI, cellW, minB, cellH), needBaseline);
            measured[i] = true;
            if (vAlign == GridCellAlign.BASELINE && !vertical) {
                float childB = metrics.blockSize(mode);
                float b = metrics.hasBaseline(baselineKind) ? metrics.baseline(baselineKind) : childB;
                rowAbove[r] = Math.max(rowAbove[r], b);
                rowBelow[r] = Math.max(rowBelow[r], childB - b);
            }
        }

        float totalInline = spannedSize(colSizes, 0, colCount, columnGap);
        float totalBlock = spannedSize(rowSizes, 0, rowCount, rowGap);
        Size size = AdaptiveLayout.constrain(constraints, vertical, totalInline, totalBlock);

        // 4. Place all children with alignment and RTL / vertical writing-mode mirroring.
        float[] colPos = trackPositions(colSizes, columnGap);
        float[] rowPos = trackPositions(rowSizes, rowGap);
        boolean reverse = AdaptiveLayout.reverseX(this, mode);

        float alphabetic = Float.NaN;
        float central = Float.NaN;
        for (int i = 0; i < items.size(); i++) {
            var child = items.get(i);
            var metrics = cx.metrics(child);
            var p = placements[i];
            int c = occ.cols[i];
            int r = occ.rows[i];
            float cellW = spannedSize(colSizes, c, occ.colSpans[i], columnGap);
            float cellH = spannedSize(rowSizes, r, occ.rowSpans[i], rowGap);
            float childI = metrics.inlineSize(mode);
            float childB = metrics.blockSize(mode);
            var hAlign = Objects.requireNonNullElse(p.horizontalAlign(), defaultHorizontalAlign);
            var vAlign = Objects.requireNonNullElse(p.verticalAlign(), defaultVerticalAlign);

            float inlineOffset = switch (hAlign) {
                case START, STRETCH, BASELINE -> 0f;
                case CENTER -> (cellW - childI) / 2f;
                case END -> cellW - childI;
            };
            float blockOffset = switch (vAlign) {
                case START, STRETCH -> 0f;
                case CENTER -> (cellH - childB) / 2f;
                case END -> cellH - childB;
                case BASELINE -> {
                    if (!vertical) {
                        float b = metrics.hasBaseline(baselineKind) ? metrics.baseline(baselineKind) : childB;
                        yield rowAbove[r] - b;
                    }
                    yield 0f;
                }
            };

            float logicalI = colPos[c] + inlineOffset;
            float logicalB = rowPos[r] + blockOffset;
            float x = vertical ? logicalB : logicalI;
            float y = vertical ? logicalI : logicalB;
            if (reverse) {
                x = size.width() - x - metrics.width();
            }
            cx.place(child, x, y);

            if (r == 0) {
                if (Float.isNaN(alphabetic) && metrics.hasBaseline(BaselineKind.ALPHABETIC)) {
                    alphabetic = y + metrics.alphabeticBaseline();
                }
                if (Float.isNaN(central) && metrics.hasBaseline(BaselineKind.CENTRAL)) {
                    central = x + metrics.centralBaseline();
                }
            }
        }

        return new LayoutMetrics(size.width(), size.height(), alphabetic, central);
    }

    /// Computes intrinsic grid extent along the requested logical axis without invoking trial layout.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        var items = children();
        if (items.isEmpty()) {
            return 0f;
        }
        var occ = GridOccupancy.place(items, columns.size(), rows.size(), autoFlow);
        if (AdaptiveLayout.inline(kind)) {
            int colCount = occ.colCount;
            var colTracks = buildTracks(columns, autoColumns, colCount);
            float[] bases = new float[colCount];
            float[] limits = new float[colCount];
            float[] flex = new float[colCount];
            initTrackBounds(colTracks, bases, limits);
            for (int i = 0; i < items.size(); i++) {
                float value = cx.intrinsic(items.get(i));
                int c = occ.cols[i];
                int cs = occ.colSpans[i];
                if (cs == 1) {
                    growSingleTrack(colTracks[c], c, value, value, bases, limits, flex);
                } else {
                    distributeSpan(colTracks, c, cs, columnGap, value, value, bases, limits, flex, true);
                }
            }
            float[] sizes = resolveTracks(colTracks, bases, limits, flex, columnGap, Float.POSITIVE_INFINITY);
            return spannedSize(sizes, 0, colCount, columnGap);
        }

        int rowCount = occ.rowCount;
        var rowTracks = buildTracks(rows, autoRows, rowCount);
        float[] bases = new float[rowCount];
        float[] limits = new float[rowCount];
        float[] flex = new float[rowCount];
        initTrackBounds(rowTracks, bases, limits);
        float @Nullable [] colSizes = null;
        if (Float.isFinite(crossExtent)) {
            int colCount = occ.colCount;
            var colTracks = buildTracks(columns, autoColumns, colCount);
            float[] cBases = new float[colCount];
            float[] cLimits = new float[colCount];
            float[] cFlex = new float[colCount];
            initTrackBounds(colTracks, cBases, cLimits);
            for (int i = 0; i < items.size(); i++) {
                float colExtent = cx.lineExtent(items.get(i));
                int c = occ.cols[i];
                int cs = occ.colSpans[i];
                if (cs == 1) {
                    growSingleTrack(colTracks[c], c, colExtent, colExtent, cBases, cLimits, cFlex);
                } else {
                    distributeSpan(colTracks, c, cs, columnGap, colExtent, colExtent, cBases, cLimits, cFlex, false);
                }
            }
            colSizes = resolveTracks(colTracks, cBases, cLimits, cFlex, columnGap, crossExtent);
        }
        for (int i = 0; i < items.size(); i++) {
            float value = colSizes != null
                    ? cx.intrinsic(items.get(i), spannedSize(colSizes, occ.cols[i], occ.colSpans[i], columnGap))
                    : cx.intrinsic(items.get(i));
            int r = occ.rows[i];
            int rs = occ.rowSpans[i];
            if (rs == 1) {
                growSingleTrack(rowTracks[r], r, value, value, bases, limits, flex);
            } else {
                distributeSpan(rowTracks, r, rs, rowGap, value, value, bases, limits, flex, true);
            }
        }
        float[] sizes = resolveTracks(rowTracks, bases, limits, flex, rowGap, Float.POSITIVE_INFINITY);
        return spannedSize(sizes, 0, rowCount, rowGap);
    }

    /// Block intrinsic probes need companion child inline extents to compute exact column widths.
    @Override
    public boolean needsIntrinsicLineBreaks(IntrinsicKind kind) {
        return !AdaptiveLayout.inline(kind);
    }

    /// Exports the first row's baseline when the grid has at least one child.
    @Override
    public boolean exportsDynamicBaseline() {
        return !children().isEmpty();
    }
}
