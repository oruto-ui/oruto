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
public final class Menu extends PopupChoice<Menu> implements HoverBoundary {
    /// Parent row for each command, or minus one at the top level.
    private final int[] parents;
    /// Number of top-level rows.
    private final int roots;
    /// Optional owner for sibling traversal.
    @Nullable MenuBar bar;

    @Override public void onHoverWithin(boolean hovered) {
        if (hovered && bar != null) bar.hover(this);
    }

    @Override boolean sibling(int delta) {
        if (bar == null) return false;
        bar.step(this, delta);
        return true;
    }

    @Override int parentIndex(int i) { return i < 0 ? -1 : parents[i]; }
    @Override public boolean isMenuBarItem() { return bar != null; }
    @Override int rootCount() { return roots; }
    @Override boolean checked(int i) { return items.get(i).checked(); }
    @Override boolean branch(int i) { return i >= 0 && !items.get(i).children().isEmpty(); }

    /// Displayed command collection.
    private final @Unmodifiable List<MenuItem> items;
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
    private Menu(String title, List<MenuItem> items, int roots) {
        super(items.stream().map(MenuItem::label).toList(), false);
        this.items = List.copyOf(items);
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
    }

    /// Builds a command group with a trigger.
    public static Menu of(String title, List<MenuItem> items) {
        var flat = new ArrayList<>(items);
        for (int i = 0; i < flat.size(); i++) flat.addAll(flat.get(i).children());
        return new Menu(title, flat, items.size());
    }

    /// Accessible description and visible trigger.
    @Override String caption() { return title; }

    /// Separators cannot receive focus.
    @Override boolean separator(int i) { return !branch(i) && items.get(i).action() == null; }

    /// Skips unavailable actions during traversal.
    @Override boolean disabledAt(int i) { return items.get(i).disabled() || separator(i); }

    /// Marks destructive actions so popup skins apply negative emphasis ink.
    @Override boolean destructiveAt(int i) {
        return items.get(i).role() == org.glavo.oruto.theme.ActionRole.DESTRUCTIVE;
    }

    /// Visible accelerator description, formatting structured accelerators using platform conventions.
    @Override String hint(int i) {
        var item = items.get(i);
        if (!item.shortcut().isEmpty()) return item.shortcut();
        var acc = item.accelerator();
        if (acc == null) return "";
        var etiquette = environment().get(org.glavo.oruto.theme.PlatformEtiquette.KEY);
        return acc.formatDisplay(
                etiquette.primaryModifierMask(),
                etiquette.primaryModifierMask() == org.glavo.oruto.core.input.KeyEvent.META);
    }

    /// Executes a command after the popup has closed.
    @Override void choose(int i) { Objects.requireNonNull(items.get(i).action()).run(); }
}
