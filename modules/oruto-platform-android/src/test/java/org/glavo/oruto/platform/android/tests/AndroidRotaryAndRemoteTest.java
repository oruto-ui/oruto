package org.glavo.oruto.platform.android.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.platform.android.AccessibilityUpdate;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.platform.android.internal.AndroidControllers;
import org.glavo.oruto.platform.android.internal.AndroidInputNormalizer;
import org.glavo.oruto.platform.android.internal.AndroidKeyMapper;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

/// Verifies Android rotary encoder and TV/D-Pad remote control translation.
@NotNullByDefault
final class AndroidRotaryAndRemoteTest {
    /// Minimal no-op bridge for host controller unit tests.
    @NotNullByDefault
    private static final class NoopBridge implements AndroidHostBridge {
        @Override public void showSoftKeyboard(IMEInputOptions options) {}
        @Override public void hideSoftKeyboard() {}
        @Override public void updateIMESelection(int start, int end, int compStart, int compEnd) {}
        @Override public CompletableFuture<@Nullable String> readClipboardText() {
            return CompletableFuture.completedFuture(null);
        }
        @Override public void writeClipboardText(String text) {}
        @Override public CompletableFuture<Boolean> openURI(URI uri) {
            return CompletableFuture.completedFuture(false);
        }
        @Override public CompletableFuture<@Unmodifiable List<Path>> openFileDialog(FileDialogRequest request) {
            return CompletableFuture.completedFuture(List.of());
        }
        @Override public void updateAccessibilityTree(AccessibilityUpdate update) {}
        @Override public void requestFinish() {}
        @Override public float currentDisplayScale() { return 1f; }
        @Override public int currentRefreshRateHz() { return 60; }
        @Override public SystemAppearance currentAppearance() { return SystemAppearance.DEFAULT; }
    }

    @Test
    void detectsRotaryEncoderSourceAndEmitsRotaryDeltaWithVelocity() {
        assertTrue(AndroidInputNormalizer.isRotaryEncoder(AndroidControllers.SOURCE_ROTARY_ENCODER));
        assertFalse(AndroidInputNormalizer.isRotaryEncoder(0x00002002));

        var controllers = new AndroidControllers(new NoopBridge());
        var connected = new ArrayList<ControllerInfo>();
        var deltas = new ArrayList<Float>();
        var velocities = new ArrayList<Float>();
        controllers.setListener(new ControllerListener() {
            @Override public void onConnected(ControllerInfo info) { connected.add(info); }
            @Override public void onRotaryDelta(long controllerId, float deltaDetents,
                                                float velocityDetentsPerSec, long timestampNanos) {
                deltas.add(deltaDetents);
                velocities.add(velocityDetentsPerSec);
            }
        });

        controllers.onRotaryConnected(7L, "Watch Crown", 0x18D1, 0x0001);
        assertEquals(1, connected.size());
        assertEquals(ControllerKind.ROTARY, connected.getFirst().kind());

        controllers.onRotaryMotion(7L, 0.5f, 10_000_000L);
        controllers.onRotaryMotion(7L, 0.5f, 60_000_000L); // 50 ms later -> 10 detents/sec
        assertEquals(List.of(0.5f, 0.5f), deltas);
        assertEquals(0f, velocities.get(0), 1e-5f);
        assertEquals(10f, velocities.get(1), 1e-3f);
    }

    @Test
    void mapsAndroidTvRemoteKeysToSemanticNavigationActions() {
        var controllers = new AndroidControllers(new NoopBridge());
        var connected = new ArrayList<ControllerInfo>();
        var actions = new ArrayList<UINavigationAction>();
        controllers.setListener(new ControllerListener() {
            @Override public void onConnected(ControllerInfo info) { connected.add(info); }
            @Override public void onNavigationAction(long controllerId, UINavigationAction action,
                                                     boolean repeat, long timestampNanos) {
                actions.add(action);
            }
        });

        controllers.onRemoteConnected(9L, "TV Remote", 0x18D1, 0x0002);
        assertEquals(ControllerKind.REMOTE, connected.getFirst().kind());

        assertTrue(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_DOWN, 19, false, 1L)); // DPAD_UP
        assertTrue(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_DOWN, 20, false, 2L)); // DPAD_DOWN
        assertTrue(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_DOWN, 23, false, 3L)); // DPAD_CENTER
        assertTrue(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_DOWN, 4, false, 4L));  // BACK
        assertTrue(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_DOWN, 82, false, 5L)); // MENU
        assertTrue(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_DOWN, 166, false, 6L));// CHANNEL_UP
        assertTrue(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_DOWN, 167, false, 7L));// CHANNEL_DOWN
        assertFalse(controllers.onRemoteKeyEvent(9L, AndroidKeyMapper.ACTION_UP, 23, false, 8L));  // ignore UP

        assertEquals(List.of(
                UINavigationAction.UP,
                UINavigationAction.DOWN,
                UINavigationAction.CONFIRM,
                UINavigationAction.CANCEL,
                UINavigationAction.MENU,
                UINavigationAction.PAGE_PREV,
                UINavigationAction.PAGE_NEXT), actions);
    }

    @Test
    void mapsHIDUsageAndAltGraphFlag() {
        assertEquals(0x04, AndroidKeyMapper.mapHIDUsage(29)); // A
        assertEquals(0xE1, AndroidKeyMapper.mapHIDUsage(59)); // SHIFT_LEFT
        assertEquals(0xE5, AndroidKeyMapper.mapHIDUsage(60)); // SHIFT_RIGHT
        assertEquals(0xE0, AndroidKeyMapper.mapHIDUsage(113)); // CTRL_LEFT
        assertEquals(0xE4, AndroidKeyMapper.mapHIDUsage(114)); // CTRL_RIGHT
        assertEquals(0xE2, AndroidKeyMapper.mapHIDUsage(57)); // ALT_LEFT
        assertEquals(0xE6, AndroidKeyMapper.mapHIDUsage(58)); // ALT_RIGHT
        var event = AndroidKeyMapper.toHostKeyEvent(AndroidKeyMapper.ACTION_DOWN, 29, '@',
                AndroidKeyMapper.AMETA_ALT_RIGHT_ON | AndroidKeyMapper.AMETA_ALT_ON, 0, 1L);
        assertEquals(0x04, event.hidUsageCode());
        assertTrue(event.altGraph());
    }
}
