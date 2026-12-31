package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 vertical navigation rail (`80dp` wide, optional header/FAB, `56x32dp` active pill).
@NotNullByDefault
public final class M3NavigationRailWidget extends Component implements OverlayPainter {
    /// Label visibility policies for rail destinations.
    @NotNullByDefault
    public enum LabelBehavior {
        /// Always show labels beneath icons.
        ALL,
        /// Show labels only for the active destination.
        SELECTED,
        /// Hide all rail labels.
        NONE
    }

    /// Vertical alignment of the destination group inside the rail.
    @NotNullByDefault
    public enum GroupAlignment {
        /// Anchors destinations near the top below the optional header.
        TOP,
        /// Centers destinations vertically in the remaining rail height.
        CENTER
    }

    /// Ordered destinations.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Optional header widget (for example menu icon button and/or `M3FabWidget`).
    private @Nullable Widget header;
    /// Label visibility policy.
    private LabelBehavior labelBehavior = LabelBehavior.ALL;
    /// Destination group vertical alignment.
    private GroupAlignment groupAlignment = GroupAlignment.TOP;
    /// Whether to draw the trailing hairline divider (defaults to `false` per MD3 spec).
    private boolean showDivider;
    /// Destination tab references for Up/Down arrow navigation.
    private final List<M3Destination> tabs = new ArrayList<>();

    /// Constructs a controlled vertical navigation rail.
    public M3NavigationRailWidget(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                            Consumer<String> onSelect) {
        this.items = List.copyOf(Objects.requireNonNull(items));
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        semanticName("Navigation rail");
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surface())));
    }

    /// Creates a controlled navigation rail.
    public static M3NavigationRailWidget controlled(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationRailWidget(items, selectedId, onSelect);
    }

    /// Sets an optional header widget (such as a menu button or `M3FabWidget`, flattened inside the rail).
    public M3NavigationRailWidget header(@Nullable Widget widget) {
        if (widget instanceof M3FabWidget fab) {
            fab.elevationMode(M3FabWidget.ElevationMode.FLAT);
        } else if (widget instanceof M3ExtendedFabWidget extFab) {
            extFab.elevationMode(M3FabWidget.ElevationMode.FLAT);
        }
        header = widget;
        return this;
    }

    /// Sets the label visibility behavior.
    public M3NavigationRailWidget labelBehavior(LabelBehavior value) {
        labelBehavior = Objects.requireNonNull(value);
        return this;
    }

    /// Sets vertical alignment of the destination group.
    public M3NavigationRailWidget groupAlignment(GroupAlignment value) {
        groupAlignment = Objects.requireNonNull(value);
        return this;
    }

    /// Enables or disables the optional trailing hairline divider (default `false`).
    public M3NavigationRailWidget showDivider(boolean value) {
        showDivider = value;
        return this;
    }

    /// Exposes `TAB_LIST` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TAB_LIST; }

    /// Opts into `surface` rail background painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds the `80dp` vertical column separating header (`40dp` gap) from the destination group.
    @Override
    protected Widget build(BuildContext cx) {
        tabs.clear();
        var group = ColumnWidget.create().gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .mainAxisAlignment(groupAlignment == GroupAlignment.CENTER
                        ? MainAxisAlignment.CENTER : MainAxisAlignment.START);
        var entries = new ArrayList<Widget>();
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            int idx = i;
            var tab = new M3Destination(item, true, labelBehavior,
                    Signal.computed(() -> selectedId.get().equals(item.id())),
                    () -> onSelect.accept(item.id()), delta -> moveFocus(idx, delta));
            tabs.add(tab);
            entries.add(tab);
        }
        group.children(entries.toArray(Widget[]::new));
        FlexLayoutData.grow(1f).applyTo(group);

        var outer = ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (header != null) {
            var headerWrap = BoxWidget.create().style(s -> s.paddingBlock(0f)).child(header);
            var spacer = BoxWidget.create().height(40f);
            outer.children(headerWrap, spacer, group);
        } else {
            outer.children(group);
        }
        var box = BoxWidget.create().width(80f).style(s -> s.paddingBlock(12f));
        box.children(outer);
        return box;
    }

    /// Moves keyboard focus cyclically on Up/Down arrow keys.
    private void moveFocus(int index, int delta) {
        if (tabs.isEmpty()) return;
        int next = Math.floorMod(index + delta, tabs.size());
        focusManager().requestFocus(new FocusTarget(tabs.get(next), null), FocusOrigin.KEYBOARD, true);
    }

    /// Paints the optional trailing hairline divider above children (mirrored in RTL).
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (!showDivider || bounds.isEmpty()) return;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var colors = Material3Tokens.from(environment()).colors();
        canvas.fillRect(new Rect(rtl ? bounds.x() : bounds.maxX() - 1f, bounds.y(), 1f, bounds.height()),
                Brush.solid(colors.outlineVariant()));
    }
}
