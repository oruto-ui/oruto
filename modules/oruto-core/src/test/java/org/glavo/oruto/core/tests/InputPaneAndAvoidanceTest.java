package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.SafeAreaWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.InputPaneGeometry;
import org.glavo.oruto.spi.surface.InputPaneState;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests separation of {@link Environment#SAFE_INSETS} and {@link Environment#IME_INSETS},
/// {@link SafeAreaWidget#ime(boolean)}, and automatic {@code BringIntoViewEvent} scroll avoidance.
@NotNullByDefault
final class InputPaneAndAvoidanceTest {
    /// Verifies SAFE_INSETS stays untouched when IME_INSETS changes and SafeArea.ime(true) consumes IME insets.
    @Test
    void separatesSafeInsetsAndImeInsetsAndSafeAreaConsumesIme() {
        try (var host = new VirtualOutputHost()) {
            var tracker = new ResourceLifecycleTracker();
            var surface = host.createWindow(new WindowDescriptor("IME Test", new Size(400, 800), true, true));
            surface.setSafeInsets(new Rect(0, 24, 0, 16));
            var ui = new UIRuntime();
            SurfacePresenter presenter = (_, _, _, _, _) -> true;
            try (var session = new WindowHostSession(host, surface, ui, presenter, tracker, RenderThreadingMode.INLINE)) {
                var childWithoutIme = BoxWidget.create();
                var defaultSafeArea = SafeAreaWidget.of(childWithoutIme);
                var childWithIme = BoxWidget.create();
                var imeSafeArea = SafeAreaWidget.of(childWithIme).ime(true);
                var root = ColumnWidget.create().children(defaultSafeArea, imeSafeArea);
                session.mount(root, Environment.empty());
                session.commit();

                surface.setInputPaneGeometry(new InputPaneGeometry(
                        InputPaneState.OPEN, new Rect(0, 500, 400, 300), false));
                session.commit();

                // Static SAFE_INSETS on root is completely untouched.
                assertEquals(new Rect(0, 24, 0, 16), root.environment().get(Environment.SAFE_INSETS));
                assertEquals(new Rect(0, 0, 0, 300), root.environment().get(Environment.IME_INSETS));
                assertEquals(new Rect(0, 500, 400, 300), root.environment().get(Environment.INPUT_PANE_RECT));

                // Default SafeArea (ime=false) preserves IME_INSETS for descendants.
                assertEquals(Rect.EMPTY, childWithoutIme.environment().get(Environment.SAFE_INSETS));
                assertEquals(new Rect(0, 0, 0, 300), childWithoutIme.environment().get(Environment.IME_INSETS));

                // SafeArea.ime(true) consumes IME_INSETS and clears INPUT_PANE_RECT.
                assertEquals(Rect.EMPTY, childWithIme.environment().get(Environment.SAFE_INSETS));
                assertEquals(Rect.EMPTY, childWithIme.environment().get(Environment.IME_INSETS));
                assertEquals(Rect.EMPTY, childWithIme.environment().get(Environment.INPUT_PANE_RECT));

                // Closing InputPane resets IME_INSETS and INPUT_PANE_RECT while leaving SAFE_INSETS intact.
                surface.setInputPaneGeometry(InputPaneGeometry.CLOSED);
                session.commit();
                assertEquals(new Rect(0, 24, 0, 16), root.environment().get(Environment.SAFE_INSETS));
                assertEquals(Rect.EMPTY, root.environment().get(Environment.IME_INSETS));
                assertEquals(Rect.EMPTY, root.environment().get(Environment.INPUT_PANE_RECT));
            }
        }
    }

    /// Verifies opening InputPane automatically scrolls an occluded focused TextInput inside ScrollViewWidget
    /// above occludedRect via BringIntoViewEvent.
    @Test
    void openingInputPaneScrollsOccludedTextInputIntoView() {
        try (var host = new VirtualOutputHost()) {
            var tracker = new ResourceLifecycleTracker();
            tracker.registerBorrowed(new org.glavo.oruto.spi.resource.ResourceKey(
                    org.glavo.oruto.spi.resource.ResourceKind.FONT, 1L), () -> {});
            var surface = host.createWindow(new WindowDescriptor("Avoid Test", new Size(400, 600), true, true));
            var ui = new UIRuntime();
            SurfacePresenter presenter = (_, _, _, _, _) -> true;
            try (var session = new WindowHostSession(host, surface, ui, presenter, tracker, RenderThreadingMode.INLINE)) {
                var spacerTop = BoxWidget.create().height(420).width(400);
                var input = TextInput.of("hello").fonts(TestFonts.chain());
                WidgetDirectives.avoidInputPane().attach(input);
                var spacerBottom = BoxWidget.create().height(500).width(400);
                var content = ColumnWidget.create().children(spacerTop, input, spacerBottom);
                var scroll = ScrollViewWidget.of(content).fitWidth(true);

                session.mount(scroll, Environment.empty().with(
                        org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain()));
                session.commit();

                assertTrue(ui.focusManager().requestFocus(new FocusTarget(input), FocusOrigin.PROGRAMMATIC));
                session.commit();
                assertEquals(0d, scroll.scrollY(), 0.01d);

                // Keyboard covers bottom 300px (y = 300..600); input starts at y = 420.
                surface.setInputPaneGeometry(new InputPaneGeometry(
                        InputPaneState.OPEN, new Rect(0, 300, 400, 300), false));
                session.commit();

                assertTrue(scroll.scrollY() > 100d,
                        "Expected scroll view to scroll occluded input above y=300, got scrollY=" + scroll.scrollY());
                var inputBounds = input.boundsInRoot();
                assertNotNull(inputBounds);
                assertTrue(inputBounds.maxY() <= 301f,
                        "Expected focused input bottom <= 300 after avoidance, got " + inputBounds.maxY());
            }
        }
    }
}
