package cloud.oruto.text;

import cloud.oruto.base.resource.GlyphOrientation;
import cloud.oruto.font.CorruptFontException;
import cloud.oruto.font.FontFace;
import cloud.oruto.font.TableTag;
import cloud.oruto.font.table.GdefTable;
import cloud.oruto.font.table.GlyphPositionAdjustment;
import cloud.oruto.font.table.GposTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static cloud.oruto.text.ShapingPlan.*;

/// Applies positioning in logical order, with mark origins resolved after all pen adjustments.
@NotNullByDefault
final class GlyphPositioner implements GposTable.MarkBaseSink {
    /// Reusable ValueRecord accumulators.
    private final GlyphPositionAdjustment first = new GlyphPositionAdjustment(), second = new GlyphPositionAdjustment();
    /// Last anchor displacement in design units.
    private int anchorX, anchorY;
    /// Design unit to local unit conversion.
    private float scale;
    /// Inline axis of the paragraph.
    private boolean vertical;

    /// Captures an anchor match without allocating a result object.
    @Override
    public void accept(int baseX, int baseY, int markX, int markY) {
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
            int id = b.glyphIds[i];
            if (id >= face.glyphCount()) throw new CorruptFontException("Invalid substituted glyph");
            boolean upright = vertical && b.orientations[i] == GlyphOrientation.HORIZONTAL_0;
            int advance = upright ? face.verticalAdvance(id) : face.horizontalAdvance(id);
            b.advances[i] = glyphClass(b, i, gdef) == 3 ? 0 : advance * scale;
        }
        @Nullable GposTable gpos = face.gpos();
        if (gpos != null) {
            plan.select(gpos.layout(), script, style, vertical);
            for (int lookup = 0, count = gpos.lookupCount(); lookup < count; lookup++) {
                if (plan.masks[lookup] == 0) continue;
                int type = gpos.lookupType(lookup);
                if (type != 1 && type != 2 && type != 4) continue;
                plan.begin(gpos.layout(), lookup);
                apply(b, gpos, gdef, plan, lookup, type);
            }
        }
        if ((gpos == null || !plan.hasKern) && kernEnabled(style) && face.hasTable(TableTag.KERN)) {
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
            if (vertical) b.yAdvance[i] = step;
            else b.xAdvance[i] = step;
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
            cross += vertical ? b.xAdvance[i] : b.yAdvance[i];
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

    /// Handles SinglePos, PairPos and MarkBasePos with the lookup's own filtering policy.
    private void apply(ShapingBuffer b, GposTable table, @Nullable GdefTable gdef, ShapingPlan plan,
                       int lookup, int type) {
        int base = -1;
        int count = table.subtableCount(lookup);
        for (int i = 0; i < b.size; i++) {
            if ((b.featureMasks[i] & BARRIER) != 0) base = -1;
            if ((plan.masks[lookup] & b.featureMasks[i]) == 0 || plan.ignored(b, i, gdef)) continue;
            int id = b.glyphIds[i];
            int next = type == 2 ? plan.next(b, i, gdef) : -1;
            first.clear();
            second.clear();
            for (int j = 0; j < count; j++) {
                int sub = table.subtableOffset(lookup, j);
                if (type == 1 && table.lookupSinglePos(sub, id, first)) {
                    adjust(b, i, first);
                    break;
                }
                if (type == 2 && next >= 0 && (plan.masks[lookup] & b.featureMasks[next]) != 0
                        && table.lookupPairPos(sub, id, b.glyphIds[next], first, second)) {
                    adjust(b, i, first);
                    adjust(b, next, second);
                    if (table.pairPosHasSecondValue(sub)) i = next;
                    break;
                }
                if (type == 4 && base >= 0 && table.lookupMarkBasePos(sub, b.glyphIds[base], id, this)) {
                    b.attachment[i] = base;
                    b.advances[i] = 0;
                    b.xOffset[i] = 0;
                    b.yOffset[i] = 0;
                    place(b, i, anchorX, anchorY);
                    break;
                }
            }
            if (type == 4 && b.attachment[i] < 0 && glyphClass(b, i, gdef) != 3) base = i;
        }
    }

    /// Rotated text advances along the original horizontal design axis.
    private void adjust(ShapingBuffer b, int i, GlyphPositionAdjustment value) {
        place(b, i, value.xPlacement(), value.yPlacement());
        boolean rotated = b.orientations[i] == GlyphOrientation.ROTATED_90_CW;
        float dx = (rotated ? value.yAdvance() : value.xAdvance()) * scale;
        float dy = (rotated ? value.xAdvance() : -value.yAdvance()) * scale;
        if (vertical) {
            b.advances[i] += dy;
            b.xAdvance[i] += dx;
        } else {
            b.advances[i] += dx;
            b.yAdvance[i] += dy;
        }
    }

    /// Converts Y-up displacements to Y-down before optional clockwise rotation.
    private void place(ShapingBuffer b, int i, int x, int y) {
        boolean rotated = b.orientations[i] == GlyphOrientation.ROTATED_90_CW;
        b.xOffset[i] += (rotated ? y : x) * scale;
        b.yOffset[i] += (rotated ? x : -y) * scale;
    }
}
