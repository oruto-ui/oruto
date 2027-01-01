package org.glavo.oruto.widgets;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A button opening a keyboard-navigable command menu.
@NotNullByDefault
public final class MenuWidget extends PopupChoice<MenuWidget> implements HoverBoundary {
    /// Parent row for each command, or minus one at the top level.
    private final int[] parents;
    /// Number of top-level rows.
    private final int roots;
    /// Optional owner for sibling traversal.
    @Nullable MenuBarWidget bar;

    @Override public void onHoverWithin(boolean hovered) {
        if (hovered && bar != null) bar.hover(this);
    }

    @Override boolean sibling(int delta) {
        if (bar == null) return false;
        bar.step(this, delta);
        return true;
    }

    @Override String labelAt(int i) {
        if (boundActions != null && i >= 0 && i < boundActions.size()) {
            var action = boundActions.get(i);
            if (action != null) return action.label().peek();
        }
        return super.labelAt(i);
    }

    @Override protected void onMount() {
        super.onMount();
        if (boundActions != null) {
            var actions = boundActions;
            watchLayout(() -> {
                for (var action : actions) {
                    if (action == null) continue;
                    action.label().get();
                    action.enabled().get();
                    action.checkState().get();
                    action.role().get();
                    action.standardShortcut().get();
                    action.accelerators().get();
                    action.accelerator().get();
                }
            });
        }
    }

    @Override int parentIndex(int i) { return i < 0 ? -1 : parents[i]; }
    @Override public boolean isMenuBarItem() { return bar != null; }
    @Override int rootCount() { return roots; }
    @Override boolean checked(int i) {
        if (boundActions != null && i >= 0 && i < boundActions.size()) {
            var action = boundActions.get(i);
            return action != null && action.checkState().peek() == CheckState.CHECKED;
        }
        return items.get(i).checked();
    }
    @Override boolean branch(int i) { return i >= 0 && !items.get(i).children().isEmpty(); }

    /// Displayed command collection.
    private final @Unmodifiable List<MenuItem> items;
    /// Whether any menu item defines a custom popup content builder.
    private final boolean hasCustomContent;
    /// Lazily materialized custom row wrappers keyed by flat item index; null when unused or closed.
    private @Nullable Map<Integer, ContentSlot> contentSlots;
    /// Latest measured custom row sizes keyed by flat item index.
    private @Nullable Map<Integer, float[]> customRowSizes;
    /// Subset of custom row indices currently visible inside open popup panels.
    private @Unmodifiable Set<Integer> visibleCustomRows = Set.of();
    /// Optional live observable actions aligned 1:1 with {@link #items} (null entries denote separators).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> boundActions;
    /// Trigger label.
    private final String title;
    /// A contextual row remains in place until the menu closes.
    private @Nullable VisualOrderFreezeable.VisualOrderLock lock;

    /// Hosted non-interactive wrapper for a custom popup menu row.
    @NotNullByDefault
    private static final class ContentSlot {
        /// Non-interactive wrapper inheriting foreground ink for descendants.
        final BoxWidget wrapper;
        /// Latest contrasting ink resolved by the active popup skin.
        Color ink;
        /// Caller-supplied row widget.
        final Widget content;

        ContentSlot(BoxWidget wrapper, Color ink, Widget content) {
            this.wrapper = wrapper;
            this.ink = ink;
            this.content = content;
        }
    }

    /// Locks the innermost table under the context press.
    void retainRow(Widget target) {
        if (!isExpanded() || lock != null) return;
        for (@Nullable Widget w = target; w != null; w = w.parent()) {
            if (w instanceof VisualOrderFreezeable freezeable) {
                lock = freezeable.freezeVisualOrder();
                break;
            }
        }
    }

    /// Both dismissal and retirement end the context interaction.
    @Override void onDismiss() {
        if (lock != null) lock.close();
        lock = null;
    }

    /// Creates an anchored menu.
    private MenuWidget(String title, List<MenuItem> items, int roots, @Nullable List<@Nullable UIAction> boundActions) {
        super(items.stream().map(MenuItem::label).toList(), false);
        this.items = List.copyOf(items);
        this.boundActions = boundActions == null ? null : List.copyOf(boundActions);
        this.title = title;
        this.roots = roots;
        parents = new int[items.size()];
        java.util.Arrays.fill(parents, -1);
        int offset = roots;
        for (int i = 0; i < items.size(); i++) {
            int end = offset + items.get(i).children().size();
            java.util.Arrays.fill(parents, offset, end, i);
            offset = end;
        }
        boolean custom = false;
        for (var item : this.items) {
            if (item.contentBuilder() != null) {
                custom = true;
                break;
            }
        }
        hasCustomContent = custom;
        semanticName(title);
        if (this.boundActions != null) {
            var actions = this.boundActions;
            attachMountEffect(scope -> {
                for (var action : actions) {
                    if (action != null && action.isFocusedValueAction()) {
                        action.bindFocusedValues(scope, runtime().focusManager().focusedValuesSignal(),
                                task -> {
                                    if (runtime().currentPhase() == org.glavo.oruto.core.CommitPhase.IDLE) task.run();
                                    else runtime().scheduleAfterCommit(task);
                                });
                    }
                }
            });
        }
    }

    /// Builds a command group with a trigger.
    public static MenuWidget of(String title, List<MenuItem> items) {
        var flat = new ArrayList<>(items);
        for (int i = 0; i < flat.size(); i++) flat.addAll(flat.get(i).children());
        return new MenuWidget(title, flat, items.size(), null);
    }

    /// Builds a menu whose leaf entries read enabled, checked, role, and accelerator state live from {@link UIAction}s.
    public static MenuWidget ofActions(String title, List<@Nullable UIAction> actions) {
        Objects.requireNonNull(actions, "actions");
        var items = new ArrayList<MenuItem>(actions.size());
        var live = new ArrayList<@Nullable UIAction>(actions.size());
        for (var action : actions) {
            if (action == null) {
                items.add(MenuItem.separator());
                live.add(null);
            } else {
                items.add(action.toMenuItem());
                live.add(action);
            }
        }
        return new MenuWidget(title, items, items.size(), live);
    }

    /// Accessible description and visible trigger.
    @Override String caption() { return title; }

    /// Separators cannot receive focus.
    @Override boolean separator(int i) { return !branch(i) && items.get(i).action() == null; }

    /// Skips unavailable actions during traversal.
    @Override boolean disabledAt(int i) {
        if (boundActions != null && i >= 0 && i < boundActions.size()) {
            var action = boundActions.get(i);
            return action == null || !action.isEnabled();
        }
        return items.get(i).disabled() || separator(i);
    }

    /// Marks destructive actions so popup skins apply negative emphasis ink.
    @Override boolean destructiveAt(int i) {
        if (boundActions != null && i >= 0 && i < boundActions.size()) {
            var action = boundActions.get(i);
            return action != null && action.role().peek() == org.glavo.oruto.theme.ActionRole.DESTRUCTIVE;
        }
        return items.get(i).role() == org.glavo.oruto.theme.ActionRole.DESTRUCTIVE;
    }

    /// Visible accelerator description, formatting structured and standard shortcuts using active platform conventions.
    @Override String hint(int i) {
        var env = environment();
        var platform = env.get(org.glavo.oruto.core.environment.Environment.SHORTCUT_PLATFORM);
        var item = items.get(i);
        @Nullable var acc = boundActions != null && i >= 0 && i < boundActions.size() && boundActions.get(i) != null
                ? boundActions.get(i).primaryAccelerator(platform)
                : item.accelerator();
        if (acc == null) return "";
        return acc.formatDisplay(
                env.get(org.glavo.oruto.core.environment.Environment.PRIMARY_MODIFIER_MASK),
                env.get(org.glavo.oruto.core.environment.Environment.USE_MAC_SHORTCUT_SYMBOLS));
    }

    @Override boolean hasCustomContent() {
        return hasCustomContent;
    }

    @Override boolean hasCustomContentAt(int index) {
        return index >= 0 && index < items.size() && items.get(index).contentBuilder() != null;
    }

    @Override @Nullable Widget customContentWidget(int index) {
        if (contentSlots == null) return null;
        @Nullable ContentSlot slot = contentSlots.get(index);
        return slot == null ? null : slot.wrapper;
    }

    @Override void recordCustomRowSize(int index, float width, float height) {
        if (customRowSizes == null) customRowSizes = new HashMap<>();
        float[] dims = customRowSizes.computeIfAbsent(index, _ -> new float[2]);
        dims[0] = width;
        dims[1] = height;
    }

    @Override float customRowWidth(int index) {
        if (customRowSizes == null) return Float.NaN;
        float[] dims = customRowSizes.get(index);
        return dims == null ? Float.NaN : dims[0];
    }

    @Override float customRowHeight(int index) {
        if (customRowSizes == null) return Float.NaN;
        float[] dims = customRowSizes.get(index);
        return dims == null ? Float.NaN : dims[1];
    }

    @Override void updateVisibleCustomRows(Set<Integer> visible) {
        if (!visibleCustomRows.equals(visible)) {
            visibleCustomRows = Set.copyOf(visible);
        }
    }

    /// Exposes only the custom row wrappers belonging to currently visible popup panels.
    @Override public @Unmodifiable List<Widget> activeChildren() {
        if (contentSlots == null || visibleCustomRows.isEmpty()) return List.of();
        var active = new ArrayList<Widget>(visibleCustomRows.size());
        for (int i = 0; i < items.size(); i++) {
            if (!visibleCustomRows.contains(i)) continue;
            @Nullable ContentSlot slot = contentSlots.get(i);
            if (slot != null) active.add(slot.wrapper);
        }
        return List.copyOf(active);
    }

    /// Materializes custom row widgets lazily when opening and clears hosted children on close.
    @Override void onExpandedChanged(boolean expanded) {
        if (!hasCustomContent) return;
        if (!expanded) {
            visibleCustomRows = Set.of();
            setControlChildren();
            return;
        }
        if (contentSlots == null) {
            var map = new HashMap<Integer, ContentSlot>();
            for (int i = 0; i < items.size(); i++) {
                var item = items.get(i);
                var builder = item.contentBuilder();
                if (builder == null) continue;
                int rowIndex = i;
                var raw = Objects.requireNonNull(builder.get(), "content").materialize();
                var wrapper = BoxWidget.create().child(raw);
                wrapper.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
                var created = new ContentSlot(wrapper, resolveRowInk(rowIndex), raw);
                wrapper.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
                    if (isMounted()) {
                        org.glavo.oruto.theme.Theme.from(environment());
                        created.ink = resolveRowInk(rowIndex);
                    }
                    return created.ink;
                }));
                if (!item.label().isEmpty()) {
                    wrapper.semanticInvisible(true);
                }
                map.put(i, created);
            }
            contentSlots = map;
        }
        var ordered = new ArrayList<Widget>(contentSlots.size());
        for (int i = 0; i < items.size(); i++) {
            @Nullable ContentSlot slot = contentSlots.get(i);
            if (slot != null) ordered.add(slot.wrapper);
        }
        setControlChildren(ordered);
        syncCustomRowInks();
    }

    /// Refreshes foreground ink on mounted custom menu rows when highlight changes.
    @Override void onHighlightChanged() {
        syncCustomRowInks();
    }

    /// Resolves contrasting foreground ink for row {@code index} via the active popup skin.
    private Color resolveRowInk(int index) {
        boolean active = inPath(index);
        boolean selected = checked(index);
        boolean disabled = disabledAt(index);
        @Nullable var skin = popupSkin();
        if (skin != null) return skin.rowInk(this, index, active, selected, disabled);
        var p = theme().palette();
        return disabled ? p.textDisabled() : destructiveAt(index) ? p.negative() : p.textPrimary();
    }

    /// Synchronizes cached foreground ink on custom popup rows outside commit propagation phases.
    private void syncCustomRowInks() {
        if (contentSlots == null || !isExpanded() || !isMounted()) return;
        var phase = runtime().currentPhase();
        if (phase != org.glavo.oruto.core.CommitPhase.IDLE
                && phase != org.glavo.oruto.core.CommitPhase.EVENT_BATCH
                && phase != org.glavo.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
            return;
        }
        contentSlots.forEach((index, slot) -> {
            Color next = resolveRowInk(index);
            if (!next.equals(slot.ink)) {
                slot.ink = next;
                slot.wrapper.markDirty(DirtyDomain.STYLE);
            }
        });
    }

    /// Executes a command after the popup has closed.
    @Override void choose(int i) {
        if (boundActions != null && i >= 0 && i < boundActions.size()) {
            var action = boundActions.get(i);
            if (action != null) action.trigger();
            return;
        }
        Objects.requireNonNull(items.get(i).action()).run();
    }
}
