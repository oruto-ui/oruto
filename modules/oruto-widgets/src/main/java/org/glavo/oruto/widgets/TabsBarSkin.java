package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Stateless layout and painting routines backing {@link TabsWidget.Skin}.
@NotNullByDefault
final class TabsBarSkin {
    /// Static helper namespace only.
    private TabsBarSkin() {}

    /// Uses the largest natural label to size the tabs.
    static <K> LayoutMetrics measure(TabsWidget.Bar<K> c, BoxConstraints limits, List<@Nullable TextLayoutResult> labels) {
        labels.clear();
        var theme = c.theme();
        float extent = 60;
        int index = 0;
        for (var item : c.items()) {
            @Nullable var shape = c.label(item.label());
            labels.add(shape);
            float inline = shape == null ? item.label().length() * 8f
                    : c.vertical() ? shape.extent().height() : shape.extent().width();
            float natural = inline + 2 * theme.padding(ControlSize.M) + (item.icon() == null ? 0 : 20);
            extent = Math.max(extent, natural);
            c.starts[index + 1] = c.starts[index] + Math.clamp(natural + (c.isClosable(index) ? 22 : 0), 84, 220);
            index++;
        }
        extent = c.owner.workspace() ? c.starts[index] : extent * labels.size();
        float h = theme.height(ControlSize.M);
        var size = limits.constrain(c.vertical() ? new Size(h, extent) : new Size(extent, h));
        float available = c.vertical() ? size.height() : size.width();
        c.track = c.owner.workspace() && extent > available ? Math.max(0, available - h) : available;
        if (c.owner.workspace()) {
            if (c.pending && c.active >= 0) {
                c.offset = Math.min(c.starts[c.active], Math.max(c.offset, c.starts[c.active + 1] - c.track));
                c.pending = false;
            }
            c.offset = Math.clamp(c.offset, 0, Math.max(0, extent - c.track));
        }
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Uses the same subdivision for painting and hit testing, respecting close-width locking.
    static <K> Rect segment(TabsWidget.Bar<K> c, Rect box, int i) {
        int n = Math.max(1, c.ids.size());
        float total = c.vertical() ? box.height() : box.width();
        if (c.owner.workspace()) {
            float start = c.starts[i] - c.offset, span = c.starts[i + 1] - c.starts[i];
            if (c.closeWidthLocked && c.lockedTabWidth > 0f) {
                float maxSpan = Math.min(c.lockedTabWidth, total / n);
                span = maxSpan;
                start = i * maxSpan - c.offset;
            } else if (c.widthSpring != null) {
                float springSpan = Math.min(c.widthSpring.position(), total / n);
                span = Math.max(span, springSpan);
                start = i * span - c.offset;
            }
            return c.vertical() ? new Rect(box.x(), box.y() + start, box.width(), span)
                    : new Rect(c.rtl() ? box.maxX() - start - span : box.x() + start, box.y(), span, box.height());
        }
        float natural = total / n;
        c.lastSpan = natural;
        float length = natural;
        if (c.closeWidthLocked && c.lockedTabWidth > 0f) {
            length = Math.min(c.lockedTabWidth, natural);
        } else if (c.widthSpring != null) {
            length = Math.min(c.widthSpring.position(), natural);
        }
        return c.vertical() ? new Rect(box.x(), box.y() + i * length, box.width(), length)
                : new Rect(box.x() + (c.rtl() ? total - (i + 1) * length : i * length), box.y(), length, box.height());
    }

    /// Excludes the docked overflow trigger.
    static <K> Rect track(TabsWidget.Bar<K> c, Rect b) {
        if (!c.owner.workspace()) return b;
        return c.vertical() ? new Rect(b.x(), b.y(), b.width(), c.track)
                : new Rect(c.rtl() ? b.maxX() - c.track : b.x(), b.y(), c.track, b.height());
    }

    /// Trailing hit target inside a closable tab.
    static <K> Rect button(TabsWidget.Bar<K> c, Rect r) {
        return c.vertical() ? new Rect(r.centerX() - 10, r.maxY() - 22, 20, 20)
                : new Rect(c.rtl() ? r.x() + 2 : r.maxX() - 22, r.centerY() - 10, 20, 20);
    }

    /// Emits a tab part even for a disabled item.
    static <K> @Unmodifiable List<SubPart> subParts(TabsWidget.Skin<K> skin, TabsWidget.Bar<K> c, Rect b) {
        var result = new ArrayList<SubPart>();
        var visibleTrack = skin.track(c, b);
        for (int i = 0; i < c.ids.size(); i++) {
            var item = c.items().get(i);
            var segment = skin.segment(c, b, i);
            var visible = segment.intersect(visibleTrack);
            if (visible.isEmpty()) continue;
            result.add(new SubPart(c.part(i), visible, !item.disabled(), true, SemanticRole.TAB,
                    item.label(), null, null, null));
            if (c.isClosable(i)) {
                var close = skin.button(c, segment).intersect(visible);
                if (!close.isEmpty()) result.add(new SubPart(c.closes.get(i), close, false, false,
                        SemanticRole.BUTTON, "Close " + item.label(), null, null, null));
            }
        }
        return List.copyOf(result);
    }

    /// Paints baseline divider, labels, optional icons, gliding indicator, and independent focus rings.
    static <K> void paint(TabsWidget.Skin<K> skin, TabsWidget.Bar<K> c, Canvas canvas, Rect b) {
        var theme = c.theme();
        var p = theme.palette();
        var dividerColor = theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.borderSubtle();
        if (c.vertical()) {
            float dx = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                    ? b.x() : b.maxX() - 1;
            canvas.fillRect(new Rect(dx, b.y(), 1, b.height()), Brush.solid(dividerColor));
        } else {
            canvas.fillRect(new Rect(b.x(), b.maxY() - 1, b.width(), 1), Brush.solid(dividerColor));
        }
        var visibleTrack = skin.track(c, b);
        for (int i = 0; i < c.ids.size(); i++) {
            var item = c.items().get(i);
            var full = skin.segment(c, b, i);
            var r = full.intersect(visibleTrack);
            if (r.isEmpty()) continue;
            boolean selected = c.owner.selectedKey().equals(item.key());
            int mask = c.partPseudoStateMask(c.part(i));
            boolean disabled = c.isEffectivelyDisabled() || item.disabled();
            Color color = disabled ? p.textDisabled() : selected ? p.accent() : p.textPrimary();
            if (!disabled && (mask & PseudoState.PRESSED.mask()) != 0)
                canvas.fillRect(r, Brush.solid(p.surfaceActive()));
            else if (!disabled && (mask & PseudoState.HOVERED.mask()) != 0)
                canvas.fillRect(r, Brush.solid(p.surfaceHover()));
            if (selected) {
                float segStart = c.vertical() ? r.y() - b.y() : r.x() - b.x();
                float segEnd = c.vertical() ? r.maxY() - b.y() : r.maxX() - b.x();
                c.updatePillTarget(segStart, segEnd);
                float pStart = c.indicatorStart();
                float pEnd = c.indicatorEnd();
                float drawStart = Float.isFinite(pStart) ? pStart : segStart;
                float drawEnd = Float.isFinite(pEnd) ? Math.max(drawStart + 2f, pEnd) : segEnd;
                float x = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                        ? b.x() : b.maxX() - 2;
                canvas.fillRect(c.vertical() ? new Rect(x, b.y() + drawStart, 2, drawEnd - drawStart)
                        : new Rect(b.x() + drawStart, b.maxY() - 2, drawEnd - drawStart, 2), Brush.solid(color));
            }
            if (c.dragging && i == c.from) canvas.fillRect(r, Brush.solid(p.selectionFill()));
            var textBox = !c.isClosable(i) ? full : c.vertical()
                    ? new Rect(full.x(), full.y(), full.width(), full.height() - 22)
                    : new Rect(full.x() + (c.rtl() ? 22 : 0), full.y(), full.width() - 22, full.height());
            @Nullable var tabShape = skin.measuredLabel(i);
            canvas.withClip(r.intersect(textBox), clip -> {
                if (item.icon() != null) {
                    float labelExtent = tabShape == null ? 0
                            : c.vertical() ? tabShape.extent().height() : tabShape.extent().width();
                    float total = 14 + (labelExtent > 0 ? 6 + labelExtent : 0);
                    if (c.vertical()) {
                        float start = textBox.centerY() - total / 2;
                        VectorIcons.paint(clip, item.icon(), new Rect(textBox.centerX() - 7, start, 14, 14), color, 1.5f);
                        if (tabShape != null) {
                            Navigation.label(clip, new Rect(textBox.x(), start + 20, textBox.width(), labelExtent), tabShape, color);
                        }
                    } else {
                        float start = textBox.centerX() - total / 2;
                        var iconRect = new Rect(c.rtl() ? textBox.centerX() + total / 2 - 14 : start, textBox.centerY() - 7, 14, 14);
                        VectorIcons.paint(clip, item.icon(), iconRect, color, 1.5f);
                        if (tabShape != null) {
                            float textX = c.rtl() ? start : start + 20;
                            Navigation.label(clip, new Rect(textX, textBox.y(), labelExtent, textBox.height()), tabShape, color);
                        }
                    }
                } else {
                    Navigation.label(clip, textBox, tabShape, color);
                }
            });
            if (c.isClosable(i)) {
                var rect = skin.button(c, full);
                boolean hot = (c.partPseudoStateMask(c.closes.get(i)) & PseudoState.HOVERED.mask()) != 0;
                canvas.withClip(r, clip -> {
                    if (hot) clip.fillRoundedRect(RoundedRect.of(rect, CornerRadii.all(5)), Brush.solid(p.surfaceHover()));
                    VectorIcons.paint(clip, StandardIcon.CLOSE, rect.inset(3, 3), color, 1.4f);
                });
            }
            c.paintBarFocusRing(canvas, r, 5, c.part(i));
        }
        skin.paintDragIndicator(c, canvas, b);
    }

    /// Paints the insertion mark and drag handle for a tab being reordered.
    static <K> void paintDragIndicator(TabsWidget.Skin<K> skin, TabsWidget.Bar<K> c, Canvas canvas, Rect b) {
        if (!c.dragging) return;
        var p = c.theme().palette();
        var view = skin.track(c, b);
        float at = c.starts[c.target + (c.target > c.from ? 1 : 0)] - c.offset;
        float pos = Math.clamp(at, 0, Math.max(0, c.track - 2));
        float x = c.rtl() ? view.maxX() - pos - 2 : view.x() + pos;
        canvas.fillRect(c.vertical() ? new Rect(b.x(), b.y() + pos, b.width(), 2)
                : new Rect(x, b.y(), 2, b.height()), Brush.solid(p.accent()));
        float point = Math.clamp(c.ghost, 0, c.track);
        canvas.fillCircle(c.vertical() ? b.centerX() : c.rtl() ? b.maxX() - point : b.x() + point,
                c.vertical() ? b.y() + point : b.centerY(), 4, Brush.solid(p.accent()));
    }
}
