package org.glavo.oruto.widgets;
import org.glavo.oruto.core.input.HoverBoundary;
import java.util.ArrayList;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.Nullable;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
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
    /// Optional live observable actions aligned 1:1 with {@link #items} (null entries denote separators).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> boundActions;
    /// Trigger label.
    private final String title;
    /// A contextual row remains in place until the menu closes.
    private @Nullable VisualOrderFreezeable.VisualOrderLock lock;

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
