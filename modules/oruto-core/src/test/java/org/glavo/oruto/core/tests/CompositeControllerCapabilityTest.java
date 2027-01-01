package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.ControllerSelectionPolicy;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.ControllerProvider;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

/// Verifies Slice 113B global ID collision isolation, category-scoped suppression, rollback, and teardown.
@NotNullByDefault
final class CompositeControllerCapabilityTest {
    /// Synthetic controllable driver recording listener transitions and rumble targets.
    @NotNullByDefault
    private static final class FakeDriver implements ControllerCapability {
        final List<ControllerInfo> devices = new ArrayList<>();
        @Nullable ControllerListener listener;
        int attachCount;
        int detachCount;
        @Nullable Long lastRumbleLocalId;
        boolean throwOnAttach;

        void add(ControllerInfo info) {
            devices.add(info);
            if (listener != null) listener.onConnected(info);
        }

        @Override public @Unmodifiable List<ControllerInfo> connectedControllers() {
            return List.copyOf(devices);
        }

        @Override public void setListener(@Nullable ControllerListener next) {
            if (next == null) {
                detachCount++;
                listener = null;
                return;
            }
            attachCount++;
            if (throwOnAttach) throw new IllegalStateException("Simulated attach failure");
            listener = next;
        }

        @Override public boolean setRumble(long id, float low, float high, int durationMillis) {
            ControllerCapability.strength(low, durationMillis);
            ControllerCapability.strength(high, durationMillis);
            lastRumbleLocalId = id;
            return true;
        }
    }

    private static ControllerInfo info(long id, String name, ControllerKind kind, String backend) {
        return new ControllerInfo(id, name, 1, (int) id, backend + "-" + id, kind,
                ControllerGlyphStyle.GENERIC, kind == ControllerKind.GAMEPAD, false, false, 80, false, backend);
    }

    private static ControllerProvider provider(String id, Set<ControllerKind> kinds, boolean suppresses,
                                               FakeDriver driver) {
        return new ControllerProvider() {
            @Override public String id() { return id; }
            @Override public int priority() { return 10; }
            @Override public boolean isAvailable() { return true; }
            @Override public boolean suppressesOsDrivers() { return suppresses; }
            @Override public @Unmodifiable Set<ControllerKind> supportedKinds() { return kinds; }
            @Override public ControllerCapability create(HostEventLoop eventLoop) { return driver; }
        };
    }

    private static SurfacePresenter presenter() {
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        return cpu::present;
    }

    /// Minimal host exposing a custom native {@link ControllerCapability}.
    @NotNullByDefault
    private static final class CustomHost implements PlatformHost {
        final VirtualOutputHost delegate = new VirtualOutputHost(() -> 100L, 1);
        final FakeDriver nativeDriver;
        CustomHost(FakeDriver nativeDriver) { this.nativeDriver = nativeDriver; }
        @Override public String name() { return delegate.name(); }
        @Override public HostEventLoop eventLoop() { return delegate.eventLoop(); }
        @Override public WindowSurface createWindow(WindowDescriptor d) { return delegate.createWindow(d); }
        @Override public long nanoTime() { return delegate.nanoTime(); }
        @Override public void close() { delegate.close(); }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            if (type == ControllerCapability.class) return type.cast(nativeDriver);
            return delegate.queryCapability(type);
        }
    }

    @Test
    void isolatesCollidingLocalIdsAndRoutesRumbleToOwningDriver() {
        var driverA = new FakeDriver();
        var driverB = new FakeDriver();
        driverA.add(info(1L, "Pad A", ControllerKind.GAMEPAD, "a"));
        driverB.add(info(1L, "Dial B", ControllerKind.ROTARY, "b"));

        var policy = ControllerSelectionPolicy.withProviders(false,
                provider("a", Set.of(ControllerKind.GAMEPAD), false, driverA),
                provider("b", Set.of(ControllerKind.ROTARY), false, driverB));

        var buttonIds = new ArrayList<Long>();
        var rotaryIds = new ArrayList<Long>();
        try (var host = new CustomHost(new FakeDriver());
             var surface = host.createWindow(new WindowDescriptor("Composite", new Size(200, 120), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE, policy)) {
            session.addControllerListener(new ControllerListener() {
                @Override public void onButtonChanged(long id, GamepadButton b, boolean pressed, long time) {
                    buttonIds.add(id);
                }
                @Override public void onRotaryDelta(long id, float delta, float vel, long time) {
                    rotaryIds.add(id);
                }
            });

            var list = session.connectedControllers();
            assertEquals(2, list.size());
            long gidPad = list.stream().filter(i -> i.kind() == ControllerKind.GAMEPAD).findFirst().orElseThrow().id();
            long gidDial = list.stream().filter(i -> i.kind() == ControllerKind.ROTARY).findFirst().orElseThrow().id();
            assertNotEquals(gidPad, gidDial);

            java.util.Objects.requireNonNull(driverA.listener).onButtonChanged(1L, GamepadButton.SOUTH, true, 10L);
            java.util.Objects.requireNonNull(driverB.listener).onRotaryDelta(1L, 0.5f, 2f, 20L);
            assertEquals(List.of(gidPad), buttonIds);
            assertEquals(List.of(gidDial), rotaryIds);

            assertTrue(java.util.Objects.requireNonNull(session.driverFor(gidPad)).setRumble(gidPad, 0.5f, 0.5f, 20));
            assertEquals(1L, driverA.lastRumbleLocalId);
            assertNull(driverB.lastRumbleLocalId);
        }
        assertNull(driverA.listener);
        assertNull(driverB.listener);
        assertEquals(1, driverA.detachCount);
        assertEquals(1, driverB.detachCount);
    }

    @Test
    void suppressesOnlyMatchingNativeCategoryAndRollsBackOnPartialAttachFailure() {
        var nativeDriver = new FakeDriver();
        nativeDriver.add(info(1L, "Native Pad", ControllerKind.GAMEPAD, "native"));
        nativeDriver.add(info(2L, "Native Dial", ControllerKind.ROTARY, "native"));

        var replacementPad = new FakeDriver();
        replacementPad.add(info(1L, "SDL3 Pad", ControllerKind.GAMEPAD, "sdl3"));

        var policy = ControllerSelectionPolicy.withProviders(true,
                provider("sdl3", Set.of(ControllerKind.GAMEPAD), true, replacementPad));

        try (var host = new CustomHost(nativeDriver);
             var surface = host.createWindow(new WindowDescriptor("Suppress", new Size(200, 120), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE, policy)) {
            var connected = session.connectedControllers();
            assertEquals(2, connected.size());
            assertTrue(connected.stream().anyMatch(i -> i.name().equals("SDL3 Pad")));
            assertTrue(connected.stream().anyMatch(i -> i.name().equals("Native Dial")));
            assertFalse(connected.stream().anyMatch(i -> i.name().equals("Native Pad")));

            // Events from suppressed native gamepad must be dropped silently.
            var seen = new ArrayList<Long>();
            session.addControllerListener(new ControllerListener() {
                @Override public void onButtonChanged(long id, GamepadButton b, boolean p, long t) { seen.add(id); }
            });
            java.util.Objects.requireNonNull(nativeDriver.listener).onButtonChanged(1L, GamepadButton.SOUTH, true, 5L);
            assertTrue(seen.isEmpty());
        }

        // Atomic rollback when second driver throws during setListener().
        var okDriver = new FakeDriver();
        var failingDriver = new FakeDriver();
        failingDriver.throwOnAttach = true;
        var failPolicy = ControllerSelectionPolicy.withProviders(false,
                provider("ok", Set.of(ControllerKind.GAMEPAD), false, okDriver),
                provider("bad", Set.of(ControllerKind.ROTARY), false, failingDriver));
        try (var host = new CustomHost(new FakeDriver());
             var surface = host.createWindow(new WindowDescriptor("Rollback", new Size(200, 120), true, true))) {
            assertThrows(IllegalStateException.class, () -> new WindowHostSession(host, surface, new UIRuntime(),
                    presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE, failPolicy));
        }
        assertNull(okDriver.listener);
        assertEquals(1, okDriver.detachCount);
    }
}
