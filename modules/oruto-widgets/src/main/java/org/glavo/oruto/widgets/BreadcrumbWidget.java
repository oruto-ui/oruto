package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.widgets.icon.*;
import java.util.*;
import org.jetbrains.annotations.*;

/// Logical path with a compact menu for hidden ancestors.
@NotNullByDefault
public final class BreadcrumbWidget extends Component {
    private final @Unmodifiable List<BreadcrumbItem> items;
    private int limit = Integer.MAX_VALUE;

    private BreadcrumbWidget(List<BreadcrumbItem> items) {
        this.items = List.copyOf(items);
        semanticName("Breadcrumb");
    }

    public static BreadcrumbWidget of(List<BreadcrumbItem> items) { return new BreadcrumbWidget(items); }
    public static BreadcrumbWidget of(BreadcrumbItem... items) { return of(List.of(items)); }
    /// Configures the maximum visible items before mounting.
    public BreadcrumbWidget maxVisible(int count) {
        checkBeforeMount();
        limit = count < 2 ? Integer.MAX_VALUE : count;
        return this;
    }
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
                        .map(item -> item.action() == null ? MenuItem.disabled(item.label())
                                : MenuItem.of(item.label(), item.action())).toList();
                parts.add(MenuWidget.of("...", menu));
                i = end - 1;
                continue;
            }
            var item = items.get(i);
            if (item.action() != null && i != items.size() - 1) {
                parts.add(ActionButtonWidget.of(item.label(), item.action()).leadingIcon(item.icon()).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET));
            } else {
                if (item.icon() != null) parts.add(IconWidget.of(item.icon()).size(14));
                var current = FormFieldWidget.caption(environment(), item::label);
                current.style(s -> s.fontWeight(600).fontSize(13).bind(StyleKey.FOREGROUND,
                        () -> Theme.from(environment()).palette().textPrimary()));
                parts.add(current);
            }
        }
        return FlexWidget.create(FlexDirection.INLINE).gap(4).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(parts.toArray(Widget[]::new));
    }
}
