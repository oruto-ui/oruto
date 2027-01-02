package org.glavo.oruto.platform.wasm.internal;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.surface.InputPaneCapability;
import org.glavo.oruto.spi.surface.InputPaneGeometry;
import org.glavo.oruto.spi.surface.InputPaneState;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java state machine translating browser `window.visualViewport` snapshots into [InputPaneGeometry].
@NotNullByDefault
public final class WasmInputPaneBinding implements InputPaneCapability, AutoCloseable {
    /// Snapshot of layout viewport and `window.visualViewport` measurements in CSS pixels.
    @NotNullByDefault
    public record ViewportSnapshot(
            float innerWidth,
            float innerHeight,
            float visualWidth,
            float visualHeight,
            float offsetLeft,
            float offsetTop) {}

    /// Underlying source of `visualViewport` snapshots and live resize/scroll notifications.
    @NotNullByDefault
    public interface Driver {
        /// Reads the current browser viewport snapshot, or returns {@code null} when `visualViewport` is unavailable.
        @Nullable ViewportSnapshot read();

        /// Subscribes to `resize` and `scroll` events on `visualViewport`, returning a cancellation action.
        Runnable subscribe(Consumer<ViewportSnapshot> onChange);
    }

    /// Minimum occluded CSS-pixel height treated as an open virtual keyboard (ignores sub-pixel / scrollbar jitter).
    private static final float KEYBOARD_THRESHOLD_PX = 80f;

    /// Owning-thread verifier.
    private final Runnable checkThread;
    /// Latest computed input-pane geometry.
    private InputPaneGeometry geometry;
    /// Active geometry observer registered on the browser thread.
    private @Nullable Consumer<InputPaneGeometry> listener;
    /// Removes browser event listeners on close.
    private Runnable unsubscribe;
    /// Suppresses notifications after teardown.
    private boolean closed;

    /// Creates a binding attached to the live browser `window.visualViewport`.
    public static WasmInputPaneBinding browser(Runnable checkThread) {
        return new WasmInputPaneBinding(new WasmInputPaneBrowserDriver(), checkThread);
    }

    /// Creates a binding with no extra thread checks for JVM unit tests.
    public WasmInputPaneBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Reads the initial viewport snapshot and subscribes to live changes.
    public WasmInputPaneBinding(Driver driver, Runnable checkThread) {
        Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
        @Nullable ViewportSnapshot initial = driver.read();
        this.geometry = initial == null ? InputPaneGeometry.CLOSED : computeGeometry(initial);
        this.unsubscribe = () -> {};
        this.unsubscribe = Objects.requireNonNullElse(driver.subscribe(this::onSnapshot), () -> {});
    }

    /// Translates a layout + visual viewport snapshot into an {@link InputPaneGeometry}.
    public static InputPaneGeometry computeGeometry(ViewportSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        float innerW = Math.max(0f, snapshot.innerWidth());
        float innerH = Math.max(0f, snapshot.innerHeight());
        float visualBottom = Math.max(0f, snapshot.offsetTop() + snapshot.visualHeight());
        float occludedHeight = innerH - visualBottom;
        if (!Float.isFinite(occludedHeight) || occludedHeight < KEYBOARD_THRESHOLD_PX || !(innerW > 0f)) {
            return InputPaneGeometry.CLOSED;
        }
        float clampedHeight = Math.min(occludedHeight, innerH);
        float top = Math.max(0f, innerH - clampedHeight);
        return new InputPaneGeometry(
                InputPaneState.OPEN,
                new Rect(0f, top, innerW, clampedHeight),
                false);
    }

    /// Updates cached geometry and notifies the registered listener on changes.
    private void onSnapshot(@Nullable ViewportSnapshot snapshot) {
        checkThread.run();
        if (closed || snapshot == null) return;
        InputPaneGeometry next = computeGeometry(snapshot);
        if (next.equals(geometry)) return;
        geometry = next;
        if (listener != null) listener.accept(next);
    }

    /// Returns the latest computed input-pane geometry.
    @Override
    public InputPaneGeometry geometry() {
        return geometry;
    }

    /// Installs or clears the input-pane geometry observer.
    @Override
    public void setListener(@Nullable Consumer<InputPaneGeometry> listener) {
        checkThread.run();
        this.listener = listener;
    }

    /// Unsubscribes from browser viewport events and clears listeners.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        listener = null;
        var cancel = unsubscribe;
        unsubscribe = () -> {};
        cancel.run();
    }
}
