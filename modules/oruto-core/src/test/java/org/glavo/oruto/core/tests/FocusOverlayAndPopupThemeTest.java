package org.glavo.oruto.core.tests;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowPresentationMode;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies top-level unclipped dual-ring focus overlay, popup theme inheritance, transparency suppression,
/// and compact overlay presentation mode.
@NotNullByDefault
final class FocusOverlayAndPopupThemeTest {
    /// Keyboard focus paints dual-ring strokes outside ancestor ClipNodes; pointer focus paints none.
    @Test void focusOverlayPaintsOutsideClipOnlyForKeyboard() {
        var style = new FocusVisualStyle(
                Color.srgb(0f, 0.4f, 1f),
                Color.WHITE,
                2f, 1f, 2f,
                CornerRadii.all(4f));
        var target = BoxWidget.create().fixedSize(80f, 30f).focusable(true);
        var clipped = BoxWidget.create().clipContent(true).child(target);
        clipped.fixedSize(80f, 30f);
        var root = new EnvironmentProvider(
                Environment.empty().with(Environment.FOCUS_VISUAL_STYLE, style),
                FlexWidget.create(FlexDirection.BLOCK).children(clipped));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0L);

            assertTrue(ui.focusManager().requestFocus(new FocusTarget(target), FocusOrigin.KEYBOARD));
            ui.commitFrame(16_000_000L);
            var kbScene = ui.lastScene();
            assertNotNull(kbScene);
            assertEquals(2, countStrokesOutsideClips(kbScene.root()),
                    "Expected inner and outer focus ring strokes outside all ClipNodes");

            assertTrue(ui.focusManager().requestFocus(new FocusTarget(target), FocusOrigin.POINTER));
            ui.commitFrame(32_000_000L);
            var ptrScene = ui.lastScene();
            assertNotNull(ptrScene);
            assertEquals(0, countStrokesOutsideClips(ptrScene.root()),
                    "Pointer focus must not emit overlay focus rings");
        }
    }

    /// Disabling TRANSPARENCY_ENABLED suppresses OpticalGlassSpec projection.
    @Test void transparencyDisabledSuppressesOpticalGlass() {
        var glassBox = BoxWidget.create().opticalGlass(OpticalGlassSpec.frosted(12f, Color.srgb(1f, 1f, 1f, 0.25f)));
        glassBox.fixedSize(100f, 60f);
        var root = new EnvironmentProvider(
                Environment.empty().with(Environment.TRANSPARENCY_ENABLED, false),
                glassBox);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0L);
            var seenGlass = new AtomicBoolean(false);
            scanDisplayLists(ui.lastScene().root(), true, new CountingSink() {
                @Override public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) {
                    seenGlass.set(true);
                }
            });
            assertFalse(seenGlass.get(), "Optical glass must be suppressed when TRANSPARENCY_ENABLED is false");
        }
    }

    /// openPopup(Widget, ...) inherits the anchor subtree's local Environment overrides.
    @Test void popupInheritsAnchorSubtreeEnvironment() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Owner", new Size(400, 300), true, true));
             var ui = new UIRuntime();
             var session = new WindowHostSession(host, window, ui, (surface, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var anchor = BoxWidget.create().fixedSize(40f, 20f);
            var root = new EnvironmentProvider(
                    Environment.empty()
                            .with(Environment.LOCALE, Locale.JAPAN)
                            .with(Environment.TRANSPARENCY_ENABLED, false),
                    anchor);
            session.mount(root);
            session.commit();

            var popupRoot = BoxWidget.create().fixedSize(120f, 80f);
            try (var popup = session.openPopup(anchor,
                    new PopupAnchor(new Rect(0, 0, 40, 20), Point.ZERO, PopupFlipRule.NONE),
                    new Size(120f, 80f), popupRoot)) {
                popup.commit();
                assertEquals(Locale.JAPAN, popupRoot.environment().get(Environment.LOCALE));
                assertFalse(popupRoot.environment().get(Environment.TRANSPARENCY_ENABLED));
            }
        }
    }

    /// Switching between OVERLAPPED and COMPACT_OVERLAY updates presentation mode cleanly.
    @Test void presentationModeTransitions() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("PiP", new Size(800, 600), true, true));
             var ui = new UIRuntime();
             var session = new WindowHostSession(host, window, ui, (surface, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            assertEquals(WindowPresentationMode.OVERLAPPED, session.presentationMode());
            session.setPresentationMode(WindowPresentationMode.COMPACT_OVERLAY);
            assertEquals(WindowPresentationMode.COMPACT_OVERLAY, session.presentationMode());
            session.setPresentationMode(WindowPresentationMode.OVERLAPPED);
            assertEquals(WindowPresentationMode.OVERLAPPED, session.presentationMode());
        }
    }

    /// Counts StrokeRoundedRect ops emitted in DisplayListNodes outside any ClipNode.
    private static int countStrokesOutsideClips(SceneNode node) {
        int[] count = {0};
        scanDisplayLists(node, false, new CountingSink() {
            @Override public void strokeRoundedRect(float x, float y, float width, float height,
                                                    float tl, float tr, float br, float bl,
                                                    float strokeWidth, Brush brush) {
                count[0]++;
            }
        });
        return count[0];
    }

    /// Replays DisplayListNodes into {@code sink}, optionally descending into ClipNodes.
    private static void scanDisplayLists(SceneNode node, boolean enterClips, DisplayListSink sink) {
        switch (node) {
            case ClipNode clip -> {
                if (enterClips) scanDisplayLists(clip.child(), true, sink);
            }
            case GroupNode group -> {
                for (var child : group.children()) scanDisplayLists(child, enterClips, sink);
            }
            case DisplayListNode dl -> dl.displayList().replay(sink);
            default -> {}
        }
    }

    /// No-op DisplayListSink base for counting specific drawing operations.
    @NotNullByDefault
    private static class CountingSink implements DisplayListSink {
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
        @Override public void drawTriangleMesh(TriangleMesh mesh) {}
        @Override public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) {}
        @Override public void drawShadow(float x, float y, float width, float height, float tl, float tr, float br, float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius, Color color, boolean inset) {}
        @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {}
        @Override public void strokePath(Path path, Stroke stroke, Brush brush) {}
        @Override public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH, boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH, ImageSampling sampling, float opacity) {}
        @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {}
        @Override public void drawDisplayList(DisplayList child) { child.replay(this); }
        @Override public void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect destination, ImageSampling sampling, float opacity) {}
    }
}
