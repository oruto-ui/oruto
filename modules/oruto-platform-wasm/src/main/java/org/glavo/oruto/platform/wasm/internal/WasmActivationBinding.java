package org.glavo.oruto.platform.wasm.internal;

import java.net.URI;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.AppActivationQueue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java activation adapter forwarding initial `window.location` URI, `hashchange`, `popstate`,
/// and `visibilitychange` events into {@link AppActivationCapability}.
@NotNullByDefault
public final class WasmActivationBinding implements AppActivationCapability, AutoCloseable {
    /// Browser source of location URIs and page visibility transitions.
    @NotNullByDefault
    public interface Driver {
        /// Returns the current `window.location.href` string, or {@code null} when unavailable.
        @Nullable String currentLocation();

        /// Returns whether the document is currently visible (`!document.hidden`).
        boolean isVisible();

        /// Subscribes to `hashchange` / `popstate` URL changes and `visibilitychange` transitions.
        Runnable subscribe(Consumer<String> onURI, Consumer<Boolean> onVisibility);
    }

    /// Cold-start buffered activation queue.
    private final AppActivationQueue queue = new AppActivationQueue();
    /// Owning-thread verifier.
    private final Runnable checkThread;
    /// Last emitted visibility state for deduplication.
    private boolean lastVisible;
    /// Last emitted URI text for deduplication.
    private @Nullable String lastURI;
    /// Detaches DOM event listeners on close.
    private Runnable unsubscribe;
    /// Prevents updates after teardown.
    private boolean closed;

    /// Creates a binding attached to the live browser window and document.
    public static WasmActivationBinding browser(Runnable checkThread) {
        return new WasmActivationBinding(new WasmActivationBrowserDriver(), checkThread);
    }

    /// Creates a binding without extra thread checks for JVM unit tests.
    public WasmActivationBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Emits initial location and visibility state and subscribes to live changes.
    public WasmActivationBinding(Driver driver, Runnable checkThread) {
        Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
        this.lastVisible = driver.isVisible();
        queue.emit(lastVisible ? new AppActivationEvent.Foreground() : new AppActivationEvent.Background());
        @Nullable String initial = driver.currentLocation();
        if (initial != null && !initial.isBlank()) {
            emitURI(initial);
        }
        this.unsubscribe = () -> {};
        this.unsubscribe = Objects.requireNonNullElse(
                driver.subscribe(this::onLocationChanged, this::onVisibilityChanged), () -> {});
    }

    /// Parses and emits a deduplicated {@link AppActivationEvent.OpenURI} event.
    private void emitURI(String href) {
        if (href.equals(lastURI)) return;
        URI uri;
        try {
            uri = URI.create(href);
        } catch (IllegalArgumentException ignored) {
            return;
        }
        lastURI = href;
        queue.emit(new AppActivationEvent.OpenURI(uri));
    }

    /// Handles `hashchange` and `popstate` callbacks.
    private void onLocationChanged(@Nullable String href) {
        checkThread.run();
        if (closed || href == null || href.isBlank()) return;
        emitURI(href);
    }

    /// Handles `visibilitychange` callbacks.
    private void onVisibilityChanged(boolean visible) {
        checkThread.run();
        if (closed || visible == lastVisible) return;
        lastVisible = visible;
        queue.emit(visible ? new AppActivationEvent.Foreground() : new AppActivationEvent.Background());
    }

    /// Installs or clears the listener, immediately draining queued cold-start events.
    @Override
    public void setListener(@Nullable Consumer<AppActivationEvent> listener) {
        checkThread.run();
        queue.setListener(listener);
    }

    /// Unsubscribes from browser events and closes the activation queue.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        var cancel = unsubscribe;
        unsubscribe = () -> {};
        cancel.run();
        queue.close();
    }
}
