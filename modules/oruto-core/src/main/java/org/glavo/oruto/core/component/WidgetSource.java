package org.glavo.oruto.core.component;

import org.jetbrains.annotations.NotNullByDefault;

/// A source capable of supplying a retained {@link Widget} during tree assembly.
@NotNullByDefault
public sealed interface WidgetSource permits Widget, WidgetSpec {
    /// Materializes or returns the retained widget for one mount site.
    Widget materialize();
}
