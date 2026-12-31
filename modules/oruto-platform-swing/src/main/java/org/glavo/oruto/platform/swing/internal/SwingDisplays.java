package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Swing logical desktops with physical monitor extents.
@NotNullByDefault
public final class SwingDisplays implements DisplayTopologyCapability {
    /// Last known monitor snapshot.
    private @Unmodifiable List<DisplayInfo> snapshot = discover();
    /// Observer refreshed when a panel changes graphics configuration.
    private @Nullable Runnable listener;

    /// Captures the initial monitor topology.
    public SwingDisplays() {}

    /// Uses a deterministic offscreen monitor on headless hosts.
    private static @Unmodifiable List<DisplayInfo> discover() {
        if (!GraphicsEnvironment.isHeadless()) {
            var environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
            var result = new ArrayList<DisplayInfo>();
            for (var device : environment.getScreenDevices()) {
                var config = device.getDefaultConfiguration();
                var bounds = config.getBounds();
                var insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
                var area = new Rect(bounds.x, bounds.y, bounds.width, bounds.height);
                var work = new Rect(bounds.x + insets.left, bounds.y + insets.top,
                        Math.max(1, bounds.width - insets.left - insets.right),
                        Math.max(1, bounds.height - insets.top - insets.bottom));
                float scale = (float) config.getDefaultTransform().getScaleX();
                var mode = device.getDisplayMode();
                int rate = mode.getRefreshRate();
                float hz = rate > 0 ? (float) rate : 60f;
                var capabilities = new DisplayCapabilities(hz, DisplaySubpixelOrder.UNKNOWN,
                        DisplayColorSpace.SRGB, 1f, DisplayMedium.STANDARD,
                        org.glavo.oruto.base.color.Color.REFERENCE_SDR_WHITE_NITS);
                result.add(new DisplayInfo(result.size() + 1, device.getIDstring(),
                        device == environment.getDefaultScreenDevice(), area, work,
                        new IntRect(bounds.x, bounds.y, mode.getWidth(), mode.getHeight()), scale, capabilities));
            }
            if (!result.isEmpty()) return List.copyOf(result);
        }
        var screen = new Rect(0, 0, 1920, 1080);
        return List.of(new DisplayInfo(1, "Offscreen", true, screen, screen, new IntRect(0, 0, 1920, 1080), 1,
                DisplayCapabilities.DEFAULT));
    }

    /// Rechecks the monitor list without a polling timer.
    public void refresh() {
        var next = discover();
        if (snapshot.equals(next)) return;
        snapshot = next;
        if (listener != null) listener.run();
    }

    /// Returns connected monitors in device order.
    @Override public @Unmodifiable List<DisplayInfo> displays() { return snapshot; }

    /// Replaces the monitor observer.
    @Override public void setListener(@Nullable Runnable listener) { this.listener = listener; }
}
