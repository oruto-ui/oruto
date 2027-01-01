package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusPolicy;
import org.glavo.oruto.core.focus.FocusScopeRole;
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
    /// Focus held before the overlay opened.
    private final OverlayFocusRestorer focusRestorer = new OverlayFocusRestorer();
    /// Preserves the prior target across an outside press immediately followed by reopening in the same dispatch.
    private OverlayFocusRestorer.@Nullable SavedFocus lastDismissedPrevious;

    /// Stores immutable item descriptors and creates per-instance presentation state.
    PopupChoice(List<String> labels, boolean combo) {
        super(new PopupChoiceBehavior<>(), new Skin<>());
        this.combo = combo;
        this.labels = List.copyOf(labels);
        ids = labels.stream().map(PartId::of).toList();
        onNavigation(EventPhase.AT_TARGET, this::handleNavigation);
    }

    /// Consumes directional, confirm, and cancel navigation while expanded so focus stays inside the popup.
    private void handleNavigation(RoutedEventContext<UINavigationEvent> cx) {
        if (!expanded) return;
        var ev = cx.event();
        if (!ev.isPressedOrRepeat()) return;
        switch (ev.action()) {
            case UP -> highlight(next(active, -1));
            case DOWN -> highlight(next(active, 1));
            case LEFT -> { if (!back()) sibling(-1); }
            case RIGHT -> { if (!enter(active)) sibling(1); }
            case CONFIRM -> accept(active);
            case CANCEL -> { if (!back()) close(); }
            default -> { return; }
        }
        cx.preventDefault();
        cx.stopPropagation();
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

    /// Reports whether any entry uses a custom widget content slot.
    boolean hasCustomContent() { return false; }

    /// Reports whether entry {@code index} renders a custom widget content slot.
    boolean hasCustomContentAt(int index) { return false; }

    /// Returns the hosted wrapper widget for custom entry {@code index}, or {@code null}.
    @Nullable Widget customContentWidget(int index) { return null; }

    /// Records the latest measured size of custom row {@code index} for popup panel sizing.
    void recordCustomRowSize(int index, float width, float height) {}

    /// Returns the last measured logical width of custom row {@code index}, or {@code NaN}.
    float customRowWidth(int index) { return Float.NaN; }

    /// Returns the last measured logical height of custom row {@code index}, or {@code NaN}.
    float customRowHeight(int index) { return Float.NaN; }

    /// Replaces the subset of custom row wrappers currently visible in open popup panels.
    void updateVisibleCustomRows(Set<Integer> visible) {}

    /// Notified when popup expansion changes so subclasses can mount or clear custom row widgets.
    void onExpandedChanged(boolean expanded) {}

    /// Notified when the highlighted item changes so custom rows can refresh inherited ink.
    void onHighlightChanged() {}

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
        if (expanded || !isMounted() || SkinDrawing.isEffectivelyDisabled(this)) return;
        int index = selectedIndex();
        active = index >= 0 ? index : next(last ? 0 : -1, last ? -1 : 1);
        if (active < 0) return;
        var focus = runtime().focusManager();
        boolean preserveOnPointer = !keyboard
                && FocusManager.effectiveFocusPolicy(this) == FocusPolicy.KEYBOARD_ONLY;
        if (origin == null) {
            focusRestorer.clear();
        } else if (focusRestorer.snapshot() == null) {
            @Nullable var current = focus.currentFocus();
            if (current != null && current.widget() == this) focusRestorer.resume(lastDismissedPrevious);
            else focusRestorer.capture(this);
        }
        lastDismissedPrevious = null;
        // Menus inside KEYBOARD_ONLY auxiliary bars still open on mouse click without flashing a focus ring
        // or clearing lastPrimaryFocus; dismissal restores focus back to the primary workspace.
        boolean focused = preserveOnPointer
                ? focus.requestFocus(new FocusTarget(this), FocusOrigin.PROGRAMMATIC, false)
                : focus.requestFocus(new FocusTarget(this), keyboard);
        if (!focused) {
            focusRestorer.clear();
            return;
        }
        anchor = origin;
        openedByKeyboard = keyboard;
        scrollIndex = -1;
        ensureActiveVisible = true;
        expanded = true;
        prefix = "";
        onExpandedChanged(true);
        if (hasCustomContent()) markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Cancels without changing the selected item.
    public final void close() { dismiss(true); }

    /// Releases any interaction lock associated with this popup.
    void onDismiss() {}

    /// Restores document order before tabbing beyond the transient top layer.
    final void leave(boolean reverse) {
        @Nullable var originTarget = anchor != null ? focusRestorer.snapshot() : null;
        dismiss(false);
        runtime().scheduleAfterCommit(() -> {
            if (!isMounted() || expanded) return;
            var focus = runtime().focusManager();
            @Nullable var target = focus.currentFocus();
            if (target == null || target.widget() != this) return;
            if (originTarget != null && originTarget.guard().isAlive()) focus.requestFocus(originTarget.target(), true);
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
            if (!focusRestorer.restore(this, false)) {
                if (contextual) {
                    focus.clearFocus();
                } else if (FocusManager.effectiveScopeRole(this) == FocusScopeRole.AUXILIARY) {
                    if (!focus.restorePrimaryFocus(openedByKeyboard ? FocusOrigin.KEYBOARD : FocusOrigin.PROGRAMMATIC)) {
                        focus.requestFocus(new FocusTarget(this), openedByKeyboard);
                    }
                } else {
                    focus.requestFocus(new FocusTarget(this), openedByKeyboard);
                }
            }
        } else {
            @Nullable var kept = focusRestorer.snapshot();
            lastDismissedPrevious = kept;
            if (kept != null && isMounted() && !runtime().isClosed()) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive() && lastDismissedPrevious == kept) lastDismissedPrevious = null;
                });
            }
        }
        focusRestorer.clear();
        onExpandedChanged(false);
        if (hasCustomContent()) markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// A retired trigger cannot retain another mount's focus.
    @Override protected void onUnmount() {
        expanded = false;
        onDismiss();
        focusRestorer.clear();
        lastDismissedPrevious = null;
        anchor = null;
        active = -1;
        scrollIndex = -1;
        ensureActiveVisible = false;
        onExpandedChanged(false);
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
        onHighlightChanged();
        if (hasCustomContent() && mayScroll) markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        if (mayScroll) markDirty(DirtyDomain.SEMANTICS);
    }

    /// Re-opens the popup at a new contextual origin while retaining the original focus target.
    final void reshowAt(Point origin) {
        checkMutation();
        if (!isMounted() || SkinDrawing.isEffectivelyDisabled(this)) return;
        @Nullable var kept = focusRestorer.snapshot();
        if (expanded) dismiss(false);
        focusRestorer.resume(kept);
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
        if (hasCustomContent()) markDirty(DirtyDomain.LAYOUT);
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
    private record SizedLabelKey(String text, float fontSize) {}
    private final Map<SizedLabelKey, TextLayoutResult> sizedLabelCache = new HashMap<>();

    final @Nullable TextLayoutResult label(String text, float fontSize) {
        var env = environment();
        if (env != labelEnv) {
            resetLabelCaches(env);
        }
        var key = new SizedLabelKey(text, fontSize);
        @Nullable var cached = sizedLabelCache.get(key);
        if (cached != null) return cached;
        @Nullable var shaped = shape(text, 0, env.get(Environment.WRITING_MODE), fontSize);
        if (shaped != null) sizedLabelCache.put(key, shaped);
        return shaped;
    }

    final @Nullable TextLayoutResult menuItemLabel(String text) {
        float size = menuFontSize();
        var env = environment();
        if (env != labelEnv) {
            resetLabelCaches(env);
        }
        if (Float.compare(labelFontSize, size) != 0) {
            labelCache.clear();
            labelFontSize = size;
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
        if (env != labelEnv) {
            resetLabelCaches(env);
        }
        if (Float.compare(hintFontSize, size) != 0) {
            hintCache.clear();
            hintFontSize = size;
        }
        @Nullable var cached = hintCache.get(text);
        if (cached != null) return cached;
        @Nullable var shaped = shape(text, 0, env.get(Environment.WRITING_MODE), size);
        if (shaped != null) hintCache.put(text, shaped);
        return shaped;
    }

    /// Invalidates all shaped popup text caches when the environment changes.
    private void resetLabelCaches(Environment env) {
        labelEnv = env;
        labelCache.clear();
        hintCache.clear();
        sizedLabelCache.clear();
        labelFontSize = Float.NaN;
        hintFontSize = Float.NaN;
    }

    /// Package-private accessors used by {@link PopupChoiceLayout}.
    HitTestEntry currentHitEntry() { return hitEntry(); }
    @Nullable Point anchor() { return anchor; }
    boolean ensureActiveVisible() { return ensureActiveVisible; }
    void clearEnsureActiveVisible() { ensureActiveVisible = false; }
    void setLastVisibleCount(int value) { lastVisibleCount = value; }

    /// Returns the active popup skin when derived from `PopupChoice.Skin`.
    @Nullable Skin<C> popupSkin() {
        return skin() instanceof Skin<C> s ? s : null;
    }

    /// Default row height excluding separators.
    float defaultRowExtent() {
        return combo ? theme().height(ControlSize.M) : Math.max(24f, theme().height(ControlSize.S));
    }

    /// Effective panel padding along the stacking axis.
    float activePanelPadding() {
        @Nullable var s = popupSkin();
        return s == null ? PopupChoiceLayout.PANEL_PADDING : s.panelPadding(self());
    }

    /// Logical extent of one row in the popup list.
    float rowExtent(int index) {
        @Nullable var s = popupSkin();
        if (s != null) return s.rowExtent(self(), index);
        return separator(index) ? PopupChoiceLayout.SEPARATOR_EXTENT : defaultRowExtent();
    }

    /// Checked siblings share a gutter so their labels stay aligned.
    final boolean hasLeadingIndicator(int parent) {
        if (combo) return true;
        for (int i = 0; i < labels.size(); i++) if (parentIndex(i) == parent && checked(i)) return true;
        return false;
    }

    boolean hasBranchItem(int parent) {
        for (int i = 0; i < labels.size(); i++) if (parentIndex(i) == parent && branch(i)) return true;
        return false;
    }

    /// Returns this control typed as `C` for skin hook dispatch.
    @SuppressWarnings("unchecked")
    private C self() {
        return (C) this;
    }

    /// Fits a window of rows within the enclosing clip, flipping to the other side as needed.
    final Rect popup(Rect b) {
        return PopupChoiceLayout.popup(self(), b);
    }

    /// Computes visible row rectangles and updates scroll bounds using actual row and separator heights.
    List<PopupChoiceLayout.RowSlot> visibleRows(Rect panel) {
        return PopupChoiceLayout.visibleRows(self(), panel);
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
                layoutCustomRows(c, cx, new Rect(0f, 0f, size.width(), size.height()));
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
            layoutCustomRows(c, cx, new Rect(0f, 0f, size.width(), size.height()));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Measures each custom row wrapper once and places visible rows inside their open popup panels.
        private void layoutCustomRows(C c, LayoutContext cx, Rect triggerRect) {
            if (!c.hasCustomContent() || c.children().isEmpty()) return;
            var mode = c.environment().get(Environment.WRITING_MODE);
            boolean vertical = mode.isVertical();
            boolean rtl = !vertical && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float maxPanelW = maxPanelWidth(c);
            int count = c.labels.size();
            var measured = new @Nullable LayoutMetrics[count];
            for (int i = 0; i < count; i++) {
                @Nullable Widget w = c.customContentWidget(i);
                if (w == null) continue;
                int parent = c.parentIndex(i);
                float lead = leadingGutter(c, parent);
                float trailing = rowTrailing(c, parent, i, vertical);
                float maxInline = Float.isFinite(maxPanelW)
                        ? Math.max(0f, maxPanelW - lead - trailing) : Float.POSITIVE_INFINITY;
                var hm = cx.layout(w, BoxConstraints.fromLogical(mode, 0f, maxInline, 0f, Float.POSITIVE_INFINITY));
                measured[i] = hm;
                c.recordCustomRowSize(i, hm.width(), hm.height());
            }
            var visible = new HashSet<Integer>();
            if (c.isExpanded() && c.layoutGeometry() != null) {
                var panel = c.popup(triggerRect);
                for (var level : c.panels(triggerRect, panel)) {
                    var rows = level.rows();
                    int parent = rows.isEmpty() ? -1 : c.parentIndex(rows.getFirst().index());
                    float lead = leadingGutter(c, parent);
                    for (var slot : rows) {
                        int i = slot.index();
                        @Nullable Widget w = c.customContentWidget(i);
                        @Nullable LayoutMetrics hm = measured[i];
                        if (w == null || hm == null) continue;
                        var r = slot.rect();
                        float trailing = rowTrailing(c, parent, i, vertical);
                        var area = vertical
                                ? new Rect(r.x(), r.y() + lead, r.width(), Math.max(0f, r.height() - lead - trailing))
                                : new Rect(r.x() + (rtl ? trailing : lead), r.y(),
                                        Math.max(0f, r.width() - lead - trailing), r.height());
                        float px = vertical ? area.centerX() - hm.width() * 0.5f
                                : rtl ? area.maxX() - hm.width() : area.x();
                        float py = vertical ? area.y() : area.centerY() - hm.height() * 0.5f;
                        cx.place(w, px, py);
                        visible.add(i);
                    }
                }
            }
            for (int i = 0; i < count; i++) {
                if (visible.contains(i)) continue;
                @Nullable Widget w = c.customContentWidget(i);
                if (w == null) continue;
                cx.place(w, 0f, 0f);
            }
            c.updateVisibleCustomRows(visible);
        }

        /// Computes trailing gutter space reserved for submenu chevrons and formatted shortcut labels.
        private float rowTrailing(C c, int parent, int i, boolean vertical) {
            float trailing = trailingGutter(c, c.hasBranchItem(parent), i);
            String shortcut = c.hint(i);
            if (!shortcut.isEmpty()) {
                var hint = c.hintLabel(shortcut);
                trailing += PopupChoiceLayout.inlineSize(shortcut, hint, vertical) + shortcutGap();
            }
            return trailing;
        }

        /// Gap separating a row's main body from its trailing shortcut hint.
        protected float shortcutGap() { return 24f; }

        /// Returns the contrasting foreground ink inherited by custom popup row content.
        protected Color rowInk(C c, int index, boolean active, boolean selected, boolean disabled) {
            var p = c.theme().palette();
            return disabled ? p.textDisabled() : c.destructiveAt(index) ? p.negative() : p.textPrimary();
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
        protected void trigger(C c, Canvas canvas, Rect box) {
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean hover = !disabled && c.hasPseudoState(org.glavo.oruto.core.style.PseudoState.HOVERED);
            boolean active = !disabled && (c.isOpen() || c.hasPseudoState(org.glavo.oruto.core.style.PseudoState.PRESSED));
            boolean quiet = c.isMenuBarItem();
            if (!quiet || active || hover) {
                var fill = disabled ? p.surfaceSubtle() : active ? p.surfaceActive() : hover ? p.surfaceHover() : p.surface();
                canvas.fillRoundedRect(SkinDrawing.rounded(box, 8), Brush.solid(fill));
                if (!quiet || c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST) {
                    var edge = disabled ? p.borderSubtle() : active ? p.accent() : hover ? p.borderStrong() : p.border();
                    SkinDrawing.border(canvas, box, 8, active || hover ? 2 : 1.5f, edge);
                }
            }
            String caption = c.displayLabel();
            var ink = disabled ? p.textDisabled() : caption.isEmpty() ? p.textSecondary() : p.textPrimary();
            @Nullable var title = SkinDrawing.label(c, caption.isEmpty() ? c.placeholder() : caption, c.size(), 400);
            if (quiet) {
                canvas.withClip(box, clip -> SkinDrawing.centered(clip, box, title, ink));
            } else {
                float span = SkinDrawing.length(c, box);
                var body = SkinDrawing.slot(c, box, 12, Math.max(0, span - 40), SkinDrawing.thickness(c, box));
                if (!body.isEmpty()) canvas.withClip(body, clip -> SkinDrawing.text(c, clip, body, 0, title, ink));
                var arrow = c.isOpen() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN;
                canvas.withClip(box, clip -> VectorIcons.paint(clip, arrow, SkinDrawing.slot(c, box, span - 24, 14, 14), ink, 1.7f));
            }
            DefaultSkinDrawing.focus(c, canvas, box, box, 8, null);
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
        protected float panelPadding(C c) { return PopupChoiceLayout.PANEL_PADDING; }

        /// Height (or width in vertical mode) of a separator slot inside popup panels.
        protected float separatorExtent(C c) { return PopupChoiceLayout.SEPARATOR_EXTENT; }

        /// Logical extent of row `index` inside popup panels.
        protected float rowExtent(C c, int index) {
            if (c.separator(index)) return separatorExtent(c);
            float base = c.defaultRowExtent();
            if (c.hasCustomContentAt(index)) {
                boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
                float measured = vertical ? c.customRowWidth(index) : c.customRowHeight(index);
                if (Float.isFinite(measured)) return Math.max(base, measured + 8f);
            }
            return base;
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

        /// Whether row `index` renders a custom widget content slot instead of a plain text label.
        protected final boolean hasCustomContentAt(C c, int index) { return c.hasCustomContentAt(index); }

        /// Shapes a shortcut hint label.
        protected final @Nullable TextLayoutResult itemHintLayout(C c, String shortcut) {
            return c.hintLabel(shortcut);
        }

        /// Measures inline advance of a shaped label with an 8dp/char fallback.
        protected static float textInlineSize(String text, @Nullable TextLayoutResult layout, boolean vertical) {
            return PopupChoiceLayout.inlineSize(text, layout, vertical);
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
                float size = PopupChoiceLayout.inlineSize(shortcut, hint, vertical);
                var area = vertical ? new Rect(r.x(), r.maxY() - trailing - size, r.width(), size)
                        : new Rect(rtl ? r.x() + trailing : r.maxX() - trailing - size, r.y(), size, r.height());
                var hintInk = disabled ? p.textDisabled() : destructive ? p.negative() : p.textSecondary();
                drawStart(canvas, area, hint, hintInk, vertical, rtl);
                trailing += size + 24;
            }
            if (!c.hasCustomContentAt(i)) {
                var labelArea = vertical
                        ? new Rect(r.x(), r.y() + lead, r.width(), Math.max(0, r.height() - lead - trailing))
                        : new Rect(r.x() + (rtl ? trailing : lead), r.y(),
                                Math.max(0, r.width() - lead - trailing), r.height());
                drawStart(canvas, labelArea, c.menuItemLabel(c.labelAt(i)), ink, vertical, rtl);
            }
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
    int rootIndex(int index) {
        while (parentIndex(index) >= 0) index = parentIndex(index);
        return index;
    }

    /// Uses the same flyout geometry for painting and hit testing.
    final @Unmodifiable List<PopupChoiceLayout.Panel> panels(Rect b, Rect root) {
        return PopupChoiceLayout.panels(self(), b, root);
    }

}
