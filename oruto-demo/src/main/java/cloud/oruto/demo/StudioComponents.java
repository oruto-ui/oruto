package cloud.oruto.demo;
import cloud.oruto.core.widgets.Row;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Affine;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.LineCap;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemeAppearance;
import cloud.oruto.widgets.theme.ThemePalette;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Theme-aware building blocks shared across every Oruto Studio page.
@NotNullByDefault
final class StudioComponents {
    /// Semantic color intent for badges and KPI readouts.
    enum BadgeTone {
        /// Muted neutral surface.
        NEUTRAL,
        /// Primary accent tint.
        ACCENT,
        /// Informational status tint.
        INFORMATIVE,
        /// Positive success tint.
        POSITIVE,
        /// Cautionary notice tint.
        NOTICE,
        /// Destructive or error tint.
        NEGATIVE
    }

    /// Utility container only.
    private StudioComponents() {}

    /// Creates an elevated content card whose colors respond to environment theme overrides.
    static Box card(Widget content) {
        var box = Box.create().child(content);
        box.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surface()))
                .bind(StyleKey.FOREGROUND, () -> Theme.from(box.environment()).palette().textPrimary())
                .bind(StyleKey.SHADOW, () -> Theme.from(box.environment()).metrics().elevationSm())
                .borderWidth(1)
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var current = Theme.from(box.environment());
                    return current.appearance() == ThemeAppearance.HIGH_CONTRAST
                            ? current.palette().border() : current.palette().borderSubtle();
                })
                .pseudo(PseudoState.FOCUS_WITHIN, focused -> focused.bind(StyleKey.BORDER_COLOR,
                        () -> Theme.from(box.environment()).palette().accent()))
                .rounded(14)
                .paddingInline(18)
                .paddingBlock(14));
        return box;
    }

    /// Creates a flat secondary surface card for nested groupings and previews.
    static Box subtleCard(Widget content) {
        var box = Box.create().child(content);
        box.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surfaceSubtle()))
                .bind(StyleKey.FOREGROUND, () -> Theme.from(box.environment()).palette().textPrimary())
                .borderWidth(1)
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var current = Theme.from(box.environment());
                    return current.appearance() == ThemeAppearance.HIGH_CONTRAST
                            ? current.palette().border() : current.palette().borderSubtle();
                })
                .rounded(10)
                .paddingInline(14)
                .paddingBlock(12));
        return box;
    }

    /// Builds a section heading with title, descriptive subtitle, and optional trailing action.
    static Widget sectionHeader(String title, String subtitle, @Nullable Widget trailing) {
        var heading = TextWidget.of(title).maxLines(1);
        heading.style(s -> s.fontSize(15.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(heading.environment()).palette().textPrimary()));
        var caption = TextWidget.of(subtitle).maxLines(2);
        caption.style(s -> s.fontSize(12.5f)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(caption.environment()).palette().textSecondary()));
        var left = FlexItem.grow(1).applyTo(Flex.create(FlexDirection.BLOCK).gap(2)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(heading, caption));
        return trailing == null ? left
                : Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(left, trailing);
    }

    /// Creates a reactive pill badge tinted according to the active theme palette.
    static Widget badge(Supplier<String> text, BadgeTone tone) {
        var label = TextWidget.bind(text).maxLines(1);
        var pill = Box.create().child(label);
        pill.style(s -> s.rounded(999).paddingInline(10).paddingBlock(3).borderWidth(1)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(badgeBg(Theme.from(pill.environment()), tone)))
                .bind(StyleKey.BORDER_COLOR, () -> badgeBorder(Theme.from(pill.environment()), tone)));
        label.style(s -> s.fontSize(11.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> badgeFg(Theme.from(label.environment()), tone)));
        return pill;
    }

    /// Creates a pill badge with static text.
    static Widget staticBadge(String text, BadgeTone tone) {
        return badge(() -> text, tone);
    }

    /// Creates a compact KPI tile that stretches evenly in horizontal strips.
    static Widget metricTile(String label, Supplier<String> value, BadgeTone tone) {
        var caption = TextWidget.of(label).maxLines(1);
        caption.style(s -> s.fontSize(11.5f)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(caption.environment()).palette().textSecondary()));
        var readout = TextWidget.bind(value).maxLines(1);
        readout.style(s -> s.fontSize(17.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> tone == BadgeTone.NEUTRAL
                        ? Theme.from(readout.environment()).palette().textPrimary()
                        : badgeFg(Theme.from(readout.environment()), tone)));
        return FlexItem.grow(1).applyTo(subtleCard(
                Flex.create(FlexDirection.BLOCK).gap(2).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(caption, readout)));
    }

    /// Creates a one-pixel theme-aware horizontal or vertical hairline divider.
    static Widget divider(boolean vertical) {
        var line = vertical ? Box.create().width(1) : Box.create().height(1);
        line.style(s -> s.bind(StyleKey.BACKGROUND, () -> {
            var current = Theme.from(line.environment());
            return Brush.solid(current.appearance() == ThemeAppearance.HIGH_CONTRAST
                    ? current.palette().border() : current.palette().borderSubtle());
        }));
        return line;
    }

    /// Styles a text input with theme-aware background, ink, rounding, and border.
    static TextInput styledInput(TextInput input) {
        input.style(s -> s.rounded(8).borderWidth(1)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(input.environment()).palette().surfaceSubtle()))
                .bind(StyleKey.FOREGROUND, () -> Theme.from(input.environment()).palette().textPrimary())
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(input.environment()).palette().border()));
        return input;
    }

    /// Creates a geometric brand emblem rendered with an OKLab gradient and vector wave mark.
    static Widget brandEmblem(float size) {
        return new BrandEmblem(size);
    }

    /// Builds a labeled single-value slider row with live formatted readout.
    static Widget sliderRow(String label, Signal<Float> value, float min, float max, float step,
                            Function<Float, String> format) {
        var title = TextWidget.of(label).maxLines(1);
        title.style(s -> s.fontSize(13f)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(title.environment()).palette().textPrimary()));
        var readout = TextWidget.bind(() -> format.apply(value.get())).maxLines(1);
        readout.style(s -> s.fontSize(12.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(readout.environment()).palette().textSecondary()));
        var header = Flex.create(FlexDirection.INLINE).gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(title), readout);
        var slider = new StudioSlider(value, min, max, step).semanticName(label);
        return Flex.create(FlexDirection.BLOCK).gap(4).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(header, slider);
    }

    /// Resolves a badge fill color for the requested tone and theme appearance.
    static Color badgeBg(Theme theme, BadgeTone tone) {
        ThemePalette p = theme.palette();
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return p.surface();
        Color base = toneColor(p, tone);
        return tint(base, tone == BadgeTone.NEUTRAL ? 0.10f : theme.appearance() == ThemeAppearance.DARK ? 0.06f : 0.12f);
    }

    /// Resolves a badge border color for the requested tone and theme appearance.
    static Color badgeBorder(Theme theme, BadgeTone tone) {
        ThemePalette p = theme.palette();
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return tone == BadgeTone.NEUTRAL ? p.border() : toneColor(p, tone);
        return tone == BadgeTone.NEUTRAL ? p.borderSubtle()
                : tint(toneColor(p, tone), theme.appearance() == ThemeAppearance.DARK ? 0.20f : 0.30f);
    }

    /// Resolves a legible badge foreground ink for the requested tone.
    static Color badgeFg(Theme theme, BadgeTone tone) {
        ThemePalette p = theme.palette();
        return tone == BadgeTone.NEUTRAL ? p.textSecondary() : toneColor(p, tone);
    }

    /// Maps a semantic tone to its palette swatch.
    private static Color toneColor(ThemePalette p, BadgeTone tone) {
        return switch (tone) {
            case NEUTRAL -> p.textSecondary();
            case ACCENT -> p.accent();
            case INFORMATIVE -> p.informative();
            case POSITIVE -> p.positive();
            case NOTICE -> p.notice();
            case NEGATIVE -> p.negative();
        };
    }

    /// Produces a translucent variant of a color in its native space.
    static Color tint(Color c, float alpha) {
        return Color.of(c.space(), c.c0(), c.c1(), c.c2(), Math.clamp(alpha, 0f, 1f));
    }

    /// Vector logo badge displayed at the top of the navigation rail.
    @NotNullByDefault
    private static final class BrandEmblem extends Widget implements OverlayPainter {
        /// Square logical edge length.
        private final float edge;

        /// Stores the fixed badge edge.
        BrandEmblem(float edge) {
            this.edge = edge;
            focusable(false);
        }

        /// Reserves a square box.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(edge, edge));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints an OKLab rounded square with a crisp vector wave stroke.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            float e = Math.min(area.width(), area.height());
            if (e <= 0) return;
            var box = RoundedRect.of(0, 0, e, e, e * 0.28f);
            canvas.fillRoundedRect(box, Gradient.linearOklab(0, 0, e, e,
                    Color.argb8(0xff1b347a), Color.argb8(0xff6b4ce6)));
            var wave = Path.builder();
            wave.moveTo(e * 0.18f, e * 0.56f);
            wave.cubicTo(e * 0.30f, e * 0.18f, e * 0.42f, e * 0.88f, e * 0.54f, e * 0.48f);
            wave.cubicTo(e * 0.64f, e * 0.20f, e * 0.72f, e * 0.74f, e * 0.82f, e * 0.44f);
            canvas.strokePath(wave.build(), Stroke.width(Math.max(1.5f, e * 0.1f)).capRound(),
                    Brush.solid(Color.argb8(0xff93ffe0)));
        }
    }

    /// Accessible single-value slider bound directly to a float signal.
    @NotNullByDefault
    static final class StudioSlider extends Widget implements OverlayPainter {
        /// Default grab cursor feedback.
        private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();
        /// Backing reactive value.
        private final Signal<Float> value;
        /// Inclusive lower domain bound.
        private final float min;
        /// Inclusive upper domain bound.
        private final float max;
        /// Keyboard increment step.
        private final float step;
        /// Active pointer ID while dragging, or -1 when idle.
        private int dragPointer = -1;

        /// Creates a slider over the finite interval [min, max].
        StudioSlider(Signal<Float> value, float min, float max, float step) {
            this.value = Objects.requireNonNull(value);
            this.min = min;
            this.max = max;
            this.step = step;
            focusable(true);
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
            onKey(EventPhase.AT_TARGET, this::handleKey);
        }

        /// Supplies grab cursor feedback without overriding inline styles.
        @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

        /// Publishes slider semantics for assistive clients.
        @Override public SemanticRole semanticRole() { return SemanticRole.SLIDER; }

        /// Publishes the lower domain bound.
        @Override public @Nullable Double semanticValueMin() { return (double) min; }

        /// Publishes the upper domain bound.
        @Override public @Nullable Double semanticValueMax() { return (double) max; }

        /// Publishes the current clamped value.
        @Override public @Nullable Double semanticValueNow() { return (double) clamped(); }

        /// Tracks both value and environment theme changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                value.get();
                Theme.from(environment());
            });
        }

        /// Drops any active drag pointer on unmount.
        @Override protected void onUnmount() {
            dragPointer = -1;
            super.onUnmount();
        }

        /// Clamps the current value into [min, max].
        private float clamped() {
            return Math.clamp(value.peek(), min, max);
        }

        /// Writes a clamped value and invalidates semantics when it changes.
        private void setValue(float next) {
            float clamped = Math.clamp(next, min, max);
            if (Float.compare(value.peek(), clamped) != 0) {
                value.set(clamped);
                if (isMounted()) markDirty(cloud.oruto.core.DirtyDomain.SEMANTICS);
            }
        }

        /// Quantizes and writes a normalized drag fraction.
        private void applyFraction(float fraction) {
            float raw = min + Math.clamp(fraction, 0f, 1f) * (max - min);
            float snapped = step > 0 ? min + Math.round((raw - min) / step) * step : raw;
            setValue(snapped);
        }

        /// Handles click, drag capture, and release.
        private void handlePointer(cloud.oruto.core.input.RoutedEventContext<cloud.oruto.core.input.PointerEvent> cx) {
            var ev = cx.event();
            var dispatcher = runtime().inputDispatcher();
            if (ev.action() == PointerAction.CANCEL && ev.pointerId() == dragPointer) {
                dispatcher.releasePointerCapture(dragPointer);
                dragPointer = -1;
                setPseudoState(PseudoState.PRESSED, false);
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            var hits = runtime().lastHitTestSnapshot();
            var entry = hits == null ? null : hits.entry(this, null);
            if (entry == null) return;
            var bounds = entry.worldBounds();
            float fraction = environment().get(Environment.WRITING_MODE).isVertical()
                    ? (bounds.maxY() - ev.y() - 9f) / Math.max(1f, bounds.height() - 18f)
                    : (ev.x() - bounds.x() - 9f) / Math.max(1f, bounds.width() - 18f);
            if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && dragPointer < 0) {
                if (isDisabled() || hits.isBlocked(this, null)) return;
                dragPointer = ev.pointerId();
                runtime().focusManager().requestFocus(new FocusTarget(this, null), false);
                dispatcher.setPointerCapture(dragPointer, this, null);
                setPseudoState(PseudoState.PRESSED, true);
                applyFraction(fraction);
                cx.preventDefault();
                cx.stopPropagation();
            } else if (ev.pointerId() == dragPointer) {
                if (ev.action() == PointerAction.MOVE) {
                    applyFraction(fraction);
                } else if (ev.action() == PointerAction.UP) {
                    dispatcher.releasePointerCapture(dragPointer);
                    dragPointer = -1;
                    setPseudoState(PseudoState.PRESSED, false);
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Handles horizontal, vertical, and boundary keys.
        private void handleKey(cloud.oruto.core.input.RoutedEventContext<cloud.oruto.core.input.KeyEvent> cx) {
            if (isDisabled()) return;
            if (cx.event().action() != KeyAction.DOWN && cx.event().action() != KeyAction.REPEAT) return;
            float current = clamped();
            float delta = step > 0 ? step : (max - min) * 0.05f;
            float next = switch (cx.event().physicalKey()) {
                case LEFT, DOWN -> current - delta;
                case RIGHT, UP -> current + delta;
                case HOME -> min;
                case END -> max;
                default -> Float.NaN;
            };
            if (!Float.isNaN(next)) {
                setValue(next);
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Allocates the available inline extent with a comfortable hit target.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean vertical = cx.writingMode().isVertical();
            float span = vertical ? limits.maxHeight() : limits.maxWidth();
            if (!Float.isFinite(span)) span = 200f;
            var size = limits.constrain(vertical ? new Size(24f, span) : new Size(span, 24f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the track, active accent fill, elevated thumb, and focus ring.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            if (environment().get(Environment.WRITING_MODE).isVertical()) {
                canvas.withTransform(new Affine(0, 1, 0, -1, 0, area.height()),
                        c -> paintSlider(c, area.height(), area.width()));
            } else paintSlider(canvas, area.width(), area.height());
        }

        /// Higher values are to the right or above the thumb.
        private void paintSlider(Canvas canvas, float length, float thickness) {
            if (length < 20f || thickness <= 0f) return;
            var theme = Theme.from(environment());
            var p = theme.palette();
            float pad = 9f;
            float trackW = Math.max(1f, length - pad * 2f);
            float cy = thickness / 2;
            float trackH = 4f;
            float frac = Math.clamp((clamped() - min) / Math.max(1e-6f, max - min), 0f, 1f);
            float thumbX = pad + frac * trackW;
            var track = RoundedRect.of(pad, cy - trackH / 2f, trackW, trackH, trackH / 2f);
            canvas.fillRoundedRect(track, Brush.solid(p.surfaceActive()));
            var active = RoundedRect.of(pad, cy - trackH / 2f, Math.max(0f, thumbX - pad), trackH, trackH / 2f);
            canvas.fillRoundedRect(active, Brush.solid(isDisabled() ? p.textDisabled() : p.accent()));
            float r = (pseudoStateMask() & PseudoState.PRESSED.mask()) != 0 ? 8f : 7f;
            var thumb = RoundedRect.of(thumbX - r, cy - r, r * 2f, r * 2f, r);
            canvas.fillRoundedRect(thumb, Brush.solid(p.surface()));
            canvas.strokeRoundedRect(thumb, 2f, Brush.solid(isDisabled() ? p.textDisabled() : p.accent()));
            if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                var ring = RoundedRect.of(thumbX - r - 3f, cy - r - 3f, (r + 3f) * 2f, (r + 3f) * 2f, r + 3f);
                canvas.strokeRoundedRect(ring, 2f, Brush.solid(p.focusRing()));
            }
        }
    }
}
