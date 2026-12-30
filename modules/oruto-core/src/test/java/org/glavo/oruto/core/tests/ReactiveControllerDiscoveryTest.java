package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

/// Verifies Slice 113B reactive controller discovery signal inside declarative views.
@NotNullByDefault
final class ReactiveControllerDiscoveryTest {
    /// Dynamic synthetic controller capability supporting hotplug and battery updates.
    @NotNullByDefault
    private static final class HotplugDriver implements ControllerCapability {
        final List<ControllerInfo> devices = new ArrayList<>();
        @Nullable ControllerListener listener;

        void connect(ControllerInfo info) {
            devices.add(info);
            if (listener != null) listener.onConnected(info);
        }

        void battery(long id, int percent, boolean charging) {
            for (int i = 0; i < devices.size(); i++) {
                if (devices.get(i).id() == id) {
                    devices.set(i, devices.get(i).withBattery(percent, charging));
                }
            }
            if (listener != null) listener.onBatteryChanged(id, percent, charging);
        }

        void disconnect(long id) {
            devices.removeIf(i -> i.id() == id);
            if (listener != null) listener.onDisconnected(id);
        }

        @Override public @Unmodifiable List<ControllerInfo> connectedControllers() { return List.copyOf(devices); }
        @Override public void setListener(@Nullable ControllerListener next) { listener = next; }
        @Override public boolean setRumble(long id, float low, float high, int durationMillis) { return false; }
    }

    @NotNullByDefault
    private static final class HotplugHost implements PlatformHost {
        final VirtualOutputHost delegate = new VirtualOutputHost(() -> 100L, 1);
        final HotplugDriver driver = new HotplugDriver();
        @Override public String name() { return delegate.name(); }
        @Override public HostEventLoop eventLoop() { return delegate.eventLoop(); }
        @Override public WindowSurface createWindow(WindowDescriptor d) { return delegate.createWindow(d); }
        @Override public long nanoTime() { return delegate.nanoTime(); }
        @Override public void close() { delegate.close(); }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            if (type == ControllerCapability.class) return type.cast(driver);
            return delegate.queryCapability(type);
        }
    }

    private static SurfacePresenter presenter() {
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        return cpu::present;
    }

    @Test
    void viewObservesHotplugAndBatteryUpdatesAndDetachesCleanly() {
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new org.glavo.oruto.spi.resource.ResourceKey(
                org.glavo.oruto.spi.resource.ResourceKind.FONT, 1L), () -> {});
        try (var host = new HotplugHost();
             var surface = host.createWindow(new WindowDescriptor("Discovery", new Size(200, 100), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), tracker, RenderThreadingMode.INLINE)) {
            var observed = new ArrayList<String>();
            var summary = session.connectedControllersSignal().map(list -> {
                if (list.isEmpty()) return "none";
                var first = list.getFirst();
                return list.size() + ":" + first.name() + ":" + first.batteryPercent();
            });
            var view = new View() {
                @Override public WidgetSource build(BuildContext cx) {
                    cx.scope().effect(() -> observed.add(summary.get()));
                    return Text.of(summary);
                }
            };
            session.mount(view.materialize(),
                    org.glavo.oruto.core.environment.Environment.empty()
                            .with(org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain()));
            session.commit();
            assertEquals(List.of("none"), observed);

            host.driver.connect(new ControllerInfo(1L, "Pad", 1, 1, "pad", ControllerKind.GAMEPAD,
                    ControllerGlyphStyle.XBOX, true, false, false, 90, false, "test"));
            session.commit();
            assertEquals("1:Pad:90", observed.getLast());

            host.driver.connect(new ControllerInfo(2L, "Dial", 1, 2, "dial", ControllerKind.ROTARY,
                    ControllerGlyphStyle.GENERIC, false, false, false, -1, false, "test"));
            session.commit();
            assertEquals("2:Pad:90", observed.getLast());

            host.driver.battery(1L, 45, true);
            session.commit();
            assertEquals("2:Pad:45", observed.getLast());

            host.driver.disconnect(2L);
            session.commit();
            assertEquals("1:Pad:45", observed.getLast());
        }
    }
}
