package org.glavo.oruto.charts.scale;

import org.glavo.oruto.charts.data.CategoryColumn;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Categorical scale mapping zero-based category indices with half-unit outer padding ({@code [-0.5, n - 0.5]}).
@NotNullByDefault
public final class CategoryScale implements AxisScale {
    /// Backing category labels.
    private final CategoryColumn categories;

    /// Constructs a scale for {@code categories}.
    private CategoryScale(CategoryColumn categories) {
        this.categories = Objects.requireNonNull(categories, "categories");
    }

    /// Creates a categorical scale over {@code categories}.
    public static CategoryScale of(CategoryColumn categories) {
        return new CategoryScale(categories);
    }

    /// Creates a categorical scale over explicit label strings.
    public static CategoryScale of(String... labels) {
        return new CategoryScale(CategoryColumn.of(labels));
    }

    /// Returns the backing category column.
    public CategoryColumn categories() {
        return categories;
    }

    /// Returns the default padded range covering every category slot.
    public AxisRange fullRange() {
        return categories.isEmpty() ? new AxisRange(-0.5, 0.5) : new AxisRange(-0.5, categories.size() - 0.5);
    }

    /// Maps category index coordinates linearly onto {@code [0, 1]}.
    @Override
    public double toNormalized(double value, AxisRange range) {
        if (!Double.isFinite(value)) return Double.NaN;
        return (value - range.min()) / range.span();
    }

    /// Inverts normalized position back to category index space.
    @Override
    public double fromNormalized(double t, AxisRange range) {
        return range.min() + t * range.span();
    }

    /// Returns the category label nearest {@code value} for hover tooltips.
    @Override
    public String formatValue(double value, AxisRange range, Locale locale,
                              @Nullable DoubleFunction<String> customFormatter) {
        if (customFormatter != null) return customFormatter.apply(value);
        int idx = (int) Math.rint(value);
        if (idx >= 0 && idx < categories.size()) return categories.label(idx);
        return "";
    }

    /// Emits category labels inside {@code range}, skipping evenly when crowded.
    @Override
    public @Unmodifiable List<AxisTick> generateTicks(AxisRange range, int targetCount, Locale locale,
                                                      @Nullable DoubleFunction<String> customFormatter) {
        if (categories.isEmpty()) return List.of();
        int first = Math.max(0, (int) Math.ceil(range.min() - 1e-6));
        int last = Math.min(categories.size() - 1, (int) Math.floor(range.max() + 1e-6));
        if (first > last) return List.of();
        int visible = last - first + 1;
        int stride = Math.max(1, (int) Math.ceil((double) visible / Math.max(1, targetCount)));
        var ticks = new ArrayList<AxisTick>(visible / stride + 1);
        for (int i = first; i <= last; i += stride) {
            String label = customFormatter != null ? customFormatter.apply(i) : categories.label(i);
            ticks.add(new AxisTick(i, label, true));
        }
        return List.copyOf(ticks);
    }
}
