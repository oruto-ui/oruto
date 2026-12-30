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
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

/// Verifies Slice 113B category-scoped coexistence, explicit multi-provider wiring, and combining policies.
@NotNullByDefault
final class MultiProviderSelectionPolicyTest {
    /// Simple in-memory capability for selection policy verification.
    @NotNullByDefault
    private static final class StubDriver implements ControllerCapability {
        final List<ControllerInfo> devices;
        StubDriver(ControllerInfo... devices) { this.devices = List.of(devices); }
        @Override public @Unmodifiable List<ControllerInfo> connectedControllers() { return devices; }
        @Override public void setListener(@Nullable ControllerListener listener) {}
        @Override public boolean setRumble(long id, float low, float high, int durationMillis) { return false; }
    }

    /// Minimal host exposing a custom native {@link ControllerCapability}.
    @NotNullByDefault
    private static final class NativeHost implements PlatformHost {
        final VirtualOutputHost delegate = new VirtualOutputHost(() -> 100L, 1);
        final StubDriver nativeDriver;
        NativeHost(StubDriver nativeDriver) { this.nativeDriver = nativeDriver; }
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

    private static ControllerInfo dev(long id, String name, ControllerKind kind) {
        return new ControllerInfo(id, name, 1, (int) id, name, kind,
                ControllerGlyphStyle.GENERIC, false, false, false, -1, false, name);
    }

    private static ControllerProvider provider(String id, int priority, boolean suppresses,
                                               Set<ControllerKind> kinds, ControllerCapability cap) {
        return new ControllerProvider() {
            @Override public String id() { return id; }
            @Override public int priority() { return priority; }
            @Override public boolean isAvailable() { return true; }
            @Override public boolean suppressesOsDrivers() { return suppresses; }
            @Override public @Unmodifiable Set<ControllerKind> supportedKinds() { return kinds; }
            @Override public ControllerCapability create(HostEventLoop loop) { return cap; }
        };
    }

    private static SurfacePresenter presenter() {
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        return cpu::present;
    }

    @Test
    void withProvidersCoexistsGamepadRotaryRemoteAndUnsuppressedNativeCategories() {
        var nativeDriver = new StubDriver(
                dev(1, "Native Pad", ControllerKind.GAMEPAD),
                dev(2, "Native Remote", ControllerKind.REMOTE));
        var sdlGamepad = new StubDriver(dev(1, "SDL3 Pad", ControllerKind.GAMEPAD));
        var rotary = new StubDriver(dev(1, "Custom Dial", ControllerKind.ROTARY));

        var policy = ControllerSelectionPolicy.withProviders(true,
                provider("sdl3", 100, true, Set.of(ControllerKind.GAMEPAD), sdlGamepad),
                provider("rotary", 50, false, Set.of(ControllerKind.ROTARY), rotary));

        try (var host = new NativeHost(nativeDriver);
             var surface = host.createWindow(new WindowDescriptor("Policy", new Size(200, 120), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE, policy)) {
            var names = session.connectedControllers().stream().map(ControllerInfo::name).toList();
            assertEquals(List.of("SDL3 Pad", "Custom Dial", "Native Remote"), names);
        }
    }

    @Test
    void withProvidersExcludingNativeAndCombiningPolicyWorkWithoutServiceLoader() {
        var nativeDriver = new StubDriver(dev(1, "Native Remote", ControllerKind.REMOTE));
        var rotary = new StubDriver(dev(1, "Dial Only", ControllerKind.ROTARY));

        var withoutNative = ControllerSelectionPolicy.withProviders(false,
                provider("dial", 1, false, Set.of(ControllerKind.ROTARY), rotary));
        var combining = ControllerSelectionPolicy.combining((available, env) -> new ArrayList<>());

        try (var host = new NativeHost(nativeDriver);
             var s1 = host.createWindow(new WindowDescriptor("P1", new Size(100, 80), true, true));
             var w1 = new WindowHostSession(host, s1, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE, withoutNative);
             var s2 = host.createWindow(new WindowDescriptor("P2", new Size(100, 80), true, true));
             var w2 = new WindowHostSession(host, s2, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE, combining)) {
            assertSame(rotary, w1.controllerCapability());
            assertSame(nativeDriver, w2.controllerCapability());
        }
    }
}
