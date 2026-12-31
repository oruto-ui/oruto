package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.environment.*;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Adaptive queries react to both local constraints and live environment inputs.
@NotNullByDefault
class AdaptiveContextSwitchTest {
    /// Resizes a headless root and completes any local reconciliation.
    private static void frame(UIRuntime ui, float w, float h) {
        ui.configureViewport(new Size(w, h), 1, Color.WHITE);
        ui.commitFrame(ui.commitVersion() + 1);
    }

    /// Physical thresholds are independent of writing axes.
    @Test void projections() {
        var env = Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL)
                .with(Environment.TEXT_DIRECTION, TextDirection.RTL).with(Environment.DISPLAY_MEDIUM, DisplayMedium.OLED);
        var ctx = new AdaptiveContext(800, 420, env);
        assertTrue(ctx.isLandscape());
        assertFalse(ctx.isPortrait());
        assertTrue(ctx.isHeightAtLeast(420));
        assertEquals(WindowSizeClass.MEDIUM, ctx.widthSizeClass());
        assertEquals(WindowHeightSizeClass.COMPACT, ctx.heightSizeClass());
        assertEquals(WritingMode.VERTICAL_RL, ctx.writingMode());
        assertEquals(TextDirection.RTL, ctx.textDirection());
        assertEquals(DisplayMedium.OLED, ctx.displayMedium());
        for (float bad : new float[] {-1, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new AdaptiveContext(bad, 0, env));
            assertThrows(IllegalArgumentException.class, () -> new AdaptiveContext(0, bad, env));
        }
    }

    /// Height alone can switch branches, and equivalent constraints retain the branch.
    @Test void twoAxes() {
        var built = new ArrayList<String>();
        var query = BreakpointSwitchWidget.ofContext("unmounted", ctx ->
                ctx.isWidthAtLeast(600) && ctx.isHeightBelow(480) ? "compact-landscape"
                        : ctx.isWidthBelow(600) ? "compact" : "regular", key -> {
            built.add(key);
            return BoxWidget.create();
        });
        assertEquals("unmounted", query.activeKey().peek());
        try (var ui = new UIRuntime()) {
            ui.mount(query);
            frame(ui, 800, 700);
            frame(ui, 800, 420);
            frame(ui, 801, 420);
            frame(ui, 500, 420);
            assertEquals(List.of("regular", "compact-landscape", "compact"), built);
            assertFalse(ui.hasPendingWork());
        }
    }

    /// The viewport provides the unbounded scroll axis.
    @Test void scrolling() {
        var seen = new AtomicReference<AdaptiveContext>();
        var query = BreakpointSwitchWidget.ofContext(ctx -> { seen.set(ctx); return ctx.heightSizeClass(); },
                _ -> BoxWidget.create().height(1000));
        try (var ui = new UIRuntime()) {
            ui.mount(ScrollViewWidget.of(query).fitWidth(true));
            frame(ui, 800, 420);
            assertEquals(Float.POSITIVE_INFINITY, Objects.requireNonNull(query.lastLayoutConstraints()).maxHeight());
            assertEquals(420, seen.get().height());
            assertEquals(WindowHeightSizeClass.COMPACT, query.activeKey().peek());
        }
    }

    /// A width-dependent subscription is collected from the local container, even when the key stays unchanged.
    @Test void reactiveThreshold() {
        var threshold = Signal.of(600f);
        var built = new ArrayList<Boolean>();
        var query = BreakpointSwitchWidget.ofContext(ctx -> ctx.isWidthBelow(900) && ctx.isWidthBelow(threshold.get()),
                key -> { built.add(key); return BoxWidget.create(); });
        try (var ui = new UIRuntime()) {
            ui.mount(RowWidget.create().children(BoxWidget.create().width(200), query));
            frame(ui, 1000, 600);
            threshold.set(1000f);
            ui.commitFrame(2);
            assertTrue(query.activeKey().peek());
            threshold.set(1100f);
            ui.commitFrame(3);
            assertEquals(List.of(false, true), built);
            frame(ui, 1200, 600);
            assertFalse(query.activeKey().peek());
            threshold.set(1200f);
            assertFalse(ui.hasPendingWork());
        }
    }

    /// No resize is needed to enter and leave gamepad mode.
    @Test void modality() {
        var built = new ArrayList<String>();
        var query = BreakpointSwitchWidget.ofContext(ctx -> ctx.inputModality() == InputModality.GAMEPAD
                ? "tv-gamepad" : ctx.isWidthAtLeast(1600) ? "desktop" : "small", key -> {
            built.add(key);
            return BoxWidget.create();
        });
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1920, 1080), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(query);
            assertEquals(List.of("desktop"), built);
            var pad = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            pad.connect(new ControllerInfo(1, "Pad", 0, 0, "", ControllerKind.GAMEPAD, ControllerGlyphStyle.GENERIC,
                    false, false, false, -1, false, "test"));
            pad.pressButton(1, GamepadButton.DPAD_DOWN);
            session.commit();
            assertEquals("tv-gamepad", query.activeKey().peek());
            session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                    32, 48, 0, 0, 0, 0, 0, 12));
            session.commit();
            assertEquals(List.of("desktop", "tv-gamepad", "desktop"), built);
        }
    }

    /// A failed subtree cannot publish an obsolete key after replacement.
    @Test void retirement() {
        var flag = Signal.ofBoolean(false);
        var query = BreakpointSwitchWidget.ofContext(ctx -> ctx.width() < 400 || flag.get(), _ -> BoxWidget.create());
        var broken = new ContainerWidget() {
            /// Retires a locally constrained branch before the publication boundary.
            @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                cx.layout(query, BoxConstraints.tightFor(300, 300));
                throw new IllegalArgumentException("Replace");
            }
        };
        try (var ui = new UIRuntime()) {
            ui.mount(new ErrorBoundary(broken.children(query), _ -> BoxWidget.create()));
            frame(ui, 800, 600);
            assertFalse(query.isMounted());
            flag.set(true);
            assertFalse(query.activeKey().peek());
            assertFalse(ui.hasPendingWork());
        }
    }
}
