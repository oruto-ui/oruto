package org.glavo.oruto.platform.wasm.tests;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import org.glavo.oruto.platform.wasm.WasmPlatformHost;
import org.glavo.oruto.platform.wasm.WasmPWACapability;
import org.glavo.oruto.platform.wasm.internal.WasmAppearanceBinding;
import org.glavo.oruto.platform.wasm.internal.WasmDesktopLaunchBinding;
import org.glavo.oruto.platform.wasm.internal.WasmDisplayBinding;
import org.glavo.oruto.platform.wasm.internal.WasmFileTransferBinding;
import org.glavo.oruto.platform.wasm.internal.WasmPWABinding;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Pure-Java JVM tests verifying Wasm SPI parity bindings and host capability wiring.
@NotNullByDefault
final class WasmCapabilitiesParityTest {
    /// Appearance binding defaults on null, deduplicates snapshots, and detaches cleanly on close.
    @Test void appearanceBindingLifecycle() {
        var holder = new ArrayList<Consumer<SystemAppearance>>();
        int[] unsubscribed = {0};
        WasmAppearanceBinding.Driver driver = new WasmAppearanceBinding.Driver() {
            @Override public @Nullable SystemAppearance readAppearance() { return null; }

            @Override public Runnable subscribe(Consumer<SystemAppearance> onChange) {
                holder.add(onChange);
                return () -> unsubscribed[0]++;
            }
        };
        var seen = new ArrayList<SystemAppearance>();
        var binding = new WasmAppearanceBinding(driver);
        assertEquals(SystemAppearance.DEFAULT, binding.currentAppearance());
        binding.setListener(seen::add);
        holder.getFirst().accept(SystemAppearance.DEFAULT);
        var dark = new SystemAppearance(ColorScheme.DARK, true, true, null, 1.0f, true, false);
        holder.getFirst().accept(dark);
        holder.getFirst().accept(dark);
        var light = new SystemAppearance(ColorScheme.LIGHT, false, true, null, 1.0f, true, false);
        holder.getFirst().accept(light);
        assertEquals(List.of(dark, light), seen);
        assertEquals(light, binding.currentAppearance());

        binding.close();
        binding.close();
        assertEquals(1, unsubscribed[0]);
        holder.getFirst().accept(SystemAppearance.DEFAULT);
        assertEquals(List.of(dark, light), seen);
    }

    /// Desktop launch validates URIs and paths before invoking the browser driver.
    @Test void desktopLaunchValidation() {
        var opened = new ArrayList<String>();
        var launch = new WasmDesktopLaunchBinding(uri -> {
            opened.add(uri);
            return true;
        });

        assertTrue(launch.openURI(URI.create("https://example.org/docs")).join());
        assertTrue(launch.openURI(URI.create("mailto:team@example.org")).join());
        assertEquals(List.of("https://example.org/docs", "mailto:team@example.org"), opened);

        assertThrows(IllegalArgumentException.class, () -> launch.openURI(URI.create("javascript:alert(1)")));
        assertThrows(IllegalArgumentException.class, () -> launch.openURI(URI.create("file:///etc/passwd")));
        assertThrows(IllegalArgumentException.class, () -> launch.openURI(URI.create("/relative")));
        assertThrows(IllegalArgumentException.class, () -> launch.openURI(URI.create("https:///no-host")));
        assertEquals(2, opened.size());

        assertFalse(launch.openPath(Path.of("README.md")).join());
        assertFalse(launch.revealInFileManager(Path.of("README.md")).join());
        assertThrows(IllegalArgumentException.class, () -> launch.openPath(Path.of("bad\0path")));
    }

    /// `acceptAttribute` combines deduplicated MIME types and dotted extensions, and transfers honor limits and close.
    @Test void fileTransferAcceptAttributeAndLifecycle() {
        var request = FileOpenRequest.of("Open",
                new FileFilter("Text", List.of("txt", "json")),
                new FileFilter("More", List.of("TXT", "md")))
                .withMimeTypes("image/png", "image/png", "application/json")
                .withMaxBytes(8);
        assertEquals("image/png,application/json,.txt,.json,.md", WasmFileTransferBinding.acceptAttribute(request));

        var savedName = new ArrayList<String>();
        var savedBytes = new ArrayList<byte[]>();
        var pendingLoad = new ArrayList<Consumer<FileTransferPayload>>();
        var pendingCancel = new ArrayList<Runnable>();
        var pendingFail = new ArrayList<Consumer<Throwable>>();
        WasmFileTransferBinding.Driver driver = new WasmFileTransferBinding.Driver() {
            @Override public void openFile(String accept, int maxBytes, Consumer<FileTransferPayload> onLoaded,
                                           Runnable onCancelled, Consumer<Throwable> onFailed) {
                assertEquals("image/png,application/json,.txt,.json,.md", accept);
                assertEquals(8, maxBytes);
                pendingLoad.add(onLoaded);
                pendingCancel.add(onCancelled);
                pendingFail.add(onFailed);
            }

            @Override public void saveFile(String fileName, String mimeType, byte[] data) {
                savedName.add(fileName);
                savedBytes.add(data);
            }
        };

        var binding = new WasmFileTransferBinding(driver);
        var okFuture = binding.openFile(null, request);
        var expected = new FileTransferPayload("a.txt", "text/plain", new byte[]{1, 2, 3});
        pendingLoad.getLast().accept(expected);
        assertEquals(expected, okFuture.join());

        var cancelFuture = binding.openFile(null, request);
        pendingCancel.getLast().run();
        assertNull(cancelFuture.join());

        var oversizeFuture = binding.openFile(null, request);
        pendingLoad.getLast().accept(new FileTransferPayload("big.bin", "application/octet-stream", new byte[9]));
        var oversizeErr = assertThrows(ExecutionException.class, oversizeFuture::get);
        assertInstanceOf(IllegalArgumentException.class, oversizeErr.getCause());

        var errorFuture = binding.openFile(null, request);
        pendingFail.getLast().accept(new IllegalStateException("Denied"));
        var failErr = assertThrows(ExecutionException.class, errorFuture::get);
        assertEquals("Denied", failErr.getCause().getMessage());

        byte[] out = {7, 8, 9};
        String chosen = Objects.requireNonNull(binding.saveFile(null,
                FileSaveRequest.of("Save", "out.bin", "application/octet-stream"), out).join());
        out[0] = 99;
        assertEquals("out.bin", chosen);
        assertEquals(List.of("out.bin"), savedName);
        assertArrayEquals(new byte[]{7, 8, 9}, savedBytes.getFirst());

        var dangling = binding.openFile(null, request);
        binding.close();
        assertNull(dangling.join());
        assertThrows(ExecutionException.class, () -> binding.openFile(null, request).get());
        assertThrows(ExecutionException.class, () -> binding.saveFile(null,
                FileSaveRequest.of("Save", "out.bin", "application/octet-stream"), out).get());
    }

    /// `WasmPlatformHost` exposes all bound capabilities and clears/closes managed bindings on teardown.
    @Test void hostQueriesAndClosesAllBoundCapabilities() {
        int[] unsubscribed = {0};
        var pwa = new WasmPWABinding(new WasmPWABinding.Driver() {
            @Override public @Nullable org.glavo.oruto.platform.wasm.WasmPWAState readState() { return null; }
            @Override public Runnable subscribe(Consumer<org.glavo.oruto.platform.wasm.WasmPWAState> onChange) {
                return () -> unsubscribed[0]++;
            }
            @Override public void promptInstall(Consumer<Boolean> outcome) { outcome.accept(false); }
            @Override public void applyUpdate() {}
        });
        var appearance = new WasmAppearanceBinding(new WasmAppearanceBinding.Driver() {
            @Override public @Nullable SystemAppearance readAppearance() { return null; }
            @Override public Runnable subscribe(Consumer<SystemAppearance> onChange) {
                return () -> unsubscribed[0]++;
            }
        });
        var launch = new WasmDesktopLaunchBinding(_ -> true);
        var transfer = new WasmFileTransferBinding(new WasmFileTransferBinding.Driver() {
            @Override public void openFile(String accept, int maxBytes, Consumer<FileTransferPayload> onLoaded,
                                           Runnable onCancelled, Consumer<Throwable> onFailed) {
                onCancelled.run();
            }
            @Override public void saveFile(String fileName, String mimeType, byte[] data) {}
        });

        var host = new WasmPlatformHost(System::nanoTime, _ -> {}, (_, _, _, _, _, _, _) -> {});
        assertNull(host.queryCapability(ClipboardCapability.class));
        assertNull(host.queryCapability(WasmPWACapability.class));
        assertNull(host.queryCapability(SystemAppearanceCapability.class));
        assertNull(host.queryCapability(DesktopLaunchCapability.class));
        assertNull(host.queryCapability(FileTransferCapability.class));
        assertNull(host.queryCapability(DisplayTopologyCapability.class));

        var displayUpdates = new ArrayList<Consumer<WasmDisplayBinding.ColorSnapshot>>();
        var displays = new WasmDisplayBinding(new WasmDisplayBinding.Driver() {
            @Override public @Nullable WasmDisplayBinding.ColorSnapshot readColor() { return null; }
            @Override public Runnable subscribe(Consumer<WasmDisplayBinding.ColorSnapshot> onChange) {
                displayUpdates.add(onChange);
                return () -> unsubscribed[0]++;
            }
        });

        host.bindPWA(pwa);
        host.bindAppearance(appearance);
        host.bindDisplays(displays);
        host.bindDesktopLaunch(launch);
        host.bindFileTransfer(transfer);

        assertSame(pwa, host.queryCapability(WasmPWACapability.class));
        assertSame(appearance, host.queryCapability(SystemAppearanceCapability.class));
        assertSame(displays, host.queryCapability(DisplayTopologyCapability.class));
        assertSame(launch, host.queryCapability(DesktopLaunchCapability.class));
        assertSame(transfer, host.queryCapability(FileTransferCapability.class));

        int[] notified = {0};
        displays.setListener(() -> notified[0]++);
        displayUpdates.getFirst().accept(WasmDisplayBinding.interpret("rec2020", "high", 3.5f));
        assertEquals(1, notified[0]);
        var caps = displays.displays().getFirst().capabilities();
        assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, caps.colorSpace());
        assertEquals(3.5f, caps.hdrHeadroom());

        host.close();
        assertEquals(3, unsubscribed[0]);
        assertNull(host.queryCapability(WasmPWACapability.class));
        assertNull(host.queryCapability(SystemAppearanceCapability.class));
        assertNull(host.queryCapability(DisplayTopologyCapability.class));
        assertNull(host.queryCapability(DesktopLaunchCapability.class));
        assertNull(host.queryCapability(FileTransferCapability.class));
    }
}
