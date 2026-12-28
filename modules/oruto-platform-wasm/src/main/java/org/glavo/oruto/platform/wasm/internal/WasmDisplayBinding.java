package org.glavo.oruto.platform.wasm.internal;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java state machine implementing [DisplayTopologyCapability] over browser `matchMedia` probes.
@NotNullByDefault
public final class WasmDisplayBinding implements DisplayTopologyCapability, AutoCloseable {
    /// Probed browser gamut and dynamic-range snapshot.
    @NotNullByDefault
    public record ColorSnapshot(DisplayColorSpace colorSpace, float hdrHeadroom) {
        /// Standard SDR sRGB fallback.
        public static final ColorSnapshot SDR = new ColorSnapshot(DisplayColorSpace.SRGB, 1.0f);

        /// Validates non-null gamut and finite headroom `>= 1.0`.
        public ColorSnapshot {
            Objects.requireNonNull(colorSpace, "colorSpace");
            if (!Float.isFinite(hdrHeadroom) || hdrHeadroom < 1.0f) {
                throw new IllegalArgumentException("Invalid HDR headroom: " + hdrHeadroom);
            }
        }
    }

    /// Underlying source of display color snapshots and live change notifications.
    @NotNullByDefault
    public interface Driver {
        /// Reads the current browser color capability, or returns `null` when unavailable.
        @Nullable ColorSnapshot readColor();

        /// Subscribes to subsequent changes and returns a cancellation callback.
        Runnable subscribe(Consumer<ColorSnapshot> onChange);
    }

    /// Owning-thread verifier.
    private final Runnable checkThread;
    /// Latest color capability snapshot.
    private ColorSnapshot color;
    /// Current logical canvas size.
    private Size logicalSize = new Size(1024f, 768f);
    /// Current device pixel ratio.
    private float scaleFactor = 1f;
    /// Frozen display topology snapshot.
    private @Unmodifiable List<DisplayInfo> displays;
    /// Unsubscribes media query listeners on close.
    private Runnable unsubscribe;
    /// Optional change listener.
    private @Nullable Runnable listener;
    /// Prevents updates after teardown.
    private boolean closed;

    /// Creates a binding backed by browser `matchMedia` queries.
    public static WasmDisplayBinding browser(Runnable checkThread) {
        return new WasmDisplayBinding(new WasmDisplayBrowserDriver(), checkThread);
    }

    /// Creates a binding without extra thread checks for JVM unit tests.
    public WasmDisplayBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Reads the initial color capabilities and subscribes to live changes.
    public WasmDisplayBinding(Driver driver, Runnable checkThread) {
        Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
        this.color = Objects.requireNonNullElse(driver.readColor(), ColorSnapshot.SDR);
        this.displays = List.of(snapshot());
        this.unsubscribe = () -> {};
        this.unsubscribe = Objects.requireNonNullElse(driver.subscribe(this::onColorChanged), () -> {});
    }

    /// Converts media-query strings and optional headroom into a validated [ColorSnapshot].
    public static ColorSnapshot interpret(String colorGamut, String dynamicRange, float rawHeadroom) {
        boolean hdr = "high".equalsIgnoreCase(dynamicRange);
        float headroom = hdr
                ? (Float.isFinite(rawHeadroom) && rawHeadroom >= 1f ? rawHeadroom : 2.0f)
                : 1.0f;
        DisplayColorSpace space = hdr
                ? DisplayColorSpace.EXTENDED_LINEAR_SRGB
                : switch (colorGamut.toLowerCase(Locale.ROOT)) {
                    case "rec2020" -> DisplayColorSpace.REC_2020;
                    case "p3", "display-p3" -> DisplayColorSpace.DISPLAY_P3;
                    default -> DisplayColorSpace.SRGB;
                };
        return new ColorSnapshot(space, headroom);
    }

    /// Updates the reported logical viewport size and scale factor.
    public void updateMetrics(Size nextSize, float nextScale) {
        checkThread.run();
        if (closed) return;
        float validScale = nextScale > 0f && Float.isFinite(nextScale) ? nextScale : 1f;
        if (logicalSize.equals(nextSize) && Float.compare(scaleFactor, validScale) == 0) return;
        logicalSize = nextSize;
        scaleFactor = validScale;
        publish();
    }

    /// Applies deduplicated color updates from the driver.
    private void onColorChanged(@Nullable ColorSnapshot next) {
        checkThread.run();
        if (closed || next == null || next.equals(color)) return;
        color = next;
        publish();
    }

    /// Rebuilds the snapshot list and notifies the registered observer.
    private void publish() {
        displays = List.of(snapshot());
        @Nullable var cb = listener;
        if (cb != null) cb.run();
    }

    /// Builds the single browser display descriptor.
    private DisplayInfo snapshot() {
        float w = Math.max(0f, logicalSize.width());
        float h = Math.max(0f, logicalSize.height());
        var bounds = new Rect(0f, 0f, w, h);
        var phys = new IntRect(0, 0, Math.max(1, Math.round(w * scaleFactor)), Math.max(1, Math.round(h * scaleFactor)));
        var caps = new DisplayCapabilities(60f, DisplaySubpixelOrder.UNKNOWN, color.colorSpace(),
                color.hdrHeadroom(), DisplayMedium.STANDARD, Color.REFERENCE_SDR_WHITE_NITS);
        return new DisplayInfo(1L, "Browser Display", true, bounds, bounds, phys, scaleFactor, caps);
    }

    /// Returns the single active browser display descriptor.
    @Override public @Unmodifiable List<DisplayInfo> displays() {
        checkThread.run();
        return displays;
    }

    /// Registers or clears the change listener unless already closed.
    @Override public void setListener(@Nullable Runnable onTopologyChanged) {
        checkThread.run();
        if (!closed) this.listener = onTopologyChanged;
    }

    /// Detaches from the driver idempotently.
    @Override public void close() {
        checkThread.run();
        if (closed) return;
        closed = true;
        listener = null;
        var detach = unsubscribe;
        unsubscribe = () -> {};
        detach.run();
    }
}
