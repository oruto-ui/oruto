package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

/// Verifies Slice 113A multi-dial independent accumulators, 1:1 focus navigation, and dual-mode editing.
@NotNullByDefault
final class MultiRotaryAndFocusEditTest {
    /// Editable probe tracking integer steps and continuous rotary deltas.
    @NotNullByDefault
    private static final class EditableProbe extends Widget implements FocusEditable {
        int steps;
        float continuous;
        final boolean acceptContinuous;

        EditableProbe(boolean acceptContinuous) {
            this.acceptContinuous = acceptContinuous;
            focusable(true);
        }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            return LayoutMetrics.of(80f, 32f);
        }

        @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
            steps += delta;
            return true;
        }

        @Override public boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) {
            if (!acceptContinuous) return false;
            continuous += deltaDetents;
            return true;
        }
    }

    /// Simple synthetic controller capability exposing two rotary dials.
    @NotNullByDefault
    private static final class DualDialCapability implements ControllerCapability {
        final List<ControllerInfo> infos = List.of(
                new ControllerInfo(10L, "Dial A", 1, 1, "dial-a", ControllerKind.ROTARY,
                        ControllerGlyphStyle.GENERIC, false, false, false, -1, false, "test"),
                new ControllerInfo(20L, "Dial B", 1, 2, "dial-b", ControllerKind.ROTARY,
                        ControllerGlyphStyle.GENERIC, false, false, false, -1, false, "test"));
        @Nullable ControllerListener listener;

        @Override public @Unmodifiable List<ControllerInfo> connectedControllers() { return infos; }
        @Override public void setListener(@Nullable ControllerListener next) { listener = next; }
        @Override public boolean setRumble(long id, float low, float high, int durationMillis) {
            ControllerCapability.strength(low, durationMillis);
            ControllerCapability.strength(high, durationMillis);
            return false;
        }
    }

    /// Host delegating to {@link VirtualOutputHost} while exposing a {@link DualDialCapability}.
    @NotNullByDefault
    private static final class DialHost implements PlatformHost {
        final VirtualOutputHost delegate = new VirtualOutputHost(() -> 100L, 1);
        final DualDialCapability dials = new DualDialCapability();

        @Override public String name() { return delegate.name(); }
        @Override public HostEventLoop eventLoop() { return delegate.eventLoop(); }
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return delegate.createWindow(descriptor); }
        @Override public long nanoTime() { return delegate.nanoTime(); }
        @Override public void close() { delegate.close(); }

        @Override public <C> @Nullable C queryCapability(Class<C> capabilityType) {
            if (capabilityType == ControllerCapability.class) return capabilityType.cast(dials);
            return delegate.queryCapability(capabilityType);
        }
    }

    private static SurfacePresenter presenter() {
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        return cpu::present;
    }

    @Test
    void twoDialsKeepIndependentAccumulatorsAndDualModeEditing() {
        try (var host = new DialHost();
             var surface = host.createWindow(new WindowDescriptor("Rotary", new Size(300, 200), true, true));
             var session = new WindowHostSession(host, surface, new org.glavo.oruto.core.UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var a = new EditableProbe(false);
            var b = new EditableProbe(true);
            session.mount(new FlexWidget(FlexDirection.BLOCK).children(a, b));
            session.commit();
            session.runtime().focusManager().requestFocus(new FocusTarget(a), false);

            var l = java.util.Objects.requireNonNull(host.dials.listener);
            // Dial 10 accumulates +0.6; Dial 20 accumulates -0.6 independently -> neither crosses 1.0!
            l.onRotaryDelta(10L, 0.6f, 2f, 1_000_000L);
            l.onRotaryDelta(20L, -0.6f, 2f, 2_000_000L);
            assertSame(a, session.runtime().focusManager().currentFocus().widget());

            // Dial 10 adds +0.5 -> crosses +1.1 -> emits single STEP_NEXT moving focus from a to b!
            l.onRotaryDelta(10L, 0.5f, 2f, 3_000_000L);
            assertSame(b, session.runtime().focusManager().currentFocus().widget());

            // Enter edit mode on b via CONFIRM, verify continuous fractional delta delivery.
            l.onNavigationAction(10L, UINavigationAction.CONFIRM, false, 4_000_000L);
            assertTrue(session.runtime().focusManager().isEditing());
            l.onRotaryDelta(20L, 0.25f, 1f, 5_000_000L);
            assertEquals(0.25f, b.continuous, 1e-5f);

            // Exit edit mode via CONFIRM.
            l.onNavigationAction(10L, UINavigationAction.CONFIRM, false, 6_000_000L);
            assertFalse(session.runtime().focusManager().isEditing());

            // Focus stepped widget a, enter edit mode, spin fast -> progressive acceleration emits >1 step.
            session.runtime().focusManager().requestFocus(new FocusTarget(a), false);
            l.onNavigationAction(10L, UINavigationAction.CONFIRM, false, 7_000_000L);
            l.onRotaryDelta(10L, 1f, 40f, 8_000_000L);
            assertTrue(a.steps >= 2, "Expected accelerated edit steps >= 2, got " + a.steps);
        }
    }
}
