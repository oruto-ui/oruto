package org.glavo.oruto.platform.wasm.internal;

import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java [DesktopLaunchCapability] validating URIs and local paths before delegating to a [Driver].
@NotNullByDefault
public final class WasmDesktopLaunchBinding implements DesktopLaunchCapability {
    /// Browser handler opening validated external URIs.
    @NotNullByDefault
    public interface Driver {
        /// Attempts to open the validated external URI and returns whether the browser accepted it.
        boolean openExternalUri(String uri);
    }

    /// Underlying URI launcher.
    private final Driver driver;
    /// Enforces owning-thread access.
    private final Runnable checkThread;

    /// Creates a binding backed by browser navigation APIs.
    public static WasmDesktopLaunchBinding browser(Runnable checkThread) {
        return new WasmDesktopLaunchBinding(new WasmDesktopLaunchBrowserDriver(), checkThread);
    }

    /// Creates a binding without additional thread verification for unit tests.
    public WasmDesktopLaunchBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Creates a binding with explicit thread verification.
    public WasmDesktopLaunchBinding(Driver driver, Runnable checkThread) {
        this.driver = Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
    }

    /// Validates `uri` before delegating to the browser driver.
    @Override public CompletableFuture<Boolean> openUri(URI uri) {
        checkThread.run();
        var validated = DesktopLaunchCapability.validateExternalUri(uri);
        return CompletableFuture.completedFuture(driver.openExternalUri(validated.toASCIIString()));
    }

    /// Validates `path` and returns `false` because browsers cannot open arbitrary local paths.
    @Override public CompletableFuture<Boolean> openPath(Path path) {
        checkThread.run();
        DesktopLaunchCapability.validateLocalPath(path);
        return CompletableFuture.completedFuture(Boolean.FALSE);
    }

    /// Validates `path` and returns `false` because browsers cannot reveal local files.
    @Override public CompletableFuture<Boolean> revealInFileManager(Path path) {
        checkThread.run();
        DesktopLaunchCapability.validateLocalPath(path);
        return CompletableFuture.completedFuture(Boolean.FALSE);
    }
}
