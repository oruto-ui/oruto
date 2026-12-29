package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Releases caller-owned content when a transient panel is dismissed.
@NotNullByDefault
final class M3Slot extends Component {
    /// Content retained by the caller across openings.
    private final Widget content;

    /// Wraps one panel slot.
    M3Slot(Widget content) { this.content = content; }

    /// Direct component children are detached on unmount.
    @Override protected Widget build(BuildContext cx) { return content; }
}
