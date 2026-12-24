package cloud.oruto.widgets;

import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.component.*;
import cloud.oruto.core.control.*;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.*;
import cloud.oruto.core.layout.*;
import cloud.oruto.core.semantics.*;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.text.*;
import cloud.oruto.widgets.icon.*;
import cloud.oruto.widgets.theme.*;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-selection pages with a roving tab stop and lazy page content.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Tabs<K> extends Component {
    /// Immutable tab order.
    private final @Unmodifiable List<TabItem<K>> items;
    /// Local value for uncontrolled selection.
    private final Signal<K> local;
    /// External authority, when supplied.
    private final ReadableSignal<K> selected;
    /// Selection intent.
    private Consumer<K> listener;
    /// Keyboard activation policy.
    private TabActivationMode mode = TabActivationMode.AUTOMATIC;
    /// Stable header retained across page replacements.
    private final Bar<K> bar;
    /// Stable parent for the header across remounts.
    private final Flex body;

    /// Rejects ambiguous keys and unavailable initial selections.
    private Tabs(List<TabItem<K>> items, K initial, @Nullable ReadableSignal<K> external, Consumer<K> listener) {
        this.items = List.copyOf(items);
        var keys = new HashSet<K>();
        for (var item : this.items) if (!keys.add(item.key())) throw new IllegalArgumentException("Duplicate tab key");
        local = Signal.of(initial);
        selected = external == null ? local : external;
        this.listener = listener;
        bar = new Bar<>(this);
        body = Flex.create(FlexDirection.BLOCK)
                .crossAxisAlignment(cloud.oruto.core.widgets.CrossAxisAlignment.STRETCH)
                .children(bar, cloud.oruto.core.widgets.FlexItem.grow(1).applyTo(Switch.of(selected, key -> {
                    var item = this.items.get(index(key));
                    return new Panel().children(item.content().get()).semanticName(item.label());
                })));
        body.onNavigation(cx -> {
            if (cx.isDefaultPrevented()) return;
            int step = switch (cx.event().action()) {
                case PAGE_PREV -> -1;
                case PAGE_NEXT -> 1;
                default -> 0;
            };
            if (step == 0) return;
            int from = index(selectedKey());
            for (int i = 1; i <= this.items.size(); i++) {
                int next = Math.floorMod(from + step * i, this.items.size());
                if (!this.items.get(next).disabled()) {
                    bar.move(next, true, true);
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
            }
        });
    }

    /// Creates locally managed tabs.
    public static <K> Tabs<K> of(List<TabItem<K>> items, K initial) {
        return new Tabs<>(items, initial, null, key -> {});
    }

    /// Emits requests without writing to the supplied selection.
    public static <K> Tabs<K> controlled(List<TabItem<K>> items, ReadableSignal<K> selected, Consumer<K> onChange) {
        return new Tabs<>(items, selected.peek(), selected, onChange);
    }

    /// Configures arrow-key activation.
    public Tabs<K> activationMode(TabActivationMode mode) {
        checkMutation();
        this.mode = Objects.requireNonNull(mode);
        return this;
    }

    /// Replaces the selection callback.
    public Tabs<K> onChange(Consumer<K> listener) {
        checkMutation();
        this.listener = Objects.requireNonNull(listener);
        return this;
    }

    /// Access to the replaceable header skin.
    public Bar<K> bar() {
        return bar;
    }

    /// Current page identity.
    public K selectedKey() {
        return selected.peek();
    }

    /// Finds an available tab for a selection.
    private int index(K key) {
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            if (item.key().equals(key) && !item.disabled()) return i;
        }
        throw new IllegalArgumentException("Unknown or disabled tab key");
    }

    /// A distinct panel is mounted only when the selected key changes.
    @Override
    protected Widget build(BuildContext cx) {
        return body;
    }

    /// Names the page independently from its descendants.
    @NotNullByDefault
    private static final class Panel extends ContainerWidget {
        /// Exposes the selected content region.
        @Override public SemanticRole semanticRole() { return SemanticRole.TAB_PANEL; }

        /// Allows a retained page description to return on later selections.
        @Override protected void onUnmount() { clearGenerated(); }
    }

    /// Header control. Each item owns a stable independent part.
    @SuppressWarnings("exports")
    @NotNullByDefault
    public static final class Bar<K> extends SpectrumControl<Bar<K>> {
        /// Default pointer feedback for this control.
        private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.POINTER).build();

        /// Preserves cursor feedback when the application customizes other properties.
        @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

        /// Owning page model.
        private final Tabs<K> owner;
        /// Independent focus identities in logical order.
        private final @Unmodifiable List<PartId> ids;
        /// Current roving position.
        private int active;

        /// Starts on the selected item.
        private Bar(Tabs<K> owner) {
            super(new Behavior<>(), new Skin<>());
            this.owner = owner;
            ids = owner.items.stream().map(item -> PartId.of(item.label())).toList();
            active = owner.index(owner.selectedKey());
            focusable(false);
        }

        /// Tab descriptors in page order.
        public @Unmodifiable List<TabItem<K>> items() { return owner.items; }

        /// Returns the part associated with one tab.
        public PartId part(int index) { return ids.get(index); }

        /// Watches externally controlled page changes safely.
        @Override protected void onMount() {
            super.onMount();
            watchLayout(() -> {
                K key = owner.selected.get();
                for (int i = 0; i < owner.items.size(); i++) {
                    var item = owner.items.get(i);
                    if (item.key().equals(key) && !item.disabled()) {
                        active = i;
                        return;
                    }
                }
            });
        }

        /// Identifies the parent of all tab buttons.
        @Override public SemanticRole semanticRole() { return SemanticRole.TAB_LIST; }

        /// Only one of the available parts is sequentially focusable.
        @Override public boolean isTabStop(@Nullable PartId part) { return part == ids.get(active); }

        /// Blocks disabled options even for accessibility actions.
        @Override public boolean isPartDisabled(PartId part) {
            int i = ids.indexOf(part);
            return i < 0 || owner.items.get(i).disabled();
        }

        /// Selection can differ from focus in manual mode.
        @Override public int semanticFlags(@Nullable PartId part) {
            return part == ids.get(owner.index(owner.selectedKey())) ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Changes focus and optionally requests a page switch.
        private void move(int index, boolean activate, boolean keyboard) {
            if (index < 0 || owner.items.get(index).disabled()) return;
            if (!runtime().focusManager().requestFocus(new FocusTarget(this, ids.get(index)), keyboard)) return;
            active = index;
            K next = owner.items.get(index).key();
            if (activate && !next.equals(owner.selectedKey())) {
                if (owner.selected == owner.local) owner.local.set(next);
                owner.listener.accept(next);
            }
        }

        /// Shapes one inline label at the current density.
        private @Nullable TextLayoutResult label(String value) {
            return shape(value, 0, environment().get(Environment.WRITING_MODE), theme().fontSize(ControlSize.M));
        }

        /// Physical progression of the inline axis.
        private boolean vertical() { return environment().get(Environment.WRITING_MODE).isVertical(); }

        /// Horizontal language direction.
        private boolean rtl() { return !vertical() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL; }
    }

    /// Logical keyboard, pointer and assistive activation.
    @NotNullByDefault
    private static final class Behavior<K> implements ControlBehavior<Bar<K>> {
        /// Selects the pressed tab on primary pointer press only.
        @Override public void pointer(Bar<K> c, RoutedEventContext<PointerEvent> cx) {
            if (cx.event().button() > 1) return;
            if (cx.event().action() == PointerAction.DOWN && cx.targetPartId() != null)
                c.move(c.ids.indexOf(cx.targetPartId()), true, false);
        }

        /// Wraps on the inline axis and skips unavailable items.
        @Override public void key(Bar<K> c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.UP || cx.targetPartId() == null) return;
            int i = c.ids.indexOf(cx.targetPartId());
            int n = c.ids.size();
            int delta = 1;
            switch (cx.event().physicalKey()) {
                case HOME -> i = -1;
                case END -> { i = n; delta = -1; }
                case LEFT, RIGHT -> {
                    if (c.vertical()) return;
                    delta = (cx.event().physicalKey() == PhysicalKey.LEFT) != c.rtl() ? -1 : 1;
                }
                case UP, DOWN -> {
                    if (!c.vertical()) return;
                    delta = cx.event().physicalKey() == PhysicalKey.UP ? -1 : 1;
                }
                case ENTER, SPACE -> {
                    cx.preventDefault();
                    c.move(i, true, true);
                    return;
                }
                default -> { return; }
            }
            cx.preventDefault();
            int next = Navigation.next(n, i, delta, k -> c.owner.items.get(k).disabled());
            c.move(next, c.owner.mode == TabActivationMode.AUTOMATIC, true);
        }

        /// Requests explicit activation.
        @Override public boolean perform(Bar<K> c, @Nullable PartId id, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || id == null || c.isPartDisabled(id)) return false;
            c.move(c.ids.indexOf(id), true, true);
            return true;
        }
    }

    /// Equal-width tab strip with an accent indicator on the panel side.
    @NotNullByDefault
    private static final class Skin<K> implements ControlSkin<Bar<K>> {
        /// Shaped labels are retained between paints.
        private final List<@Nullable TextLayoutResult> labels = new ArrayList<>();

        /// Uses the largest natural label to size the tabs.
        @Override public LayoutMetrics measure(Bar<K> c, LayoutContext cx, BoxConstraints limits) {
            labels.clear();
            var theme = c.theme();
            float extent = 60;
            for (var item : c.items()) {
                @Nullable var shape = c.label(item.label());
                labels.add(shape);
                float inline = shape == null ? item.label().length() * 8f
                        : c.vertical() ? shape.extent().height() : shape.extent().width();
                extent = Math.max(extent, inline + 2 * theme.padding(ControlSize.M) + (item.icon() == null ? 0 : 20));
            }
            extent *= labels.size();
            float h = theme.height(ControlSize.M);
            var size = limits.constrain(c.vertical() ? new Size(h, extent) : new Size(extent, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Uses the same subdivision for painting and hit testing.
        private Rect segment(Bar<K> c, Rect box, int i) {
            int n = c.ids.size();
            float length = (c.vertical() ? box.height() : box.width()) / n;
            return c.vertical() ? new Rect(box.x(), box.y() + i * length, box.width(), length)
                    : new Rect(box.x() + (c.rtl() ? n - 1 - i : i) * length, box.y(), length, box.height());
        }

        /// Emits a tab part even for a disabled item.
        @Override public @Unmodifiable List<SubPart> subParts(Bar<K> c, Rect b) {
            var result = new ArrayList<SubPart>();
            for (int i = 0; i < c.ids.size(); i++) {
                var item = c.items().get(i);
                result.add(new SubPart(c.part(i), segment(c, b, i), !item.disabled(), true, SemanticRole.TAB,
                        item.label(), null, null, null));
            }
            return List.copyOf(result);
        }

        /// Paints baseline divider, labels, optional icons and an independent keyboard ring.
        @Override public void paint(Bar<K> c, Canvas canvas, Rect b, float scale) {
            var theme = c.theme();
            var p = theme.palette();
            var dividerColor = theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.borderSubtle();
            if (c.vertical()) {
                float dx = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                        ? b.x() : b.maxX() - 1;
                canvas.fillRect(new Rect(dx, b.y(), 1, b.height()), Brush.solid(dividerColor));
            } else {
                canvas.fillRect(new Rect(b.x(), b.maxY() - 1, b.width(), 1), Brush.solid(dividerColor));
            }
            for (int i = 0; i < c.ids.size(); i++) {
                var item = c.items().get(i);
                Rect r = segment(c, b, i);
                boolean selected = c.owner.selectedKey().equals(item.key());
                int mask = c.partPseudoStateMask(c.part(i));
                boolean disabled = c.isEffectivelyDisabled() || item.disabled();
                Color color = disabled ? p.textDisabled() : selected ? p.accent() : p.textPrimary();
                if (!disabled && (mask & PseudoState.PRESSED.mask()) != 0)
                    canvas.fillRect(r, Brush.solid(p.surfaceActive()));
                else if (!disabled && (mask & PseudoState.HOVERED.mask()) != 0)
                    canvas.fillRect(r, Brush.solid(p.surfaceHover()));
                if (selected) {
                    float x = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                            ? r.x() : r.maxX() - 2;
                    canvas.fillRect(c.vertical() ? new Rect(x, r.y(), 2, r.height())
                            : new Rect(r.x(), r.maxY() - 2, r.width(), 2), Brush.solid(color));
                }
                @Nullable var shape = labels.get(i);
                var tabShape = shape;
                canvas.withClip(r, clip -> {
                    if (item.icon() != null) {
                        float labelExtent = tabShape == null ? 0
                                : c.vertical() ? tabShape.extent().height() : tabShape.extent().width();
                        float total = 14 + (labelExtent > 0 ? 6 + labelExtent : 0);
                        if (c.vertical()) {
                            float start = r.centerY() - total / 2;
                            VectorIcons.paint(clip, item.icon(), new Rect(r.centerX() - 7, start, 14, 14), color, 1.5f);
                            if (tabShape != null) {
                                Navigation.label(clip, new Rect(r.x(), start + 20, r.width(), labelExtent), tabShape, color);
                            }
                        } else {
                            float start = r.centerX() - total / 2;
                            var iconRect = new Rect(c.rtl() ? r.centerX() + total / 2 - 14 : start, r.centerY() - 7, 14, 14);
                            VectorIcons.paint(clip, item.icon(), iconRect, color, 1.5f);
                            if (tabShape != null) {
                                float textX = c.rtl() ? start : start + 20;
                                Navigation.label(clip, new Rect(textX, r.y(), labelExtent, r.height()), tabShape, color);
                            }
                        }
                    } else {
                        Navigation.label(clip, r, tabShape, color);
                    }
                });
                c.ring(canvas, r, 5, c.part(i));
            }
        }
    }
}
