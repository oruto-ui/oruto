package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.Arena;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.DeviceMatcher;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.focus.NavigationBinding;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.focus.NavigationInputChannel;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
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

/// Verifies Slice 119 device-bound navigation groups, hotplug slot rebinding, dual-gamepad co-op,
/// dual-stick master-detail routing, modal barrier blocking, multi-ring overlays, and subscription cleanup.
@NotNullByDefault
final class DeviceNavigationGroupTest {
    private static final NavigationGroupId CHANNELS = NavigationGroupId.of("channels");
    private static final NavigationGroupId PARAMS = NavigationGroupId.of("params");
    private static final NavigationGroupId PLAYER_1 = NavigationGroupId.of("player-1");
    private static final NavigationGroupId PLAYER_2 = NavigationGroupId.of("player-2");
    private static final NavigationGroupId LIST_PANE = NavigationGroupId.of("list-pane");
    private static final NavigationGroupId DETAIL_PANE = NavigationGroupId.of("detail-pane");
    private static final NavigationGroupId TOP_TABS = NavigationGroupId.of("top-tabs");

    /// Minimal editable widget tracking discrete edit steps and continuous rotary deltas.
    @NotNullByDefault
    private static final class EditableDialControl extends Widget implements FocusEditable {
        int steps;
        float continuous;

        EditableDialControl() {
            focusable(true);
        }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            var size = constraints.constrain(new Size(80f, 32f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
            steps += delta;
            return true;
        }

        @Override public boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) {
            continuous += deltaDetents;
            return true;
        }
    }

    /// Mutable synthetic controller capability supporting hotplug connect/disconnect.
    @NotNullByDefault
    private static final class FakeControllerCapability implements ControllerCapability {
        final List<ControllerInfo> devices = new ArrayList<>();
        @Nullable ControllerListener listener;

        void connect(ControllerInfo info) {
            devices.add(info);
            if (listener != null) listener.onConnected(info);
        }

        void disconnect(long id) {
            devices.removeIf(d -> d.id() == id);
            if (listener != null) listener.onDisconnected(id);
        }

        @Override public @Unmodifiable List<ControllerInfo> connectedControllers() {
            return List.copyOf(devices);
        }

        @Override public void setListener(@Nullable ControllerListener next) {
            listener = next;
        }

        @Override public boolean setRumble(long id, float low, float high, int durationMillis) {
            ControllerCapability.strength(low, durationMillis);
            ControllerCapability.strength(high, durationMillis);
            return false;
        }
    }

    /// Host delegating windowing to {@link VirtualOutputHost} with controllable monotonic time.
    @NotNullByDefault
    private static final class TestHost implements PlatformHost {
        long nowNanos = 100_000_000L;
        final VirtualOutputHost delegate = new VirtualOutputHost(() -> nowNanos, 1);
        final FakeControllerCapability controllers = new FakeControllerCapability();

        @Override public String name() { return delegate.name(); }
        @Override public HostEventLoop eventLoop() { return delegate.eventLoop(); }
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return delegate.createWindow(descriptor); }
        @Override public long nanoTime() { return nowNanos; }
        @Override public void close() { delegate.close(); }

        @Override public <C> @Nullable C queryCapability(Class<C> capabilityType) {
            if (capabilityType == ControllerCapability.class) return capabilityType.cast(controllers);
            return delegate.queryCapability(capabilityType);
        }
    }

    private static ControllerInfo rotary(long id, String name) {
        return new ControllerInfo(id, name, 1, (int) id, "rot-" + id, ControllerKind.ROTARY,
                ControllerGlyphStyle.GENERIC, false, false, false, -1, false, "test");
    }

    private static ControllerInfo gamepad(long id, String name) {
        return new ControllerInfo(id, name, 2, (int) id, "pad-" + id, ControllerKind.GAMEPAD,
                ControllerGlyphStyle.XBOX, false, false, false, -1, false, "test");
    }

    private static SurfacePresenter presenter() {
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        return cpu::present;
    }

    private static void flush(TestHost host, WindowHostSession session) {
        session.commit();
    }

    /// Two rotary encoders edit separate groups independently while a TextInput retains primary focus;
    /// hotplugging Rotary 1 with a new controller ID automatically re-binds by slot index.
    @Test
    void dualRotaryIndependencePreservesPrimaryImeFocusAndRebindsOnHotplug() {
        try (var host = new TestHost();
             var surface = host.createWindow(new WindowDescriptor("DualRotary", new Size(400, 300), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            host.controllers.connect(rotary(101L, "Rotary A"));
            host.controllers.connect(rotary(102L, "Rotary B"));

            var textInput = TextInput.of("Primary IME");
            var ch1 = new EditableDialControl();
            var ch2 = new EditableDialControl();
            var vol = new EditableDialControl();

            var root = FlexWidget.create(FlexDirection.BLOCK)
                    .children(
                            textInput,
                            FlexWidget.create(FlexDirection.INLINE).children(ch1, ch2).navigationGroup(CHANNELS),
                            FlexWidget.create(FlexDirection.INLINE).children(vol).navigationGroup(PARAMS));
            session.runtime().configureViewport(new Size(400, 300), 1f, Color.WHITE);
            session.mount(root);
            flush(host, session);

            session.navigationBindings().bind(NavigationBinding.primary(
                    DeviceMatcher.byKindAndSlot(ControllerKind.ROTARY, 0), CHANNELS));
            session.navigationBindings().bind(NavigationBinding.primary(
                    DeviceMatcher.byKindAndSlot(ControllerKind.ROTARY, 1), PARAMS));

            assertTrue(session.runtime().focusManager().requestFocus(new FocusTarget(textInput), FocusOrigin.KEYBOARD));
            flush(host, session);

            var listener = java.util.Objects.requireNonNull(host.controllers.listener);
            // Rotary 0 steps to ch1, enters edit mode, and turns +2.5 detents.
            listener.onRotaryDelta(101L, 1f, 0f, host.nowNanos += 10_000_000L);
            listener.onNavigationAction(101L, UINavigationAction.CONFIRM, false, host.nowNanos += 10_000_000L);
            listener.onRotaryDelta(101L, 2.5f, 0f, host.nowNanos += 10_000_000L);
            // Rotary 1 steps to vol, enters edit mode, and turns -1.25 detents simultaneously.
            listener.onRotaryDelta(102L, 1f, 0f, host.nowNanos += 10_000_000L);
            listener.onNavigationAction(102L, UINavigationAction.CONFIRM, false, host.nowNanos += 10_000_000L);
            listener.onRotaryDelta(102L, -1.25f, 0f, host.nowNanos += 10_000_000L);
            flush(host, session);

            assertEquals(new FocusTarget(textInput), session.runtime().focusManager().currentFocus(),
                    "Primary keyboard/IME focus must stay on TextInput");
            assertEquals(2.5f, ch1.continuous, 1e-4f);
            assertEquals(-1.25f, vol.continuous, 1e-4f);
            assertTrue(session.runtime().focusManager().isGroupEditing(CHANNELS));
            assertTrue(session.runtime().focusManager().isGroupEditing(PARAMS));

            // Hotplug Rotary 1 under a brand-new controllerId (202L): disconnect exits edit mode safely,
            // and slot 1 rebinds cleanly to PARAMS on reconnect.
            host.controllers.disconnect(102L);
            assertFalse(session.runtime().focusManager().isGroupEditing(PARAMS),
                    "Disconnecting the active rotary must exit its group edit mode");
            host.controllers.connect(rotary(202L, "Rotary B Replacement"));
            flush(host, session);
            listener.onRotaryDelta(202L, 1f, 0f, host.nowNanos += 10_000_000L);
            listener.onNavigationAction(202L, UINavigationAction.CONFIRM, false, host.nowNanos += 10_000_000L);
            listener.onRotaryDelta(202L, 3.0f, 0f, host.nowNanos += 10_000_000L);
            flush(host, session);
            assertEquals(1.75f, vol.continuous, 1e-4f, "Reconnected slot 1 must keep editing PARAMS");
        }
    }

    /// Dual gamepads navigate independently; exiting edit mode on overlapping target must not clobber
    /// another owner's PseudoState.EDITED.
    @Test
    void dualGamepadCoOpAndNonClobberingEditedState() {
        try (var host = new TestHost();
             var surface = host.createWindow(new WindowDescriptor("CoOp", new Size(400, 240), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            host.controllers.connect(gamepad(1L, "Pad 1"));
            host.controllers.connect(gamepad(2L, "Pad 2"));

            var p1a = new EditableDialControl();
            var p1b = new EditableDialControl();
            var p2a = new EditableDialControl();
            var p2b = new EditableDialControl();
            var root = FlexWidget.create(FlexDirection.INLINE)
                    .children(
                            FlexWidget.create(FlexDirection.BLOCK).children(p1a, p1b).navigationGroup(PLAYER_1),
                            FlexWidget.create(FlexDirection.BLOCK).children(p2a, p2b).navigationGroup(PLAYER_2));
            session.runtime().configureViewport(new Size(400, 240), 1f, Color.WHITE);
            session.mount(root);
            flush(host, session);

            session.navigationBindings().bind(NavigationBinding.primary(
                    DeviceMatcher.byKindAndSlot(ControllerKind.GAMEPAD, 0), PLAYER_1));
            session.navigationBindings().bind(NavigationBinding.primary(
                    DeviceMatcher.byKindAndSlot(ControllerKind.GAMEPAD, 1), PLAYER_2));

            var fm = session.runtime().focusManager();
            assertTrue(fm.requestGroupFocus(PLAYER_1, new FocusTarget(p1a), FocusOrigin.GAMEPAD));
            assertTrue(fm.requestGroupFocus(PLAYER_2, new FocusTarget(p2a), FocusOrigin.GAMEPAD));
            assertTrue(fm.enterGroupEditMode(PLAYER_1));
            assertTrue(fm.requestFocus(new FocusTarget(p1a), FocusOrigin.KEYBOARD));
            assertTrue(fm.enterEditMode());

            // Exiting primary edit mode must keep EDITED active because PLAYER_1 still edits p1a.
            assertTrue(fm.exitEditMode());
            assertNotEquals(0, p1a.pseudoStateMask() & PseudoState.EDITED.mask(),
                    "PseudoState.EDITED must remain while PLAYER_1 is still editing p1a");

            // Exiting PLAYER_1 clears EDITED once no owner edits p1a.
            assertTrue(fm.exitGroupEditMode(PLAYER_1));
            assertEquals(0, p1a.pseudoStateMask() & PseudoState.EDITED.mask());

            // Pad 2 moves spatially down to p2b without altering PLAYER_1's cursor.
            var listener = java.util.Objects.requireNonNull(host.controllers.listener);
            listener.onButtonChanged(2L, GamepadButton.DPAD_DOWN, true, host.nowNanos += 10_000_000L);
            flush(host, session);
            assertEquals(new FocusTarget(p1a), fm.groupTarget(PLAYER_1));
            assertEquals(new FocusTarget(p2b), fm.groupTarget(PLAYER_2));
        }
    }

    /// Single gamepad routes left stick/D-pad to LIST_PANE, right stick smoothly scrolls DETAIL_PANE,
    /// and LB/RB shoulder buttons route directly to TOP_TABS.
    @Test
    void singleGamepadDualStickMasterDetailAndShoulders() {
        try (var host = new TestHost();
             var surface = host.createWindow(new WindowDescriptor("MasterDetail", new Size(480, 320), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            host.controllers.connect(gamepad(7L, "Deck"));

            var tabAdvances = new AtomicInteger();
            var tabHeader = BoxWidget.create().fixedSize(480f, 36f).navigationGroup(TOP_TABS)
                    .onNavigation(ev -> {
                        if (ev.event().action() == UINavigationAction.PAGE_NEXT) {
                            tabAdvances.incrementAndGet();
                            ev.preventDefault();
                        }
                    });
            var row1 = new EditableDialControl();
            var row2 = new EditableDialControl();
            var listScroll = new ScrollViewWidget(
                    FlexWidget.create(FlexDirection.BLOCK).children(row1, row2, BoxWidget.create().fixedSize(120f, 500f)));
            var detailScroll = new ScrollViewWidget(BoxWidget.create().fixedSize(240f, 800f));

            var root = FlexWidget.create(FlexDirection.BLOCK).children(
                    tabHeader,
                    FlexWidget.create(FlexDirection.INLINE).children(
                            BoxWidget.create().child(listScroll).fixedSize(180f, 220f).navigationGroup(LIST_PANE),
                            BoxWidget.create().child(detailScroll).fixedSize(280f, 220f).navigationGroup(DETAIL_PANE)));
            session.runtime().configureViewport(new Size(480, 320), 1f, Color.WHITE);
            session.mount(root);
            flush(host, session);

            var matcher = DeviceMatcher.anyOfKind(ControllerKind.GAMEPAD);
            session.navigationBindings().bind(NavigationBinding.primary(matcher, LIST_PANE));
            session.navigationBindings().bind(NavigationBinding.rightStickScroll(matcher, DETAIL_PANE));
            session.navigationBindings().bind(NavigationBinding.shoulders(matcher, TOP_TABS));

            var fm = session.runtime().focusManager();
            assertTrue(fm.requestGroupFocus(LIST_PANE, new FocusTarget(row1), FocusOrigin.GAMEPAD));
            flush(host, session);

            var listener = java.util.Objects.requireNonNull(host.controllers.listener);
            // Push right stick downward and advance monotonic clock across ticks.
            listener.onAxisChanged(7L, GamepadAxis.RIGHT_Y, 1.0f, host.nowNanos);
            for (int i = 0; i < 6; i++) {
                host.nowNanos += 40_000_000L;
                session.commit();
                host.delegate.drainPending();
            }
            listener.onAxisChanged(7L, GamepadAxis.RIGHT_Y, 0.0f, host.nowNanos += 10_000_000L);
            flush(host, session);

            assertTrue(detailScroll.scrollY() > 0.5, "Right stick must scroll DETAIL_PANE viewport");
            assertEquals(0.0, listScroll.scrollY(), 1e-4, "LIST_PANE scroll must remain untouched");
            assertEquals(new FocusTarget(row1), fm.groupTarget(LIST_PANE), "LIST_PANE cursor must remain on row1");

            // Press RB shoulder while LIST_PANE cursor is active -> routes directly to TOP_TABS.
            listener.onButtonChanged(7L, GamepadButton.RIGHT_SHOULDER, true, host.nowNanos += 10_000_000L);
            flush(host, session);
            assertEquals(1, tabAdvances.get(), "RIGHT_SHOULDER must route directly to TOP_TABS");
        }
    }

    /// Active modal trap blocks background bound rotary and right-stick groups until dismissed.
    @Test
    void modalBarrierBlocksBackgroundBoundGroups() {
        try (var host = new TestHost();
             var surface = host.createWindow(new WindowDescriptor("Modal", new Size(320, 240), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            host.controllers.connect(rotary(50L, "BgDial"));

            var bgDial = new EditableDialControl();
            var modalButton = BoxWidget.create().fixedSize(100f, 36f).focusable(true);
            var modalLayer = BoxWidget.create().child(modalButton).fixedSize(320f, 240f)
                    .focusScope(FocusScopeConfig.trap());

            var root = StackWidget.create()
                    .children(
                            BoxWidget.create().child(bgDial).fixedSize(320f, 240f).navigationGroup(CHANNELS),
                            modalLayer);
            session.runtime().configureViewport(new Size(320, 240), 1f, Color.WHITE);
            session.mount(root);
            flush(host, session);

            session.navigationBindings().bind(NavigationBinding.primary(
                    DeviceMatcher.byId(50L), CHANNELS));

            var listener = java.util.Objects.requireNonNull(host.controllers.listener);
            // Modal trap is mounted and covers the background -> rotary must be strictly blocked.
            listener.onRotaryDelta(50L, 1f, 0f, host.nowNanos += 10_000_000L);
            listener.onNavigationAction(50L, UINavigationAction.CONFIRM, false, host.nowNanos += 10_000_000L);
            listener.onRotaryDelta(50L, 4f, 0f, host.nowNanos += 10_000_000L);
            flush(host, session);

            assertEquals(0f, bgDial.continuous, 1e-4f);
            assertEquals(0, bgDial.steps);
            assertNull(session.runtime().focusManager().groupTarget(CHANNELS));
        }
    }

    /// Two active group cursors with distinct FocusVisualStyles render both cyan and amber ring pixels,
    /// and unsubscribing clears the binding and cursor immediately.
    @Test
    void multiRingVisualOverlayAndSubscriptionCleanup() {
        var cyan = Color.srgb(0f, 0.85f, 1f);
        var amber = Color.srgb(1f, 0.65f, 0f);
        var cyanStyle = new FocusVisualStyle(cyan, Color.WHITE, 3f, 1f, 2f, CornerRadii.all(4f));
        var amberStyle = new FocusVisualStyle(amber, Color.WHITE, 3f, 1f, 2f, CornerRadii.all(4f));

        try (var host = new TestHost();
             var surface = host.createWindow(new WindowDescriptor("Rings", new Size(300, 140), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(),
                     presenter(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            host.controllers.connect(rotary(1L, "Dial 1"));
            host.controllers.connect(rotary(2L, "Dial 2"));

            var a = BoxWidget.create().fixedSize(80f, 40f).focusable(true).navigationGroup(CHANNELS);
            var b = BoxWidget.create().fixedSize(80f, 40f).focusable(true).navigationGroup(PARAMS);
            var root = FlexWidget.create(FlexDirection.INLINE).gap(30f).children(a, b);
            session.runtime().configureViewport(new Size(300, 140), 1f, Color.WHITE);
            session.mount(root);
            flush(host, session);

            var sub1 = session.navigationBindings().bind(
                    NavigationBinding.primary(DeviceMatcher.byId(1L), CHANNELS).ringStyle(cyanStyle));
            var sub2 = session.navigationBindings().bind(
                    NavigationBinding.primary(DeviceMatcher.byId(2L), PARAMS).ringStyle(amberStyle));
            var fm = session.runtime().focusManager();
            assertTrue(fm.requestGroupFocus(CHANNELS, new FocusTarget(a), FocusOrigin.ENCODER));
            assertTrue(fm.requestGroupFocus(PARAMS, new FocusTarget(b), FocusOrigin.ENCODER));
            flush(host, session);

            var scene = java.util.Objects.requireNonNull(session.runtime().lastScene());
            int w = 300, h = 140;
            boolean sawCyan = false, sawAmber = false;
            var renderer = new CPURenderer(1);
            try (var arena = Arena.ofConfined()) {
                var buf = arena.allocate((long) w * h * 4L, 16);
                var target = CPURenderTarget.of(buf, w, h, w * 4,
                        ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
                renderer.render(scene, target, SceneRenderResources.EMPTY);
                for (int i = 0; i < w * h; i++) {
                    int r = Byte.toUnsignedInt(buf.get(java.lang.foreign.ValueLayout.JAVA_BYTE, i * 4L));
                    int g = Byte.toUnsignedInt(buf.get(java.lang.foreign.ValueLayout.JAVA_BYTE, i * 4L + 1));
                    int bl = Byte.toUnsignedInt(buf.get(java.lang.foreign.ValueLayout.JAVA_BYTE, i * 4L + 2));
                    if (r < 40 && g > 180 && bl > 220) sawCyan = true;
                    if (r > 220 && g > 130 && g < 200 && bl < 40) sawAmber = true;
                }
            }
            assertTrue(sawCyan, "Expected cyan focus ring pixels for CHANNELS group");
            assertTrue(sawAmber, "Expected amber focus ring pixels for PARAMS group");

            sub1.unsubscribe();
            sub2.unsubscribe();
            assertNull(fm.groupTarget(CHANNELS));
            assertNull(fm.groupTarget(PARAMS));
            assertFalse(session.navigationBindings().hasBindings());
        }
    }
}
