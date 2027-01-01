package org.glavo.oruto.example.gallery;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.RangeSlider;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.Calendar;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.ColorFormat;
import org.glavo.oruto.widgets.ColorPicker;
import org.glavo.oruto.widgets.DatePicker;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.RadioGroup;
import org.glavo.oruto.widgets.RadioOption;
import org.glavo.oruto.widgets.Rating;
import org.glavo.oruto.widgets.RatingPrecision;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.TimeFormat;
import org.glavo.oruto.widgets.TimePicker;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.envText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.wrapRow;

/// Selection control previews for the widget catalog.
@NotNullByDefault
final class CatalogSelectionPreviews {
    /// Static helpers only.
    private CatalogSelectionPreviews() {}

    /// Card preview for Checkbox.
    static WidgetSpec checkboxCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Checkbox.of("Unchecked", CheckState.UNCHECKED).disabled(ctx.disabled()),
                Checkbox.of("Checked", CheckState.CHECKED).disabled(ctx.disabled()),
                Checkbox.of("Mixed", CheckState.INDETERMINATE).disabled(ctx.disabled()));
    }

    /// Detail preview for Checkbox tri-state interaction.
    static WidgetSpec checkboxDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var a = Signal.ofBoolean(true);
        var b = Signal.ofBoolean(false);
        var parent = Signal.computed(() -> a.get() && b.get() ? CheckState.CHECKED
                : !a.get() && !b.get() ? CheckState.UNCHECKED : CheckState.INDETERMINATE);
        return col(
                Checkbox.controlled("Select all", parent, next -> {
                    boolean checked = next == CheckState.CHECKED;
                    a.set(checked);
                    b.set(checked);
                    ctx.onEvent().accept("Select all=" + checked);
                }).disabled(ctx.disabled()),
                Checkbox.controlled("Hardware acceleration",
                        Signal.computed(() -> a.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                        next -> a.set(next == CheckState.CHECKED)).disabled(ctx.disabled()),
                Checkbox.controlled("Subpixel LCD text",
                        Signal.computed(() -> b.get() ? CheckState.CHECKED : CheckState.UNCHECKED),
                        next -> b.set(next == CheckState.CHECKED)).disabled(ctx.disabled()));
    }

    /// Card preview for RadioGroup.
    static WidgetSpec radioGroupCard(CatalogPreviewContext ctx, StudioMessages m) {
        return RadioGroup.of(List.of(
                        new RadioOption<>("a", "Standard"),
                        new RadioOption<>("b", "Expressive")), "a")
                .disabled(ctx.disabled());
    }

    /// Detail preview for RadioGroup.
    static WidgetSpec radioGroupDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var choice = Signal.of("auto");
        return col(
                caption("Vertical Radio Group"),
                RadioGroup.controlled(List.of(
                        new RadioOption<>("auto", "Automatic backend"),
                        new RadioOption<>("gpu", "GPU hardware pipeline"),
                        new RadioOption<>("cpu", "Software CPU rasterizer")), choice, v -> {
                    choice.set(v);
                    ctx.onEvent().accept("Radio: " + v);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for ToggleSwitch.
    static WidgetSpec toggleSwitchCard(CatalogPreviewContext ctx, StudioMessages m) {
        var on = Signal.ofBoolean(true);
        var off = Signal.ofBoolean(false);
        return wrapRow(
                ToggleSwitch.controlled("On", on, v -> {
                    on.set(v);
                    ctx.onEvent().accept("Switch On=" + v);
                }).disabled(ctx.disabled()),
                ToggleSwitch.controlled("Off", off, off::set).disabled(ctx.disabled()));
    }

    /// Detail preview for ToggleSwitch sizes.
    static WidgetSpec toggleSwitchDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var state = Signal.ofBoolean(true);
        return col(
                ToggleSwitch.controlled("Default", state, state::set).disabled(ctx.disabled()),
                ToggleSwitch.of("Static on", true).disabled(ctx.disabled()),
                ToggleSwitch.of("Static disabled on", true).disabled(true));
    }

    /// Card preview for Slider.
    static WidgetSpec sliderCard(CatalogPreviewContext ctx, StudioMessages m) {
        var value = Signal.ofDouble(62.0);
        return col(
                Slider.controlled(0, 100, 1, value, v -> {
                    value.set(v);
                    ctx.onEvent().accept("Slider: " + Math.round(v));
                }).disabled(ctx.disabled()),
                envText(Signal.computed(() -> Math.round(value.get()) + "%"), 12f, 600f));
    }

    /// Detail preview for Slider with ticks and value bubble.
    static WidgetSpec sliderDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var continuous = Signal.ofDouble(45.0);
        var stepped = Signal.ofDouble(60.0);
        return col(
                caption("Continuous"),
                Slider.controlled(0, 100, 1, continuous, continuous::set).disabled(ctx.disabled()),
                caption("Stepped with Ticks & Value Bubble"),
                Slider.controlled(0, 100, 20, stepped, v -> {
                    stepped.set(v);
                    ctx.onEvent().accept("Stepped slider: " + Math.round(v));
                }).showTicks(true).showValueBubble(true).disabled(ctx.disabled()));
    }

    /// Card preview for RangeSlider.
    static WidgetSpec rangeSliderCard(CatalogPreviewContext ctx, StudioMessages m) {
        return RangeSlider.of(0, 100, 5, 25, 75).disabled(ctx.disabled());
    }

    /// Detail preview for RangeSlider with live interval readout.
    static WidgetSpec rangeSliderDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var range = Signal.of(new org.glavo.oruto.core.control.RangeSlider.Range(20, 80));
        return col(
                caption("Dual-Thumb Interval"),
                RangeSlider.controlled(0, 100, 5, range, next -> {
                    range.set(next);
                    ctx.onEvent().accept("Range: [" + Math.round(next.lower()) + ", " + Math.round(next.upper()) + "]");
                }).disabled(ctx.disabled()),
                envText(Signal.computed(() -> {
                    var r = range.get();
                    return "Selected interval: [" + Math.round(r.lower()) + ", " + Math.round(r.upper()) + "]";
                }), 12.5f, 500f));
    }

    /// Card preview for Calendar.
    static WidgetSpec calendarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Calendar.of(LocalDate.of(2026, 12, 25)).showTodayButton(false).disabled(ctx.disabled());
    }

    /// Detail preview for single-date and range Calendar.
    static WidgetSpec calendarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var date = Signal.of((@Nullable LocalDate) LocalDate.of(2026, 12, 25));
        var range = Signal.of((@Nullable DateRange) new DateRange(
                LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 18)));
        return col(
                caption("Single Date"),
                Calendar.controlled(date, d -> {
                    date.set(d);
                    ctx.onEvent().accept("Calendar: " + d);
                }).showTodayButton(true).disabled(ctx.disabled()),
                caption("Date Range"),
                Calendar.controlledRange(range, r -> {
                    range.set(r);
                    ctx.onEvent().accept("Calendar range: " + r);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for DatePicker.
    static WidgetSpec datePickerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return DatePicker.of(LocalDate.of(2026, 12, 25)).clearable(true).disabled(ctx.disabled());
    }

    /// Detail preview for DatePicker single and range triggers.
    static WidgetSpec datePickerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var date = Signal.of((@Nullable LocalDate) LocalDate.of(2026, 12, 25));
        var range = Signal.of((@Nullable DateRange) new DateRange(
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 27)));
        return col(
                caption("Single Date Picker"),
                DatePicker.controlled(date, d -> {
                    date.set(d);
                    ctx.onEvent().accept("DatePicker: " + d);
                }).clearable(true).disabled(ctx.disabled()),
                caption("Date Range Picker"),
                DatePicker.controlledRange(range, r -> {
                    range.set(r);
                    ctx.onEvent().accept("DateRangePicker: " + r);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for ColorPicker.
    static WidgetSpec colorPickerCard(CatalogPreviewContext ctx, StudioMessages m) {
        var color = Signal.of(Color.argb8(0xFF3B82F6));
        return ColorPicker.controlled(color, c -> {
            color.set(c);
            ctx.onEvent().accept("Color: #" + String.format("%06X", c.toARGB8() & 0xFFFFFF));
        }).showAlpha(true).format(ColorFormat.OKLCH).disabled(ctx.disabled());
    }

    /// Detail preview for ColorPicker interactive panel.
    static WidgetSpec colorPickerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var color = Signal.of(Color.argb8(0xFF6750A4));
        return col(
                caption("Interactive sRGB / OKLCH Picker Panel"),
                ColorPicker.controlledPanel(color, c -> {
                    color.set(c);
                    ctx.onEvent().accept("Color: #" + String.format("%06X", c.toARGB8() & 0xFFFFFF));
                }).showAlpha(true).format(ColorFormat.OKLCH).presets(GalleryState.M3_SEEDS).disabled(ctx.disabled()));
    }

    /// Card preview for TimePicker.
    static WidgetSpec timePickerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return TimePicker.of(LocalTime.of(9, 30))
                .format(TimeFormat.HOUR_24)
                .minuteStep(5)
                .disabled(ctx.disabled());
    }

    /// Detail preview for TimePicker popup and inline column modes.
    static WidgetSpec timePickerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var time = Signal.of(LocalTime.of(14, 15));
        return col(
                caption("12h & 24h Triggers"),
                wrapRow(
                        TimePicker.controlled(time, t -> {
                            time.set(t);
                            ctx.onEvent().accept("TimePicker: " + t);
                        }).format(TimeFormat.HOUR_12).minuteStep(5).disabled(ctx.disabled()),
                        TimePicker.controlled(time, time::set)
                                .format(TimeFormat.HOUR_24).showSeconds(true).disabled(ctx.disabled())),
                caption("Inline Column Selector"),
                TimePicker.controlled(time, time::set).format(TimeFormat.HOUR_24).minuteStep(15).inline(true));
    }

    /// Card preview for Rating.
    static WidgetSpec ratingCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Rating.of(3.5)
                .precision(RatingPrecision.HALF)
                .caption("3.5 (128)")
                .clearable(true)
                .disabled(ctx.disabled());
    }

    /// Detail preview for Rating precision, placeholder, and read-only states.
    static WidgetSpec ratingDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var value = Signal.ofDouble(4.0);
        return col(
                caption("Interactive Full & Half Precision"),
                wrapRow(
                        Rating.controlled(value, v -> {
                            value.set(v);
                            ctx.onEvent().accept("Rating: " + v);
                        }).precision(RatingPrecision.HALF).clearable(true).caption("Half step").disabled(ctx.disabled()),
                        Rating.of(0.0).placeholderValue(4.2).caption("Aggregate 4.2").disabled(ctx.disabled())),
                caption("Read-Only"),
                Rating.of(4.5).precision(RatingPrecision.HALF).readOnly(true).size(ControlSize.L).caption("4.5 / 5"));
    }
}
