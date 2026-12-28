package org.glavo.oruto.platform.android.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.ValueLayout;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.android.AccessibilityUpdate;
import org.glavo.oruto.platform.android.AndroidPlatformHost;
import org.glavo.oruto.platform.android.internal.AndroidHostTesting;
import org.glavo.oruto.platform.android.internal.AndroidNativeSessionManager;
import org.glavo.oruto.platform.android.internal.AndroidNdk;
import org.glavo.oruto.platform.android.internal.NativeBridgeCallbacks;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.ime.ImeInputMode;
import org.glavo.oruto.spi.ime.ImeInputOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.MemorySegment.ofAddress;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

/// Tests C ABI struct layouts, `NativeBridgeCallbacks` async correlation, and Android process-reuse cycles.
@NotNullByDefault
final class AndroidNativeBridgeTest {
    /// Verifies exact LP64 byte offsets match `android/native/include/oruto_android_bridge.h` and metadata matches JSON.
    @Test
    void verifiesCabisStructOffsetsAndMetadata() throws Exception {
        if (ValueLayout.ADDRESS.byteSize() == 8) {
            assertEquals(104L, NativeBridgeCallbacks.ORUTO_ANDROID_CALLBACKS_LAYOUT.byteSize());
            assertEquals(0L, NativeBridgeCallbacks.OFFSET_USER_DATA);
            assertEquals(8L, NativeBridgeCallbacks.OFFSET_SHOW_IME);
            assertEquals(16L, NativeBridgeCallbacks.OFFSET_HIDE_IME);
            assertEquals(24L, NativeBridgeCallbacks.OFFSET_UPDATE_IME_SELECTION);
            assertEquals(32L, NativeBridgeCallbacks.OFFSET_READ_CLIPBOARD);
            assertEquals(40L, NativeBridgeCallbacks.OFFSET_WRITE_CLIPBOARD);
            assertEquals(48L, NativeBridgeCallbacks.OFFSET_OPEN_URI);
            assertEquals(56L, NativeBridgeCallbacks.OFFSET_OPEN_FILE_DIALOG);
            assertEquals(64L, NativeBridgeCallbacks.OFFSET_REQUEST_FINISH);
            assertEquals(72L, NativeBridgeCallbacks.OFFSET_NOTIFY_A11Y_CHANGED);
            assertEquals(80L, NativeBridgeCallbacks.OFFSET_DISPLAY_SCALE);
            assertEquals(84L, NativeBridgeCallbacks.OFFSET_REFRESH_RATE_HZ);
            assertEquals(88L, NativeBridgeCallbacks.OFFSET_INITIAL_COLOR_SCHEME);
            assertEquals(92L, NativeBridgeCallbacks.OFFSET_INITIAL_HIGH_CONTRAST);
            assertEquals(96L, NativeBridgeCallbacks.OFFSET_INITIAL_REDUCED_MOTION);
            assertEquals(100L, NativeBridgeCallbacks.OFFSET_RESERVED0);

            assertEquals(80L, NativeBridgeCallbacks.ORUTO_ANDROID_MOTION_BATCH_LAYOUT.byteSize());
            assertEquals(0L, NativeBridgeCallbacks.OFFSET_MOTION_ACTION_MASKED);
            assertEquals(32L, NativeBridgeCallbacks.OFFSET_MOTION_EVENT_TIME_NANOS);
            assertEquals(40L, NativeBridgeCallbacks.OFFSET_MOTION_POINTER_IDS);
            assertEquals(48L, NativeBridgeCallbacks.OFFSET_MOTION_TOOL_TYPES);
            assertEquals(56L, NativeBridgeCallbacks.OFFSET_MOTION_XS);
            assertEquals(64L, NativeBridgeCallbacks.OFFSET_MOTION_YS);
            assertEquals(72L, NativeBridgeCallbacks.OFFSET_MOTION_PRESSURES);
        } else {
            assertEquals(64L, NativeBridgeCallbacks.ORUTO_ANDROID_CALLBACKS_LAYOUT.byteSize());
        }

        String metaPath = "src/main/resources/META-INF/native-image/org.glavo.oruto/oruto-platform-android/reachability-metadata.json";
        assertEquals(AndroidNdk.metadata(), Files.readString(Path.of(metaPath)));
    }

    /// Exercises outgoing callback marshaling, request-id reply correlation, and safe completion on close.
    @Test
    void dispatchesCallbacksAndCorrelatesReplies() throws Exception {
        var calls = new CopyOnWriteArrayList<String>();
        var invoker = new NativeBridgeCallbacks.Invoker() {
            @Override public void showIme(long fn, long userData, int mode, int ml, int ac, int cap) {
                calls.add("showIme:" + fn + ":" + userData + ":" + mode + ":" + ml + ":" + ac + ":" + cap);
            }
            @Override public void hideIme(long fn, long userData) {
                calls.add("hideIme:" + fn + ":" + userData);
            }
            @Override public void updateImeSelection(long fn, long userData, int s, int e, int cs, int ce) {
                calls.add("sel:" + s + ":" + e + ":" + cs + ":" + ce);
            }
            @Override public void readClipboard(long fn, long userData, long reqId) {
                calls.add("readClip:" + reqId);
            }
            @Override public void writeClipboard(long fn, long userData, String utf8) {
                calls.add("writeClip:" + utf8);
            }
            @Override public void openUri(long fn, long userData, long reqId, String utf8) {
                calls.add("openUri:" + reqId + ":" + utf8);
            }
            @Override public void openFileDialog(long fn, long userData, long reqId, int mode, String title, @Nullable String name) {
                calls.add("dialog:" + reqId + ":" + mode + ":" + title + ":" + name);
            }
            @Override public void requestFinish(long fn, long userData) {
                calls.add("finish");
            }
            @Override public void notifyA11yChanged(long fn, long userData, long version, long[] ids, long focused) {
                calls.add("a11y:" + version + ":" + ids.length + ":" + focused);
            }
        };

        try (var arena = Arena.ofConfined()) {
            var seg = arena.allocate(NativeBridgeCallbacks.ORUTO_ANDROID_CALLBACKS_LAYOUT);
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_USER_DATA, ofAddress(0x10L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_SHOW_IME, ofAddress(0x11L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_HIDE_IME, ofAddress(0x12L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_UPDATE_IME_SELECTION, ofAddress(0x13L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_READ_CLIPBOARD, ofAddress(0x14L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_WRITE_CLIPBOARD, ofAddress(0x15L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_OPEN_URI, ofAddress(0x16L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_OPEN_FILE_DIALOG, ofAddress(0x17L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_REQUEST_FINISH, ofAddress(0x18L));
            seg.set(ADDRESS, NativeBridgeCallbacks.OFFSET_NOTIFY_A11Y_CHANGED, ofAddress(0x19L));
            seg.set(JAVA_FLOAT, NativeBridgeCallbacks.OFFSET_DISPLAY_SCALE, 2.75f);
            seg.set(JAVA_INT, NativeBridgeCallbacks.OFFSET_REFRESH_RATE_HZ, 120);
            seg.set(JAVA_INT, NativeBridgeCallbacks.OFFSET_INITIAL_COLOR_SCHEME, 1);
            seg.set(JAVA_INT, NativeBridgeCallbacks.OFFSET_INITIAL_HIGH_CONTRAST, 1);
            seg.set(JAVA_INT, NativeBridgeCallbacks.OFFSET_INITIAL_REDUCED_MOTION, 1);

            java.util.concurrent.CompletableFuture<@Nullable String> pendingClip;
            try (var bridge = NativeBridgeCallbacks.fromSegment(seg, invoker)) {
                assertEquals(2.75f, bridge.currentDisplayScale(), 0.001f);
                assertEquals(120, bridge.currentRefreshRateHz());
                assertEquals(ColorScheme.DARK, bridge.currentAppearance().colorScheme());
                assertTrue(bridge.currentAppearance().highContrast());
                assertTrue(bridge.currentAppearance().reducedMotion());

                bridge.showSoftKeyboard(ImeInputOptions.of(ImeInputMode.EMAIL));
                bridge.hideSoftKeyboard();
                bridge.updateImeSelection(1, 3, -1, -1);
                bridge.writeClipboardText("hello");
                bridge.updateAccessibilityTree(new AccessibilityUpdate(7L, List.of(10L, 20L), 10L));
                bridge.requestFinish();

                var clipFuture = bridge.readClipboardText();
                var uriFuture = bridge.openUri(URI.create("https://example.com"));
                var dlgFuture = bridge.openFileDialog(FileDialogRequest.save("Save", "doc.txt"));
                pendingClip = bridge.readClipboardText();

                bridge.completeClipboardRead(1L, "copied");
                bridge.completeOpenUri(2L, true);
                bridge.completeFileDialog(3L, List.of(Path.of("/cache/doc.txt")));

                assertEquals("copied", clipFuture.get(1, TimeUnit.SECONDS));
                assertTrue(uriFuture.get(1, TimeUnit.SECONDS));
                assertEquals(List.of(Path.of("/cache/doc.txt")), dlgFuture.get(1, TimeUnit.SECONDS));
            }
            // Closing must complete any remaining pending future cleanly with its fallback value.
            assertNull(pendingClip.get(1, TimeUnit.SECONDS));
        }
        assertTrue(calls.contains("writeClip:hello"));
        assertTrue(calls.contains("a11y:7:2:10"));
        assertTrue(calls.contains("finish"));
    }

    /// Simulates Android Activity destroy and recreate within the same process, verifying zero thread or ref leaks.
    @Test
    void supportsRepeatedStartAndDestroyCycles() throws Exception {
        var ops = new FakeAndroidNativeOps();
        var win1 = ops.registerWindow(0xC001L, 1080, 2400, 1080);
        var win2 = ops.registerWindow(0xC002L, 1080, 2400, 1080);
        var launches = new AtomicInteger();

        for (int i = 0; i < 2; i++) {
            long ptr = i == 0 ? 0xC001L : 0xC002L;
            var launched = new CountDownLatch(1);
            var bridge = new MockAndroidHostBridge();
            long handle = AndroidHostTesting.withOverrides(ops, null, () ->
                    AndroidNativeSessionManager.start(bridge, new String[]{"--demo"}, (host, args) -> {
                        launches.incrementAndGet();
                        host.createWindow(new WindowDescriptor("Cycle", new Size(360, 800), true, true));
                        launched.countDown();
                        host.eventLoop().runLoop();
                    }));
            assertTrue(launched.await(3_000L, TimeUnit.MILLISECONDS));
            assertEquals(1, AndroidNativeSessionManager.activeSessionCount());

            AndroidNativeSessionManager.surfaceCreated(handle, ptr, 1080, 2400, 3.0f, 0f, 24f, 0f, 16f);
            assertEquals(1, ops.window(ptr).refCount.get());
            AndroidNativeSessionManager.surfaceDestroyed(handle);
            assertEquals(0, ops.window(ptr).refCount.get());
            AndroidNativeSessionManager.destroy(handle);
            assertEquals(0, AndroidNativeSessionManager.activeSessionCount());
            assertFalse(AndroidPlatformHost.hasAttachedBridge());
        }
        assertEquals(2, launches.get());
        assertEquals(0, win1.refCount.get());
        assertEquals(0, win2.refCount.get());
    }
}
