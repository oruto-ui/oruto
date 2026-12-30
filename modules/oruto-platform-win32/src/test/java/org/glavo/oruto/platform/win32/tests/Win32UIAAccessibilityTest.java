package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.UIAMethod;
import org.glavo.oruto.platform.win32.internal.Win32UIA;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.platform.win32.internal.UIAMethod.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Direct Win64 COM calls against a hidden native window.
@NotNullByDefault
class Win32UIAAccessibilityTest {
    /// Caller-owned COM references.
    private final Deque<MemorySegment> references = new ArrayDeque<>();

    /// Retains a returned interface until the test completes.
    private MemorySegment take(MemorySegment out) {
        var value = out.get(ADDRESS, 0);
        assertNotEquals(0, value.address());
        references.push(value);
        return value;
    }

    /// Queries an interface by its Windows IID.
    private MemorySegment query(MemorySegment self, String uuid) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var iid = arena.allocate(16, 8);
            var id = UUID.fromString(uuid);
            long hi = id.getMostSignificantBits();
            iid.set(JAVA_INT, 0, (int) (hi >>> 32));
            iid.set(JAVA_SHORT, 4, (short) (hi >>> 16));
            iid.set(JAVA_SHORT, 6, (short) hi);
            iid.set(JAVA_LONG, 8, Long.reverseBytes(id.getLeastSignificantBits()));
            var out = arena.allocate(ADDRESS);
            assertEquals(0, QUERY.call(self, 0, iid, out));
            return take(out);
        }
    }

    /// Returns the adjacent fragment's simple interface.
    private MemorySegment navigate(MemorySegment self, int direction) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var fragment = query(self, "f7063da8-8359-439c-9297-bbc5299a7d87");
            var out = arena.allocate(ADDRESS);
            assertEquals(0, NAVIGATE.call(fragment, 3, direction, out));
            return query(take(out), "d6dd68d1-86fd-4332-8666-9abedea2d24c");
        }
    }

    /// Retrieves an element pattern by its UIA ID.
    private MemorySegment pattern(MemorySegment self, int id) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var out = arena.allocate(ADDRESS);
            assertEquals(0, PATTERN.call(self, 4, id, out));
            return take(out);
        }
    }

    /// Reads the name BSTR returned by the provider.
    private static String name(MemorySegment self) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var value = arena.allocate(24, 8);
            assertEquals(0, PROPERTY.call(self, 5, 30005, value));
            assertEquals(8, value.get(JAVA_SHORT, 0));
            return UIAMethod.consumeString(value.get(ADDRESS, 8));
        }
    }

    /// Exercises activation, navigation, patterns, virtual rows and detached references.
    @Test
    void hiddenWindow() throws Throwable {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var failures = new ArrayList<Throwable>();
        try (var host = new Win32PlatformHost(); var arena = Arena.ofConfined()) {
            host.setUncaughtUpcallHandler(failures::add);
            var window = host.createWindow(new WindowDescriptor("Automation", new Size(500, 600), false, false));
            var ui = new UIRuntime();
            var bridge = (Win32UIA) Objects.requireNonNull(window.queryCapability(AccessibilityCapability.class));
            var out = arena.allocate(24, 8);
            MemorySegment button;
            try (var session = new WindowHostSession(host, window, ui, (target, scene, damage) -> true,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var clicks = Signal.ofInt(0);
                var input = TextInput.of("hello");
                var slider = RangeSlider.of(0, 100, 1, 20, 80);
                var list = new VirtualListWidget<>(Signal.of(IntStream.range(0, 100_000).boxed().toList()),
                        i -> i, (item, index) -> Button.of("Row " + item.peek(), () -> {}),
                        30, 32, 32, AnchorGravity.START);
                session.mount(ColumnWidget.create().children(Button.of("Run", clicks::inc), input,
                        TextInput.of("secret").passwordMode(true), slider, list));
                session.commit();
                assertEquals(0, bridge.rootProvider());
                long hwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
                host.sendMessage(hwnd, 0x3D, 0, -25);
                if (!failures.isEmpty()) throw failures.getFirst();
                assertNotEquals(0, bridge.rootProvider());
                var root = MemorySegment.ofAddress(bridge.rootProvider());
                var fragmentRoot = query(root, "620ce2a5-ab8f-40a9-86cb-de3c75599b58");
                assertEquals(0, GET_FOCUS.call(fragmentRoot, 4, out));
                button = navigate(root, 3);
                assertEquals("Run", name(button));
                assertEquals(0, PROPERTY.call(button, 5, 30003, out));
                assertEquals(50000, out.get(JAVA_INT, 8));
                assertEquals(0, INVOKE.call(pattern(button, 10000), 3));
                assertEquals(1, clicks.peek());
                var edit = navigate(button, 1);
                assertEquals(0, SET_TEXT.call(pattern(edit, 10002), 3, arena.allocateFrom("world", StandardCharsets.UTF_16LE)));
                assertEquals("world", input.text());
                var password = navigate(edit, 1);
                assertEquals(0, PROPERTY.call(password, 5, 30019, out));
                assertEquals(-1, out.get(JAVA_SHORT, 8));
                assertEquals(0, TEXT.call(pattern(password, 10002), 4, out));
                assertEquals("", consumeString(out.get(ADDRESS, 0)));
                var range = navigate(password, 1);
                var thumb = navigate(navigate(range, 3), 1);
                assertEquals(0, SET_NUMBER.call(pattern(thumb, 10003), 3, 44d));
                assertEquals(44d, slider.lower());
                assertEquals(0, SET_NUMBER.call(pattern(navigate(thumb, 1), 10003), 3, 72d));
                assertEquals(72d, slider.upper());
                var items = pattern(navigate(range, 1), 10019);
                var variant = arena.allocate(24, 8);
                variant.set(JAVA_SHORT, 0, (short) 3);
                variant.set(JAVA_INT, 8, 50_000);
                assertEquals(0, FIND.call(items, 3, MemorySegment.NULL, 30011, variant, out));
                var row = take(out);
                assertEquals(0, REALIZE.call(pattern(row, 10020), 3));
                assertEquals("Row 50000", name(row));
            }
            assertEquals(0x80040201, PROPERTY.call(button, 5, 30003, out));
            assertEquals(0, bridge.rootProvider());
        } finally {
            while (!references.isEmpty()) RELEASE.call(references.pop(), 2);
            if (!failures.isEmpty()) throw failures.getFirst();
        }
    }
}
