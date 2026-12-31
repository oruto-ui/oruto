package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.*;

/// Expandable sections with cyclic keyboard navigation among enabled headers.
@NotNullByDefault
public final class AccordionWidget extends Component {
    private final @Unmodifiable List<AccordionItem> items;
    private final List<ActionButtonWidget> headers = new ArrayList<>();
    private final Signal<@Unmodifiable Set<String>> local = Signal.of(Set.of());
    private ReadableSignal<@Unmodifiable Set<String>> expanded = local;
    private Consumer<@Unmodifiable Set<String>> change = local::set;
    private boolean multiple, keep;
    private boolean collapseAll = true;

    private AccordionWidget(List<AccordionItem> items) {
        this.items = List.copyOf(items);
        if (items.stream().map(AccordionItem::id).distinct().count() != items.size())
            throw new IllegalArgumentException("Duplicate accordion id");
    }

    public static AccordionWidget of(List<AccordionItem> items) { return new AccordionWidget(items); }
    public static AccordionWidget controlled(List<AccordionItem> items, ReadableSignal<@Unmodifiable Set<String>> expandedIds,
                                       Consumer<@Unmodifiable Set<String>> onChange) {
        var result = of(items);
        result.expanded = expandedIds;
        result.change = onChange;
        return result;
    }
    public AccordionWidget allowMultiple(boolean value) { checkBeforeMount(); multiple = value; return this; }
    public AccordionWidget allowCollapseAll(boolean value) { checkBeforeMount(); collapseAll = value; return this; }
    public AccordionWidget keepMounted(boolean value) { checkBeforeMount(); keep = value; return this; }
    public AccordionWidget initiallyExpanded(String... ids) {
        if (!isMounted() && expanded == local) {
            local.set(Set.of(ids));
        }
        return this;
    }

    private void toggle(String id) {
        var current = expanded.peek();
        var next = new HashSet<>(current);
        if (next.remove(id)) {
            if (!collapseAll && next.isEmpty()) return;
        } else {
            if (!multiple) next.clear();
            next.add(id);
        }
        change.accept(Set.copyOf(next));
    }

    private void navigate(int index, RoutedEventContext<KeyEvent> cx) {
        if (cx.event().action() == KeyAction.UP) return;
        var mode = environment().get(Environment.WRITING_MODE);
        int direction = switch (cx.event().physicalKey()) {
            case HOME -> { index = -1; yield 1; }
            case END -> { index = 0; yield -1; }
            case UP -> mode.isVertical() ? 0 : -1;
            case DOWN -> mode.isVertical() ? 0 : 1;
            case LEFT -> !mode.isVertical() ? 0 : mode == WritingMode.VERTICAL_RL ? 1 : -1;
            case RIGHT -> !mode.isVertical() ? 0 : mode == WritingMode.VERTICAL_RL ? -1 : 1;
            default -> 0;
        };
        if (direction == 0) return;
        for (int n = 0; n < headers.size(); n++) {
            index = Math.floorMod(index + direction, headers.size());
            var button = headers.get(index);
            if (button.isDisabled()) continue;
            focusManager().requestFocus(new FocusTarget(button), FocusOrigin.KEYBOARD);
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
    }

    @Override protected Widget build(BuildContext cx) {
        headers.clear();
        var nodes = new ArrayList<Widget>();
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        for (var item : items) {
            if (!nodes.isEmpty()) nodes.add(DividerWidget.auto());
            var open = Signal.computedBoolean(() -> expanded.get().contains(item.id()));
            int index = headers.size();
            var button = ActionButtonWidget.of(item.title(), () -> toggle(item.id()))
                    .controlStyle(ControlStyle.QUIET).variant(ControlVariant.PRIMARY).expansion(open::get)
                    .leadingIcon(rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT);
            button.disabled(item.disabled());
            button.onKey(EventPhase.AT_TARGET, event -> navigate(index, event));
            headers.add(button);
            nodes.add(item.trailing() == null ? button : FlexWidget.create(FlexDirection.INLINE).gap(8)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexLayoutData.grow(1).applyTo(button), new ContentSlotWidget(item.trailing().materialize())));
            nodes.add(keep ? BoxWidget.create().clipContent(true).child(new DisclosureWidget.Retained(item.content().get().materialize(), open, () -> {
                        if (!expanded.peek().contains(item.id())) toggle(item.id());
                    }))
                    : ShowWidget.when(open::get, () -> item.content().get().materialize()));
        }
        var body = FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(nodes.toArray(Widget[]::new));
        return BoxWidget.create().child(body).style(s -> s.rounded(10).borderWidth(1)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var t = Theme.from(environment());
                    return t.appearance() == ThemeAppearance.HIGH_CONTRAST
                            ? t.palette().border() : t.palette().borderSubtle();
                }));
    }
}
