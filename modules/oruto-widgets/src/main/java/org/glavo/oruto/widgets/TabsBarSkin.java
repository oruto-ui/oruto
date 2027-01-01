package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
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

    /// Uses the largest natural label or custom header widget to size and place the tabs.
    static <K> LayoutMetrics measure(TabsWidget.Skin<K> skin, TabsWidget.Bar<K> c, LayoutContext cx,
                                     BoxConstraints limits, List<@Nullable TextLayoutResult> labels) {
        labels.clear();
        var theme = c.theme();
        boolean vertical = c.vertical();
        float h = theme.height(ControlSize.M);
        float maxBlock = limits.maxBlock(cx.writingMode());
        float headerBlock = Float.isFinite(maxBlock) ? Math.max(h, Math.min(maxBlock, h)) : h;
        float closePad = skin.closeSlotExtent();
        float pad = theme.padding(ControlSize.M);
        float extent = 60;
        int n = c.items().size();
        var mode = cx.writingMode();
        float maxBarInline = limits.maxInline(mode);
        @Nullable LayoutMetrics[] headerMetrics = null;
        for (int index = 0; index < n; index++) {
            var item = c.items().get(index);
            @Nullable Widget header = c.headerWidget(index);
            float itemClose = c.isClosable(index) ? closePad : 0f;
            float natural;
            if (header != null) {
                labels.add(null);
                float maxHeaderInline = c.owner.workspace()
                        ? Math.max(0f, 220f - itemClose - 2f * pad)
                        : Float.isFinite(maxBarInline)
                                ? Math.max(0f, maxBarInline / Math.max(1, n) - itemClose - 8f)
                                : Float.POSITIVE_INFINITY;
                var hm = cx.layout(header, BoxConstraints.fromLogical(mode, 0f, maxHeaderInline, 0f, headerBlock));
                if (headerMetrics == null) headerMetrics = new LayoutMetrics[n];
                headerMetrics[index] = hm;
                float inline = vertical ? hm.height() : hm.width();
                natural = inline + 2f * pad;
                h = Math.max(h, vertical ? hm.width() : hm.height());
            } else {
                @Nullable var shape = c.label(item.label());
                labels.add(shape);
                float inline = shape == null ? item.label().length() * 8f
                        : vertical ? shape.extent().height() : shape.extent().width();
                natural = inline + 2 * pad + (item.icon() == null ? 0 : 20);
            }
            extent = Math.max(extent, natural);
            c.starts[index + 1] = c.starts[index] + Math.clamp(natural + itemClose, 84, 220);
        }
        extent = c.owner.workspace() ? c.starts[n] : extent * labels.size();
        var size = limits.constrain(vertical ? new Size(h, extent) : new Size(extent, h));
        float available = vertical ? size.height() : size.width();
        c.track = c.owner.workspace() && extent > available ? Math.max(0, available - h) : available;
        if (c.owner.workspace()) {
            if (c.pending && c.active >= 0) {
                c.offset = Math.min(c.starts[c.active], Math.max(c.offset, c.starts[c.active + 1] - c.track));
                c.pending = false;
            }
            c.offset = Math.clamp(c.offset, 0, Math.max(0, extent - c.track));
        }
        if (headerMetrics != null) {
            var barRect = new Rect(0f, 0f, size.width(), size.height());
            for (int i = 0; i < n; i++) {
                @Nullable Widget header = c.headerWidget(i);
                @Nullable LayoutMetrics hm = headerMetrics[i];
                if (header == null || hm == null) continue;
                var tab = skin.segment(c, barRect, i);
                float itemClose = c.isClosable(i) ? closePad : 0f;
                float span = Math.max(0f, SkinDrawing.length(c, tab) - itemClose);
                var body = SkinDrawing.slot(c, tab, 0f, span, SkinDrawing.thickness(c, tab));
                cx.place(header,
                        body.centerX() - hm.width() * 0.5f,
                        body.centerY() - hm.height() * 0.5f);
            }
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

    /// Paints visible tab fragments, pill hovers, gliding selection indicator, and independent focus rings.
    static <K> void paint(TabsWidget.Skin<K> skin, TabsWidget.Bar<K> c, Canvas canvas, Rect b) {
        var p = c.theme().palette();
        var view = skin.track(c, b);
        boolean hasSelectedIndicator = false;
        boolean selectedDisabled = false;
        float drawStart = 0f;
        float drawEnd = 0f;
        for (int i = 0; i < c.ids.size(); i++) {
            var item = c.items().get(i);
            var tab = skin.segment(c, b, i);
            var visible = tab.intersect(view);
            if (visible.isEmpty()) continue;
            var part = c.part(i);
            boolean disabled = item.disabled() || c.isEffectivelyDisabled();
            boolean selected = c.selectedKey().equals(item.key());
            var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : p.textSecondary();
            int index = i;
            canvas.withClip(visible, clip -> {
                if (!disabled && (c.isHovered(index) || c.draggedIndex() == index
                        || c.hasPartPseudoState(part, PseudoState.PRESSED))) {
                    var fill = c.draggedIndex() == index ? p.selectionFill()
                            : c.hasPartPseudoState(part, PseudoState.PRESSED) ? p.surfaceActive() : p.surfaceHover();
                    clip.fillRoundedRect(SkinDrawing.rounded(tab.inset(2, 3), SkinDrawing.thickness(c, tab) / 2),
                            Brush.solid(fill));
                }
                if (c.headerWidget(index) == null) {
                    float span = Math.max(0, SkinDrawing.length(c, tab) - (c.isClosable(index) ? 22 : 0));
                    var body = SkinDrawing.slot(c, tab, 0, span, SkinDrawing.thickness(c, tab));
                    SkinDrawing.content(c, clip, body, skin.measuredLabel(index), item.icon(), null, 14,
                            DefaultSkinDrawing.ICON_GAP, DefaultSkinDrawing.ICON_STROKE, ink);
                }
                if (c.isClosable(index)) {
                    var close = skin.button(c, tab);
                    if (!disabled && c.hasPartPseudoState(c.closePart(index), PseudoState.HOVERED)) {
                        clip.fillRoundedRect(SkinDrawing.rounded(close, 10), Brush.solid(p.surfaceActive()));
                    }
                    VectorIcons.paint(clip, StandardIcon.CLOSE, close.inset(3, 3), ink, 1.6f);
                }
            });
            if (selected) {
                var inner = tab.inset(6, 6);
                float segStart = c.vertical() ? inner.y() - b.y() : inner.x() - b.x();
                float segEnd = c.vertical() ? inner.maxY() - b.y() : inner.maxX() - b.x();
                if (segEnd < segStart) segEnd = segStart;
                c.updatePillTarget(segStart, segEnd);
                float pStart = c.indicatorStart();
                float pEnd = c.indicatorEnd();
                drawStart = Float.isFinite(pStart) ? pStart : segStart;
                drawEnd = Float.isFinite(pEnd) ? Math.max(drawStart + 2.5f, pEnd) : segEnd;
                hasSelectedIndicator = true;
                selectedDisabled = disabled;
            }
            DefaultSkinDrawing.focus(c, canvas, visible, tab, 8, part);
        }
        if (hasSelectedIndicator) {
            boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
            float span = Math.max(0f, drawEnd - drawStart);
            var bar = c.isVerticalWriting()
                    ? new Rect(reverse ? b.x() : b.maxX() - 2.5f, b.y() + drawStart, 2.5f, span)
                    : new Rect(b.x() + drawStart, b.maxY() - 2.5f, span, 2.5f);
            var barColor = selectedDisabled ? p.textDisabled() : p.accent();
            canvas.withClip(view, clip -> clip.fillRoundedRect(SkinDrawing.rounded(bar, 1.25f), Brush.solid(barColor)));
        }
        if (c.draggedIndex() >= 0) skin.paintDragIndicator(c, canvas, b);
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
