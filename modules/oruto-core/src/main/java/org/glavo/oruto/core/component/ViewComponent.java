package org.glavo.oruto.core.component;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Retained component adapter materializing a {@link View} once per mount.
@NotNullByDefault
final class ViewComponent extends Component {
    /// Immutable view description evaluated once per mount.
    private final View view;

    /// Wraps {@code view} inside a fresh retained component instance.
    ViewComponent(View view) {
        this.view = Objects.requireNonNull(view, "view");
    }

    @Override
    protected WidgetSource build(BuildContext cx) {
        return view.build(cx);
    }
}
