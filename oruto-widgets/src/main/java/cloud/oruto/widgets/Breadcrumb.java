package cloud.oruto.widgets;

import cloud.oruto.core.component.*;
import cloud.oruto.core.widgets.*;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.semantics.*;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.scene.Brush;
import cloud.oruto.text.*;
import cloud.oruto.widgets.theme.*;
import cloud.oruto.widgets.icon.*;
import java.util.*;
import org.jetbrains.annotations.*;

/// Logical path with a compact menu for hidden ancestors.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Breadcrumb extends Component {
    private final @Unmodifiable List<BreadcrumbItem> items;
    private int limit = Integer.MAX_VALUE;

    private Breadcrumb(List<BreadcrumbItem> items) {
        this.items = List.copyOf(items);
        semanticName("Breadcrumb");
    }

    public static Breadcrumb of(List<BreadcrumbItem> items) { return new Breadcrumb(items); }
    public static Breadcrumb of(BreadcrumbItem... items) { return of(List.of(items)); }
    public Breadcrumb maxVisible(int count) { limit = count < 2 ? Integer.MAX_VALUE : count; return this; }
    @Override public SemanticRole semanticRole() { return SemanticRole.GROUP; }

    @Override protected Widget build(BuildContext cx) {
        var parts = new ArrayList<Widget>();
        var separator = environment().get(Environment.WRITING_MODE).isVertical() ? StandardIcon.CHEVRON_DOWN
                : environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL
                ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT;
        for (int i = 0; i < items.size(); i++) {
            if (i != 0) parts.add(IconWidget.of(separator).size(12));
            if (i == 1 && items.size() > limit) {
                int end = items.size() - limit + 1;
                var menu = items.subList(i, end).stream()
                        .map(item -> new MenuItem(item.label(), "", item.action() == null, item.action())).toList();
                parts.add(MenuBar.of(List.of(new MenuBarMenu("...", menu))).useNativeMenuBarWhenAvailable(false));
                i = end - 1;
                continue;
            }
            var item = items.get(i);
            if (item.action() != null && i != items.size() - 1) {
                parts.add(ActionButton.of(item.label(), item.action()).leadingIcon(item.icon()).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET));
            } else {
                if (item.icon() != null) parts.add(IconWidget.of(item.icon()).size(14));
                var current = FormField.caption(environment(), item::label);
                current.style(s -> s.fontWeight(600).fontSize(13).bind(StyleKey.FOREGROUND,
                        () -> Theme.from(environment()).palette().textPrimary()));
                parts.add(current);
            }
        }
        return Flex.create(FlexDirection.INLINE).gap(4).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(parts.toArray(Widget[]::new));
    }
}
