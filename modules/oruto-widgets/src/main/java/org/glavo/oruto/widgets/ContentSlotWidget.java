package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Temporarily parents caller-owned content for one mount of a composite skin.
@NotNullByDefault
public final class ContentSlotWidget extends Component {
    /// Externally supplied subtree.
    private final Widget child;

    /// Borrows a detached widget.
    public ContentSlotWidget(Widget child) {
        this.child = child;
    }

    /// The component releases this child on detach so the next skin can adopt it.
    @Override protected Widget build(BuildContext cx) {
        return child;
    }
}
