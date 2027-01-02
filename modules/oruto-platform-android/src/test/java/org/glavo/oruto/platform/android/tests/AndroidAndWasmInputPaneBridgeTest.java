package org.glavo.oruto.platform.android.tests;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.android.AndroidActivityState;
import org.glavo.oruto.platform.android.AndroidPlatformHost;
import org.glavo.oruto.platform.android.internal.AndroidHostTesting;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.InputPaneCapability;
import org.glavo.oruto.spi.surface.InputPaneGeometry;
import org.glavo.oruto.spi.surface.InputPaneState;
import org.glavo.oruto.spi.surface.SystemBarTheme;
import org.glavo.oruto.spi.surface.SystemBarsCapability;
import org.glavo.oruto.spi.surface.SystemBarsConfig;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests Android {@link InputPaneCapability}, {@link SystemBarsCapability}, {@code onIntentURI},
/// and Activity foreground/background {@link AppActivationEvent} forwarding.
@NotNullByDefault
final class AndroidAndWasmInputPaneBridgeTest {
    /// Verifies cold-start Intent URI buffering, Activity lifecycle activation events, InputPane geometry,
    /// and SystemBars configuration forwarding on AndroidPlatformHost.
    @Test
    void forwardsActivationInputPaneAndSystemBarsThroughBridge() {
        var appliedBars = new AtomicReference<SystemBarsConfig>(SystemBarsConfig.DEFAULT);
        var delegate = new MockAndroidHostBridge();
        var bridge = new org.glavo.oruto.platform.android.AndroidHostBridge() {
            @Override public void showSoftKeyboard(org.glavo.oruto.spi.ime.IMEInputOptions options) { delegate.showSoftKeyboard(options); }
            @Override public void hideSoftKeyboard() { delegate.hideSoftKeyboard(); }
            @Override public void updateIMESelection(int start, int end, int compStart, int compEnd) { delegate.updateIMESelection(start, end, compStart, compEnd); }
            @Override public java.util.concurrent.CompletableFuture<@Nullable String> readClipboardText() { return delegate.readClipboardText(); }
            @Override public void writeClipboardText(String text) { delegate.writeClipboardText(text); }
            @Override public java.util.concurrent.CompletableFuture<Boolean> openURI(URI uri) { return delegate.openURI(uri); }
            @Override public java.util.concurrent.CompletableFuture<@org.jetbrains.annotations.Unmodifiable List<java.nio.file.Path>> openFileDialog(org.glavo.oruto.spi.dialog.FileDialogRequest request) { return delegate.openFileDialog(request); }
            @Override public void updateAccessibilityTree(org.glavo.oruto.platform.android.AccessibilityUpdate update) { delegate.updateAccessibilityTree(update); }
            @Override public void requestFinish() { delegate.requestFinish(); }
            @Override public float currentDisplayScale() { return delegate.currentDisplayScale(); }
            @Override public int currentRefreshRateHz() { return delegate.currentRefreshRateHz(); }
            @Override public org.glavo.oruto.spi.host.SystemAppearance currentAppearance() { return delegate.currentAppearance(); }
            @Override public void applySystemBars(SystemBarsConfig config) { appliedBars.set(config); }
            @Override public SystemBarsConfig currentSystemBars() { return appliedBars.get(); }
        };
        var fakeOps = new FakeAndroidNativeOps();
        AndroidHostTesting.withOverrides(fakeOps, null, () -> {
            try (var host = new AndroidPlatformHost(bridge)) {
                var surface = host.createWindow(new WindowDescriptor("Android", new Size(400, 800), false, false));

                // Cold-start deep link queued before listener registration.
                URI link = URI.create("oruto://android/item/42");
                host.onIntentURI(link);

                var events = new ArrayList<AppActivationEvent>();
                var activation = assertInstanceOf(AppActivationCapability.class,
                        host.queryCapability(AppActivationCapability.class));
                activation.setListener(events::add);
                assertEquals(List.of(new AppActivationEvent.OpenURI(link)), events);

                // Deduplicated foreground/background transitions from AndroidActivityState.
                host.onActivityLifecycle(AndroidActivityState.RESUMED);
                host.onActivityLifecycle(AndroidActivityState.RESUMED);
                host.onActivityLifecycle(AndroidActivityState.PAUSED);
                host.onActivityLifecycle(AndroidActivityState.STOPPED);
                assertEquals(3, events.size());
                assertInstanceOf(AppActivationEvent.Foreground.class, events.get(1));
                assertInstanceOf(AppActivationEvent.Background.class, events.get(2));

                // InputPane capability reachable from both host and surface.
                var inputPane = assertInstanceOf(InputPaneCapability.class,
                        surface.queryCapability(InputPaneCapability.class));
                var observed = new ArrayList<InputPaneGeometry>();
                inputPane.setListener(observed::add);
                var openGeom = new InputPaneGeometry(InputPaneState.OPEN, new Rect(0, 500, 400, 300), true);
                host.onInputPaneChanged(openGeom);
                assertEquals(openGeom, inputPane.geometry());
                assertEquals(List.of(openGeom), observed);
                assertTrue(inputPane.requestHide());

                // SystemBars capability forwards config to AndroidHostBridge.
                var bars = assertInstanceOf(SystemBarsCapability.class,
                        surface.queryCapability(SystemBarsCapability.class));
                var custom = new SystemBarsConfig(
                        true, true, false,
                        SystemBarTheme.LIGHT_CONTENT, SystemBarTheme.DARK_CONTENT,
                        Color.argb8(0x40000000), null);
                bars.apply(custom);
                assertEquals(custom, bars.current());
                assertEquals(custom, appliedBars.get());
            }
            return null;
        });
    }
}
