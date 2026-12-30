package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// General-purpose ordered child container without layout policy.
@NotNullByDefault
public class ContainerWidget extends Widget {
    /// Starts empty.
    public ContainerWidget() {}

    /// Materializes and assigns {@link WidgetSource} children before mount or during reconciliation.
    public ContainerWidget children(WidgetSource... sources) {
        var next = new ArrayList<Widget>(sources.length);
        for (var source : sources) {
            next.add(Objects.requireNonNull(source, "source").materialize());
        }
        return applyChildren(List.copyOf(next));
    }

    /// Materializes and assigns a list of {@link WidgetSource} children.
    public ContainerWidget children(List<? extends WidgetSource> sources) {
        Objects.requireNonNull(sources, "sources");
        var next = new ArrayList<Widget>(sources.size());
        for (var source : sources) {
            next.add(Objects.requireNonNull(source, "source").materialize());
        }
        return applyChildren(List.copyOf(next));
    }

    /// Applies validated materialized children immediately before mount or queues replacement.
    private ContainerWidget applyChildren(List<Widget> next) {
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
