package org.glavo.oruto.example.gallery;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared typography, spacing, stage well, and motion policy for widget catalog previews.
@NotNullByDefault
final class WidgetCatalogPreviews {
    /// Minimum height enforced for compact horizontal preview wells so rows look balanced.
    private static final float COMPACT_STAGE_MIN_HEIGHT = 72f;
    /// Dot grid pitch in logical pixels inside recessed preview wells.
    private static final float DOT_SPACING = 16f;
    /// Initial dot offset from the leading and top edges of the preview well.
    private static final float DOT_OFFSET = 8f;
    /// Radius of each architectural dot inside the preview well.
    private static final float DOT_RADIUS = 0.85f;

    /// Utility container only.
    private WidgetCatalogPreviews() {}

    /// Creates a subtle theme-aware section heading reading from {@code Theme.from(widget.environment())}.
    static WidgetSpec caption(String text) {
        return () -> {
            var t = Text.of(text).maxLines(1).materialize();
            t.style(s -> s.fontSize(11f).fontWeight(700f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textSecondary()));
            return t;
        };
    }

    /// Creates a primary-ink label reading from the enclosing {@code ThemeScope}.
    static WidgetSpec envText(String text, float size, float weight) {
        return () -> {
            var t = Text.of(text).materialize();
            t.style(s -> s.fontSize(size).fontWeight(weight)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textPrimary()));
            return t;
        };
    }

    /// Creates a reactive primary-ink label reading from the enclosing {@code ThemeScope}.
    static WidgetSpec envText(ReadableSignal<String> text, float size, float weight) {
        return () -> {
            var t = Text.of(text).materialize();
            t.style(s -> s.fontSize(size).fontWeight(weight)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textPrimary()));
            return t;
        };
    }

    /// Creates a secondary-ink description reading from the enclosing {@code ThemeScope}.
    static WidgetSpec mutedText(String text) {
        return mutedText(text, 12f);
    }

    /// Creates a secondary-ink description with an explicit font size reading from the enclosing {@code ThemeScope}.
    static WidgetSpec mutedText(String text, float size) {
        return () -> {
            var t = Text.of(text).materialize();
            t.style(s -> s.fontSize(size).fontWeight(400f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textSecondary()));
            return t;
        };
    }

    /// Creates a subtle bordered container reading surface and border colors from the enclosing {@code ThemeScope}.
    static WidgetSpec frame(WidgetSpec content) {
        return () -> {
            var box = BoxWidget.create().child(content.materialize());
            box.style(s -> s
                    .paddingInline(12f)
                    .paddingBlock(10f)
                    .rounded(8f)
                    .borderWidth(1f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> {
                        var t = Theme.from(box.environment());
                        return t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? t.palette().border() : t.palette().borderSubtle();
                    }));
            return box;
        };
    }

    /// Wraps a control preview in a recessed tonal well with a subtle dot grid so white controls stay distinct.
    static WidgetSpec previewStage(WidgetSpec content, boolean compact) {
        return () -> {
            var padding = BoxWidget.create().child(content.materialize());
            float padInline = compact ? 12f : 20f;
            float padBlock = compact ? 14f : 18f;
            padding.style(s -> s.paddingInline(padInline).paddingBlock(padBlock));
            return new PreviewStageSurface(padding, compact);
        };
    }

    /// Creates a vertical column with consistent preview spacing.
    static Flex col(WidgetSpec... children) {
        return Flex.block(children).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Creates a wrapping horizontal row for control variants.
    static Wrap wrapRow(WidgetSpec... children) {
        return Wrap.of(children).spacing(8f).runSpacing(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Wraps {@code child} in {@link Environment#REDUCED_MOTION} when {@code animate} is {@code false}.
    static WidgetSpec motionGated(ReadableBooleanSignal animate, Supplier<WidgetSpec> child) {
        return Switch.of(Signal.computed(animate::get), active -> active
                ? child.get()
                : EnvironmentScope.with(Environment.REDUCED_MOTION, true, child.get()));
    }

    /// Recessed tonal showcase well painting a theme-aware background, subtle dot grid, and inner border.
    @NotNullByDefault
    private static final class PreviewStageSurface extends ContainerWidget implements UnderlayPainter {
        /// Padded inner preview container with no opaque background.
        private final Widget content;
        /// Whether compact card sizing applies a minimum height and vertical centering.
        private final boolean compact;

        /// Creates a recessed preview well wrapping {@code content}.
        PreviewStageSurface(Widget content, boolean compact) {
            this.content = Objects.requireNonNull(content, "content");
            this.compact = compact;
            children(this.content);
        }

        /// Subscribes to theme changes so live global or scoped theme switches repaint the well.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> Theme.from(environment()));
        }

        /// Measures {@link #content}, vertically centering inside compact horizontal wells.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            if (compact && !cx.writingMode().isVertical()) {
                var looseChildLimits = new BoxConstraints(limits.minWidth(), limits.maxWidth(), 0f, limits.maxHeight());
                var measured = cx.layout(content, looseChildLimits, false);
                float targetH = Math.max(measured.height(), COMPACT_STAGE_MIN_HEIGHT);
                Size constrained = limits.constrain(new Size(measured.width(), targetH));
                cx.place(content, 0f, Math.max(0f, (constrained.height() - measured.height()) * 0.5f));
                return LayoutMetrics.of(constrained.width(), constrained.height());
            }
            var measured = cx.layout(content, limits, false);
            cx.place(content, 0f, 0f);
            return measured;
        }

        /// Reports intrinsic extents, honoring {@link #COMPACT_STAGE_MIN_HEIGHT} on compact horizontal wells.
        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            float base = cx.intrinsic(content);
            boolean block = kind == IntrinsicKind.MIN_BLOCK || kind == IntrinsicKind.MAX_BLOCK;
            if (compact && block && !environment().get(Environment.WRITING_MODE).isVertical()) {
                return Math.max(base, COMPACT_STAGE_MIN_HEIGHT);
            }
            return base;
        }

        /// Paints the theme-aware recessed fill, architectural dot grid, and concentric hairline border.
        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            Theme theme = Theme.from(environment());
            ThemePalette p = theme.palette();
            @Nullable Material3Tokens m3 = theme.extension(Material3Tokens.class);
            boolean fluent = GalleryComponents.isFluent2(theme);
            boolean highContrast = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
            boolean dark = theme.appearance() == ThemeAppearance.DARK;

            // Keep well corner radius concentric with the enclosing catalog card.
            float radius = m3 != null ? 12f : fluent ? 6f : 8f;
            Color wellFill;
            if (highContrast) {
                wellFill = p.surface();
            } else if (m3 != null) {
                wellFill = dark ? m3.colors().surfaceContainerLowest() : m3.colors().surfaceContainer();
            } else if (dark) {
                wellFill = p.canvas();
            } else {
                wellFill = fluent ? p.canvas() : p.surfaceSubtle();
            }

            var shape = RoundedRect.of(bounds, CornerRadii.all(radius));
            canvas.fillRoundedRect(shape, Brush.solid(wellFill));

            if (!highContrast) {
                // Use an opaque mixed color so dot contrast stays identical across CPU and GPU linear blending.
                Color dotColor = wellFill.lerpOklab(p.textSecondary(), dark ? 0.14f : 0.13f);
                Brush dotBrush = Brush.solid(dotColor);
                float maxX = bounds.maxX();
                float maxY = bounds.maxY();
                canvas.withClip(shape, clip -> {
                    for (float y = bounds.y() + DOT_OFFSET; y < maxY; y += DOT_SPACING) {
                        for (float x = bounds.x() + DOT_OFFSET; x < maxX; x += DOT_SPACING) {
                            clip.fillCircle(x, y, DOT_RADIUS, dotBrush);
                        }
                    }
                });
            }

            Color borderColor = highContrast ? p.border()
                    : m3 != null ? m3.colors().outlineVariant() : p.borderSubtle();
            var inset = RoundedRect.of(bounds.inset(0.5f, 0.5f), CornerRadii.all(Math.max(0f, radius - 0.5f)));
            canvas.strokeRoundedRect(inset, 1f, Brush.solid(borderColor));
        }
    }
}
