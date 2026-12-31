package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.svg.SVGRenderOptions;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stroke icons and the Oruto logomark used throughout the gallery.
@NotNullByDefault
final class GalleryIcons {
    /// Desktop icon shared by the main window, inspector and pinned captures.
    static TrayIconImage windowIcon() { return Desktop.ICON; }

    /// Returns a fresh copy for the browser host or mirror.
    static byte[] favicon() { return asset("favicon.ico"); }

    /// Keeps desktop resources off the Wasm startup path.
    @NotNullByDefault
    private static final class Desktop {
        /// Native shell pixels generated from the light logomark.
        private static final TrayIconImage ICON = new TrayIconImage(64, 64, asset("oruto-icon.rgba"));
    }

    /// Loads a generated branding asset from the desktop distribution.
    private static byte[] asset(String name) {
        try (var stream = Objects.requireNonNull(GalleryIcons.class.getResourceAsStream(name), name)) {
            return stream.readAllBytes();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Icon identifiers matching the gallery pages and shared toolbar actions.
    enum Icon {
        /// Dashboard grid icon for Overview.
        OVERVIEW,
        /// Component catalog blocks icon for Widget Catalog.
        CATALOG,
        /// Slider toggles icon for Controls & Forms.
        CONTROLS,
        /// Serif glyph icon for Typography & i18n.
        TYPOGRAPHY,
        /// Stacked layers icon for Virtualized Collections.
        COLLECTIONS,
        /// Code brackets icon for Code Editor.
        EDITOR,
        /// Refracting sparkle icon for Graphics & Motion.
        GRAPHICS,
        /// Browser globe icon for WebView & Hybrid.
        WEBVIEW,
        /// Monitor window icon for Desktop & Input.
        DESKTOP,
        /// Bar and trend line icon for Interactive Charts.
        CHARTS,
        /// Command prompt and cursor.
        TERMINAL,
        /// Hamburger drawer toggle for compact viewports.
        MENU,
        /// Palette icon for the unified Appearance Studio popover.
        PALETTE,
        /// Database and document icon for the Data & Editing room.
        DATA,
        /// Platform layers icon for the Hybrid & Platform room.
        PLATFORM,
        /// Play triangle glyph.
        PLAY,
        /// Pause bars glyph.
        PAUSE,
        /// Data table rows icon.
        TABLE,
        /// Card grid icon.
        GRID,
        /// Sparkle badge glyph.
        SPARK,
        /// Light, dark and high-contrast appearance indicators.
        SUN, MOON, CONTRAST,
        /// Current control spacing.
        DENSITY_COMPACT, DENSITY_COMFORTABLE, DENSITY_TOUCH,
        /// Window inspection tool.
        WRITING_HORIZONTAL, WRITING_VERTICAL, INSPECTOR
    }

    /// Utility container only.
    private GalleryIcons() {}

    /// Creates a theme-tinted vector icon widget at the requested logical square edge.
    static Widget of(Icon icon, float size) {
        return new IconView(icon, size, null);
    }

    /// Creates a vector icon widget tinted by a live theme resolver.
    static Widget of(Icon icon, float size, Function<Theme, Color> tint) {
        return new IconView(icon, size, tint);
    }

    /// Creates a theme-aware Oruto logomark.
    static Widget brandEmblem(float size) {
        return new BrandEmblem(size);
    }

    /// Paints a single 16x16 stroke icon scaled cleanly into the destination box.
    static void paint(Canvas canvas, Icon icon, Rect bounds, Color color, float strokeWidth) {
        if (bounds.isEmpty()) return;
        float sx = bounds.width() / 16f;
        float sy = bounds.height() / 16f;
        var brush = Brush.solid(color);
        var stroke = Stroke.width(strokeWidth).capRound().joinRound();
        canvas.withTransform(new Affine(sx, 0, bounds.x(), 0, sy, bounds.y()), c -> {
            switch (icon) {
                case OVERVIEW -> {
                    c.strokeRoundedRect(RoundedRect.of(2f, 2f, 5f, 5f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(9f, 2f, 5f, 5f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(2f, 9f, 5f, 5f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(9f, 9f, 5f, 5f, 1.1f), strokeWidth, brush);
                }
                case CATALOG -> {
                    c.strokeRoundedRect(RoundedRect.of(2f, 2f, 5f, 5f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(2f, 9f, 5f, 5f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(9f, 9f, 5f, 5f, 1.1f), strokeWidth, brush);
                    var plus = Path.builder();
                    plus.moveTo(11.5f, 2f); plus.lineTo(11.5f, 7f);
                    plus.moveTo(9f, 4.5f); plus.lineTo(14f, 4.5f);
                    c.strokePath(plus.build(), stroke, brush);
                }
                case CONTROLS -> {
                    var p = Path.builder();
                    p.moveTo(2f, 4.5f); p.lineTo(6.5f, 4.5f);
                    p.moveTo(10.5f, 4.5f); p.lineTo(14f, 4.5f);
                    p.moveTo(2f, 11.5f); p.lineTo(5.5f, 11.5f);
                    p.moveTo(9.5f, 11.5f); p.lineTo(14f, 11.5f);
                    c.strokePath(p.build(), stroke, brush);
                    c.strokeCircle(8.5f, 4.5f, 1.8f, strokeWidth, brush);
                    c.strokeCircle(7.5f, 11.5f, 1.8f, strokeWidth, brush);
                }
                case TYPOGRAPHY -> {
                    var p = Path.builder();
                    p.moveTo(3f, 3.5f); p.lineTo(13f, 3.5f);
                    p.moveTo(8f, 3.5f); p.lineTo(8f, 13f);
                    p.moveTo(5.5f, 13f); p.lineTo(10.5f, 13f);
                    p.moveTo(3f, 3.5f); p.lineTo(3f, 5.2f);
                    p.moveTo(13f, 3.5f); p.lineTo(13f, 5.2f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case COLLECTIONS -> {
                    var p = Path.builder();
                    p.moveTo(8f, 2.2f); p.lineTo(14f, 5.5f); p.lineTo(8f, 8.8f); p.lineTo(2f, 5.5f); p.closePath();
                    p.moveTo(2f, 8.6f); p.lineTo(8f, 11.9f); p.lineTo(14f, 8.6f);
                    p.moveTo(2f, 11.5f); p.lineTo(8f, 14.5f); p.lineTo(14f, 11.5f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case EDITOR -> {
                    var p = Path.builder();
                    p.moveTo(5.5f, 4f); p.lineTo(2f, 8f); p.lineTo(5.5f, 12f);
                    p.moveTo(10.5f, 4f); p.lineTo(14f, 8f); p.lineTo(10.5f, 12f);
                    p.moveTo(9.2f, 3f); p.lineTo(6.8f, 13f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case GRAPHICS -> {
                    c.strokeCircle(6.2f, 6.4f, 3.7f, strokeWidth, brush);
                    c.strokeCircle(9.8f, 9.6f, 3.7f, strokeWidth, brush);
                }
                case WEBVIEW -> {
                    c.strokeCircle(8f, 8f, 5.8f, strokeWidth, brush);
                    var p = Path.builder();
                    p.moveTo(2.4f, 8f); p.lineTo(13.6f, 8f);
                    p.moveTo(8f, 2.2f); p.cubicTo(10.6f, 4.8f, 10.6f, 11.2f, 8f, 13.8f);
                    p.moveTo(8f, 2.2f); p.cubicTo(5.4f, 4.8f, 5.4f, 11.2f, 8f, 13.8f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case DESKTOP -> {
                    c.strokeRoundedRect(RoundedRect.of(2f, 2.5f, 12f, 8.5f, 1.5f), strokeWidth, brush);
                    var p = Path.builder();
                    p.moveTo(5.5f, 13.5f); p.lineTo(10.5f, 13.5f);
                    p.moveTo(8f, 11f); p.lineTo(8f, 13.5f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case TERMINAL -> {
                    c.strokeRoundedRect(RoundedRect.of(1.5f, 2.5f, 13f, 11f, 1.5f), strokeWidth, brush);
                    var p = Path.builder();
                    p.moveTo(4f, 5.5f);
                    p.lineTo(6.5f, 8f);
                    p.lineTo(4f, 10.5f);
                    p.moveTo(8f, 10.5f);
                    p.lineTo(12f, 10.5f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case MENU -> {
                    var p = Path.builder();
                    p.moveTo(2.5f, 4.2f); p.lineTo(13.5f, 4.2f);
                    p.moveTo(2.5f, 8f); p.lineTo(13.5f, 8f);
                    p.moveTo(2.5f, 11.8f); p.lineTo(13.5f, 11.8f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case PALETTE -> {
                    c.strokeCircle(8f, 8f, 5.8f, strokeWidth, brush);
                    c.fillCircle(5.6f, 6.2f, 1.0f, brush);
                    c.fillCircle(8.4f, 5.0f, 1.0f, brush);
                    c.fillCircle(10.8f, 7.2f, 1.0f, brush);
                    c.fillCircle(10.0f, 10.4f, 1.15f, brush);
                }
                case DATA -> {
                    c.strokeRoundedRect(RoundedRect.of(2.5f, 2.4f, 11f, 3.6f, 1.2f), strokeWidth, brush);
                    var p = Path.builder();
                    p.moveTo(2.5f, 6f); p.lineTo(2.5f, 11.8f);
                    p.cubicTo(2.5f, 13.4f, 13.5f, 13.4f, 13.5f, 11.8f);
                    p.lineTo(13.5f, 6f);
                    p.moveTo(2.5f, 8.9f);
                    p.cubicTo(2.5f, 10.4f, 13.5f, 10.4f, 13.5f, 8.9f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case PLATFORM -> {
                    c.strokeRoundedRect(RoundedRect.of(2f, 2.5f, 8.8f, 7.2f, 1.4f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(5.2f, 6.3f, 8.8f, 7.2f, 1.4f), strokeWidth, brush);
                }
                case CHARTS -> {
                    var p = Path.builder();
                    p.moveTo(2.2f, 2.5f); p.lineTo(2.2f, 13.5f); p.lineTo(13.8f, 13.5f);
                    p.moveTo(4.5f, 10.5f); p.lineTo(7.2f, 7.2f); p.lineTo(9.8f, 8.8f); p.lineTo(13.2f, 4.2f);
                    c.strokePath(p.build(), stroke, brush);
                    c.fillCircle(4.5f, 10.5f, 1.0f, brush);
                    c.fillCircle(7.2f, 7.2f, 1.0f, brush);
                    c.fillCircle(9.8f, 8.8f, 1.0f, brush);
                    c.fillCircle(13.2f, 4.2f, 1.0f, brush);
                }
                case PLAY -> {
                    var p = Path.builder();
                    p.moveTo(4.5f, 2.8f); p.lineTo(13f, 8f); p.lineTo(4.5f, 13.2f); p.closePath();
                    c.fillPath(p.build(), org.glavo.oruto.scene.FillRule.NON_ZERO, brush);
                }
                case PAUSE -> {
                    c.fillRoundedRect(RoundedRect.of(4f, 3f, 2.8f, 10f, 0.9f), brush);
                    c.fillRoundedRect(RoundedRect.of(9.2f, 3f, 2.8f, 10f, 0.9f), brush);
                }
                case TABLE -> {
                    c.strokeRoundedRect(RoundedRect.of(2f, 3f, 12f, 10f, 1.4f), strokeWidth, brush);
                    var p = Path.builder();
                    p.moveTo(2f, 6.5f); p.lineTo(14f, 6.5f);
                    p.moveTo(6.5f, 6.5f); p.lineTo(6.5f, 13f);
                    p.moveTo(2f, 9.8f); p.lineTo(14f, 9.8f);
                    c.strokePath(p.build(), stroke, brush);
                }
                case GRID -> {
                    c.strokeRoundedRect(RoundedRect.of(2f, 2f, 5.2f, 5.2f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(8.8f, 2f, 5.2f, 5.2f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(2f, 8.8f, 5.2f, 5.2f, 1.1f), strokeWidth, brush);
                    c.strokeRoundedRect(RoundedRect.of(8.8f, 8.8f, 5.2f, 5.2f, 1.1f), strokeWidth, brush);
                }
                case SUN -> {
                    c.strokeCircle(8f, 8f, 3f, strokeWidth, brush);
                    var p = Path.builder();
                    for (int i = 0; i < 8; i++) {
                        float x = (float) Math.cos(i * Math.PI / 4);
                        float y = (float) Math.sin(i * Math.PI / 4);
                        p.moveTo(8f + 5.2f * x, 8f + 5.2f * y);
                        p.lineTo(8f + 6.8f * x, 8f + 6.8f * y);
                    }
                    c.strokePath(p.build(), stroke, brush);
                }
                case MOON -> {
                    var p = Path.builder();
                    p.moveTo(7f, 2.5f);
                    p.cubicTo(3.8f, 3f, 2.5f, 5.4f, 2.5f, 8f);
                    p.cubicTo(2.5f, 11f, 5f, 13.5f, 8f, 13.5f);
                    p.cubicTo(10.6f, 13.5f, 13f, 12.2f, 13.5f, 9f);
                    p.cubicTo(9.3f, 10.6f, 5.4f, 6.7f, 7f, 2.5f);
                    p.closePath();
                    c.strokePath(p.build(), stroke, brush);
                }
                case CONTRAST -> {
                    c.strokeCircle(8f, 8f, 5.6f, strokeWidth, brush);
                    var p = Path.builder();
                    p.moveTo(8f, 2.4f);
                    p.cubicTo(4.91f, 2.4f, 2.4f, 4.91f, 2.4f, 8f);
                    p.cubicTo(2.4f, 11.09f, 4.91f, 13.6f, 8f, 13.6f);
                    p.closePath();
                    c.fillPath(p.build(), org.glavo.oruto.scene.FillRule.NON_ZERO, brush);
                }
                case DENSITY_COMPACT, DENSITY_COMFORTABLE, DENSITY_TOUCH -> {
                    float gap = icon == Icon.DENSITY_COMPACT ? 3.4f : icon == Icon.DENSITY_TOUCH ? 5f : 4.4f;
                    var p = Path.builder();
                    for (int i = -1; i <= 1; i++) {
                        float y = 8f + i * gap;
                        p.moveTo(2.5f, y);
                        p.lineTo(13.5f, y);
                        if (icon == Icon.DENSITY_TOUCH) c.fillCircle(2.5f, y, 1.25f, brush);
                    }
                    c.strokePath(p.build(), stroke, brush);
                }
                case WRITING_HORIZONTAL, WRITING_VERTICAL -> {
                    var p = Path.builder();
                    boolean vertical = icon == Icon.WRITING_VERTICAL;
                    for (int i = 0; i < 3; i++) {
                        float a = 3 + i * 5;
                        float end = i == (vertical ? 0 : 2) ? 9 : 13;
                        p.moveTo(vertical ? a : 3, vertical ? 3 : a);
                        p.lineTo(vertical ? a : end, vertical ? end : a);
                    }
                    if (vertical) {
                        p.moveTo(10.5f, 10.5f);
                        p.lineTo(13, 13);
                        p.lineTo(15, 10.5f);
                    } else {
                        p.moveTo(10.5f, 1);
                        p.lineTo(13, 3);
                        p.lineTo(10.5f, 5.5f);
                    }
                    c.strokePath(p.build(), stroke, brush);
                }
                case INSPECTOR -> {
                    c.strokeRoundedRect(RoundedRect.of(2.2f, 2.6f, 11.6f, 9.8f, 1.8f), strokeWidth, brush);
                    var bar = Path.builder();
                    bar.moveTo(2.2f, 5.4f);
                    bar.lineTo(13.8f, 5.4f);
                    c.strokePath(bar.build(), stroke, brush);
                    var p = Path.builder();
                    p.moveTo(9.5f, 8.2f);
                    p.lineTo(14f, 10.6f);
                    p.lineTo(11.6f, 11.3f);
                    p.lineTo(10.9f, 13.8f);
                    p.closePath();
                    c.fillPath(p.build(), org.glavo.oruto.scene.FillRule.NON_ZERO, brush);
                }
                case SPARK -> {
                    var p = Path.builder();
                    p.moveTo(8f, 1.8f);
                    p.cubicTo(8.3f, 5.6f, 10.4f, 7.7f, 14.2f, 8f);
                    p.cubicTo(10.4f, 8.3f, 8.3f, 10.4f, 8f, 14.2f);
                    p.cubicTo(7.7f, 10.4f, 5.6f, 8.3f, 1.8f, 8f);
                    p.cubicTo(5.6f, 7.7f, 7.7f, 5.6f, 8f, 1.8f);
                    p.closePath();
                    c.fillPath(p.build(), org.glavo.oruto.scene.FillRule.NON_ZERO, brush);
                }
            }
        });
    }

    /// Fixed-size widget painting one custom stroke icon.
    @NotNullByDefault
    private static final class IconView extends Widget implements OverlayPainter {
        /// Glyph to render.
        private final Icon icon;
        /// Square logical edge.
        private final float edge;
        /// Optional semantic tint selector.
        private final @Nullable Function<Theme, Color> tint;

        /// Configures the icon view.
        IconView(Icon icon, float edge, @Nullable Function<Theme, Color> tint) {
            this.icon = icon;
            this.edge = edge;
            this.tint = tint;
            focusable(false);
        }

        /// Observes theme updates for repaint.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> Theme.from(environment()));
        }

        /// Reserves a fixed square.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var constrained = limits.constrain(new Size(edge, edge));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        /// Renders the vector icon centered inside its bounds.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var theme = Theme.from(environment());
            var color = tint != null ? tint.apply(theme) : theme.palette().textSecondary();
            float s = Math.min(area.width(), area.height());
            paint(canvas, icon, new Rect((area.width() - s) / 2f, (area.height() - s) / 2f, s, s), color, 1.45f);
        }
    }

    /// Shared vector logomark with a white ring on dark surfaces.
    @NotNullByDefault
    private static final class BrandEmblem extends Widget implements OverlayPainter {
        /// Mark for light surfaces.
        private static final SVGDocument LIGHT = load("oruto-logomark.svg");
        /// Mark for dark and high-contrast surfaces.
        private static final SVGDocument DARK = load("oruto-logomark-dark.svg");
        /// Square logical edge length.
        private final float edge;

        /// Stores the requested edge length.
        BrandEmblem(float edge) {
            this.edge = edge;
            focusable(false);
        }

        /// Parses each bundled mark once.
        private static SVGDocument load(String name) {
            try (var stream = Objects.requireNonNull(GalleryIcons.class.getResourceAsStream(name), name)) {
                return SVGDocument.parse(stream);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }

        /// Refreshes the mark when the gallery appearance changes.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> Theme.from(environment()).appearance());
        }

        /// Reserves a square badge.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var constrained = limits.constrain(new Size(edge, edge));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        /// Paints the mark using its original SVG colors.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var mark = Theme.from(environment()).appearance() == ThemeAppearance.LIGHT ? LIGHT : DARK;
            mark.paint(canvas, area, SVGRenderOptions.DEFAULT);
        }
    }
}
