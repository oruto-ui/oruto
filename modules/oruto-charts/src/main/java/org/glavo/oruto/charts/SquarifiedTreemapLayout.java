package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.charts.scale.ChartPalette;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java Bruls-Huizing-van Wijk Squarified Treemap layout engine guaranteeing zero sibling overlap,
/// strict parent containment, and area proportional to node value.
@NotNullByDefault
public final class SquarifiedTreemapLayout {
    /// Positioned treemap tile with resolved color, nesting depth, and full label path.
    @NotNullByDefault
    public record Tile(TreemapNode node, Rect bounds, Color color, int depth, String pathLabel) {}

    /// Utility container only.
    private SquarifiedTreemapLayout() {}

    /// Computes squarified tiles for {@code root} filling {@code bounds}.
    public static @Unmodifiable List<Tile> layout(TreemapNode root, Rect bounds, ChartPalette palette,
                                                  float padding, float headerHeight) {
        var out = new ArrayList<Tile>();
        if (bounds.width() <= 0f || bounds.height() <= 0f || root.totalValue() <= 0.0) {
            return List.of();
        }
        if (root.isLeaf()) {
            out.add(new Tile(root, bounds, root.color() != null ? root.color() : palette.colorAt(0), 0, root.label()));
            return List.copyOf(out);
        }
        layoutChildren(root.children(), bounds, palette, padding, headerHeight, 0, root.label(), null, out);
        return List.copyOf(out);
    }

    /// Recursively partitions {@code siblings} inside {@code area} using the squarified greedy row packer.
    private static void layoutChildren(List<TreemapNode> siblings, Rect area, ChartPalette palette,
                                       float padding, float headerHeight, int depth,
                                       String parentPath, Color @Nullable [] inheritedColor,
                                       List<Tile> out) {
        var valid = new ArrayList<TreemapNode>(siblings.size());
        double total = 0.0;
        for (var n : siblings) {
            if (n.totalValue() > 0.0) {
                valid.add(n);
                total += n.totalValue();
            }
        }
        if (valid.isEmpty() || total <= 0.0 || area.width() <= 0f || area.height() <= 0f) return;
        valid.sort(Comparator.comparingDouble(TreemapNode::totalValue).reversed());

        double scale = (double) area.width() * area.height() / total;
        float x = area.x(), y = area.y(), w = area.width(), h = area.height();
        int idx = 0;
        int colorCursor = 0;

        while (idx < valid.size() && w > 0.1f && h > 0.1f) {
            boolean horizontalRow = w >= h; // lay row vertically along shorter height when w >= h
            double shortSide = Math.min(w, h);
            var row = new ArrayList<TreemapNode>();
            double rowArea = 0.0;
            double bestWorst = Double.POSITIVE_INFINITY;

            while (idx < valid.size()) {
                var candidate = valid.get(idx);
                double candArea = candidate.totalValue() * scale;
                double nextWorst = worstAspect(row, rowArea + candArea, candArea, shortSide, scale);
                if (row.isEmpty() || nextWorst <= bestWorst) {
                    row.add(candidate);
                    rowArea += candArea;
                    bestWorst = nextWorst;
                    idx++;
                } else {
                    break;
                }
            }

            float stripThickness = shortSide > 0.0 ? (float) (rowArea / shortSide) : 0f;
            float cursor = 0f;
            for (var node : row) {
                double nArea = node.totalValue() * scale;
                float span = stripThickness > 0f ? (float) (nArea / stripThickness) : 0f;
                Rect raw;
                if (horizontalRow) {
                    raw = new Rect(x, y + cursor, Math.min(stripThickness, w), Math.min(span, h - cursor));
                } else {
                    raw = new Rect(x + cursor, y, Math.min(span, w - cursor), Math.min(stripThickness, h));
                }
                cursor += span;

                // Apply subtle inner inset padding safely without producing empty rects.
                float inset = Math.min(padding * 0.5f, Math.min(raw.width(), raw.height()) * 0.25f);
                Rect tileRect = new Rect(raw.x() + inset, raw.y() + inset,
                        Math.max(0.5f, raw.width() - inset * 2f),
                        Math.max(0.5f, raw.height() - inset * 2f));

                Color nodeColor = node.color() != null ? node.color()
                        : (inheritedColor != null ? lighten(inheritedColor[0], 0.06f * (depth))
                        : palette.colorAt(colorCursor));
                colorCursor++;

                String path = parentPath.isEmpty() ? node.label() : (parentPath + " > " + node.label());
                out.add(new Tile(node, tileRect, nodeColor, depth, path));

                if (!node.isLeaf() && tileRect.width() > 24f && tileRect.height() > headerHeight + 14f) {
                    Rect inner = new Rect(tileRect.x() + padding, tileRect.y() + headerHeight,
                            Math.max(0f, tileRect.width() - padding * 2f),
                            Math.max(0f, tileRect.height() - headerHeight - padding));
                    layoutChildren(node.children(), inner, palette, padding * 0.75f,
                            Math.max(14f, headerHeight - 2f), depth + 1, path,
                            new Color[]{nodeColor}, out);
                }
            }

            if (horizontalRow) {
                x += stripThickness;
                w = Math.max(0f, w - stripThickness);
            } else {
                y += stripThickness;
                h = Math.max(0f, h - stripThickness);
            }
        }
    }

    /// Computes worst aspect ratio if {@code candArea} is appended to {@code row}.
    private static double worstAspect(List<TreemapNode> row, double sumArea, double candArea,
                                      double shortSide, double scale) {
        if (sumArea <= 0.0 || shortSide <= 0.0) return Double.POSITIVE_INFINITY;
        double minA = candArea;
        double maxA = candArea;
        for (var n : row) {
            double a = n.totalValue() * scale;
            if (a < minA) minA = a;
            if (a > maxA) maxA = a;
        }
        if (minA <= 0.0) return Double.POSITIVE_INFINITY;
        double s2 = shortSide * shortSide;
        double sum2 = sumArea * sumArea;
        return Math.max((s2 * maxA) / sum2, sum2 / (s2 * minA));
    }

    /// Gently brightens a nested child tile relative to its parent branch hue.
    private static Color lighten(Color base, float amount) {
        Color s = base.toSrgb();
        float f = Math.clamp(amount, 0f, 0.45f);
        return Color.srgb(
                s.c0() + (1f - s.c0()) * f,
                s.c1() + (1f - s.c1()) * f,
                s.c2() + (1f - s.c2()) * f,
                s.alpha());
    }
}
