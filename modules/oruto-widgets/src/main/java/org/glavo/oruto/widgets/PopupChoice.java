package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared lookless choice trigger with a transient inline overlay.
@NotNullByDefault
public abstract sealed class PopupChoice<C extends PopupChoice<C>> extends ThemedControl<C> permits ComboBoxWidget, MenuWidget {
    /// Logical order shared by the skin and the item navigator.
    final @Unmodifiable List<String> labels;
    /// Stable part identities survive reopening.
    final @Unmodifiable List<PartId> ids;
    /// Parent for the combobox's option parts.
    private final PartId list = PartId.of("Options");
    /// Distinguishes selectable values from commands.
    final boolean combo;
    /// Current active descendant.
    private int active = -1;
    /// Whether the candidates are visible.
    private boolean expanded;
    /// First visible row index when the list overflows, or -1 to center on open.
    int scrollIndex = -1;
    /// Number of rows fitting in the most recent popup window.
    private int lastVisibleCount = 1;
    /// Maximum first row index computed from actual separator and row heights in the last layout.
    int lastMaxFirst;
    /// Whether the next visibleRows layout should adjust scrollIndex to keep active inside the panel.
    private boolean ensureActiveVisible;
    /// Whether the active popup was opened by keyboard interaction.
    private boolean openedByKeyboard;
    /// Prefix accumulated between printable key presses.
    private String prefix = "";
    /// Monotonic timestamp of the last prefix character.
    private long typedAt;
    /// Optional logical popup origin relative to this trigger.
    private @Nullable Point anchor;
    /// Target to restore when invoked from a context region.
    private @Nullable FocusTarget previous;
    /// Preserves the prior target across an outside press immediately followed by reopening in the same dispatch.
    private @Nullable FocusTarget lastDismissedPrevious;

    /// Stores immutable item descriptors and creates per-instance presentation state.
    PopupChoice(List<String> labels, boolean combo) {
        super(new Behavior<>(), new Skin<>());
        this.combo = combo;
        this.labels = List.copyOf(labels);
        ids = labels.stream().map(PartId::of).toList();
    }

    /// Current trigger text.
    abstract String caption();

    /// Current label of the trigger, excluding the disclosure icon.
    public final String displayLabel() { return caption(); }

    /// Text shown without a selection. The standard trigger leaves this empty.
    public final String placeholder() { return ""; }

    /// Whether the popup is open.
    public final boolean isOpen() { return isExpanded(); }

    /// Menu bar triggers use a smaller target than standalone triggers.
    public final ControlSize size() { return isMenuBarItem() ? ControlSize.S : ControlSize.M; }

    /// Trigger color family.
    public final ControlVariant variant() { return ControlVariant.SECONDARY; }

    /// Menu bar triggers use a quiet surface without a permanent outline.
    public final ControlStyle controlStyle() {
        return isMenuBarItem() ? ControlStyle.QUIET : ControlStyle.OUTLINE;
    }

    /// Applies one validated user intent.
    abstract void choose(int index);

    /// Unavailable entries remain visible.
    boolean disabledAt(int i) { return false; }

    /// Whether an entry carries destructive semantic emphasis.
    boolean destructiveAt(int i) { return false; }

    /// Separators are noninteractive.
    boolean separator(int i) { return false; }

    /// Optional accelerator label.
    String hint(int i) { return ""; }

    /// The selected index, or -1 for commands.
    int selectedIndex() { return -1; }

    /// Returns the live display label for entry {@code index}.
    String labelAt(int index) { return labels.get(index); }

    /// Current highlight, separate from the accepted selection.
    public final int highlightedIndex() { return active; }

    /// Committed visibility intent.
    public final boolean isExpanded() { return expanded; }

    /// The open list remains inside ancestor clips.
    @Override public final boolean isOverlay() { return expanded; }

    /// The outer trigger is the single tab stop.
    @Override public final boolean isTabStop(@Nullable PartId part) { return part == null; }

    /// Dismisses without taking focus from the new target.
    @Override public final void onOutsidePress() { dismiss(false); }

    /// Exposes the appropriate role to assistive clients.
    @Override public final SemanticRole semanticRole() { return combo ? SemanticRole.COMBO_BOX : SemanticRole.MENU; }

    /// Maps options to the visible list part.
    @Override public final @Nullable PartId semanticParentPart(PartId part) {
        return combo && part != list ? list : null;
    }

    /// Reports expansion and accepted value independently of transient highlight.
    @Override public final int semanticFlags(@Nullable PartId part) {
        if (part == null) return expanded ? SemanticFlag.EXPANDED.mask() : 0;
        int index = ids.indexOf(part);
        if (index >= 0 && branch(index) && inPath(index) && active != index) return SemanticFlag.EXPANDED.mask();
        if (index >= 0 && checked(index)) return SemanticFlag.CHECKED.mask();
        return combo && index >= 0 && index == selectedIndex() ? SemanticFlag.SELECTED.mask() : 0;
    }

    /// Disabled commands cannot be invoked through alternative input channels.
    @Override public final boolean isPartDisabled(PartId part) {
        int index = ids.indexOf(part);
        return index >= 0 && disabledAt(index);
    }

    /// Expands the current value or the first enabled command.
    public final void open() { open(false, true, null); }

    /// Opens from a contextual pointer.
    final void showAt(Point origin) { open(false, false, origin); }

    /// Opens without committing the initial highlight.
    final void open(boolean last, boolean keyboard, @Nullable Point origin) {
        checkMutation();
        if (expanded || !isMounted() || isDisabled()) return;
        int index = selectedIndex();
        active = index >= 0 ? index : next(last ? 0 : -1, last ? -1 : 1);
        if (active < 0) return;
        var focus = runtime().focusManager();
        if (origin == null) {
            previous = null;
            lastDismissedPrevious = null;
        } else if (previous == null) {
            @Nullable var current = focus.currentFocus();
            if (current != null && current.widget() != this) previous = current;
            else if (current != null && current.widget() == this) previous = lastDismissedPrevious;
            lastDismissedPrevious = null;
        }
        if (!focus.requestFocus(new FocusTarget(this), keyboard)) {
            if (origin == null) previous = null;
            return;
        }
        anchor = origin;
        openedByKeyboard = keyboard;
        scrollIndex = -1;
        ensureActiveVisible = true;
        expanded = true;
        prefix = "";
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Cancels without changing the selected item.
    public final void close() { dismiss(true); }

    /// Releases any interaction lock associated with this popup.
    void onDismiss() {}

    /// Restores document order before tabbing beyond the transient top layer.
    final void leave(boolean reverse) {
        @Nullable FocusTarget originTarget = anchor != null ? previous : null;
        dismiss(false);
        runtime().scheduleAfterCommit(() -> {
            if (!isMounted() || expanded) return;
            var focus = runtime().focusManager();
            @Nullable var target = focus.currentFocus();
            if (target == null || target.widget() != this) return;
            if (originTarget != null) focus.requestFocus(originTarget, true);
            if (reverse) focus.moveFocusPrevious();
            else focus.moveFocusNext();
        });
    }

    /// Returns focus to the originating surface when requested.
    final void dismiss(boolean restore) {
        checkMutation();
        if (!expanded) return;
        expanded = false;
        onDismiss();
        active = -1;
        scrollIndex = -1;
        ensureActiveVisible = false;
        boolean contextual = anchor != null;
        anchor = null;
        if (restore && isMounted()) {
            lastDismissedPrevious = null;
            var focus = runtime().focusManager();
            if (previous == null || !focus.requestFocus(previous, openedByKeyboard)) {
                if (contextual) focus.clearFocus();
                else focus.requestFocus(new FocusTarget(this), openedByKeyboard);
            }
        } else {
            lastDismissedPrevious = previous;
            var kept = previous;
            if (kept != null && isMounted() && !runtime().isClosed()) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive() && lastDismissedPrevious == kept) lastDismissedPrevious = null;
                });
            }
        }
        previous = null;
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// A retired trigger cannot retain another mount's focus.
    @Override protected void onUnmount() {
        expanded = false;
        onDismiss();
        previous = null;
        lastDismissedPrevious = null;
        anchor = null;
        active = -1;
        scrollIndex = -1;
        ensureActiveVisible = false;
        super.onUnmount();
    }

    /// Cyclic command traversal.
    final int next(int from, int delta) {
        int parent = parentIndex(active);
        return Navigation.next(ids.size(), from, delta, i -> parentIndex(i) != parent || disabledAt(i));
    }

    /// Changes only the active descendant and scrolls only when it leaves the visible window.
    final void highlight(int index) {
        highlight(index, true);
    }

    /// Updates the highlight, optionally scrolling it into view for keyboard traversal.
    final void highlight(int index, boolean ensureVisible) {
        if (index < 0 || active == index) return;
        boolean mayScroll = parentIndex(active) != parentIndex(index);
        active = index;
        if (ensureVisible) {
            ensureActiveVisible = true;
            if (scrollIndex >= 0) {
                int count = Math.max(1, lastVisibleCount);
                mayScroll |= index < scrollIndex || index >= scrollIndex + count;
            }
        }
        markDirty(DirtyDomain.PAINT);
        if (mayScroll) markDirty(DirtyDomain.SEMANTICS);
    }

    /// Re-opens the popup at a new contextual origin while retaining the original focus target.
    final void reshowAt(Point origin) {
        checkMutation();
        if (!isMounted() || isDisabled()) return;
        @Nullable var kept = previous;
        if (expanded) dismiss(false);
        previous = kept;
        open(false, false, origin);
    }

    /// Shifts the visible popup window by whole rows without changing the active highlight.
    final void scrollByRows(int delta) {
        int maxFirst = lastMaxFirst > 0 ? lastMaxFirst : Math.max(0, rootCount() - Math.max(1, lastVisibleCount));
        int current = scrollIndex < 0 ? 0 : scrollIndex;
        int next = Math.clamp(current + delta, 0, maxFirst);
        if (next == current && scrollIndex >= 0) return;
        scrollIndex = next;
        ensureActiveVisible = false;
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Accepts a command only while its popup is active.
    final boolean accept(int index) {
        if (!expanded || index < 0 || disabledAt(index)) return false;
        if (branch(index)) return enter(index);
        close();
        choose(index);
        return true;
    }

    /// Consecutive characters refine a match. Repeated initials cycle between matches.
    final void search(String text, long time) {
        if (!expanded) open();
        if (!expanded) return;
        String lower = text.toLowerCase(Locale.ROOT);
        boolean fresh = prefix.isEmpty() || time - typedAt > 750_000_000L || time < typedAt || prefix.equals(lower);
        prefix = fresh ? lower : prefix + lower;
        typedAt = time;
        for (int i = 0; i < labels.size(); i++) {
            int index = (active + i + (fresh ? 1 : 0)) % labels.size();
            if (parentIndex(index) == parentIndex(active) && !disabledAt(index) && labelAt(index).toLowerCase(Locale.ROOT).startsWith(prefix)) {
                highlight(index);
                return;
            }
        }
    }

    /// Reports whether the trigger belongs to a menu bar.
    public boolean isMenuBarItem() { return false; }

    /// Bar titles and their commands use the same desktop font size scaled by {@link Environment#TEXT_SCALE}.
    final float menuFontSize() {
        float base = isMenuBarItem() ? theme().fontSize(ControlSize.S) + 1f : theme().fontSize(ControlSize.M);
        return org.glavo.oruto.core.environment.ScaledMetric.scale(environment(), base);
    }

    /// Shapes text in the current writing mode, reusing cached layouts while font and mode match.
    private @Nullable Environment labelEnv;
    private float labelFontSize = Float.NaN;
    private final Map<String, TextLayoutResult> labelCache = new HashMap<>();
    private float hintFontSize = Float.NaN;
    private final Map<String, TextLayoutResult> hintCache = new HashMap<>();

    final @Nullable TextLayoutResult label(String text, float fontSize) {
        var env = environment();
        if (env != labelEnv) {
            labelEnv = env;
            labelCache.clear();
            hintCache.clear();
            labelFontSize = Float.NaN;
            hintFontSize = Float.NaN;
        }
        return shape(text, 0, env.get(Environment.WRITING_MODE), fontSize);
    }

    final @Nullable TextLayoutResult menuItemLabel(String text) {
        float size = menuFontSize();
        var env = environment();
        if (env != labelEnv || Float.compare(labelFontSize, size) != 0) {
            labelEnv = env;
            labelCache.clear();
            if (Float.compare(labelFontSize, size) != 0) labelFontSize = size;
            else {
                hintCache.clear();
                hintFontSize = Float.NaN;
            }
        }
        @Nullable var cached = labelCache.get(text);
        if (cached != null) return cached;
        @Nullable var shaped = shape(text, 0, env.get(Environment.WRITING_MODE), size);
        if (shaped != null) labelCache.put(text, shaped);
        return shaped;
    }

    final @Nullable TextLayoutResult hintLabel(String text) {
        float size = org.glavo.oruto.core.environment.ScaledMetric.scale(environment(), theme().fontSize(ControlSize.S));
        var env = environment();
        if (env != labelEnv || Float.compare(hintFontSize, size) != 0) {
            labelEnv = env;
            hintCache.clear();
            if (Float.compare(hintFontSize, size) != 0) hintFontSize = size;
            else {
                labelCache.clear();
                labelFontSize = Float.NaN;
            }
        }
        @Nullable var cached = hintCache.get(text);
        if (cached != null) return cached;
        @Nullable var shaped = shape(text, 0, env.get(Environment.WRITING_MODE), size);
        if (shaped != null) hintCache.put(text, shaped);
        return shaped;
    }

    /// Shared input policy independent of popup appearance.
    @NotNullByDefault
    private static final class Behavior<C extends PopupChoice<C>> implements ControlBehavior<C> {
        /// Presses are resolved by stable part identity; hover never recenters the scroll window.
        @Override public void pointer(C c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            var action = event.action();
            if (event.button() > 1 && (action == PointerAction.DOWN || action == PointerAction.UP)) return;
            if (action == PointerAction.SCROLL) {
                if (!c.isExpanded()) return;
                float delta = c.environment().get(Environment.WRITING_MODE).isVertical()
                        ? (event.scrollDeltaX() != 0 ? event.scrollDeltaX() : event.scrollDeltaY())
                        : event.scrollDeltaY();
                if (delta == 0) return;
                float step = c.theme().height(ControlSize.M);
                int rows = Math.round(delta / step);
                if (rows == 0) rows = delta > 0 ? 1 : -1;
                c.scrollByRows(rows);
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            @Nullable var part = cx.targetPartId();
            int i = part == null ? -1 : c.ids.indexOf(part);
            if (action == PointerAction.MOVE && i >= 0 && !c.disabledAt(i)) {
                if (c.branch(i)) c.enter(i);
                else c.highlight(i, false);
            }
            if (action != PointerAction.DOWN) return;
            if (part != null) c.accept(i);
            else if (c.isExpanded()) c.close();
            else c.open(false, false, null);
        }

        /// Arrow keys move the active descendant without changing the value.
        @Override public void key(C c, RoutedEventContext<KeyEvent> cx) {
            var event = cx.event();
            if (event.action() == KeyAction.UP) return;
            int active = c.highlightedIndex();
            switch (event.physicalKey()) {
                case TAB -> {
                    if (!c.isExpanded()) return;
                    c.leave((event.modifiersMask() & KeyEvent.SHIFT) != 0);
                }
                case ESCAPE -> { if (!c.isExpanded()) return; if (!c.back()) c.close(); }
                case LEFT -> { if (!c.back() && !c.sibling(-1)) return; }
                case RIGHT -> { if (!c.enter(active) && !c.sibling(1)) return; }
                case ENTER, SPACE -> { if (c.isExpanded()) c.accept(active); else c.open(); }
                case DOWN, UP -> {
                    int delta = event.physicalKey() == PhysicalKey.DOWN ? 1 : -1;
                    if (!c.isExpanded()) c.open(delta < 0, true, null);
                    else c.highlight(c.next(active, delta));
                }
                case HOME, END -> {
                    boolean last = event.physicalKey() == PhysicalKey.END;
                    if (!c.isExpanded()) c.open(last, true, null);
                    c.highlight(c.next(last ? 0 : -1, last ? -1 : 1));
                }
                default -> {
                    @Nullable var text = event.text();
                    if (text == null || text.isBlank() || (event.modifiersMask() & ~KeyEvent.SHIFT) != 0) return;
                    c.search(text, event.timestampNanos());
                }
            }
            cx.preventDefault();
        }

        /// Commands and options use the same validation as physical input.
        @Override public boolean perform(C c, @Nullable PartId id, SemanticAction action, @Nullable Object argument) {
            if (action != SemanticAction.CLICK) return false;
            if (id != null) return c.accept(c.ids.indexOf(id));
            if (c.isExpanded()) c.close(); else c.open();
            return true;
        }
    }

    /// Padding along the row stacking axis.
    private static final float PANEL_PADDING = 4f;
    /// Distance between adjacent panels.
    private static final float SUBMENU_GAP = 2f;
    /// Height of a separator slot inside the popup list.
    private static final float SEPARATOR_EXTENT = 9f;

    /// Computes live world and enclosing clip bounds without relying on a stale hit snapshot.
    private Rect[] worldAndClip(Rect b) {
        @Nullable var g = layoutGeometry();
        if (g == null) {
            var hit = hitEntry();
            return new Rect[]{hit.worldBounds(), hit.clipBounds()};
        }
        // LayoutGeometry bounds are relative to the nearest viewport clip boundary, not the direct parent.
        var own = g.snappedLogicalBounds();
        double x = own.x(), y = own.y();
        @Nullable org.glavo.oruto.core.component.Widget root = this;
        var clips = new ArrayList<org.glavo.oruto.core.component.Widget>();
        for (@Nullable var p = parent(); p != null; p = p.parent()) {
            root = p;
            if (p.isViewportClipBoundary()) {
                @Nullable var pg = p.layoutGeometry();
                if (pg == null) {
                    var hit = hitEntry();
                    return new Rect[]{hit.worldBounds(), hit.clipBounds()};
                }
                var pb = pg.snappedLogicalBounds();
                x += pb.x();
                y += pb.y();
                if (p instanceof org.glavo.oruto.core.widgets.ScrollViewWidget sv) {
                    x -= sv.scrollX();
                    y -= sv.scrollY();
                } else if (p instanceof org.glavo.oruto.core.widgets.VirtualListWidget<?> vl) {
                    y -= vl.localScrollOffset();
                }
                clips.add(p);
            } else if (p instanceof org.glavo.oruto.core.widgets.BoxWidget box && box.clipContent()) {
                clips.add(p);
            }
        }
        @Nullable var rootGeo = Objects.requireNonNull(root).layoutGeometry();
        if (rootGeo == null) {
            var hit = hitEntry();
            return new Rect[]{hit.worldBounds(), hit.clipBounds()};
        }
        var rootBounds = rootGeo.snappedLogicalBounds();
        var clip = new Rect(0, 0, rootBounds.width(), rootBounds.height());
        for (var c : clips) {
            @Nullable var cg = c.layoutGeometry();
            if (cg == null) continue;
            var cb = cg.snappedLogicalBounds();
            double cx = cb.x(), cy = cb.y();
            for (@Nullable var ap = c.parent(); ap != null; ap = ap.parent()) {
                if (!ap.isViewportClipBoundary()) continue;
                @Nullable var ag = ap.layoutGeometry();
                if (ag == null) break;
                var ab = ag.snappedLogicalBounds();
                cx += ab.x();
                cy += ab.y();
                if (ap instanceof org.glavo.oruto.core.widgets.ScrollViewWidget sv) {
                    cx -= sv.scrollX();
                    cy -= sv.scrollY();
                } else if (ap instanceof org.glavo.oruto.core.widgets.VirtualListWidget<?> vl) {
                    cy -= vl.localScrollOffset();
                }
            }
            clip = clip.intersect(new Rect((float) cx, (float) cy, cb.width(), cb.height()));
        }
        return new Rect[]{new Rect((float) x, (float) y, b.width(), b.height()), clip};
    }

    /// Returns this control typed as `C` for skin hook dispatch.
    @SuppressWarnings("unchecked")
    private C self() {
        return (C) this;
    }

    /// Returns the active popup skin when derived from `PopupChoice.Skin`.
    private @Nullable Skin<C> popupSkin() {
        return skin() instanceof Skin<C> s ? s : null;
    }

    /// Default row height excluding separators.
    float defaultRowExtent() {
        return combo ? theme().height(ControlSize.M) : Math.max(24f, theme().height(ControlSize.S));
    }

    /// Effective panel padding along the stacking axis.
    private float activePanelPadding() {
        @Nullable var s = popupSkin();
        return s == null ? PANEL_PADDING : s.panelPadding(self());
    }

    /// Logical extent of one row in the popup list.
    private float rowExtent(int index) {
        @Nullable var s = popupSkin();
        if (s != null) return s.rowExtent(self(), index);
        return separator(index) ? SEPARATOR_EXTENT : defaultRowExtent();
    }

    /// Checked siblings share a gutter so their labels stay aligned.
    final boolean hasLeadingIndicator(int parent) {
        if (combo) return true;
        for (int i = 0; i < labels.size(); i++) if (parentIndex(i) == parent && checked(i)) return true;
        return false;
    }

    private boolean hasBranchItem(int parent) {
        for (int i = 0; i < labels.size(); i++) if (parentIndex(i) == parent && branch(i)) return true;
        return false;
    }

    private static float inlineSize(String text, @Nullable TextLayoutResult layout, boolean vertical) {
        return layout == null ? text.length() * 8f : vertical ? layout.extent().height() : layout.extent().width();
    }

    /// Each flyout reserves only the columns used by its own items.
    private float preferredWidth(int parent, Rect b, boolean vertical) {
        @Nullable var s = popupSkin();
        float width = s != null ? s.minPanelWidth(self(), parent, b, vertical)
                : combo ? Math.max(140f, b.width()) : 156f;
        float maxW = s != null ? s.maxPanelWidth(self()) : Float.POSITIVE_INFINITY;
        if (!combo && parent == -1 && anchor == null) width = Math.max(width, vertical ? b.height() : b.width());
        float leading = s != null ? s.leadingGutter(self(), parent) : hasLeadingIndicator(parent) ? 28f : 12f;
        boolean branches = hasBranchItem(parent);
        for (int i = 0; i < labels.size(); i++) {
            if (parentIndex(i) != parent || separator(i)) continue;
            String text = labelAt(i);
            float trailing = s != null ? s.trailingGutter(self(), branches, i) : branches ? 26f : 12f;
            String shortcut = hint(i);
            if (!shortcut.isEmpty()) {
                trailing = Math.max(trailing, (s != null ? s.trailingGutter(self(), branches, i) : branches ? 26f : 12f)
                        + 24f + inlineSize(shortcut, hintLabel(shortcut), vertical));
            }
            @Nullable var shaped = s != null ? s.measureItemLabel(self(), text) : menuItemLabel(text);
            width = Math.max(width, leading + inlineSize(text, shaped, vertical) + trailing);
        }
        return Math.min(maxW, width);
    }

    /// Fits a window of rows within the enclosing clip, flipping to the other side as needed.
    final Rect popup(Rect b) {
        var bounds = worldAndClip(b);
        var world = bounds[0];
        var clip = bounds[1];
        boolean v = environment().get(Environment.WRITING_MODE).isVertical();
        float x = world.x() + (anchor == null ? 0 : anchor.x());
        float y = world.y() + (anchor == null ? 0 : anchor.y());
        float edge = v ? x : y;
        float gap = isMenuBarItem() ? 2f : 4f;
        float start = edge + (anchor == null ? (v ? b.width() : b.height()) + gap : 0);
        float after = (v ? clip.maxX() : clip.maxY()) - start;
        float before = edge - (v ? clip.x() : clip.y()) - gap;
        float pad = activePanelPadding();
        float total = pad * 2;
        for (int i = 0; i < rootCount(); i++) total += rowExtent(i);
        float available = Math.max(theme().height(ControlSize.M), Math.max(after, before));
        float extent = Math.min(total, available);
        boolean reverse = environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float pos = (reverse ? before >= extent || before > after : after < extent) ? edge - extent - gap : start;
        float prefW = preferredWidth(-1, b, v);
        float w = Math.max(0, Math.min(clip.width(), v ? extent : prefW));
        float h = Math.max(0, Math.min(clip.height(), v ? prefW : extent));
        if (!v && anchor == null && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL) {
            x = world.maxX() - w;
        }
        float px = Math.max(clip.x(), Math.min(v ? pos : x, clip.maxX() - w));
        float py = Math.max(clip.y(), Math.min(v ? y : pos, clip.maxY() - h));
        return new Rect(px - world.x(), py - world.y(), w, h);
    }

    /// Visible row slot paired with its item index.
    @NotNullByDefault
    private record RowSlot(int index, Rect rect) {}

    /// Computes visible row rectangles and updates scroll bounds using actual row and separator heights.
    List<RowSlot> visibleRows(Rect panel) {
        var mode = environment().get(Environment.WRITING_MODE);
        boolean v = mode.isVertical();
        float pad = activePanelPadding();
        float panelExtent = v ? panel.width() : panel.height();
        float contentExtent = Math.max(1, panelExtent - pad * 2);
        float tail = 0;
        int maxFirst = Math.max(0, rootCount() - 1);
        for (int i = rootCount() - 1; i >= 0; i--) {
            float size = rowExtent(i);
            if (i < rootCount() - 1 && tail + size > contentExtent + 0.5f) break;
            tail += size;
            maxFirst = i;
        }
        lastMaxFirst = maxFirst;
        float acc = 0;
        int count = 0;
        for (int i = 0; i < rootCount(); i++) {
            float size = rowExtent(i);
            if (count > 0 && acc + size > contentExtent + 0.5f) break;
            acc += size;
            count++;
        }
        int visible = Math.max(1, count);
        if (scrollIndex < 0) scrollIndex = Math.clamp(rootIndex(active) - visible / 2, 0, maxFirst);
        else scrollIndex = Math.clamp(scrollIndex, 0, maxFirst);
        if (ensureActiveVisible && active >= 0) {
            int selectedRoot = rootIndex(active);
            // Adjust scrollIndex against actual row/separator heights so active never scrolls out of view.
            if (selectedRoot < scrollIndex) scrollIndex = selectedRoot;
            float span = 0;
            for (int i = scrollIndex; i <= selectedRoot; i++) span += rowExtent(i);
            while (scrollIndex < selectedRoot && span > contentExtent + 0.5f) {
                span -= rowExtent(scrollIndex++);
            }
            scrollIndex = Math.clamp(scrollIndex, 0, maxFirst);
            ensureActiveVisible = false;
        }
        var out = new ArrayList<RowSlot>(visible);
        float offset = 0;
        boolean reverse = mode == WritingMode.VERTICAL_RL;
        for (int i = scrollIndex; i < rootCount(); i++) {
            float size = rowExtent(i);
            if (!out.isEmpty() && offset + size > contentExtent + 0.5f) break;
            float d = reverse ? panelExtent - pad - offset - size : pad + offset;
            var area = v ? new Rect(panel.x() + d, panel.y(), size, panel.height())
                    : new Rect(panel.x(), panel.y() + d, panel.width(), size);
            out.add(new RowSlot(i, area));
            offset += size;
        }
        lastVisibleCount = Math.max(1, out.size());
        return out;
    }

    /// Identity of the option list.
    final PartId group() { return list; }

    /// Draws text aligned toward the start edge of an area (right-aligned in horizontal RTL).
    protected static void drawStart(Canvas canvas, Rect area, @Nullable TextLayoutResult text,
                                    org.glavo.oruto.base.color.Color ink, boolean vertical, boolean rtl) {
        if (text == null || area.isEmpty()) return;
        float tx = vertical ? area.centerX() - text.extent().width() / 2
                : rtl ? area.maxX() - text.extent().width() : area.x();
        float ty = vertical ? area.y() : area.centerY() - text.extent().height() / 2;
        canvas.withClip(area, c -> c.drawGlyphRuns(text.glyphRuns(), tx, ty, Brush.solid(ink)));
    }

    /// Shared geometry and overlay for command and selection lists. Override `trigger` to restyle the anchor.
    @NotNullByDefault
    public static class Skin<C extends PopupChoice<C>> implements ControlSkin<C> {
        /// Creates a skin with standard menu navigation geometry.
        public Skin() {}

        /// Only standalone triggers reserve space for the longest command.
        @Override public LayoutMetrics measure(C c, LayoutContext cx, BoxConstraints limits) {
            if (c.isMenuBarItem()) {
                var label = c.menuItemLabel(c.caption());
                boolean vertical = cx.writingMode().isVertical();
                float inline = label == null ? c.caption().length() * 8
                        : vertical ? label.extent().height() : label.extent().width();
                float block = c.theme().height(ControlSize.S);
                float padding = switch (c.theme().density()) {
                    case COMPACT -> 8f;
                    case COMFORTABLE -> 10f;
                    case TOUCH -> 12f;
                };
                inline += padding * 2;
                var size = limits.constrain(vertical ? new Size(block, inline) : new Size(inline, block));
                return LayoutMetrics.of(size.width(), size.height());
            }
            float width = 132;
            var mode = c.environment().get(Environment.WRITING_MODE);
            for (int i = 0; i < c.labels.size(); i++) {
                if (c.separator(i)) continue;
                String text = c.labelAt(i) + c.hint(i);
                @Nullable var label = c.menuItemLabel(text);
                float inline = label == null ? text.length() * 8 : mode.isVertical()
                        ? label.extent().height() : label.extent().width();
                width = Math.max(width, inline + 52);
            }
            float h = c.theme().height(ControlSize.M);
            var size = limits.constrain(mode.isVertical() ? new Size(h, width) : new Size(width, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Only visible rows are projected. The scroll window stays stable during pointer hover.
        @Override public @Unmodifiable List<SubPart> subParts(C c, Rect b) {
            if (!c.isExpanded()) return List.of();
            var result = new ArrayList<SubPart>();
            var panel = c.popup(b);
            result.add(new SubPart(c.group(), panel, false, false,
                    c.combo ? SemanticRole.LIST : SemanticRole.GROUP, c.caption(), null, null, null));
            for (var level : c.panels(b, panel)) for (var slot : level.rows()) {
                int i = slot.index();
                if (c.separator(i)) continue;
                result.add(new SubPart(c.ids.get(i), slot.rect(), false, true,
                        c.combo ? SemanticRole.LIST_ITEM : SemanticRole.MENU_ITEM, c.labelAt(i), null, null, null));
            }
            return List.copyOf(result);
        }

        /// Draws the visible trigger before any open panels.
        protected void trigger(C c, Canvas canvas, Rect b) {
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            int mask = c.pseudoStateMask();
            boolean pressed = !disabled && (mask & org.glavo.oruto.core.style.PseudoState.PRESSED.mask()) != 0;
            boolean hover = !disabled && (mask & org.glavo.oruto.core.style.PseudoState.HOVERED.mask()) != 0;
            if (c.isMenuBarItem()) {
                boolean active = pressed || c.isExpanded();
                if (!disabled && (hover || active)) {
                    var chip = RoundedRect.of(b, CornerRadii.all(5));
                    canvas.fillRoundedRect(chip, Brush.solid(active ? p.surfaceActive() : p.surfaceHover()));
                    if (c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST) {
                        canvas.strokeRoundedRect(chip, 1, Brush.solid(active ? p.accent() : p.borderStrong()));
                    }
                }
                var label = c.menuItemLabel(c.caption());
                if (label != null) canvas.withClip(b, clip -> clip.drawGlyphRuns(label.glyphRuns(),
                        b.centerX() - label.extent().width() / 2, b.centerY() - label.extent().height() / 2,
                        Brush.solid(disabled ? p.textDisabled() : p.textPrimary())));
                c.ring(canvas, b, 5, null);
                return;
            }
            var fill = disabled ? p.surfaceSubtle() : pressed ? p.surfaceActive()
                    : hover ? p.surfaceHover() : p.surface();
            var border = c.isExpanded() ? p.accent() : disabled ? p.borderSubtle()
                    : hover ? p.borderStrong() : p.border();
            var trigger = RoundedRect.of(b.x(), b.y(), b.width(), b.height(), 6);
            canvas.fillRoundedRect(trigger, Brush.solid(fill));
            canvas.strokeRoundedRect(trigger, 1, Brush.solid(border));
            var ink = disabled ? p.textDisabled() : p.textPrimary();
            boolean v = c.environment().get(Environment.WRITING_MODE).isVertical();
            boolean rtl = !v && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var icon = v ? new Rect(b.centerX() - 7, b.maxY() - 20, 14, 14)
                    : new Rect(rtl ? b.x() + 8 : b.maxX() - 22, b.centerY() - 7, 14, 14);
            VectorIcons.paint(canvas, c.isExpanded() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                    icon, ink, 1.5f);
            var textRect = v ? new Rect(b.x(), b.y() + 10, b.width(), Math.max(0, b.height() - 34))
                    : new Rect(b.x() + (rtl ? 24 : 10), b.y(), Math.max(0, b.width() - 34), b.height());
            drawStart(canvas, textRect, c.menuItemLabel(c.caption()), ink, v, rtl);
            c.ring(canvas, b, 6, null);
        }

        /// Outer shape shared by the panel and its content clip.
        protected RoundedRect panelShape(C c, Rect panel) {
            return RoundedRect.of(panel, CornerRadii.all(c.theme().metrics().radiusMd()));
        }

        /// Paints the menu surface and its shadow behind all rows.
        protected void paintPanelBackground(C c, Canvas canvas, Rect panel) {
            var shape = panelShape(c, panel);
            canvas.drawShadow(shape, c.theme().metrics().elevationMd());
            canvas.fillRoundedRect(shape, Brush.solid(c.theme().palette().surfaceElevated()));
        }

        /// Padding along the row stacking axis for popup panels.
        protected float panelPadding(C c) { return PANEL_PADDING; }

        /// Height (or width in vertical mode) of a separator slot inside popup panels.
        protected float separatorExtent(C c) { return SEPARATOR_EXTENT; }

        /// Logical extent of row `index` inside popup panels.
        protected float rowExtent(C c, int index) {
            return c.separator(index) ? separatorExtent(c) : c.defaultRowExtent();
        }

        /// Minimum inline width for a popup panel.
        protected float minPanelWidth(C c, int parent, Rect b, boolean vertical) {
            return c.combo ? Math.max(140f, b.width()) : 156f;
        }

        /// Maximum inline width for a popup panel.
        protected float maxPanelWidth(C c) { return Float.POSITIVE_INFINITY; }

        /// Leading gutter reserved before row labels.
        protected float leadingGutter(C c, int parent) {
            return c.hasLeadingIndicator(parent) ? 28f : 12f;
        }

        /// Trailing gutter reserved after row labels (or before shortcut hints).
        protected float trailingGutter(C c, boolean branches, int index) {
            return branches ? 26f : 12f;
        }

        /// Shapes one menu item label for width measurement.
        protected @Nullable TextLayoutResult measureItemLabel(C c, String text) {
            return c.menuItemLabel(text);
        }

        /// Whether `c` is a `ComboBox` selection popup rather than a command `Menu`.
        protected final boolean isComboPopup(C c) { return c.combo; }

        /// Whether row `index` has a submenu flyout.
        protected final boolean isBranchItem(C c, int index) { return c.branch(index); }

        /// Whether row `index` is checked.
        protected final boolean isCheckedItem(C c, int index) { return c.checked(index); }

        /// Whether row `index` is a non-interactive separator.
        protected final boolean isSeparatorItem(C c, int index) { return c.separator(index); }

        /// Whether row `index` is disabled.
        protected final boolean isDisabledItem(C c, int index) { return c.disabledAt(index); }

        /// Whether row `index` is the currently accepted selection.
        protected final boolean isSelectedItem(C c, int index) {
            return c.checked(index) || (c.combo && index == c.selectedIndex());
        }

        /// Whether row `index` is currently highlighted (or an open submenu ancestor).
        protected final boolean isActiveItem(C c, int index) { return c.inPath(index); }

        /// Display label of row `index`.
        protected final String itemLabel(C c, int index) { return c.labelAt(index); }

        /// Optional shortcut hint of row `index`.
        protected final String itemHint(C c, int index) { return c.hint(index); }

        /// Shapes a shortcut hint label.
        protected final @Nullable TextLayoutResult itemHintLayout(C c, String shortcut) {
            return c.hintLabel(shortcut);
        }

        /// Measures inline advance of a shaped label with an 8dp/char fallback.
        protected static float textInlineSize(String text, @Nullable TextLayoutResult layout, boolean vertical) {
            return inlineSize(text, layout, vertical);
        }

        /// Draws text aligned toward the start edge of an area (right-aligned in horizontal RTL).
        protected static void drawStartText(Canvas canvas, Rect area, @Nullable TextLayoutResult text,
                                            org.glavo.oruto.base.color.Color ink, boolean vertical, boolean rtl) {
            drawStart(canvas, area, text, ink, vertical, rtl);
        }

        /// Paints one popup separator row.
        protected void paintSeparator(C c, Canvas canvas, Rect r, boolean vertical) {
            var line = vertical ? new Rect(r.centerX() - 0.5f, r.y() + 10, 1, Math.max(0, r.height() - 20))
                    : new Rect(r.x() + 10, r.centerY() - 0.5f, Math.max(0, r.width() - 20), 1);
            canvas.fillRect(line, Brush.solid(c.theme().palette().borderSubtle()));
        }

        /// Paints row indicators, label, and shortcut hint after `paintRowBackground`.
        protected void paintRowContent(C c, Canvas canvas, Rect r, int i, boolean vertical, boolean rtl,
                                       float lead, boolean active, boolean selected, boolean disabled) {
            var p = c.theme().palette();
            boolean destructive = c.destructiveAt(i);
            var ink = disabled ? p.textDisabled() : destructive ? p.negative() : p.textPrimary();
            if (c.branch(i)) {
                var arrow = vertical ? StandardIcon.CHEVRON_DOWN
                        : rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT;
                var icon = vertical ? new Rect(r.centerX() - 7, r.maxY() - 20, 14, 14)
                        : new Rect(rtl ? r.x() + 6 : r.maxX() - 20, r.centerY() - 7, 14, 14);
                VectorIcons.paint(canvas, arrow, icon, disabled || active || destructive ? ink : p.textSecondary(), 1.5f);
            }
            if (selected) {
                var checkRect = vertical
                        ? new Rect(r.centerX() - 7, r.y() + 6, 14, 14)
                        : new Rect(rtl ? r.maxX() - 22 : r.x() + 8, r.centerY() - 7, 14, 14);
                VectorIcons.paint(canvas, StandardIcon.CHECK, checkRect, destructive && !disabled ? p.negative() : p.accent(), 1.7f);
            }
            String shortcut = c.hint(i);
            float trailing = c.branch(i) ? 24f : 12f;
            if (!shortcut.isEmpty()) {
                var hint = c.hintLabel(shortcut);
                float size = inlineSize(shortcut, hint, vertical);
                var area = vertical ? new Rect(r.x(), r.maxY() - trailing - size, r.width(), size)
                        : new Rect(rtl ? r.x() + trailing : r.maxX() - trailing - size, r.y(), size, r.height());
                var hintInk = disabled ? p.textDisabled() : destructive ? p.negative() : p.textSecondary();
                drawStart(canvas, area, hint, hintInk, vertical, rtl);
                trailing += size + 24;
            }
            var labelArea = vertical
                    ? new Rect(r.x(), r.y() + lead, r.width(), Math.max(0, r.height() - lead - trailing))
                    : new Rect(r.x() + (rtl ? trailing : lead), r.y(),
                            Math.max(0, r.width() - lead - trailing), r.height());
            drawStart(canvas, labelArea, c.menuItemLabel(c.labelAt(i)), ink, vertical, rtl);
        }

        /// Paints the panel outline after the clipped rows.
        protected void paintPanelBorder(C c, Canvas canvas, RoundedRect shape, float scale) {
            canvas.strokeRoundedRect(shape, 1 / scale, Brush.solid(c.theme().palette().borderSubtle()));
        }

        /// Paints a row before its indicator, label and shortcut.
        protected void paintRowBackground(C c, Canvas canvas, Rect row, int itemIndex,
                                          boolean active, boolean selected, boolean disabled) {
            if (!active) return;
            var p = c.theme().palette();
            var pill = RoundedRect.of(c.isVerticalWriting() ? row.inset(1, 4) : row.inset(4, 1), CornerRadii.all(5));
            canvas.fillRoundedRect(pill, Brush.solid(p.selectionFill()));
            if (c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST) {
                canvas.strokeRoundedRect(pill, 1, Brush.solid(p.accent()));
            }
        }

        /// Context commands have only an overlay, without a permanent trigger.
        @Override public void paint(C c, Canvas canvas, Rect b, float scale) {
            if (!b.isEmpty()) trigger(c, canvas, b);
            if (!c.isExpanded()) return;
            var p = c.theme().palette();
            var mode = c.environment().get(Environment.WRITING_MODE);
            boolean v = mode.isVertical();
            boolean rtl = !v && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            boolean reverse = mode == WritingMode.VERTICAL_RL;
            float pad = panelPadding(c);
            for (var level : c.panels(b, c.popup(b))) {
                var box = level.box();
                var rows = level.rows();
                int parent = rows.isEmpty() ? -1 : c.parentIndex(rows.getFirst().index());
                float lead = leadingGutter(c, parent);
                var shape = panelShape(c, box);
                paintPanelBackground(c, canvas, box);
                canvas.withClip(shape, clip -> {
                    for (var slot : rows) {
                        int i = slot.index();
                        var r = slot.rect();
                        if (c.separator(i)) {
                            paintSeparator(c, clip, r, v);
                            continue;
                        }
                        boolean active = c.inPath(i);
                        boolean selected = isSelectedItem(c, i);
                        boolean disabled = c.disabledAt(i);
                        paintRowBackground(c, clip, r, i, active, selected, disabled);
                        paintRowContent(c, clip, r, i, v, rtl, lead, active, selected, disabled);
                    }
                    if (!rows.isEmpty() && c.parentIndex(rows.getFirst().index()) < 0 && c.rootCount() > rows.size()) {
                        float total = c.rootCount();
                        float track = Math.max(0, (v ? box.width() : box.height()) - 2 * pad);
                        float thumb = Math.min(track, Math.max(18f, track * rows.size() / total));
                        float frac = (float) Math.max(0, c.scrollIndex) / Math.max(1, c.lastMaxFirst);
                        float pos = pad + (reverse ? 1f - frac : frac) * Math.max(0, track - thumb);
                        var bar = v ? RoundedRect.of(box.x() + pos, box.maxY() - 4, thumb, 3, 1.5f)
                                : RoundedRect.of(rtl ? box.x() + 1 : box.maxX() - 4, box.y() + pos, 3, thumb, 1.5f);
                        clip.fillRoundedRect(bar, Brush.solid(p.borderStrong()));
                    }
                });
                paintPanelBorder(c, canvas, shape, scale);
            }
        }
    }

    /// Returns the enclosing submenu row or minus one.
    int parentIndex(int index) { return -1; }
    /// Returns the number of top-level rows.
    int rootCount() { return ids.size(); }
    /// Reports a persistent command checkmark.
    boolean checked(int index) { return false; }
    /// Reports whether a row has a flyout.
    boolean branch(int index) { return false; }
    /// Requests traversal to the adjacent menu trigger.
    boolean sibling(int delta) { return false; }

    /// Opens a submenu at its first enabled command.
    final boolean enter(int index) {
        if (!expanded || !branch(index)) return false;
        for (int i = 0; i < ids.size(); i++) {
            if (parentIndex(i) == index && !disabledAt(i)) {
                highlight(i);
                return true;
            }
        }
        return false;
    }

    /// Returns to the enclosing command without closing the dropdown.
    final boolean back() {
        int parent = parentIndex(active);
        if (parent < 0) return false;
        highlight(parent);
        return true;
    }

    /// Includes open ancestors of the highlighted command.
    final boolean inPath(int index) {
        for (int i = active; i >= 0; i = parentIndex(i)) if (i == index) return true;
        return false;
    }

    /// Resolves the row that anchors a chain of flyouts.
    private int rootIndex(int index) {
        while (parentIndex(index) >= 0) index = parentIndex(index);
        return index;
    }

    @NotNullByDefault
    private record Panel(Rect box, @Unmodifiable List<RowSlot> rows) {}

    /// Uses the same flyout geometry for painting and hit testing.
    final @Unmodifiable List<Panel> panels(Rect b, Rect root) {
        var rows = visibleRows(root);
        var first = new Panel(root, List.copyOf(rows));
        if (parentIndex(active) < 0) return List.of(first);
        var levels = new ArrayList<Panel>();
        levels.add(first);
        var bounds = worldAndClip(b);
        var world = bounds[0];
        var clip = bounds[1];
        var mode = environment().get(Environment.WRITING_MODE);
        boolean vertical = mode.isVertical(), reverse = mode == WritingMode.VERTICAL_RL;
        for (var anchor : rows) {
            if (!inPath(anchor.index()) || anchor.index() == active) continue;
            for (int parent = anchor.index(); parent != active;) {
                float extent = 0;
                int next = -1;
                for (int i = 0; i < ids.size(); i++) if (parentIndex(i) == parent) {
                    extent += rowExtent(i);
                    if (inPath(i)) next = i;
                }
                var row = anchor.rect();
                float inline = preferredWidth(parent, b, vertical);
                float pad = activePanelPadding();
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
                    boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                    boolean openLeft = rtl ? left >= clip.x() : right + w > clip.maxX();
                    x = openLeft ? left : right;
                    y = world.y() + row.y() - pad;
                }
                x = Math.max(clip.x(), Math.min(x, clip.maxX() - w)) - world.x();
                y = Math.max(clip.y(), Math.min(y, clip.maxY() - h)) - world.y();
                var panel = new Rect(x, y, w, h);
                var children = new ArrayList<RowSlot>();
                float offset = pad;
                for (int i = 0; i < ids.size(); i++) if (parentIndex(i) == parent) {
                    float step = rowExtent(i);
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
