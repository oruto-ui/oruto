package org.glavo.oruto.widgets.filechooser.tests;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.widgets.filechooser.FileChooserController;
import org.glavo.oruto.widgets.filechooser.FileChooserOptions;
import org.glavo.oruto.widgets.filechooser.FileChooserSortColumn;
import org.glavo.oruto.widgets.filechooser.FileChooserWidget;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Headless interaction tests covering {@link FileChooserWidget} async cancellation, modes, filters, and layouts.
@NotNullByDefault
final class FileChooserWidgetTest {
    /// Creates a deterministic test environment backed by virtual threads and a drainable UI queue.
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

    /// Pumps queued UI callbacks and commits frames until {@code done} returns true or timeout elapses.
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
            if (done.getAsBoolean()) {
                return;
            }
            if (!ran) {
                Thread.sleep(5L);
            }
        }
        fail("Timed out waiting for async UI condition");
    }

    /// Recursively locates the first widget carrying {@code tag}.
    private static @Nullable Widget findByTag(Widget root, String tag) {
        if (tag.equals(root.testTag())) return root;
        for (Widget child : root.children()) {
            @Nullable Widget found = findByTag(child, tag);
            if (found != null) return found;
        }
        return null;
    }

    /// Navigating dirA -> dirB while dirA is in flight cancels dirA and displays dirB.
    @Test void asyncNavigationCancelsSupersededScan() throws InterruptedException {
        Path root = Path.of("/vfs").toAbsolutePath().normalize();
        Path dirA = root.resolve("dirA");
        Path dirB = root.resolve("dirB");
        var fs = new InMemoryFileSystemSource(root)
                .putFile(dirA.resolve("slow.txt"), 10L)
                .putFile(dirB.resolve("fast.txt"), 20L);

        var enteredA = new CountDownLatch(1);
        var releaseA = new CountDownLatch(1);
        var cancelledA = new AtomicBoolean(false);
        fs.setListHook((path, token) -> {
            if (path.equals(dirA)) {
                enteredA.countDown();
                try {
                    releaseA.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException _) {
                    cancelledA.set(true);
                }
                if (token.isCancelled()) {
                    cancelledA.set(true);
                }
            }
        });

        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var controller = new FileChooserController();
        var chooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.OPEN_FILE).build(),
                        _ -> {},
                        () -> {})
                .fileSystem(fs)
                .controller(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(chooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading());

            controller.navigateTo(dirA);
            assertTrue(enteredA.await(5, TimeUnit.SECONDS));

            controller.navigateTo(dirB);
            releaseA.countDown();
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading()
                    && chooser.visibleEntries().stream().anyMatch(e -> e.name().equals("fast.txt")));

            assertTrue(cancelledA.get(), "Superseded dirA scan should observe cancellation");
            assertEquals(dirB, chooser.currentDirectory());
            assertEquals(List.of("fast.txt"),
                    chooser.visibleEntries().stream().map(FileEntry::name).toList());
        }
    }

    /// Covers OPEN_FILE, OPEN_MULTIPLE, and SELECT_DIRECTORY confirmation semantics.
    @Test void openModesAndSelectDirectory() throws InterruptedException {
        Path root = Path.of("/vfs-modes").toAbsolutePath().normalize();
        Path sub = root.resolve("sub");
        Path f1 = root.resolve("alpha.txt");
        Path f2 = root.resolve("beta.txt");
        Path nested = sub.resolve("inside.txt");
        var fs = new InMemoryFileSystemSource(root)
                .putFile(f1, 12L)
                .putFile(f2, 24L)
                .putFile(nested, 36L);

        // OPEN_FILE: entering directory navigates; confirming file returns [f1].
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var confirmed = new ArrayList<List<Path>>();
        var cancelled = new AtomicBoolean(false);
        var openChooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.OPEN_FILE).build(),
                        confirmed::add,
                        () -> cancelled.set(true))
                .fileSystem(fs);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(openChooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !openChooser.isLoading() && openChooser.visibleEntries().size() == 3);

            FileEntry subEntry = openChooser.visibleEntries().stream()
                    .filter(e -> e.name().equals("sub")).findFirst().orElseThrow();
            openChooser.activateEntry(subEntry);
            pumpUntil(ui, uiQueue, () -> !openChooser.isLoading() && openChooser.currentDirectory().equals(sub));
            assertTrue(confirmed.isEmpty());

            openChooser.confirm(); // Nothing selected -> error, not confirmed.
            assertNotNull(openChooser.errorMessage());

            openChooser.selectSingle(nested);
            openChooser.confirm();
            assertEquals(List.of(List.of(nested)), confirmed);

            openChooser.cancel();
            assertTrue(cancelled.get());
        }

        // OPEN_MULTIPLE returns all selected files.
        confirmed.clear();
        var multiChooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.OPEN_MULTIPLE).build(),
                        confirmed::add,
                        () -> {})
                .fileSystem(fs);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(multiChooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !multiChooser.isLoading() && multiChooser.visibleEntries().size() == 3);

            multiChooser.selectAll(List.of(f1, f2));
            multiChooser.confirm();
            assertEquals(1, confirmed.size());
            assertEquals(List.of(f1, f2), confirmed.getFirst());
        }

        // SELECT_DIRECTORY hides files and confirms current or selected folder.
        confirmed.clear();
        var dirChooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.SELECT_DIRECTORY).build(),
                        confirmed::add,
                        () -> {})
                .fileSystem(fs);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(dirChooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !dirChooser.isLoading() && dirChooser.visibleEntries().size() == 1);

            assertEquals(List.of("sub"),
                    dirChooser.visibleEntries().stream().map(FileEntry::name).toList());
            dirChooser.confirm();
            assertEquals(List.of(root), confirmed.getLast());

            dirChooser.selectSingle(sub);
            dirChooser.confirm();
            assertEquals(List.of(sub), confirmed.getLast());
        }
    }

    /// Covers SAVE_FILE default filename, auto-extension, overwrite dialog, and invalid name rejection.
    @Test void saveFileAutoExtensionOverwriteAndValidation() throws InterruptedException {
        Path root = Path.of("/vfs-save").toAbsolutePath().normalize();
        Path existing = root.resolve("report.pdf");
        var fs = new InMemoryFileSystemSource(root).putFile(existing, 128L);

        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var confirmed = new ArrayList<List<Path>>();
        var chooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.SAVE_FILE)
                                .defaultFileName("draft")
                                .filters(List.of(new FileFilter("PDF Document", List.of("pdf"))))
                                .confirmOverwrite(true)
                                .build(),
                        confirmed::add,
                        () -> {})
                .fileSystem(fs);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(chooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading());

            assertEquals("draft", chooser.fileName());
            chooser.confirm();
            assertEquals(List.of(root.resolve("draft.pdf")), confirmed.getFirst());

            confirmed.clear();
            chooser.setFileName("bad/name");
            chooser.confirm();
            assertNotNull(chooser.errorMessage());
            assertTrue(confirmed.isEmpty());

            chooser.setFileName("report");
            chooser.confirm();
            assertTrue(chooser.isOverwritePromptVisible());
            assertTrue(confirmed.isEmpty());

            chooser.dismissOverwritePrompt();
            assertFalse(chooser.isOverwritePromptVisible());
            assertTrue(confirmed.isEmpty());

            chooser.confirm();
            assertTrue(chooser.isOverwritePromptVisible());
            chooser.confirmOverwriteReplace();
            assertFalse(chooser.isOverwritePromptVisible());
            assertEquals(List.of(existing), confirmed.getFirst());
        }
    }

    /// Verifies filtering (keeping directories), search, directory-first sorting, hidden toggle, mkdir, and history.
    @Test void filteringSearchSortingHiddenMkdirAndHistory() throws InterruptedException {
        Path root = Path.of("/vfs-ops").toAbsolutePath().normalize();
        Path docs = root.resolve("docs");
        var fs = new InMemoryFileSystemSource(root)
                .mkdirs(docs)
                .putFile(root.resolve("notes.txt"), 500L, Instant.parse("2026-01-05T00:00:00Z"))
                .putFile(root.resolve("photo.png"), 2000L, Instant.parse("2026-01-03T00:00:00Z"))
                .putFile(root.resolve("alpha.txt"), 100L, Instant.parse("2026-01-04T00:00:00Z"))
                .putFile(root.resolve(".env"), 50L, Instant.parse("2026-01-01T00:00:00Z"))
                .putFile(docs.resolve("readme.txt"), 30L);

        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var controller = new FileChooserController();
        var chooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.OPEN_FILE)
                                .filters(List.of(new FileFilter("Text", List.of("txt"))))
                                .build(),
                        _ -> {},
                        () -> {})
                .fileSystem(fs)
                .controller(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(chooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && !chooser.visibleEntries().isEmpty());

            // Directory stays visible even with .txt filter; photo.png and .env are filtered out.
            assertEquals(List.of("docs", "alpha.txt", "notes.txt"),
                    chooser.visibleEntries().stream().map(FileEntry::name).toList());

            chooser.sortBy(FileChooserSortColumn.SIZE, true);
            ui.commitFrame(16_000_000L);
            assertEquals(List.of("docs", "notes.txt", "alpha.txt"),
                    chooser.visibleEntries().stream().map(FileEntry::name).toList());

            controller.setSearchQuery("alp");
            ui.commitFrame(32_000_000L);
            assertEquals(List.of("alpha.txt"),
                    chooser.visibleEntries().stream().map(FileEntry::name).toList());

            controller.setSearchQuery("");
            controller.setActiveFilterIndex(1); // "All files"
            controller.setShowHiddenFiles(true);
            ui.commitFrame(48_000_000L);
            assertTrue(chooser.visibleEntries().stream().anyMatch(e -> e.name().equals(".env")));
            assertTrue(chooser.visibleEntries().stream().anyMatch(e -> e.name().equals("photo.png")));

            controller.createDirectory("created");
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading()
                    && chooser.visibleEntries().stream().anyMatch(e -> e.name().equals("created")));

            controller.navigateTo(docs);
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && chooser.currentDirectory().equals(docs));
            assertTrue(controller.canGoBackSignal().peek());
            assertTrue(controller.canGoUpSignal().peek());

            controller.goBack();
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && chooser.currentDirectory().equals(root));
            assertTrue(controller.canGoForwardSignal().peek());

            controller.goForward();
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && chooser.currentDirectory().equals(docs));

            controller.goUp();
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && chooser.currentDirectory().equals(root));
        }
    }

    /// Surfaces AccessDeniedException as an inline error banner and recovers cleanly on goBack().
    @Test void accessDeniedShowsErrorAndRecovers() throws InterruptedException {
        Path root = Path.of("/vfs-err").toAbsolutePath().normalize();
        Path secret = root.resolve("secret");
        var fs = new InMemoryFileSystemSource(root)
                .mkdirs(secret)
                .deny(secret)
                .putFile(root.resolve("ok.txt"), 10L);

        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var controller = new FileChooserController();
        var chooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.OPEN_FILE).build(),
                        _ -> {},
                        () -> {})
                .fileSystem(fs)
                .controller(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(chooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && chooser.visibleEntries().size() == 2);

            controller.navigateTo(secret);
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && chooser.errorMessage() != null);
            assertTrue(chooser.visibleEntries().isEmpty());
            assertNotNull(findByTag(chooser, "file-chooser-error"));

            controller.goBack();
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && chooser.errorMessage() == null);
            assertEquals(root, chooser.currentDirectory());
            assertEquals(2, chooser.visibleEntries().size());
        }
    }

    /// Verifies compact 320x240 layout fits viewport bounds and 960x640 updates previewBuilder + renders accessory.
    @Test void compactLayoutAndExpandedPreviewAccessory() throws InterruptedException {
        Path root = Path.of("/vfs-resp").toAbsolutePath().normalize();
        Path doc = root.resolve("spec.md");
        var fs = new InMemoryFileSystemSource(root).putFile(doc, 42L);

        var previewCalls = new AtomicInteger();
        var lastPreviewed = new AtomicReference<@Nullable FileEntry>();

        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var compactChooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.OPEN_FILE).build(),
                        _ -> {},
                        () -> {})
                .fileSystem(fs);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 240f), 1f, Color.WHITE);
            ui.mount(compactChooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !compactChooser.isLoading());

            assertNotNull(findByTag(compactChooser, "file-chooser-place-switcher"));
            assertNull(findByTag(compactChooser, "file-chooser-places"));
            var geom = compactChooser.layoutGeometry();
            assertNotNull(geom);
            assertTrue(geom.logicalBounds().width() <= 320.5f);
            assertTrue(geom.logicalBounds().height() <= 240.5f);
        }

        var expandedChooser = FileChooserWidget.of(
                        FileChooserOptions.builder(FileDialogMode.OPEN_FILE)
                                .previewBuilder(entry -> {
                                    previewCalls.incrementAndGet();
                                    lastPreviewed.set(entry);
                                    return org.glavo.oruto.core.widgets.Text.of(
                                            entry == null ? "none" : "preview:" + entry.name());
                                })
                                .accessoryBuilder(() -> org.glavo.oruto.core.widgets.Text.of("UTF-8"))
                                .build(),
                        _ -> {},
                        () -> {})
                .fileSystem(fs);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(960f, 640f), 1f, Color.WHITE);
            ui.mount(expandedChooser, testEnv(uiQueue));
            pumpUntil(ui, uiQueue, () -> !expandedChooser.isLoading() && expandedChooser.visibleEntries().size() == 1);

            assertNotNull(findByTag(expandedChooser, "file-chooser-places"));
            assertNotNull(findByTag(expandedChooser, "file-chooser-preview"));
            assertNotNull(findByTag(expandedChooser, "file-chooser-accessory"));

            expandedChooser.selectSingle(doc);
            ui.commitFrame(32_000_000L);
            assertTrue(previewCalls.get() >= 1);
            assertNotNull(lastPreviewed.get());
            assertEquals("spec.md", lastPreviewed.get().name());
        }
    }
}
