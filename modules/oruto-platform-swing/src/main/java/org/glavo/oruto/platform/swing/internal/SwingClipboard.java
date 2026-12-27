package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.datatransfer.*;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Plain text and local file lists shared by clipboard and drop operations.
@NotNullByDefault
public final class SwingClipboard implements ClipboardCapability, AutoCloseable {
    /// Unavailable on headless or restricted hosts.
    private final @Nullable Clipboard clipboard;
    /// Application observer.
    private @Nullable Runnable listener;
    /// Rechecks the current listener after a queued native notification.
    private final FlavorListener changes = event -> EventQueue.invokeLater(() -> {
        if (listener != null) listener.run();
    });

    /// Obtains a system clipboard only when graphics are available.
    public SwingClipboard() {
        @Nullable Clipboard system = null;
        try {
            if (!GraphicsEnvironment.isHeadless()) system = Toolkit.getDefaultToolkit().getSystemClipboard();
        } catch (SecurityException denied) {
            // The application can still edit local text.
        }
        clipboard = system;
    }

    /// Converts available formats without assuming a particular clipboard owner.
    static DataTransfer read(@Nullable Transferable data) {
        if (data == null) return DataTransfer.empty();
        var result = DataTransfer.builder();
        try {
            if (data.isDataFlavorSupported(DataFlavor.stringFlavor)
                    && data.getTransferData(DataFlavor.stringFlavor) instanceof String text) result.putText(text);
            if (data.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                    && data.getTransferData(DataFlavor.javaFileListFlavor) instanceof List<?> files) {
                var uris = new StringBuilder();
                for (var item : files) {
                    if (item instanceof File file) uris.append(file.toURI().toASCIIString()).append("\r\n");
                }
                if (!uris.isEmpty()) {
                    result.putBytes(DataTransfer.TEXT_URI_LIST, uris.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (UnsupportedFlavorException | IOException | RuntimeException unavailable) {
            // Preserve formats already retrieved.
        }
        return result.build();
    }

    /// Publishes supported data without clearing a clipboard for unsupported formats.
    @Override public void write(DataTransfer data) {
        if (clipboard == null) return;
        var files = new ArrayList<File>();
        byte @Nullable [] bytes = data.getBytes(DataTransfer.TEXT_URI_LIST);
        if (bytes != null) {
            new String(bytes, StandardCharsets.UTF_8).lines().forEach(line -> {
                try {
                    files.add(new File(URI.create(line)));
                } catch (IllegalArgumentException ignored) {
                    // Ignore comments, non-file addresses and malformed lines.
                }
            });
        }
        @Nullable String text = data.getText();
        if (files.isEmpty() && text == null) return;
        try {
            clipboard.setContents(new Snapshot(text, List.copyOf(files)), null);
        } catch (IllegalStateException | SecurityException unavailable) {
            // Another application may hold the clipboard.
        }
    }

    /// Immutable transfer payload offered to other applications.
    @NotNullByDefault
    private record Snapshot(@Nullable String text, @Unmodifiable List<File> files) implements Transferable {
        /// Advertises only available representations.
        @Override public DataFlavor[] getTransferDataFlavors() {
            var flavors = new ArrayList<DataFlavor>();
            if (text != null) flavors.add(DataFlavor.stringFlavor);
            if (!files.isEmpty()) flavors.add(DataFlavor.javaFileListFlavor);
            return flavors.toArray(DataFlavor[]::new);
        }

        /// Tests one supported flavor.
        @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
            return text != null && DataFlavor.stringFlavor.equals(flavor)
                    || !files.isEmpty() && DataFlavor.javaFileListFlavor.equals(flavor);
        }

        /// Supplies the chosen representation.
        @Override public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
            return DataFlavor.stringFlavor.equals(flavor) ? java.util.Objects.requireNonNull(text) : files;
        }
    }

    /// Reads external data on a virtual thread.
    @Override public CompletableFuture<DataTransfer> readAsync() {
        if (clipboard == null) return CompletableFuture.completedFuture(DataTransfer.empty());
        return CompletableFuture.supplyAsync(() -> {
            try {
                return read(clipboard.getContents(null));
            } catch (IllegalStateException | SecurityException unavailable) {
                return DataTransfer.empty();
            }
        }, Thread::startVirtualThread);
    }

    /// Checks the advertised representations without fetching their data.
    @Override public boolean hasFormat(String mimeType) {
        if (clipboard == null) return false;
        try {
            return switch (mimeType) {
                case DataTransfer.TEXT_PLAIN -> clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor);
                case DataTransfer.TEXT_URI_LIST -> clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor);
                default -> false;
            };
        } catch (IllegalStateException | SecurityException unavailable) {
            return false;
        }
    }

    /// Watches native flavor changes only while subscribed.
    @Override public void setChangeListener(@Nullable Runnable next) {
        if (clipboard == null) return;
        try {
            if (listener == null && next != null) clipboard.addFlavorListener(changes);
            if (listener != null && next == null) clipboard.removeFlavorListener(changes);
            listener = next;
        } catch (IllegalStateException | SecurityException unavailable) {
            listener = null;
        }
    }

    /// Detaches from the system clipboard.
    @Override public void close() { setChangeListener(null); }
}
