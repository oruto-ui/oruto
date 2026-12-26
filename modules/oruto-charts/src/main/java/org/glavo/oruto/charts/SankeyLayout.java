package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java Sankey layout engine computing topological columns, sink alignment,
/// weighted barycenter crossing minimization, proportional node heights, and non-overlapping ribbon slots.
@NotNullByDefault
public final class SankeyLayout {
    /// Positioned Sankey node box and cumulative flow stats.
    @NotNullByDefault
    public record PlacedNode(SankeyNode node, int column, Rect bounds, Color color,
                             double inFlow, double outFlow) {}

    /// Positioned cubic Bézier ribbon band between source right edge and target left edge.
    @NotNullByDefault
    public record PlacedLink(int linkIndex, SankeyLink link, int sourceNodeIndex, int targetNodeIndex,
                             float x0, float y0Start, float y0End,
                             float x1, float y1Start, float y1End,
                             Color color) {
        /// Checks approximate vertical membership inside the interpolated ribbon band.
        public boolean hitTest(float px, float py) {
            float loX = Math.min(x0, x1);
            float hiX = Math.max(x0, x1);
            if (px < loX || px > hiX || Math.abs(x1 - x0) < 1e-4f) return false;
            float t = Math.clamp((px - x0) / (x1 - x0), 0f, 1f);
            // Smoothstep matches horizontal cubic Bézier midpoint closely enough for reliable hover picking.
            float s = t * t * (3f - 2f * t);
            float top = Math.min(y0Start + (y1Start - y0Start) * s, y0End + (y1End - y0End) * s);
            float bot = Math.max(y0Start + (y1Start - y0Start) * s, y0End + (y1End - y0End) * s);
            return py >= top - 2f && py <= bot + 2f;
        }
    }

    /// Complete positioned Sankey diagram.
    @NotNullByDefault
    public record Result(@Unmodifiable List<PlacedNode> nodes,
                         @Unmodifiable List<PlacedLink> links,
                         int columnCount) {}

    /// Utility container only.
    private SankeyLayout() {}

    /// Computes a full Sankey layout for {@code model} inside {@code area}.
    public static Result layout(SankeyModel model, Rect area) {
        var nodes = model.nodes();
        var links = model.links();
        int n = nodes.size();
        if (n == 0 || area.width() <= 0f || area.height() <= 0f) {
            return new Result(List.of(), List.of(), 0);
        }

        var idToIdx = new HashMap<String, Integer>(n * 2);
        for (int i = 0; i < n; i++) idToIdx.put(nodes.get(i).id(), i);

        double[] inFlow = new double[n];
        double[] outFlow = new double[n];
        var outgoing = new ArrayList<List<Integer>>(n);
        var incoming = new ArrayList<List<Integer>>(n);
        for (int i = 0; i < n; i++) {
            outgoing.add(new ArrayList<>());
            incoming.add(new ArrayList<>());
        }
        for (int i = 0; i < links.size(); i++) {
            var l = links.get(i);
            int s = idToIdx.get(l.sourceId());
            int t = idToIdx.get(l.targetId());
            outFlow[s] += l.value();
            inFlow[t] += l.value();
            outgoing.get(s).add(i);
            incoming.get(t).add(i);
        }

        // Longest-path topological layering (cycle-safe with bounded iterations).
        int[] col = new int[n];
        for (int i = 0; i < n; i++) {
            if (nodes.get(i).fixedColumn() != null) col[i] = nodes.get(i).fixedColumn();
        }
        boolean changed = true;
        for (int pass = 0; pass < n && changed; pass++) {
            changed = false;
            for (var l : links) {
                int s = idToIdx.get(l.sourceId());
                int t = idToIdx.get(l.targetId());
                if (nodes.get(t).fixedColumn() == null && col[t] <= col[s]) {
                    col[t] = col[s] + 1;
                    changed = true;
                }
            }
        }

        int maxCol = 0;
        for (int c : col) maxCol = Math.max(maxCol, c);
        // Right-align sink nodes (nodes with zero outgoing edges) for clean visual balance.
        for (int i = 0; i < n; i++) {
            if (nodes.get(i).fixedColumn() == null && outgoing.get(i).isEmpty() && !incoming.get(i).isEmpty()) {
                col[i] = maxCol;
            }
        }
        int colCount = maxCol + 1;

        var columns = new ArrayList<List<Integer>>(colCount);
        for (int c = 0; c < colCount; c++) columns.add(new ArrayList<>());
        for (int i = 0; i < n; i++) columns.get(col[i]).add(i);

        // Compute uniform vertical scale fitting the tallest column inside area.height().
        double scale = Double.POSITIVE_INFINITY;
        for (int c = 0; c < colCount; c++) {
            var group = columns.get(c);
            double sumVal = 0.0;
            for (int idx : group) sumVal += Math.max(inFlow[idx], outFlow[idx]);
            float padTotal = Math.max(0, group.size() - 1) * model.nodePadding();
            if (sumVal > 0.0) {
                double candidate = Math.max(1.0, area.height() - padTotal) / sumVal;
                scale = Math.min(scale, candidate);
            }
        }
        if (!Double.isFinite(scale) || scale <= 0.0) scale = 1.0;

        float nodeW = Math.min(model.nodeWidth(), area.width() * 0.25f);
        float colStep = colCount > 1 ? (area.width() - nodeW) / (colCount - 1) : 0f;

        float[] nodeY = new float[n];
        float[] nodeH = new float[n];
        for (int i = 0; i < n; i++) {
            double v = Math.max(inFlow[i], outFlow[i]);
            nodeH[i] = Math.max(6f, (float) (v * scale));
        }
        // Rescale any column that overflows area.height() after minimum-height clamping.
        for (int c = 0; c < colCount; c++) {
            var group = columns.get(c);
            float padTotal = Math.max(0, group.size() - 1) * model.nodePadding();
            float avail = Math.max(1f, area.height() - padTotal);
            float sumH = 0f;
            for (int idx : group) sumH += nodeH[idx];
            if (sumH > avail) {
                float factor = avail / sumH;
                for (int idx : group) nodeH[idx] *= factor;
            }
        }

        // Initial top-to-bottom placement per column.
        for (int c = 0; c < colCount; c++) {
            packColumn(columns.get(c), area, nodeY, nodeH, model.nodePadding());
        }

        // Six alternating forward/backward weighted barycenter sweeps to minimize ribbon crossings.
        double[] bary = new double[n];
        for (int sweep = 0; sweep < 6; sweep++) {
            // Forward pass.
            for (int c = 1; c < colCount; c++) {
                var group = columns.get(c);
                for (int idx : group) {
                    double num = 0.0, den = 0.0;
                    for (int li : incoming.get(idx)) {
                        var l = links.get(li);
                        int src = idToIdx.get(l.sourceId());
                        num += (nodeY[src] + nodeH[src] * 0.5) * l.value();
                        den += l.value();
                    }
                    bary[idx] = den > 0.0 ? num / den : (nodeY[idx] + nodeH[idx] * 0.5);
                }
                group.sort(Comparator.comparingDouble(i -> bary[i]));
                packColumn(group, area, nodeY, nodeH, model.nodePadding());
            }
            // Backward pass.
            for (int c = colCount - 2; c >= 0; c--) {
                var group = columns.get(c);
                for (int idx : group) {
                    double num = 0.0, den = 0.0;
                    for (int li : outgoing.get(idx)) {
                        var l = links.get(li);
                        int dst = idToIdx.get(l.targetId());
                        num += (nodeY[dst] + nodeH[dst] * 0.5) * l.value();
                        den += l.value();
                    }
                    bary[idx] = den > 0.0 ? num / den : (nodeY[idx] + nodeH[idx] * 0.5);
                }
                group.sort(Comparator.comparingDouble(i -> bary[i]));
                packColumn(group, area, nodeY, nodeH, model.nodePadding());
            }
        }

        var placedNodes = new ArrayList<PlacedNode>(n);
        for (int i = 0; i < n; i++) {
            float nx = area.x() + col[i] * colStep;
            Color color = nodes.get(i).color() != null ? nodes.get(i).color() : model.palette().colorAt(i);
            placedNodes.add(new PlacedNode(nodes.get(i), col[i], new Rect(nx, nodeY[i], nodeW, nodeH[i]),
                    color, inFlow[i], outFlow[i]));
        }

        // Assign non-overlapping vertical link slots sorted by opposite endpoint Y.
        float[] srcCursor = new float[n];
        float[] dstCursor = new float[n];
        for (int i = 0; i < n; i++) {
            srcCursor[i] = nodeY[i];
            dstCursor[i] = nodeY[i];
        }

        float[] y0s = new float[links.size()];
        float[] y0e = new float[links.size()];
        float[] y1s = new float[links.size()];
        float[] y1e = new float[links.size()];

        for (int i = 0; i < n; i++) {
            var outs = outgoing.get(i);
            outs.sort(Comparator.comparingDouble(li -> nodeY[idToIdx.get(links.get(li).targetId())]));
            for (int li : outs) {
                float lh = (float) (links.get(li).value() * scale);
                y0s[li] = srcCursor[i];
                y0e[li] = srcCursor[i] + lh;
                srcCursor[i] += lh;
            }
            var ins = incoming.get(i);
            ins.sort(Comparator.comparingDouble(li -> nodeY[idToIdx.get(links.get(li).sourceId())]));
            for (int li : ins) {
                float lh = (float) (links.get(li).value() * scale);
                y1s[li] = dstCursor[i];
                y1e[li] = dstCursor[i] + lh;
                dstCursor[i] += lh;
            }
        }

        var placedLinks = new ArrayList<PlacedLink>(links.size());
        for (int i = 0; i < links.size(); i++) {
            var l = links.get(i);
            int s = idToIdx.get(l.sourceId());
            int t = idToIdx.get(l.targetId());
            Rect sb = placedNodes.get(s).bounds();
            Rect tb = placedNodes.get(t).bounds();
            Color colVal = l.color() != null ? l.color() : placedNodes.get(s).color();
            placedLinks.add(new PlacedLink(i, l, s, t, sb.maxX(), y0s[i], y0e[i], tb.x(), y1s[i], y1e[i], colVal));
        }

        return new Result(List.copyOf(placedNodes), List.copyOf(placedLinks), colCount);
    }

    /// Vertically centers a column's ordered nodes inside {@code area} with {@code padding}.
    private static void packColumn(List<Integer> group, Rect area, float[] nodeY, float[] nodeH, float padding) {
        float total = 0f;
        for (int i = 0; i < group.size(); i++) {
            total += nodeH[group.get(i)];
            if (i + 1 < group.size()) total += padding;
        }
        float y = area.y() + Math.max(0f, (area.height() - total) * 0.5f);
        for (int idx : group) {
            nodeY[idx] = y;
            y += nodeH[idx] + padding;
        }
    }
}
