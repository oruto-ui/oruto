package org.glavo.oruto.widgets.filechooser.tests;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.InMemoryStorageCapability;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.glavo.oruto.widgets.filechooser.FileChooserController;
import org.glavo.oruto.widgets.filechooser.FileChooserOptions;
import org.glavo.oruto.widgets.filechooser.FileChooserWidget;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.glavo.oruto.widgets.filechooser.StorageFolderFileSystemSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link FileChooserWidget} browsing and selecting inside a non-POSIX {@link StorageFolder}.
@NotNullByDefault
final class FileChooserStorageSourceTest {
    /// Creates a deterministic test environment with virtual-thread I/O and drainable UI queue.
    private static Environment testEnv(Queue<Runnable> uiQueue) {
        var dispatchers = new TaskDispatchers(
                Thread::startVirtualThread,
                uiQueue::add,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE);
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.UI_EXECUTOR, uiQueue::add)
                .with(TaskDispatchers.KEY, dispatchers);
    }

    /// Pumps UI callbacks and frames until {@code done} returns true.
    private static void pumpUntil(UIRuntime ui, Queue<Runnable> uiQueue, java.util.function.BooleanSupplier done)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        long frameNanos = 0L;
        while (System.nanoTime() < deadline) {
            boolean ran = false;
            @Nullable Runnable task;
            while ((task = uiQueue.poll()) != null) {
                task.run();
                ran = true;
            }
            ui.commitFrame(frameNanos);
            frameNanos += 16_000_000L;
            if (done.getAsBoolean()) return;
            if (!ran) Thread.sleep(5L);
        }
        fail("Timed out waiting for async UI condition");
    }

    /// Navigates, creates folders, and selects files backed by a virtual folder with empty local path.
    @Test
    void browsesAndSelectsInNonPOSIXStorageFolder() throws Exception {
        var storage = new InMemoryStorageCapability();
        StorageFolder root = storage.rootFolder();
        assertTrue(root.tryGetLocalPath().isEmpty());

        StorageFolder projects = assertNotNullOrFail(root.createFolderAsync("projects").join());
        StorageFile readme = assertNotNullOrFail(projects.createFileAsync("README.md").join());
        try (OutputStream out = readme.openWriteAsync(StorageWriteMode.TRUNCATE).join()) {
            out.write("# Hello SAF".getBytes(StandardCharsets.UTF_8));
        }

        var source = new StorageFolderFileSystemSource(root);
        assertEquals(root, source.rootFolder());
        assertEquals(1, source.places().size());

        List<FileEntry> topEntries = source.listDirectory(source.defaultDirectory(), CancellationToken.none());
        assertTrue(topEntries.stream().anyMatch(e -> e.name().equals("projects") && e.directory()));

        // Parent escape and invalid input must be blocked.
        assertNull(source.parentOf(source.rootPath()));
        assertNull(source.resolveInput(source.rootPath(), "../escape"));

        // Creating a subfolder works purely against the StorageFolder handle.
        Path createdDir = source.createDirectory(source.rootPath().resolve("projects"), "docs");
        assertTrue(source.isDirectory(createdDir));
        assertTrue(source.resolveItem(createdDir).orElseThrow() instanceof StorageFolder);

        // Mount FileChooserWidget over the non-POSIX StorageFolder source and confirm selection.
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var controller = new FileChooserController();
        var confirmed = new AtomicReference<@Nullable List<Path>>(null);
        var options = FileChooserOptions.builder(FileDialogMode.OPEN_FILE)
                .initialDirectory(source.rootPath().resolve("projects"))
                .build();
        var widget = FileChooserWidget.of(options, confirmed::set, () -> {})
                .fileSystem(source)
                .controller(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800, 600), 1f, Color.WHITE);
            ui.mount(widget, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !widget.isLoading()
                    && controller.currentDirectorySignal().peek() != null);
            Path expectedReadme = source.rootPath().resolve("projects").resolve("README.md");
            widget.selectSingle(expectedReadme);
            pumpUntil(ui, uiQueue, () -> controller.canConfirmSignal().peek());
            controller.confirm();
            pumpUntil(ui, uiQueue, () -> confirmed.get() != null);

            List<Path> selected = assertNotNullOrFail(confirmed.get());
            assertEquals(List.of(expectedReadme), selected);

            StorageFile selectedFile = source.resolveFile(selected.getFirst()).orElseThrow();
            assertTrue(selectedFile.tryGetLocalPath().isEmpty());
            assertEquals("README.md", selectedFile.name());
            try (var in = selectedFile.openReadAsync().join()) {
                assertEquals("# Hello SAF", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    /// Asserts non-null while returning a non-null value for strict nullness checking.
    private static <T> T assertNotNullOrFail(@Nullable T value) {
        assertNotNull(value);
        return value;
    }
}
