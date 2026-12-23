package cloud.oruto.widgets;

import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.base.geometry.*;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.control.*;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.*;
import cloud.oruto.core.layout.*;
import cloud.oruto.core.semantics.*;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.text.*;
import cloud.oruto.widgets.icon.*;
import cloud.oruto.widgets.theme.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared lookless choice trigger with a transient inline overlay.
@NotNullByDefault
@SuppressWarnings("exports")
public abstract sealed class PopupChoice<C extends PopupChoice<C>> extends SpectrumControl<C> permits ComboBox, Menu {
    /// Default pointer feedback for this control.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.POINTER).build();

    /// Preserves cursor feedback when the application customizes other properties.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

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
    /// Prefix accumulated between printable key presses.
    private String prefix = "";
    /// Monotonic timestamp of the last prefix character.
    private long typedAt;
    /// Optional logical popup origin relative to this trigger.
    private @Nullable Point anchor;
    /// Target to restore when invoked from a context region.
    private @Nullable FocusTarget previous;

    /// Stores immutable item descriptors and creates per-instance presentation state.
    PopupChoice(List<String> labels, boolean combo) {
        super(new Behavior<>(), new Skin<>());
        this.combo = combo;
        this.labels = List.copyOf(labels);
        ids = labels.stream().map(PartId::of).toList();
    }

    /// Current trigger text.
    abstract String caption();

    /// Applies one validated user intent.
    abstract void choose(int index);

    /// Unavailable entries remain visible.
    boolean disabledAt(int i) { return false; }

    /// Separators are noninteractive.
    boolean separator(int i) { return false; }

    /// Optional accelerator label.
    String hint(int i) { return ""; }

    /// The selected index, or -1 for commands.
    int selectedIndex() { return -1; }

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
        previous = origin == null ? null : focus.currentFocus();
        if (!focus.requestFocus(new FocusTarget(this), keyboard)) return;
        anchor = origin;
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
        dismiss(false);
        runtime().scheduleAfterCommit(() -> {
            if (!isMounted() || expanded) return;
            var focus = runtime().focusManager();
            @Nullable var target = focus.currentFocus();
            if (target == null || target.widget() != this) return;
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
        anchor = null;
        if (restore && isMounted()) {
            var focus = runtime().focusManager();
            if (previous == null || !focus.requestFocus(previous, true))
                focus.requestFocus(new FocusTarget(this), true);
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
        anchor = null;
        active = -1;
        super.onUnmount();
    }

    /// Cyclic command traversal.
    final int next(int from, int delta) {
        return Navigation.next(ids.size(), from, delta, this::disabledAt);
    }

    /// Changes only the active descendant.
    final void highlight(int index) {
        if (index < 0 || active == index) return;
        active = index;
        markDirty(DirtyDomain.PAINT);
    }

    /// Accepts a command only while its popup is active.
    final boolean accept(int index) {
        if (!expanded || index < 0 || disabledAt(index)) return false;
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
            if (!disabledAt(index) && labels.get(index).toLowerCase(Locale.ROOT).startsWith(prefix)) {
                highlight(index);
                return;
            }
        }
    }

    /// Text geometry uses the same writing mode as the trigger.
    final @Nullable TextLayoutResult label(String text) {
        return shape(text, 0, environment().get(Environment.WRITING_MODE), theme().fontSize(ControlSize.M));
    }

    /// Shared input policy independent of popup appearance.
    @NotNullByDefault
    private static final class Behavior<C extends PopupChoice<C>> implements ControlBehavior<C> {
        /// Presses are resolved by stable part identity.
        @Override public void pointer(C c, RoutedEventContext<PointerEvent> cx) {
            @Nullable var part = cx.targetPartId();
            int i = part == null ? -1 : c.ids.indexOf(part);
            if (cx.event().action() == PointerAction.MOVE && i >= 0 && !c.disabledAt(i)) c.highlight(i);
            if (cx.event().action() != PointerAction.DOWN) return;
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
                case ESCAPE -> { if (!c.isExpanded()) return; c.close(); }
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

    /// Fits a window of rows within the enclosing clip, flipping to the other side as needed.
    final Rect popup(Rect b) {
        var hit = hitEntry();
        var clip = hit.clipBounds();
        var world = hit.worldBounds();
        boolean v = environment().get(Environment.WRITING_MODE).isVertical();
        float x = world.x() + (anchor == null ? 0 : anchor.x());
        float y = world.y() + (anchor == null ? 0 : anchor.y());
        float edge = v ? x : y;
        float start = edge + (anchor == null ? (v ? b.width() : b.height()) + 4 : 0);
        float after = (v ? clip.maxX() : clip.maxY()) - start;
        float before = edge - (v ? clip.x() : clip.y()) - 4;
        float step = theme().height(ControlSize.M);
        float extent = Math.min(ids.size(), Math.max(1, (int) (Math.max(after, before) / step))) * step;
        boolean reverse = environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float pos = (reverse ? before >= extent || before > after : after < extent) ? edge - extent - 4 : start;
        float w = Math.min(clip.width(), v ? extent : Math.max(140, b.width()));
        float h = Math.min(clip.height(), v ? Math.max(140, b.height()) : extent);
        float px = Math.max(clip.x(), Math.min(v ? pos : x, clip.maxX() - w));
        float py = Math.max(clip.y(), Math.min(v ? y : pos, clip.maxY() - h));
        return new Rect(px - world.x(), py - world.y(), w, h);
    }

    /// Identity of the option list.
    final PartId group() { return list; }

    /// Shared geometry of command and selection lists.
    @NotNullByDefault
    private static final class Skin<C extends PopupChoice<C>> implements ControlSkin<C> {
        /// Trigger dimensions reserve room for the longest command.
        @Override public LayoutMetrics measure(C c, LayoutContext cx, BoxConstraints limits) {
            float width = 132;
            var mode = c.environment().get(Environment.WRITING_MODE);
            for (int i = 0; i < c.labels.size(); i++) {
                String text = c.labels.get(i) + c.hint(i);
                @Nullable var label = c.label(text);
                float inline = label == null ? text.length() * 8 : mode.isVertical()
                        ? label.extent().height() : label.extent().width();
                width = Math.max(width, inline + 52);
            }
            float h = c.theme().height(ControlSize.M);
            var size = limits.constrain(mode.isVertical() ? new Size(h, width) : new Size(width, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Only visible rows are projected. The highlight moves the logical window as required.
        @Override public @Unmodifiable List<SubPart> subParts(C c, Rect b) {
            if (!c.isExpanded()) return List.of();
            var result = new ArrayList<SubPart>();
            var panel = c.popup(b);
            if (c.combo) result.add(new SubPart(c.group(), panel, false, false, SemanticRole.LIST,
                    c.caption(), null, null, null));
            var mode = c.environment().get(Environment.WRITING_MODE);
            boolean v = mode.isVertical();
            float extent = v ? panel.width() : panel.height();
            int count = Math.min(c.ids.size(), Math.max(1, Math.round(extent / c.theme().height(ControlSize.M))));
            int first = Math.clamp(c.highlightedIndex() - count / 2, 0, c.ids.size() - count);
            float step = extent / count;
            for (int i = first; i < first + count; i++) {
                if (c.separator(i)) continue;
                float d = (mode == WritingMode.VERTICAL_RL ? count - 1 - (i - first) : i - first) * step;
                var area = v ? new Rect(panel.x() + d, panel.y(), step, panel.height())
                        : new Rect(panel.x(), panel.y() + d, panel.width(), step);
                result.add(new SubPart(c.ids.get(i), area, false, true,
                        c.combo ? SemanticRole.LIST_ITEM : SemanticRole.MENU_ITEM, c.labels.get(i), null, null, null));
            }
            return List.copyOf(result);
        }

        /// Draws the trigger and any active candidate list in a common coordinate system.
        private void trigger(C c, Canvas canvas, Rect b) {
            var p = c.theme().palette();
            var trigger = RoundedRect.of(b.x(), b.y(), b.width(), b.height(), 6);
            canvas.fillRoundedRect(trigger, Brush.solid(p.surface()));
            canvas.strokeRoundedRect(trigger, 1, Brush.solid(c.isExpanded() ? p.accent() : p.border()));
            var ink = c.isDisabled() ? p.textDisabled() : p.textPrimary();
            boolean v = c.environment().get(Environment.WRITING_MODE).isVertical();
            var icon = v ? new Rect(b.centerX() - 7, b.maxY() - 20, 14, 14)
                    : new Rect(b.maxX() - 22, b.centerY() - 7, 14, 14);
            VectorIcons.paint(canvas, c.isExpanded() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                    icon, ink, 1.5f);
            Navigation.label(canvas, new Rect(0, 0, Math.max(0, b.width() - (v ? 0 : 24)),
                    Math.max(0, b.height() - (v ? 24 : 0))), c.label(c.caption()), ink);
            c.ring(canvas, b, 6, null);
        }

        /// Context commands have only an overlay, without a permanent trigger.
        @Override public void paint(C c, Canvas canvas, Rect b, float scale) {
            if (!b.isEmpty()) trigger(c, canvas, b);
            if (!c.isExpanded()) return;
            var p = c.theme().palette();
            boolean v = c.environment().get(Environment.WRITING_MODE).isVertical();
            var box = c.popup(b);
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 7);
            canvas.drawShadow(shape, c.theme().metrics().elevationMd());
            canvas.fillRoundedRect(shape, Brush.solid(p.surfaceElevated()));
            canvas.strokeRoundedRect(shape, 1 / scale, Brush.solid(p.borderSubtle()));
            for (var part : subParts(c, b)) {
                if (part.id() == c.group()) continue;
                int i = c.ids.indexOf(part.id());
                var r = part.localBounds();
                if (i > 0 && c.separator(i - 1)) {
                    canvas.fillRect(v ? new Rect(r.x() - r.width() / 2, r.y(), 1, r.height())
                            : new Rect(r.x(), r.y() - r.height() / 2, r.width(), 1), Brush.solid(p.borderSubtle()));
                }
                if (i == c.highlightedIndex()) canvas.fillRect(r.inset(2, 2), Brush.solid(p.selectionFill()));
                String text = part.accessibleName() + (c.hint(i).isEmpty() ? "" : "    " + c.hint(i));
                Navigation.label(canvas, r, c.label(text), c.disabledAt(i) ? p.textDisabled() : p.textPrimary());
            }
        }
    }
}
