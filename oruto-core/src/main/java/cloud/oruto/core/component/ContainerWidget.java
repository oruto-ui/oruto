package cloud.oruto.core.component;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// General-purpose ordered child container without layout policy.
@SuppressWarnings("exports")
@NotNullByDefault
public class ContainerWidget extends Widget {
    /// Starts empty.
    public ContainerWidget() {}

    /// Sets children immediately before mount, or queues replacement for reconciliation.
    public final ContainerWidget children(Widget... widgets) {
        var next = List.of(widgets);
        if (mountScope == null) {
            WidgetHost.validate(this, next);
            for (var old : children) old.parent = null;
            children = next;
            for (var child : children) child.parent = this;
        } else {
            host().queue(this, () -> host().replace(this, next));
        }
        return this;
    }
}
