package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 bottom navigation bar (`80dp` classic / `64dp` expressive + bottom safe inset),
/// supporting classic vertical stacked items and Expressive horizontal pill items.
@NotNullByDefault
public final class M3NavigationBarWidget extends Component {
    /// Width threshold above which {@link M3NavigationBarItemLayout#AUTO_RESPONSIVE} switches to horizontal items.
    static final float HORIZONTAL_BREAKPOINT = 600f;

    /// Ordered navigation destinations.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback invoked with the chosen destination ID.
    private final Consumer<String> onSelect;
    /// Configured item layout policy (defaults to {@link M3NavigationBarItemLayout#VERTICAL}).
    private M3NavigationBarItemLayout itemLayout = M3NavigationBarItemLayout.VERTICAL;
    /// Last bar width observed during layout for {@link M3NavigationBarItemLayout#AUTO_RESPONSIVE}.
    private float lastBarWidth;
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

    /// Configures item layout mode ({@code VERTICAL}, {@code HORIZONTAL}, or {@code AUTO_RESPONSIVE}).
    public M3NavigationBarWidget itemLayout(M3NavigationBarItemLayout layout) {
        checkMutation();
        M3NavigationBarItemLayout next = Objects.requireNonNull(layout, "layout");
        if (itemLayout != next) {
            itemLayout = next;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            for (var tab : tabs) {
                tab.markDirty(DirtyDomain.LAYOUT);
                tab.markDirty(DirtyDomain.PAINT);
            }
        }
        return this;
    }

    /// Returns the configured item layout policy.
    public M3NavigationBarItemLayout itemLayout() {
        return itemLayout;
    }

    /// Resolves whether items currently render horizontally based on {@link #itemLayout}, theme, and width.
    public boolean isHorizontalLayout() {
        return switch (itemLayout) {
            case VERTICAL -> false;
            case HORIZONTAL -> true;
            case AUTO_RESPONSIVE -> isMounted()
                    && Material3Tokens.from(environment()).motion().expressive()
                    && lastBarWidth >= HORIZONTAL_BREAKPOINT;
        };
    }

    /// Resolves the active {@link M3Destination.Mode} for child items.
    private M3Destination.Mode resolveDestinationMode() {
        return isHorizontalLayout() ? M3Destination.Mode.BAR_HORIZONTAL : M3Destination.Mode.BAR_VERTICAL;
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
        for (var item : items) {
            if (item.isSection()) continue;
            int idx = tabs.size();
            var tab = new M3Destination(item, this::resolveDestinationMode, M3NavigationLabelBehavior.ALL,
                    Signal.computedBoolean(() -> selectedId.get().equals(item.id())),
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
    private final class SafeBottomBar extends ContainerWidget {
        /// Wraps the navigation strip.
        SafeBottomBar(Widget bar) { children(bar); }

        /// Expands height by bottom safe-area inset in one layout pass and tracks width for responsive layout.
        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            float bottomInset = Math.max(0f, environment().get(Environment.SAFE_INSETS).height());
            float barHeight = Material3Tokens.from(environment()).motion().expressive() ? 64f : 80f;
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            lastBarWidth = maxW;
            var child = children().getFirst();
            var m = cx.layout(child, new org.glavo.oruto.core.layout.BoxConstraints(
                    limits.minWidth(), maxW, barHeight, barHeight), false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(m.width(), m.height() + bottomInset));
            return org.glavo.oruto.core.layout.LayoutMetrics.of(size.width(), size.height());
        }
    }
}
