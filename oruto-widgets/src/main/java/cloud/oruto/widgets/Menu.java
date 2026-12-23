package cloud.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// A button opening a keyboard-navigable command menu.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Menu extends PopupChoice<Menu> {
    /// Displayed command collection.
    private final @Unmodifiable List<MenuItem> items;
    /// Trigger label.
    private final String title;

    /// Creates an anchored menu.
    private Menu(String title, List<MenuItem> items) {
        super(items.stream().map(MenuItem::label).toList(), false);
        this.items = List.copyOf(items);
        this.title = title;
        semanticName(title);
    }

    /// Builds a command group with a trigger.
    public static Menu of(String title, List<MenuItem> items) {
        return new Menu(title, items);
    }

    /// Accessible description and visible trigger.
    @Override String caption() { return title; }

    /// Separators cannot receive focus.
    @Override boolean separator(int i) { return items.get(i).action() == null; }

    /// Skips unavailable actions during traversal.
    @Override boolean disabledAt(int i) { return items.get(i).disabled() || separator(i); }

    /// Visible accelerator description.
    @Override String hint(int i) { return items.get(i).shortcut(); }

    /// Executes a command after the popup has closed.
    @Override void choose(int i) { Objects.requireNonNull(items.get(i).action()).run(); }
}
