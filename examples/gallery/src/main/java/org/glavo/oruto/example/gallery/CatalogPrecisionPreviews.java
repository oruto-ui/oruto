package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.ArcDragMode;
import org.glavo.oruto.widgets.ArcSlider;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.NumberFieldStepMode;
import org.glavo.oruto.widgets.Scale;
import org.glavo.oruto.widgets.ScaleIndicator;
import org.glavo.oruto.widgets.ScaleMode;
import org.glavo.oruto.widgets.ScaleSection;
import org.glavo.oruto.widgets.Tone;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.envText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.wrapRow;

/// HMI & Precision Controls previews for {@link Scale}, {@link ArcSlider}, rotary knobs, and cursor-digit inputs.
@NotNullByDefault
final class CatalogPrecisionPreviews {
    /// Static helpers only.
    private CatalogPrecisionPreviews() {}

    /// Default green/amber/red alert zones spanning {@code 0..100}.
    private static List<ScaleSection> alertSections() {
        return List.of(
                ScaleSection.ofTone(0, 70, Tone.POSITIVE),
                ScaleSection.ofTone(70, 90, Tone.WARNING),
                ScaleSection.ofTone(90, 100, Tone.NEGATIVE));
    }

    /// Card preview for {@link Scale} showing a compact horizontal ruler with alert bands.
    static WidgetSpec scaleCard(CatalogPreviewContext ctx, StudioMessages m) {
        var reading = Signal.ofDouble(64.0);
        return Scale.of(0, 100)
                .mode(ScaleMode.HORIZONTAL_BOTTOM)
                .majorTicks(6)
                .minorTicksPerMajor(4)
                .sections(alertSections())
                .indicator(reading)
                .disabled(ctx.disabled());
    }

    /// Detail preview for {@link Scale} showcasing linear and circular gauge modes.
    static WidgetSpec scaleDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var temp = Signal.ofDouble(76.0);
        return col(
                caption("HMI & Precision Controls — Linear Scale & Circular Gauge"),
                Scale.of(0, 100)
                        .mode(ScaleMode.HORIZONTAL_TOP)
                        .majorTicks(6)
                        .minorTicksPerMajor(4)
                        .sections(alertSections())
                        .indicators(List.of(ScaleIndicator.triangle(temp), ScaleIndicator.rangeBar(temp, 0)))
                        .disabled(ctx.disabled()),
                Scale.of(0, 100)
                        .mode(ScaleMode.ROUND_OUTER)
                        .majorTicks(6)
                        .minorTicksPerMajor(3)
                        .sections(alertSections())
                        .indicator(temp)
                        .size(ControlSize.M)
                        .disabled(ctx.disabled()));
    }

    /// Card preview for {@link ArcSlider}.
    static WidgetSpec arcSliderCard(CatalogPreviewContext ctx, StudioMessages m) {
        var value = Signal.ofDouble(68.0);
        return wrapRow(
                ArcSlider.controlled(0, 100, value, v -> {
                    value.set(v);
                    ctx.onEvent().accept("ArcSlider: " + Math.round(v));
                }).showValueLabel(true).formatter(v -> Math.round(v) + "%").disabled(ctx.disabled()));
    }

    /// Detail preview for {@link ArcSlider} covering circular ring, centered EQ arc, and rim scale.
    static WidgetSpec arcSliderDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var level = Signal.ofDouble(72.0);
        var eq = Signal.ofDouble(3.0);
        var freq = Signal.ofDouble(440.0);
        return col(
                caption("HMI & Precision Controls — ArcSlider, Centered EQ & Cursor-Digit Readout"),
                wrapRow(
                        ArcSlider.controlled(0, 100, level, level::set)
                                .dragMode(ArcDragMode.CIRCULAR)
                                .sections(alertSections())
                                .showValueLabel(true)
                                .formatter(v -> Math.round(v) + "%")
                                .scale(Scale.of(0, 100).mode(ScaleMode.ROUND_OUTER).majorTicks(5).minorTicksPerMajor(2).showLabels(false))
                                .disabled(ctx.disabled()),
                        ArcSlider.controlled(-12, 12, eq, eq::set)
                                .centered(true)
                                .step(0.5)
                                .doubleClickReset(0.0)
                                .showValueLabel(true)
                                .formatter(v -> (v > 0 ? "+" : "") + v + " dB")
                                .disabled(ctx.disabled())),
                NumberField.controlled(freq, freq::set)
                        .range(0, 9999.999)
                        .stepMode(NumberFieldStepMode.CURSOR_DIGIT)
                        .fixedWidthDigits(4, 3)
                        .suffix(" Hz")
                        .disabled(ctx.disabled()));
    }

    /// Card preview for rotary knob preset.
    static WidgetSpec rotaryKnobCard(CatalogPreviewContext ctx, StudioMessages m) {
        var gain = Signal.ofDouble(0.0);
        return wrapRow(
                ArcSlider.controlledKnob(-12, 12, gain, v -> {
                    gain.set(v);
                    ctx.onEvent().accept("Knob: " + v + " dB");
                }).centered(true).step(0.5).doubleClickReset(0.0).disabled(ctx.disabled()),
                envText(Signal.computed(() -> (gain.get() > 0 ? "+" : "") + gain.get() + " dB"), 12f, 600f));
    }

    /// Detail preview for rotary knobs with vertical-linear DAW dragging and Shift fine-tuning.
    static WidgetSpec rotaryKnobDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var pan = Signal.ofDouble(0.0);
        var drive = Signal.ofDouble(35.0);
        return col(
                caption("HMI & Precision Controls — RotaryKnob (Vertical Drag, Shift 0.1x, Double-Click Reset)"),
                wrapRow(
                        ArcSlider.controlledKnob(-100, 100, pan, pan::set)
                                .centered(true)
                                .doubleClickReset(0.0)
                                .label("Pan")
                                .disabled(ctx.disabled()),
                        ArcSlider.controlledKnob(0, 100, drive, drive::set)
                                .sections(alertSections())
                                .doubleClickReset(25.0)
                                .label("Drive")
                                .disabled(ctx.disabled())));
    }
}
