package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Computes clipped popup window placement, scrolling row slots, and cascading submenu flyout panels for {@link PopupChoice}.
@NotNullByDefault
final class PopupChoiceLayout {
    /// Padding along the row stacking axis.
    static final float PANEL_PADDING = 4f;
    /// Distance between adjacent cascading submenu panels.
    static final float SUBMENU_GAP = 2f;
    /// Height of a separator slot inside the popup list.
    static final float SEPARATOR_EXTENT = 9f;

    /// Visible row slot paired with its item index.
    @NotNullByDefault
    record RowSlot(int index, Rect rect) {}

    /// One popup or cascading submenu panel paired with its visible row slots.
    @NotNullByDefault
    record Panel(Rect box, @Unmodifiable List<RowSlot> rows) {}

    /// Utility class.
    private PopupChoiceLayout() {}

    /// Returns inline advance of a shaped label with an 8dp-per-character fallback.
    static float inlineSize(String text, @Nullable TextLayoutResult layout, boolean vertical) {
        return layout == null ? text.length() * 8f : vertical ? layout.extent().height() : layout.extent().width();
    }

    /// Computes live world and enclosing clip bounds without relying on a stale hit snapshot.
    static <C extends PopupChoice<C>> Rect[] worldAndClip(C c, Rect b) {
        @Nullable var g = c.layoutGeometry();
        if (g == null) {
            var hit = c.currentHitEntry();
            return new Rect[]{hit.worldBounds(), hit.clipBounds()};
        }
        var own = g.snappedLogicalBounds();
        double x = own.x(), y = own.y();
        @Nullable Widget root = c;
        var clips = new ArrayList<Widget>();
        for (@Nullable var p = c.parent(); p != null; p = p.parent()) {
            root = p;
            if (p.isViewportClipBoundary()) {
                @Nullable var pg = p.layoutGeometry();
                if (pg == null) {
                    var hit = c.currentHitEntry();
                    return new Rect[]{hit.worldBounds(), hit.clipBounds()};
                }
                var pb = pg.snappedLogicalBounds();
                x += pb.x();
                y += pb.y();
                if (p instanceof ScrollViewWidget sv) {
                    x -= sv.scrollX();
                    y -= sv.scrollY();
                } else if (p instanceof VirtualListWidget<?> vl) {
                    y -= vl.localScrollOffset();
                }
                clips.add(p);
            } else if (p instanceof BoxWidget box && box.clipContent()) {
                clips.add(p);
            }
        }
        @Nullable var rootGeo = Objects.requireNonNull(root).layoutGeometry();
        if (rootGeo == null) {
            var hit = c.currentHitEntry();
            return new Rect[]{hit.worldBounds(), hit.clipBounds()};
        }
        var rootBounds = rootGeo.snappedLogicalBounds();
        var clip = new Rect(0, 0, rootBounds.width(), rootBounds.height());
        for (var clipper : clips) {
            @Nullable var cg = clipper.layoutGeometry();
            if (cg == null) continue;
            var cb = cg.snappedLogicalBounds();
            double cx = cb.x(), cy = cb.y();
            for (@Nullable var ap = clipper.parent(); ap != null; ap = ap.parent()) {
                if (!ap.isViewportClipBoundary()) continue;
                @Nullable var ag = ap.layoutGeometry();
                if (ag == null) break;
                var ab = ag.snappedLogicalBounds();
                cx += ab.x();
                cy += ab.y();
                if (ap instanceof ScrollViewWidget sv) {
                    cx -= sv.scrollX();
                    cy -= sv.scrollY();
                } else if (ap instanceof VirtualListWidget<?> vl) {
                    cy -= vl.localScrollOffset();
                }
            }
            clip = clip.intersect(new Rect((float) cx, (float) cy, cb.width(), cb.height()));
        }
        return new Rect[]{new Rect((float) x, (float) y, b.width(), b.height()), clip};
    }

    /// Computes preferred panel width for one menu level.
    static <C extends PopupChoice<C>> float preferredWidth(C c, int parent, Rect b, boolean vertical) {
        @Nullable var s = c.popupSkin();
        @Nullable Point anchor = c.anchor();
        float width = s != null ? s.minPanelWidth(c, parent, b, vertical)
                : c.combo ? Math.max(140f, b.width()) : 156f;
        float maxW = s != null ? s.maxPanelWidth(c) : Float.POSITIVE_INFINITY;
        if (!c.combo && parent == -1 && anchor == null) {
            width = Math.max(width, vertical ? b.height() : b.width());
        }
        float leading = s != null ? s.leadingGutter(c, parent) : c.hasLeadingIndicator(parent) ? 28f : 12f;
        boolean branches = c.hasBranchItem(parent);
        for (int i = 0; i < c.labels.size(); i++) {
            if (c.parentIndex(i) != parent || c.separator(i)) continue;
            String text = c.labelAt(i);
            float trailing = s != null ? s.trailingGutter(c, branches, i) : branches ? 26f : 12f;
            String shortcut = c.hint(i);
            if (!shortcut.isEmpty()) {
                trailing = Math.max(trailing, trailing + 24f + inlineSize(shortcut, c.hintLabel(shortcut), vertical));
            }
            float inlineWidth;
            if (c.hasCustomContentAt(i)) {
                float measured = vertical ? c.customRowHeight(i) : c.customRowWidth(i);
                if (Float.isFinite(measured)) {
                    inlineWidth = measured;
                } else {
                    @Nullable var shaped = s != null ? s.measureItemLabel(c, text) : c.menuItemLabel(text);
                    inlineWidth = inlineSize(text, shaped, vertical);
                }
            } else {
                @Nullable var shaped = s != null ? s.measureItemLabel(c, text) : c.menuItemLabel(text);
                inlineWidth = inlineSize(text, shaped, vertical);
            }
            width = Math.max(width, leading + inlineWidth + trailing);
        }
        return Math.min(maxW, width);
    }

    /// Fits the root popup panel within the enclosing clip, flipping to the opposite side when needed.
    static <C extends PopupChoice<C>> Rect popup(C c, Rect b) {
        var bounds = worldAndClip(c, b);
        var world = bounds[0];
        var clip = bounds[1];
        @Nullable Point anchor = c.anchor();
        boolean v = c.environment().get(Environment.WRITING_MODE).isVertical();
        float x = world.x() + (anchor == null ? 0 : anchor.x());
        float y = world.y() + (anchor == null ? 0 : anchor.y());
        float edge = v ? x : y;
        float gap = c.isMenuBarItem() ? 2f : 4f;
        float start = edge + (anchor == null ? (v ? b.width() : b.height()) + gap : 0);
        float after = (v ? clip.maxX() : clip.maxY()) - start;
        float before = edge - (v ? clip.x() : clip.y()) - gap;
        float pad = c.activePanelPadding();
        float total = pad * 2;
        for (int i = 0; i < c.rootCount(); i++) total += c.rowExtent(i);
        float available = Math.max(c.theme().height(ControlSize.M), Math.max(after, before));
        float extent = Math.min(total, available);
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float pos = (reverse ? before >= extent || before > after : after < extent) ? edge - extent - gap : start;
        float prefW = preferredWidth(c, -1, b, v);
        float w = Math.max(0, Math.min(clip.width(), v ? extent : prefW));
        float h = Math.max(0, Math.min(clip.height(), v ? prefW : extent));
        if (!v && anchor == null && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL) {
            x = world.maxX() - w;
        }
        float px = Math.max(clip.x(), Math.min(v ? pos : x, clip.maxX() - w));
        float py = Math.max(clip.y(), Math.min(v ? y : pos, clip.maxY() - h));
        return new Rect(px - world.x(), py - world.y(), w, h);
    }

    /// Computes visible row rectangles and updates scroll bounds using actual row and separator heights.
    static <C extends PopupChoice<C>> List<RowSlot> visibleRows(C c, Rect panel) {
        var mode = c.environment().get(Environment.WRITING_MODE);
        boolean v = mode.isVertical();
        float pad = c.activePanelPadding();
        float panelExtent = v ? panel.width() : panel.height();
        float contentExtent = Math.max(1, panelExtent - pad * 2);
        float tail = 0;
        int maxFirst = Math.max(0, c.rootCount() - 1);
        for (int i = c.rootCount() - 1; i >= 0; i--) {
            float size = c.rowExtent(i);
            if (i < c.rootCount() - 1 && tail + size > contentExtent + 0.5f) break;
            tail += size;
            maxFirst = i;
        }
        c.lastMaxFirst = maxFirst;
        float acc = 0;
        int count = 0;
        for (int i = 0; i < c.rootCount(); i++) {
            float size = c.rowExtent(i);
            if (count > 0 && acc + size > contentExtent + 0.5f) break;
            acc += size;
            count++;
        }
        int visible = Math.max(1, count);
        int active = c.highlightedIndex();
        if (c.scrollIndex < 0) c.scrollIndex = Math.clamp(c.rootIndex(active) - visible / 2, 0, maxFirst);
        else c.scrollIndex = Math.clamp(c.scrollIndex, 0, maxFirst);
        if (c.ensureActiveVisible() && active >= 0) {
            int selectedRoot = c.rootIndex(active);
            if (selectedRoot < c.scrollIndex) c.scrollIndex = selectedRoot;
            float span = 0;
            for (int i = c.scrollIndex; i <= selectedRoot; i++) span += c.rowExtent(i);
            while (c.scrollIndex < selectedRoot && span > contentExtent + 0.5f) {
                span -= c.rowExtent(c.scrollIndex++);
            }
            c.scrollIndex = Math.clamp(c.scrollIndex, 0, maxFirst);
            c.clearEnsureActiveVisible();
        }
        var out = new ArrayList<RowSlot>(visible);
        float offset = 0;
        boolean reverse = mode == WritingMode.VERTICAL_RL;
        for (int i = c.scrollIndex; i < c.rootCount(); i++) {
            float size = c.rowExtent(i);
            if (!out.isEmpty() && offset + size > contentExtent + 0.5f) break;
            float d = reverse ? panelExtent - pad - offset - size : pad + offset;
            var area = v ? new Rect(panel.x() + d, panel.y(), size, panel.height())
                    : new Rect(panel.x(), panel.y() + d, panel.width(), size);
            out.add(new RowSlot(i, area));
            offset += size;
        }
        c.setLastVisibleCount(Math.max(1, out.size()));
        return out;
    }

    /// Computes cascading flyout panel geometry shared by painting and hit testing.
    static <C extends PopupChoice<C>> @Unmodifiable List<Panel> panels(C c, Rect b, Rect root) {
        var rows = visibleRows(c, root);
        var first = new Panel(root, List.copyOf(rows));
        int active = c.highlightedIndex();
        if (c.parentIndex(active) < 0) return List.of(first);
        var levels = new ArrayList<Panel>();
        levels.add(first);
        var bounds = worldAndClip(c, b);
        var world = bounds[0];
        var clip = bounds[1];
        var mode = c.environment().get(Environment.WRITING_MODE);
        boolean vertical = mode.isVertical(), reverse = mode == WritingMode.VERTICAL_RL;
        for (var anchor : rows) {
            if (!c.inPath(anchor.index()) || anchor.index() == active) continue;
            for (int parent = anchor.index(); parent != active;) {
                float extent = 0;
                int next = -1;
                for (int i = 0; i < c.ids.size(); i++) if (c.parentIndex(i) == parent) {
                    extent += c.rowExtent(i);
                    if (c.inPath(i)) next = i;
                }
                var row = anchor.rect();
                float inline = preferredWidth(c, parent, b, vertical);
                float pad = c.activePanelPadding();
                float total = extent + 2 * pad;
                float w = Math.min(vertical ? total : inline, clip.width());
                float h = Math.min(vertical ? inline : total, clip.height());
                float x, y;
                if (vertical) {
                    x = world.x() + (reverse ? row.maxX() + pad - w : row.x() - pad);
                    y = world.y() + row.maxY() + SUBMENU_GAP;
                    if (y + h > clip.maxY()) y = world.y() + row.y() - h - SUBMENU_GAP;
                } else {
                    float left = world.x() + row.x() - w - SUBMENU_GAP;
                    float right = world.x() + row.maxX() + SUBMENU_GAP;
                    boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                    boolean openLeft = rtl ? left >= clip.x() : right + w > clip.maxX();
                    x = openLeft ? left : right;
                    y = world.y() + row.y() - pad;
                }
                x = Math.max(clip.x(), Math.min(x, clip.maxX() - w)) - world.x();
                y = Math.max(clip.y(), Math.min(y, clip.maxY() - h)) - world.y();
                var panel = new Rect(x, y, w, h);
                var children = new ArrayList<RowSlot>();
                float offset = pad;
                for (int i = 0; i < c.ids.size(); i++) if (c.parentIndex(i) == parent) {
                    float step = c.rowExtent(i);
                    var region = vertical ? new Rect(reverse ? panel.maxX() - offset - step : x + offset, y, step, h)
                            : new Rect(x, y + offset, w, step);
                    var child = new RowSlot(i, region);
                    children.add(child);
                    if (i == next) anchor = child;
                    offset += step;
                }
                levels.add(new Panel(panel, List.copyOf(children)));
                if (next < 0) break;
                parent = next;
            }
            break;
        }
        return List.copyOf(levels);
    }
}
