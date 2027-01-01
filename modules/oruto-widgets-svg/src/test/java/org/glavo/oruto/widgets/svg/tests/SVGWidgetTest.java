package org.glavo.oruto.widgets.svg.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.svg.SVGIcons;
import org.glavo.oruto.widgets.svg.SVGWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import java.util.ArrayList;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests reactive theming and DisplayList caching for {@link SVGWidget} and {@link SVGIcons}.
@NotNullByDefault
final class SVGWidgetTest {
    /// Simple single-path `currentColor` icon SVG.
    private static final String ICON_SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
              <rect x="2" y="2" width="20" height="20" rx="4" fill="currentColor"/>
            </svg>
            """;

    /// Verifies `SVGWidget` and `IconButton.custom(SVGIcons.painter(...))` mount cleanly with zero idle wakeups.
    @Test
    void tracksThemeChangesWithoutIdleWakeups() {
        var doc = SVGDocument.parse(ICON_SVG);
        for (Theme theme : new Theme[]{Themes.light(), Themes.dark(), Themes.highContrast()}) {
            var env = Environment.empty().with(Theme.KEY, theme);
            var widget = SVGWidget.of(doc).size(32);
            try (var platform = HeadlessTestPlatform.create(new Size(64, 64), 1f, Color.WHITE)) {
                platform.mount(widget, env);
                assertFalse(platform.runtime().hasPendingWork(), "Idle SvgWidget should not request extra frames");
            }
            var button = IconButtonWidget.custom(SVGIcons.painter(doc), "SVG Icon", () -> {});
            try (var platform = HeadlessTestPlatform.create(new Size(48, 48), 1f, Color.WHITE)) {
                platform.mount(button, env);
                assertFalse(platform.runtime().hasPendingWork(), "Idle SVG IconButton should not request extra frames");
            }
        }
    }

    /// Verifies `SVGWidget` resolves `currentColor` against the active theme palette.
    @Test
    void resolvesCurrentColorFromActiveTheme() {
        var doc = SVGDocument.parse(ICON_SVG);
        var light = Themes.light();
        var dark = Themes.dark();

        var widgetLight = SVGWidget.of(doc).size(24);
        try (var platform = HeadlessTestPlatform.create(new Size(48, 48), 1f, Color.WHITE)) {
            platform.mount(widgetLight, Environment.empty().with(Theme.KEY, light));
            platform.commit();
            assertInstanceOf(org.glavo.oruto.scene.tree.DisplayListNode.class,
                    java.util.Objects.requireNonNull(platform.runtime().lastScene()).root(),
                    "SVGWidget must project directly as a DisplayListNode without overlay wrappers");
            var fills = new ArrayList<Color>();
            widgetLight.paintPrimary(new RecordingCanvasStub(fills), new Rect(0, 0, 24, 24));
            assertFalse(fills.isEmpty());
            assertEquals(light.palette().textPrimary(), fills.get(0));
        }

        var widgetDark = SVGWidget.of(doc).size(24);
        try (var platform = HeadlessTestPlatform.create(new Size(48, 48), 1f, Color.BLACK)) {
            platform.mount(widgetDark, Environment.empty().with(Theme.KEY, dark));
            var fills = new ArrayList<Color>();
            widgetDark.paintPrimary(new RecordingCanvasStub(fills), new Rect(0, 0, 24, 24));
            assertFalse(fills.isEmpty());
            assertEquals(dark.palette().textPrimary(), fills.get(0));
        }
    }

    /// Post-mount color supplier changes and dynamic Theme switches repaint currentColor without stale cache.
    @Test
    void dynamicThemeAndReactiveColorSupplier() {
        var doc = SVGDocument.parse(ICON_SVG);
        var theme = org.glavo.oruto.base.reactive.Signal.of(Themes.light());
        var tint = org.glavo.oruto.base.reactive.Signal.of(Color.argb8(0xff118833));
        var widget = SVGWidget.of(doc).size(24);
        var root = new org.glavo.oruto.core.component.EnvironmentProvider(
                Environment.empty().with(Theme.KEY, Theme.dynamic(theme)), widget);
        try (var platform = HeadlessTestPlatform.create(new Size(48, 48), 1f, Color.WHITE)) {
            platform.mount(root);
            var fills = new ArrayList<Color>();
            widget.paintPrimary(new RecordingCanvasStub(fills), new Rect(0, 0, 24, 24));
            assertEquals(Themes.light().palette().textPrimary(), fills.getLast());

            platform.runtime().runEventBatch(() -> theme.set(Themes.dark()));
            platform.commit();
            fills.clear();
            widget.paintPrimary(new RecordingCanvasStub(fills), new Rect(0, 0, 24, 24));
            assertEquals(Themes.dark().palette().textPrimary(), fills.getLast());

            platform.runtime().runEventBatch(() -> widget.color(tint::get));
            platform.commit();
            fills.clear();
            widget.paintPrimary(new RecordingCanvasStub(fills), new Rect(0, 0, 24, 24));
            assertEquals(Color.argb8(0xff118833), fills.getLast());

            platform.runtime().runEventBatch(() -> tint.set(Color.argb8(0xffdd4422)));
            platform.commit();
            fills.clear();
            widget.paintPrimary(new RecordingCanvasStub(fills), new Rect(0, 0, 24, 24));
            assertEquals(Color.argb8(0xffdd4422), fills.getLast());
        }
    }

    /// Extracts solid fill colors recorded into a DisplayList.
    private static void collectFills(DisplayList list, ArrayList<Color> out) {
        list.replay(new DisplayListSink() {
            @Override public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {}
            @Override public void popTransform() {}
            @Override public void pushRectClip(float x, float y, float width, float height) {}
            @Override public void pushRoundedRectClip(float x, float y, float width, float height, float tl, float tr, float br, float bl) {}
            @Override public void pushPathClip(Path path, FillRule fillRule) {}
            @Override public void popClip() {}
            @Override public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds, float bx, float by, float bw, float bh, float backdropBlurRadius) {}
            @Override public void popLayer() {}
            @Override public void fillRect(float x, float y, float width, float height, Brush brush) {}
            @Override public void fillRoundedRect(float x, float y, float width, float height, float tl, float tr, float br, float bl, Brush brush) {}
            @Override public void strokeRoundedRect(float x, float y, float width, float height, float tl, float tr, float br, float bl, float strokeWidth, Brush brush) {}
            @Override public void drawShadow(float x, float y, float width, float height, float tl, float tr, float br, float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius, Color color, boolean inset) {}
            @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {
                if (brush instanceof SolidBrush solid) {
                    out.add(solid.color());
                }
            }
            @Override public void strokePath(Path path, Stroke stroke, Brush brush) {}
            @Override public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH, boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH, ImageSampling sampling, float opacity) {}
            @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {}
            @Override public void drawDisplayList(DisplayList child) { collectFills(child, out); }
        });
    }

    /// Minimal Canvas sink capturing fillPath solid colors for test assertions.
    @NotNullByDefault
    private static final class RecordingCanvasStub implements Canvas {
        private final ArrayList<Color> fills;
        RecordingCanvasStub(ArrayList<Color> fills) { this.fills = fills; }
        @Override public void withTransform(Affine t, Consumer<Canvas> b) { b.accept(this); }
        @Override public void withClip(Rect r, Consumer<Canvas> b) { b.accept(this); }
        @Override public void withClip(RoundedRect r, Consumer<Canvas> b) { b.accept(this); }
        @Override public void withClip(Path p, FillRule f, Consumer<Canvas> b) { b.accept(this); }
        @Override public void withLayer(LayerSpec s, Consumer<Canvas> b) { b.accept(this); }
        @Override public void fillRect(Rect r, Brush b) {}
        @Override public void fillRoundedRect(RoundedRect r, Brush b) {}
        @Override public void strokeRoundedRect(RoundedRect r, float w, Brush b) {}
        @Override public void drawTriangleMesh(TriangleMesh m) {}
        @Override public void drawOpticalGlass(RoundedRect r, OpticalGlassSpec s) {}
        @Override public void drawShadow(RoundedRect r, Shadow s) {}
        @Override public void fillPath(Path p, FillRule f, Brush b) { if (b instanceof SolidBrush s) fills.add(s.color()); }
        @Override public void strokePath(Path p, Stroke s, Brush b) {}
        @Override public void drawImage(ImageResourceId id, Rect d, @Nullable Rect s, ImageSampling smp, float o) {}
        @Override public void drawGlyphRun(GlyphRun r, float x, float y, Brush b) {}
        @Override public void drawDisplayList(DisplayList child) { collectFills(child, fills); }
        @Override public void drawExternalSurface(ExternalSurfaceId id, long rev, Rect d, ImageSampling smp, float o) {}
    }
}
