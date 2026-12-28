package org.glavo.oruto.text;

import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.font.CorruptFontException;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.font.table.GdefTable;
import org.glavo.oruto.font.table.GlyphPositionAdjustment;
import org.glavo.oruto.font.table.GposTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.text.ShapingPlan.*;

/// Applies positioning in logical order, with mark origins resolved after all pen adjustments.
@NotNullByDefault
final class GlyphPositioner implements GposTable.MarkBaseSink, ContextMatcher.Action {
    /// Positioning rule scratch.
    private final ContextMatcher matcher = new ContextMatcher();
    /// Current positioning pass.
    private @Nullable GposTable directory;
    /// Glyph classes in the active font.
    private @Nullable GdefTable classes;
    /// Active lookup selection.
    private @Nullable ShapingPlan selection;
    /// Active input buffer.
    private @Nullable ShapingBuffer buffer;
    /// Logical progression for cursive attachment.
    private boolean rightToLeft;
    /// Reusable ValueRecord accumulators.
    private final GlyphPositionAdjustment first = new GlyphPositionAdjustment(), second = new GlyphPositionAdjustment();
    /// Last anchor displacement in design units.
    private int anchorX, anchorY;
    /// Horizontal entry coordinate retained for cursive pen placement.
    private int entryX;
    /// Design unit to local unit conversion.
    private float scale;
    /// Inline axis of the paragraph.
    private boolean vertical;

    /// Captures an anchor match without allocating a result object.
    @Override
    public void accept(int baseX, int baseY, int markX, int markY) {
        entryX = markX;
        anchorX = baseX - markX;
        anchorY = baseY - markY;
    }

    /// Computes nonnegative inline advances and physical placement deltas in local units.
    void position(ShapingBuffer b, FontEntry font, TextStyle style, TableTag script, ShapingPlan plan,
                  boolean isVertical, boolean rtl) {
        var face = font.face();
        scale = style.fontSize() / face.unitsPerEm();
        vertical = isVertical;
        @Nullable GdefTable gdef = face.gdef();
        for (int i = 0; i < b.size; i++) {
            b.cursiveParent[i] = b.attachment[i] = -1;
            b.xOffset[i] = b.yOffset[i] = b.crossAdvance[i] = 0;
            int id = b.glyphIds[i];
            if (id >= face.glyphCount()) throw new CorruptFontException("Invalid substituted glyph");
            boolean upright = vertical && b.orientations[i] == GlyphOrientation.HORIZONTAL_0;
            int advance = upright ? face.verticalAdvance(id) : face.horizontalAdvance(id);
            b.advances[i] = glyphClass(b, i, gdef) == 3 ? 0 : advance * scale;
        }
        @Nullable GposTable gpos = face.gpos();
        if (gpos != null) {
            plan.select(gpos.layout(), script, style, vertical);
            matcher.reset(b.size);
            directory = gpos;
            classes = gdef;
            selection = plan;
            buffer = b;
            rightToLeft = rtl;
            for (int lookup = 0; lookup < gpos.lookupCount(); lookup++) {
                if (plan.masks[lookup] == 0) continue;
                plan.begin(gpos.layout(), lookup);
                for (int i = 0; i < b.size;) i = Math.max(i + 1, applyAt(lookup, i, 0));
            }
            directory = null;
            classes = null;
            buffer = null;
            selection = null;
        }
        if ((!vertical || style.textOrientation() != TextOrientation.UPRIGHT)
                && (gpos == null || !plan.hasKern) && kernEnabled(style) && face.hasTable(TableTag.KERN)) {
            legacyKern(b, face, rtl);
        }
        float bold = font.syntheticBold() ? Math.max(0.5f, style.fontSize() * 0.03f) : 0;
        float pen = 0, cross = 0;
        int clusterEnd = 0, spacingTarget = -1;
        for (int i = 0; i < b.size; i++) {
            if (i == clusterEnd) {
                // Attach letter spacing to the last glyph with positive advance, or the first glyph if all are zero.
                int target = i;
                int end = i + 1;
                while (end < b.size && b.clusters[end] == b.clusters[i]) {
                    if (b.advances[end] > 0) target = end;
                    end++;
                }
                if (b.advances[target] <= 0) target = i;
                clusterEnd = end;
                spacingTarget = target;
            }
            float step = Math.max(0, b.advances[i] + (b.advances[i] > 0 ? bold : 0)
                    + (i == spacingTarget ? style.letterSpacing() : 0));
            b.advances[i] = step;
            float origin = rtl ? -pen - step : pen;
            pen += step;
            int base = b.attachment[i];
            if (base >= 0) {
                float delta = b.origins[base] - origin;
                b.xOffset[i] += b.xOffset[base] + (vertical ? 0 : delta);
                b.yOffset[i] += b.yOffset[base] + (vertical ? delta : 0);
            } else if (vertical) {
                b.xOffset[i] += cross;
            } else {
                b.yOffset[i] += cross;
            }
            cross += b.crossAdvance[i];
            b.origins[i] = origin;
        }
    }

    /// Traditional horizontal kerning skips combining marks and queries visual left-to-right pairs.
    private void legacyKern(ShapingBuffer b, FontFace face, boolean rtl) {
        int previous = -1;
        for (int i = 0; i < b.size; i++) {
            if ((b.featureMasks[i] & BARRIER) != 0) previous = -1;
            if (glyphClass(b, i, face.gdef()) == 3) continue;
            if (previous >= 0 && (!vertical || b.orientations[i] == GlyphOrientation.ROTATED_90_CW)
                    && b.orientations[i] == b.orientations[previous]) {
                if (rtl) b.advances[i] += face.kerning(b.glyphIds[i], b.glyphIds[previous]) * scale;
                else b.advances[previous] += face.kerning(b.glyphIds[previous], b.glyphIds[i]) * scale;
            }
            previous = i;
        }
    }

    /// Applies one positioning lookup with the lookup's own filtering policy.
    @Override
    public int applyAt(int lookup, int i, int depth) {
        var b = java.util.Objects.requireNonNull(buffer);
        var table = java.util.Objects.requireNonNull(directory);
        var plan = java.util.Objects.requireNonNull(selection);
        if (depth != 0) plan.begin(table.layout(), lookup);
        if ((depth == 0 && (plan.masks[lookup] & b.featureMasks[i]) == 0) || plan.ignored(b, i, classes)) return -1;
        int type = plan.type, id = b.glyphIds[i];
        int next = type == 2 || type == 3 ? plan.next(b, i, classes) : -1;
        first.clear();
        second.clear();
        for (int j = 0; j < plan.count; j++) {
            int sub = table.subtableOffset(lookup, j);
            if (type == 1 && table.lookupSinglePos(sub, id, first)) {
                adjust(b, i, first);
                return i + 1;
            }
            if (type == 2 && next >= 0 && (depth != 0 || (plan.masks[lookup] & b.featureMasks[next]) != 0)
                    && table.lookupPairPos(sub, id, b.glyphIds[next], first, second)) {
                adjust(b, i, first);
                adjust(b, next, second);
                return table.pairPosHasSecondValue(sub) ? next + 1 : i + 1;
            }
            if (type == 3 && next >= 0 && table.cursive(sub, id, b.glyphIds[next], this)) {
                float dy = -anchorY * scale;
                float exit = (anchorX + entryX) * scale + b.xOffset[i];
                float entry = entryX * scale + b.xOffset[next];
                // Keep the join at the pen so the final advance and caret agree with the ink.
                if (rightToLeft) {
                    b.advances[i] -= exit;
                    b.xOffset[i] -= exit;
                    b.advances[next] = entry;
                } else {
                    b.advances[i] = exit;
                    b.advances[next] -= entry;
                    b.xOffset[next] -= entry;
                }
                if ((plan.flags & 1) == 0) b.yOffset[next] = b.yOffset[i] + dy;
                else {
                    float shift = b.yOffset[next] - dy - b.yOffset[i];
                    for (int k = i; k >= 0; k = b.cursiveParent[k]) b.yOffset[k] += shift;
                }
                b.cursiveParent[next] = i;
                return i + 1;
            }
            if (type >= 4 && type <= 6) {
                int base = plan.previous(b, i, classes);
                while (type != 6 && base >= 0 && glyphClass(b, base, classes) == 3)
                    base = plan.previous(b, base, classes);
                if (base >= 0 && table.attachment(sub, b.glyphIds[base], id, type == 5 ? b.component[i] : -1, this)) {
                    b.attachment[i] = base;
                    b.advances[i] = b.xOffset[i] = b.yOffset[i] = 0;
                    place(b, i, anchorX, anchorY);
                    return i + 1;
                }
            }
            if (type == 7 || type == 8) {
                int end = matcher.match(table.layout(), sub, type == 8, false, b, i, plan, classes, depth, this);
                if (end >= 0) return end;
            }
        }
        return -1;
    }

    /// Converts font units to inline and block adjustments.
    private void adjust(ShapingBuffer b, int i, GlyphPositionAdjustment value) {
        place(b, i, value.xPlacement(), value.yPlacement());
        boolean rotated = b.orientations[i] == GlyphOrientation.ROTATED_90_CW;
        float dx = (rotated ? value.yAdvance() : value.xAdvance()) * scale;
        float dy = (rotated ? value.xAdvance() : -value.yAdvance()) * scale;
        if (vertical) {
            b.advances[i] += dy;
            b.crossAdvance[i] += dx;
        } else {
            b.advances[i] += dx;
            b.crossAdvance[i] += dy;
        }
    }

    /// Converts Y-up displacements to Y-down before optional clockwise rotation.
    private void place(ShapingBuffer b, int i, int x, int y) {
        boolean rotated = b.orientations[i] == GlyphOrientation.ROTATED_90_CW;
        b.xOffset[i] += (rotated ? y : x) * scale;
        b.yOffset[i] += (rotated ? x : -y) * scale;
    }
}
