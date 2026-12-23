package cloud.oruto.widgets.collection;

import org.jetbrains.annotations.NotNullByDefault;
import cloud.oruto.base.reactive.ReadableIntSignal;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.core.component.Widget;
import java.util.Comparator;
import java.util.Objects;
import java.util.function.BiFunction;
import org.jetbrains.annotations.Nullable;

/// Immutable column definition. Each table owns its resized widths.
/// The builder receives the live row value and its current visual index.
@NotNullByDefault
@SuppressWarnings("exports")
public record TableColumn<T>(String id, String title, float width, float minWidth, float maxWidth,
                             boolean resizable, @Nullable Comparator<T> comparator,
                             BiFunction<ReadableSignal<T>, ReadableIntSignal, Widget> cellBuilder) {
    /// Requires a positive finite working width inside the permitted interval.
    public TableColumn {
        Objects.requireNonNull(id);
        Objects.requireNonNull(title);
        Objects.requireNonNull(cellBuilder);
        if (!(minWidth > 0 && minWidth <= width && width <= maxWidth && Float.isFinite(width))) {
            throw new IllegalArgumentException("Invalid column width");
        }
    }
}
