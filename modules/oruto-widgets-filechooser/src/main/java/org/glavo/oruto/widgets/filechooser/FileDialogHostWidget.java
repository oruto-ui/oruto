package org.glavo.oruto.widgets.filechooser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ModalWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Host wrapper supplying an in-app {@link FileDialogCapability} (and fallback {@link FileTransferCapability})
/// modal backed by {@link FileChooserWidget}.
@NotNullByDefault
public final class FileDialogHostWidget extends Component implements FileDialogCapability {
    /// Queued dialog request paired with its caller future.
    @NotNullByDefault
    private record PendingRequest(
            FileDialogRequest request,
            CompletableFuture<@Unmodifiable List<Path>> future
    ) {}

    /// Wrapped descendant subtree receiving capability overrides.
    private final Widget child;
    /// Policy choosing between native dialogs and the in-app modal.
    private FileDialogPolicy policy = FileDialogPolicy.NATIVE_WITH_FALLBACK;
    /// Pluggable filesystem source passed to presented chooser modals.
    private FileSystemSource fileSystem = LocalFileSystemSource.create();
    /// Optional preview builder passed to presented chooser modals.
    private @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> previewBuilder;
    /// Optional accessory builder passed to presented chooser modals.
    private @Nullable Supplier<? extends WidgetSpec> accessoryBuilder;
    /// Whether save dialogs confirm before overwriting existing files.
    private boolean confirmOverwrite = true;

    /// FIFO queue of waiting requests behind the active modal.
    private final ArrayDeque<PendingRequest> queue = new ArrayDeque<>();
    /// Currently presented request, or {@code null} when idle.
    private final Signal<@Nullable PendingRequest> active = Signal.of(null);
    /// Authoritative modal open state.
    private final BooleanSignal modalOpen = Signal.ofBoolean(false);
    /// Virtual-thread {@link FileTransferCapability} backed by this host when outer transfer is absent.
    private final FileTransferCapability fallbackTransfer = new FallbackFileTransfer(this);
    /// UI thread captured during mount for thread-safe enqueue dispatch.
    /// Owning UI writer thread captured at build time.
    private volatile @Nullable Thread uiThread;
    /// Active modal host forwarding the current request title.
    private @Nullable ModalWidget activeModal;

    /// Creates a host wrapping {@code child}.
    private FileDialogHostWidget(Widget child) {
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates a host wrapping {@code child} with {@link FileDialogPolicy#NATIVE_WITH_FALLBACK}.
    public static FileDialogHostWidget of(Widget child) {
        return new FileDialogHostWidget(child);
    }

    /// Selects the delegation policy before mounting.
    public FileDialogHostWidget policy(FileDialogPolicy nextPolicy) {
        checkBeforeMount();
        policy = Objects.requireNonNull(nextPolicy, "policy");
        return this;
    }

    /// Supplies the {@link FileSystemSource} used by fallback chooser modals.
    public FileDialogHostWidget fileSystem(FileSystemSource source) {
        checkBeforeMount();
        fileSystem = Objects.requireNonNull(source, "fileSystem");
        return this;
    }

    /// Supplies an optional preview builder forwarded to fallback chooser modals.
    public FileDialogHostWidget previewBuilder(
            @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> builder) {
        checkBeforeMount();
        previewBuilder = builder;
        return this;
    }

    /// Supplies an optional footer accessory builder forwarded to fallback chooser modals.
    public FileDialogHostWidget accessoryBuilder(@Nullable Supplier<? extends WidgetSpec> builder) {
        checkBeforeMount();
        accessoryBuilder = builder;
        return this;
    }

    /// Enables or disables overwrite confirmation in save dialogs.
    public FileDialogHostWidget confirmOverwrite(boolean enabled) {
        checkBeforeMount();
        confirmOverwrite = enabled;
        return this;
    }

    /// Reports whether an in-app fallback modal is currently open.
    public boolean isDialogOpen() {
        return modalOpen.peek();
    }

    /// Cancels and completes the active and all queued futures with empty lists so callers never hang.
    private void cancelAllPending() {
        uiThread = null;
        @Nullable PendingRequest current = active.peek();
        active.set(null);
        modalOpen.set(false);
        if (current != null) {
            current.future().complete(List.of());
        }
        while (!queue.isEmpty()) {
            queue.poll().future().complete(List.of());
        }
    }

    /// Cancels pending futures on unmount.
    @Override
    protected void onUnmount() {
        cancelAllPending();
        super.onUnmount();
    }

    /// Enqueues a file dialog request onto the UI thread FIFO queue.
    @Override
    public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(
            @Nullable WindowSurface owner,
            FileDialogRequest request
    ) {
        Objects.requireNonNull(request, "request");
        var future = new CompletableFuture<@Unmodifiable List<Path>>();
        if (uiThread == null) {
            future.complete(List.of());
            return future;
        }
        if (Thread.currentThread() == uiThread) {
            enqueueOnUI(new PendingRequest(request, future));
        } else {
            Executor uiExecutor = environment().get(Environment.UI_EXECUTOR);
            uiExecutor.execute(() -> enqueueOnUI(new PendingRequest(request, future)));
        }
        return future;
    }

    /// Adds {@code pending} to the FIFO queue on the UI writer thread and opens if idle.
    private void enqueueOnUI(PendingRequest pending) {
        if (!isMounted()) {
            pending.future().complete(List.of());
            return;
        }
        if (active.peek() == null) {
            active.set(pending);
            if (activeModal != null) activeModal.title(pending.request().title() != null ? pending.request().title() : "File Dialog");
            modalOpen.set(true);
        } else {
            queue.addLast(pending);
        }
    }

    /// Settles the active dialog request and immediately advances to the next queued request if any.
    private void settleActive(@Unmodifiable List<Path> paths) {
        @Nullable PendingRequest current = active.peek();
        if (current == null) return;
        @Nullable PendingRequest next = queue.pollFirst();
        if (next != null) {
            active.set(next);
            if (activeModal != null) activeModal.title(next.request().title() != null ? next.request().title() : "File Dialog");
            modalOpen.set(true);
        } else {
            active.set(null);
            modalOpen.set(false);
        }
        current.future().complete(List.copyOf(paths));
    }

    /// Applies {@link FileDialogPolicy} and fallback {@link FileTransferCapability} overrides.
    private Environment applyCapabilities(Environment env) {
        if (policy == FileDialogPolicy.NATIVE_ONLY) {
            return env;
        }
        boolean hasOuterDialog = env.get(Environment.FILE_DIALOG) != null;
        if (policy == FileDialogPolicy.NATIVE_WITH_FALLBACK && hasOuterDialog) {
            return env;
        }
        Environment updated = env.with(Environment.FILE_DIALOG, this);
        if (updated.get(Environment.FILE_TRANSFER) == null) {
            updated = updated.with(Environment.FILE_TRANSFER, fallbackTransfer);
        }
        return updated;
    }

    @Override
    protected Widget build(BuildContext cx) {
        uiThread = Thread.currentThread();
        cx.scope().onDispose(this::cancelAllPending);
        var provider = new EnvironmentProvider(Environment.empty(), child);
        provider.derive(this::applyCapabilities);

        var modal = ModalWidget.controlled(
                        modalOpen,
                        open -> {
                            if (!open) settleActive(List.of());
                        },
                        this::buildModalContent)
                .title("File Dialog")
                .framed(false)
                .dismissOnBackdropClick(false)
                .dismissOnEscape(true);
        modal.testTag("file-dialog-host-modal");
        activeModal = modal;

        return StackWidget.create().children(provider, modal);
    }

    /// Builds the responsive framed chooser container for the active queued request.
    private Widget buildModalContent() {
        var body = SwitchWidget.of(active, pending -> {
            if (pending == null) return BoxWidget.create();
            var options = FileChooserOptions.fromRequest(pending.request())
                    .withPreviewBuilder(previewBuilder)
                    .withAccessoryBuilder(accessoryBuilder)
                    .withConfirmOverwrite(confirmOverwrite);
            var chooser = FileChooserWidget.of(
                    options,
                    paths -> settleActive(paths),
                    () -> settleActive(List.of()));
            chooser.fileSystem(fileSystem);
            return chooser;
        });
        var card = BoxWidget.create().child(body).style(s -> s
                .borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().radiusLg()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle())
                .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationLg()));
        return new ResponsiveDialogFrame(card);
    }

    /// Sizes the modal dialog to `min(820, 92% W) x min(560, 90% H)`, fitting full viewport on `<= 400x300`.
    @NotNullByDefault
    private static final class ResponsiveDialogFrame extends ContainerWidget {
        /// Creates a responsive wrapper around {@code card}.
        ResponsiveDialogFrame(Widget card) {
            children(card);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            float maxW = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : 820f;
            float maxH = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : 560f;
            float targetW = maxW <= 400f ? maxW : Math.min(820f, maxW * 0.92f);
            float targetH = maxH <= 300f ? maxH : Math.min(560f, maxH * 0.90f);
            var child = children().getFirst();
            var measured = cx.layout(child, BoxConstraints.tightFor(targetW, targetH));
            cx.place(child, 0f, 0f);
            return measured;
        }

        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            return cx.intrinsic(children().getFirst());
        }
    }

    /// Virtual-thread {@link FileTransferCapability} fallback matching {@code HostFileTransfer} semantics.
    @NotNullByDefault
    private static final class FallbackFileTransfer implements FileTransferCapability {
        /// Backing in-app dialog host.
        private final FileDialogCapability dialogs;

        /// Creates a transfer fallback delegating selection to {@code dialogs}.
        FallbackFileTransfer(FileDialogCapability dialogs) {
            this.dialogs = Objects.requireNonNull(dialogs, "dialogs");
        }

        @Override
        public CompletableFuture<@Nullable FileTransferPayload> openFile(
                @Nullable WindowSurface owner,
                FileOpenRequest request
        ) {
            Objects.requireNonNull(request, "request");
            var dialogRequest = new FileDialogRequest(FileDialogMode.OPEN_FILE, request.title(),
                    null, null, request.filters());
            return dialogs.showFileDialog(owner, dialogRequest).thenCompose(paths -> {
                if (paths.isEmpty()) return CompletableFuture.completedFuture(null);
                Path path = paths.getFirst();
                return CompletableFuture.supplyAsync(() -> readPayload(path, request.maxBytes()),
                        Thread::startVirtualThread);
            });
        }

        @Override
        public CompletableFuture<@Nullable String> saveFile(
                @Nullable WindowSurface owner,
                FileSaveRequest request,
                byte[] data
        ) {
            Objects.requireNonNull(request, "request");
            byte[] payload = Objects.requireNonNull(data, "data").clone();
            var dialogRequest = new FileDialogRequest(FileDialogMode.SAVE_FILE, request.title(),
                    null, request.suggestedFileName(), request.filters());
            return dialogs.showFileDialog(owner, dialogRequest).thenCompose(paths -> {
                if (paths.isEmpty()) return CompletableFuture.completedFuture(null);
                Path path = paths.getFirst();
                return CompletableFuture.supplyAsync(() -> {
                    try {
                        Path written = Files.write(path, payload);
                        return fileName(written, request.suggestedFileName());
                    } catch (IOException ex) {
                        throw new UncheckedIOException(ex);
                    }
                }, Thread::startVirtualThread);
            });
        }

        /// Verifies {@code maxBytes} before reading and resolves a safe MIME type string.
        private static FileTransferPayload readPayload(Path path, int maxBytes) {
            try {
                long size = Files.size(path);
                if (size > maxBytes) {
                    throw new IllegalArgumentException("File exceeds maximum size of " + maxBytes + " bytes");
                }
                byte[] data = Files.readAllBytes(path);
                if (data.length > maxBytes) {
                    throw new IllegalArgumentException("File exceeds maximum size of " + maxBytes + " bytes");
                }
                return new FileTransferPayload(fileName(path, "file"), probeMimeType(path), data);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }

        /// Resolves a safe MIME type string with an octet-stream fallback.
        private static String probeMimeType(Path path) {
            try {
                @Nullable String probed = Files.probeContentType(path);
                return probed == null || probed.isBlank() || probed.indexOf(0) >= 0
                        ? "application/octet-stream"
                        : probed;
            } catch (IOException ignored) {
                return "application/octet-stream";
            }
        }

        /// Returns the leaf file name or {@code fallback} when absent.
        private static String fileName(Path path, String fallback) {
            @Nullable Path name = path.getFileName();
            return name == null ? fallback : name.toString();
        }
    }
}
