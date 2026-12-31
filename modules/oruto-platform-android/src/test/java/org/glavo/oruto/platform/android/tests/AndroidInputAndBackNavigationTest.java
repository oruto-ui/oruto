package org.glavo.oruto.platform.android.tests;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.ScaleEndEvent;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.input.ScaleStartEvent;
import org.glavo.oruto.core.input.ScaleUpdateEvent;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.platform.android.AndroidPlatformHost;
import org.glavo.oruto.platform.android.internal.AndroidControllers;
import org.glavo.oruto.platform.android.internal.AndroidHostTesting;
import org.glavo.oruto.platform.android.internal.AndroidInputNormalizer;
import org.glavo.oruto.platform.android.internal.AndroidKeyMapper;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests multi-touch pinch, stylus/hover/scroll mapping, IME, gamepads, Back navigation, and bridge capabilities.
@NotNullByDefault
final class AndroidInputAndBackNavigationTest {
    /// Verifies stylus, eraser, mouse hover, and scroll wheel normalization outside a live session.
    @Test
    void normalizesStylusMouseHoverAndScroll() {
        var normalizer = new AndroidInputNormalizer();
        var stylus = normalizer.normalize(
                AndroidInputNormalizer.ACTION_DOWN, 0, 1,
                new int[]{7}, new int[]{AndroidInputNormalizer.TOOL_TYPE_STYLUS},
                new float[]{150f}, new float[]{300f}, new float[]{0.6f},
                0f, 0f, 0, AndroidKeyMapper.AMETA_SHIFT_ON, 100L, 3.0f);
        assertEquals(1, stylus.size());
        assertEquals(HostPointerKind.PEN, stylus.getFirst().kind());
        assertEquals(50f, stylus.getFirst().logicalX(), 0.01f);
        assertEquals(100f, stylus.getFirst().logicalY(), 0.01f);
        assertEquals(1, stylus.getFirst().modifiersMask());
        assertEquals(0.6f, normalizer.lastPressure(7), 0.001f);

        var eraser = normalizer.normalize(
                AndroidInputNormalizer.ACTION_MOVE, 0, 1,
                new int[]{7}, new int[]{AndroidInputNormalizer.TOOL_TYPE_ERASER},
                new float[]{180f}, new float[]{300f}, new float[]{0.8f},
                0f, 0f, 0, 0, 200L, 3.0f);
        assertEquals(HostPointerKind.PEN, eraser.getFirst().kind());
        assertEquals(HostPointerAction.MOVE, eraser.getFirst().action());

        var hover = normalizer.normalize(
                AndroidInputNormalizer.ACTION_HOVER_MOVE, 0, 1,
                new int[]{9}, new int[]{AndroidInputNormalizer.TOOL_TYPE_MOUSE},
                new float[]{300f}, new float[]{450f}, new float[]{0f},
                0f, 0f, 0, 0, 300L, 3.0f);
        assertEquals(HostPointerKind.MOUSE, hover.getFirst().kind());
        assertEquals(0, hover.getFirst().buttonsMask());

        var scroll = normalizer.normalize(
                AndroidInputNormalizer.ACTION_SCROLL, 0, 1,
                new int[]{9}, new int[]{AndroidInputNormalizer.TOOL_TYPE_MOUSE},
                new float[]{300f}, new float[]{450f}, new float[]{0f},
                0.5f, -1.0f, 0, 0, 400L, 3.0f);
        assertEquals(HostPointerAction.SCROLL, scroll.getFirst().action());
        assertEquals(HostScrollSource.WHEEL, scroll.getFirst().scrollSource());
        assertEquals(24f, scroll.getFirst().scrollDeltaX(), 0.01f);
        assertEquals(48f, scroll.getFirst().scrollDeltaY(), 0.01f);

        assertEquals(1, AndroidKeyMapper.mapModifiers(AndroidKeyMapper.AMETA_SHIFT_LEFT_ON));
        assertEquals(2, AndroidKeyMapper.mapModifiers(AndroidKeyMapper.AMETA_CTRL_LEFT_ON));
        assertEquals(4, AndroidKeyMapper.mapModifiers(AndroidKeyMapper.AMETA_ALT_LEFT_ON));
        assertEquals(8, AndroidKeyMapper.mapModifiers(AndroidKeyMapper.AMETA_META_LEFT_ON));
        assertEquals(15, AndroidKeyMapper.mapModifiers(
                AndroidKeyMapper.AMETA_SHIFT_RIGHT_ON | AndroidKeyMapper.AMETA_CTRL_RIGHT_ON
                        | AndroidKeyMapper.AMETA_ALT_RIGHT_ON | AndroidKeyMapper.AMETA_META_RIGHT_ON));
    }

    /// Exercises 2-finger pinch into [ScaleGestureRecognizer], IME edits into [TextInput], Back, and gamepads.
    @Test
    void pinchIMEGamepadBackAndBridgeCapabilities() throws Exception {
        var ops = new FakeAndroidNativeOps();
        ops.registerWindow(0xB001L, 1080, 2400, 1080);
        var bridge = new MockAndroidHostBridge();
        bridge.dialogResult = List.of(Path.of("/tmp/picked.txt"));
        var host = AndroidHostTesting.withOverrides(ops, null, () -> new AndroidPlatformHost(bridge));

        var starts = new CopyOnWriteArrayList<ScaleStartEvent>();
        var updates = new CopyOnWriteArrayList<ScaleUpdateEvent>();
        var ends = new CopyOnWriteArrayList<ScaleEndEvent>();
        var recognizer = ScaleGestureRecognizer.builder()
                .onStart(starts::add)
                .onUpdate(updates::add)
                .onEnd(ends::add)
                .build();

        var textInputRef = new AtomicReference<@Nullable TextInput>();
        var sessionRef = new AtomicReference<@Nullable WindowHostSession>();
        var windowRef = new AtomicReference<@Nullable WindowSurface>();
        var ready = new CountDownLatch(1);
        var failure = new AtomicReference<@Nullable Throwable>();
        var customBackCalls = new AtomicInteger();

        var uiThread = host.startUIThread(() -> {
            try {
                var canvas = BoxWidget.create().width(360).height(800).addGestureRecognizer(recognizer);
                var textInput = TextInput.of("Hi");
                textInputRef.set(textInput);
                var root = StackWidget.create().children(canvas, textInput);
                var window = host.createWindow(new WindowDescriptor("Input", new Size(360, 800), true, true));
                windowRef.set(window);
                try (var session = new WindowHostSession(host, window, new UIRuntime(),
                        (_, _, _, _, _) -> true, new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                    sessionRef.set(session);
                    session.mount(root);
                    session.setBackHandler(() -> customBackCalls.incrementAndGet() == 1);
                    ready.countDown();
                    host.eventLoop().runLoop();
                }
            } catch (Throwable ex) {
                failure.set(ex);
                ready.countDown();
            }
        });

        try {
            assertTrue(ready.await(3_000L, TimeUnit.MILLISECONDS));
            assertNull(failure.get());
            var session = Objects.requireNonNull(sessionRef.get());
            var window = Objects.requireNonNull(windowRef.get());
            var textInput = Objects.requireNonNull(textInputRef.get());

            host.onSurfaceCreated(0xB001L, 1080, 2400, 3.0f, new Rect(0, 24, 0, 16));
            assertTrue(ops.awaitChoreographerPosts(1, 2_000L));
            ops.triggerVsync(16_666_667L);
            awaitCondition(() -> session.presentedCommitVersion() > 0, 2_000L);

            // Two-finger pinch expanding span from 100dp to 200dp (scale ~= 2.0f) at 3x density.
            host.onMotionEvent(AndroidInputNormalizer.ACTION_DOWN, 0, 1,
                    new int[]{0}, new int[]{1}, new float[]{300f}, new float[]{900f}, new float[]{1f},
                    0f, 0f, 0, 0, 1_000L);
            host.onMotionEvent(AndroidInputNormalizer.ACTION_POINTER_DOWN, 1, 2,
                    new int[]{0, 1}, new int[]{1, 1}, new float[]{300f, 600f}, new float[]{900f, 900f},
                    new float[]{1f, 1f}, 0f, 0f, 0, 0, 2_000L);
            host.onMotionEvent(AndroidInputNormalizer.ACTION_MOVE, 0, 2,
                    new int[]{0, 1}, new int[]{1, 1}, new float[]{150f, 750f}, new float[]{900f, 900f},
                    new float[]{1f, 1f}, 0f, 0f, 0, 0, 3_000L);
            host.onMotionEvent(AndroidInputNormalizer.ACTION_POINTER_UP, 1, 2,
                    new int[]{0, 1}, new int[]{1, 1}, new float[]{150f, 750f}, new float[]{900f, 900f},
                    new float[]{1f, 1f}, 0f, 0f, 0, 0, 4_000L);
            host.onMotionEvent(AndroidInputNormalizer.ACTION_UP, 0, 1,
                    new int[]{0}, new int[]{1}, new float[]{150f}, new float[]{900f}, new float[]{0f},
                    0f, 0f, 0, 0, 5_000L);

            awaitCondition(() -> !ends.isEmpty(), 2_000L);
            assertFalse(starts.isEmpty());
            assertEquals(2.0f, updates.getLast().scale(), 0.05f);

            // Focus TextInput and drive IME composing, commit, deleteSurrounding, and physical key input.
            runSync(host, () -> {
                session.runtime().focusManager().requestFocus(new FocusTarget(textInput, null), false);
                session.commit();
            });
            awaitCondition(() -> !bridge.shownKeyboards.isEmpty(), 2_000L);

            host.onIMESetComposingText("ni", 2);
            runSync(host, () -> {
                assertTrue(textInput.hasPreedit());
                assertEquals("Hini", textInput.displayText());
            });

            host.onIMEFinishComposing();
            runSync(host, () -> {
                assertFalse(textInput.hasPreedit());
                assertEquals("Hini", textInput.text());
            });

            host.onIMEDeleteSurrounding(2, 0);
            runSync(host, () -> assertEquals("Hi", textInput.text()));

            host.onIMECommitText("!");
            runSync(host, () -> assertEquals("Hi!", textInput.text()));

            // Physical AKEYCODE_A -> 'a'
            host.onKeyEvent(AndroidKeyMapper.ACTION_DOWN, 29, 'a', 0, 0, 6_000L);
            host.onKeyEvent(AndroidKeyMapper.ACTION_UP, 29, 'a', 0, 0, 7_000L);
            runSync(host, () -> assertEquals("Hi!a", textInput.text()));

            // Back navigation: dismisses open popup first, then custom handler, then false.
            runSync(host, () -> session.openPopup(
                    new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE),
                    new Size(80, 40), BoxWidget.create()));
            assertTrue(host.onBackPressed());
            assertEquals(0, customBackCalls.get());
            assertTrue(host.onBackPressed());
            assertEquals(1, customBackCalls.get());
            assertFalse(host.onBackPressed());
            assertEquals(2, customBackCalls.get());

            // Gamepad connection, buttons, sticks, triggers, and HAT D-pad.
            var controllerEvents = new CopyOnWriteArrayList<String>();
            var pads = Objects.requireNonNull(host.queryCapability(ControllerCapability.class));
            runSync(host, () -> pads.setListener(new ControllerListener() {
                @Override public void onConnected(ControllerInfo info) {
                    controllerEvents.add("CONNECT:" + info.name());
                }
                @Override public void onButtonChanged(long id, GamepadButton button, boolean pressed, long ts) {
                    controllerEvents.add("BTN:" + button + ":" + pressed);
                }
                @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long ts) {
                    controllerEvents.add("AXIS:" + axis + ":" + value);
                }
            }));
            host.onGamepadConnected(99L, "Xbox Wireless Controller", 0x045E, 0x0B13, true);
            host.onGamepadButtonEvent(99L, AndroidKeyMapper.ACTION_DOWN, 96, 10L);
            host.onGamepadMotionEvent(99L,
                    new int[]{AndroidControllers.AXIS_X, AndroidControllers.AXIS_RTRIGGER, AndroidControllers.AXIS_HAT_X},
                    new float[]{0.75f, 0.5f, -1f}, 20L);
            awaitCondition(() -> controllerEvents.contains("BTN:DPAD_LEFT:true"), 2_000L);
            assertTrue(controllerEvents.contains("CONNECT:Xbox Wireless Controller"));
            assertTrue(controllerEvents.contains("BTN:SOUTH:true"));
            assertTrue(controllerEvents.contains("AXIS:LEFT_X:0.75"));
            assertTrue(controllerEvents.contains("AXIS:RIGHT_TRIGGER:0.5"));
            assertTrue(pads.setRumble(99L, 0.5f, 0.25f, 100));
            assertEquals(1, bridge.rumbleCalls.size());

            // Host and surface capabilities backed by AndroidHostBridge.
            var clipboard = Objects.requireNonNull(host.queryCapability(ClipboardCapability.class));
            clipboard.write(DataTransfer.ofText("oruto"));
            assertEquals(List.of("oruto"), bridge.writtenClipboard);
            assertEquals("oruto", clipboard.readAsync().get(1, TimeUnit.SECONDS).getText());

            var dialogs = Objects.requireNonNull(host.queryCapability(FileDialogCapability.class));
            var picked = dialogs.showFileDialog(window, FileDialogRequest.open("Open")).get(1, TimeUnit.SECONDS);
            assertEquals(List.of(Path.of("/tmp/picked.txt")), picked);

            var launch = Objects.requireNonNull(host.queryCapability(DesktopLaunchCapability.class));
            assertTrue(launch.openURI(URI.create("https://example.com")).get(1, TimeUnit.SECONDS));
            assertEquals(List.of(URI.create("https://example.com")), bridge.openedUris);

            var appearance = Objects.requireNonNull(host.queryCapability(SystemAppearanceCapability.class));
            var dark = new SystemAppearance(ColorScheme.DARK, true, true, null, 1.0f, true, false);
            host.onAppearanceChanged(dark);
            awaitCondition(() -> appearance.currentAppearance().equals(dark), 2_000L);

            var displays = Objects.requireNonNull(host.queryCapability(DisplayTopologyCapability.class));
            assertEquals(1, displays.displays().size());
            assertEquals(3.0f, displays.displays().getFirst().scaleFactor());

            assertNotNull(window.queryCapability(AccessibilityCapability.class));
            host.onAccessibilityClientAttached();
            awaitCondition(() -> !bridge.a11yUpdates.isEmpty(), 2_000L);
            host.onAccessibilityClientDetached();
        } finally {
            host.close();
            uiThread.join(3_000L);
            assertFalse(uiThread.isAlive());
            assertNull(failure.get());
        }
    }

    /// Runs a task synchronously on the Android host event loop.
    private static void runSync(AndroidPlatformHost host, Runnable task) throws Exception {
        var done = new CountDownLatch(1);
        var error = new AtomicReference<@Nullable Throwable>();
        host.eventLoop().post(() -> {
            try {
                task.run();
            } catch (Throwable ex) {
                error.set(ex);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(3_000L, TimeUnit.MILLISECONDS));
        if (error.get() != null) throw new AssertionError(error.get());
    }

    /// Polls until [condition] holds or fails on timeout.
    private static void awaitCondition(java.util.function.BooleanSupplier condition, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) {
                fail("Timed out waiting for condition after " + timeoutMillis + "ms");
            }
            Thread.sleep(2L);
        }
    }
}
