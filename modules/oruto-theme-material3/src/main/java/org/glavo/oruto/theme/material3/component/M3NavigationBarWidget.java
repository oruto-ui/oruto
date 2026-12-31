package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 bottom navigation bar (`80dp` + bottom safe inset, `64x32dp` active pill indicator).
@NotNullByDefault
public final class M3NavigationBarWidget extends Component {
    /// Ordered navigation destinations.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback invoked with the chosen destination ID.
    private final Consumer<String> onSelect;
    /// Destination button widgets retained for arrow-key focus traversal.
    private final List<M3Destination> tabs = new ArrayList<>();

    /// Constructs a controlled bottom navigation bar.
    public M3NavigationBarWidget(List<M3NavigationItem> items, ReadableSignal<String> selectedId, Consumer<String> onSelect) {
        this.items = List.copyOf(Objects.requireNonNull(items));
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        semanticName("Navigation");
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surfaceContainer())));
    }

    /// Creates a controlled bottom navigation bar.
    public static M3NavigationBarWidget controlled(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                             Consumer<String> onSelect) {
        return new M3NavigationBarWidget(items, selectedId, onSelect);
    }

    /// Returns the bar height (`64dp` expressive, `80dp` standard) plus bottom safe inset.
    float totalHeight() {
        float barHeight = Material3Tokens.from(environment()).motion().expressive() ? 64f : 80f;
        float bottomInset = Math.max(0f, environment().get(Environment.SAFE_INSETS).height());
        return barHeight + bottomInset;
    }

    /// Exposes `TAB_LIST` semantic role for the navigation destination strip.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TAB_LIST; }

    /// Opts into `surfaceContainer` bar painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds evenly spaced destination tabs respecting bottom safe-area insets.
    @Override
    protected Widget build(BuildContext cx) {
        tabs.clear();
        var row = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            int idx = i;
            var tab = new M3Destination(item, false, M3NavigationRailWidget.LabelBehavior.ALL,
                    Signal.computed(() -> selectedId.get().equals(item.id())),
                    () -> onSelect.accept(item.id()), delta -> moveFocus(idx, delta));
            FlexLayoutData.grow(1f).applyTo(tab);
            tabs.add(tab);
        }
        row.children(tabs.toArray(Widget[]::new));
        return new SafeBottomBar(row);
    }

    /// Moves keyboard focus cyclically across navigation bar items on Left/Right arrows.
    private void moveFocus(int index, int delta) {
        if (tabs.isEmpty()) return;
        int next = Math.floorMod(index + delta, tabs.size());
        focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(tabs.get(next), null),
                FocusOrigin.KEYBOARD, true);
    }

    /// Adds bottom `Environment.SAFE_INSETS` padding beneath the `80dp` (`64dp` expressive) bar strip.
    @NotNullByDefault
    private static final class SafeBottomBar extends ContainerWidget {
        /// Wraps the navigation strip.
        SafeBottomBar(Widget bar) { children(bar); }

        /// Expands height by bottom safe-area inset in one layout pass.
        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            float bottomInset = Math.max(0f, environment().get(Environment.SAFE_INSETS).height());
            float barHeight = Material3Tokens.from(environment()).motion().expressive() ? 64f : 80f;
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            var child = children().getFirst();
            var m = cx.layout(child, new org.glavo.oruto.core.layout.BoxConstraints(
                    limits.minWidth(), maxW, barHeight, barHeight), false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(m.width(), m.height() + bottomInset));
            return org.glavo.oruto.core.layout.LayoutMetrics.of(size.width(), size.height());
        }
    }
}
