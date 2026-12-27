package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.terminal.internal.*;
import org.glavo.oruto.terminal.spi.*;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Owns a duplex transport and one parser. The reader never touches widgets or publishes reactive signals.
/// Attach and detach on the UI writer. The supplied executor must dispatch onto that writer.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TerminalSession implements AutoCloseable {
    /// Reader naming sequence.
    private static final AtomicLong IDS = new AtomicLong();
    /// Guest communication endpoint.
    private final TerminalTransport transport;
    /// Lock for parsing and copying a single viewport.
    private final TerminalBuffer buffer;
    /// Streaming decoder, serialized by the grid lock.
    private final VtParser parser;
    /// Absent for event-driven transports.
    private final @Nullable Thread reader;
    /// Owner of the session signals.
    private final Thread owner = Thread.currentThread();
    /// Observed end of the guest stream.
    private volatile boolean ended;
    /// First transport failure, if any.
    private volatile @Nullable IOException failure;
    /// Idempotent shutdown gate.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// Current view subscription.
    private volatile @Nullable Attachment attached;
    /// Monotonic revision of completed parse batches, protected by the grid lock.
    private long revision;
    /// Device replies are written after releasing the grid lock.
    private final StringBuilder replies = new StringBuilder();
    /// Guest title.
    private final Signal<String> title = Signal.of("");
    /// Last reported working directory URI.
    private final Signal<String> cwd = Signal.of("");
    /// Last guest progress update.
    private final Signal<TerminalProgress> progress = Signal.of(new TerminalProgress(TerminalProgress.State.HIDDEN, 0));
    /// Whether the guest stream is open.
    private final Signal<Boolean> running = Signal.of(true);
    /// Process status, if supported.
    private final Signal<OptionalInt> exit = Signal.of(OptionalInt.empty());
    /// Retained shell integration markers.
    private final Signal<@Unmodifiable List<TerminalCommandMarker>> markers = Signal.of(List.of());
    /// Guest clipboard authorization.
    private volatile TerminalClipboardPolicy policy = TerminalClipboardPolicy.WRITE_ONLY;
    /// Clipboard sink on the UI thread.
    private Consumer<String> copy = ignored -> {};
    /// Asynchronous owner-side clipboard reader.
    private Supplier<CompletableFuture<String>> paste = () -> CompletableFuture.completedFuture("");

    /// Starts an 80 by 24 guest with ten thousand lines of scrollback.
    public TerminalSession(TerminalTransport transport) { this(transport, 80, 24, 10_000); }

    /// Starts a stream with the supplied grid and retained line budget.
    public TerminalSession(TerminalTransport transport, int columns, int rows, int history) {
        this.transport = Objects.requireNonNull(transport);
        buffer = new TerminalBuffer(columns, rows, history);
        parser = new VtParser(buffer, replies::append, this::clipboardRequest);
        if (transport.startPush(bytes -> consume(bytes, bytes.length), this::finish)) reader = null;
        else reader = Thread.ofVirtual().name("Oruto-TerminalReader-" + IDS.incrementAndGet()).start(this::read);
    }

    /// Chooses the highest-priority supported local backend.
    private static Optional<TerminalPtyProvider> provider() {
        return ServiceLoader.load(TerminalPtyProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(TerminalPtyProvider::isAvailable).max(Comparator.comparingInt(TerminalPtyProvider::priority));
    }

    /// Whether a local terminal provider is installed and usable.
    public static boolean isPtyAvailable() { return provider().isPresent(); }

    /// Launches a shell through an optional provider.
    public static TerminalSession spawnPty(TerminalPtyConfig config) throws IOException {
        var backend = provider().orElseThrow(() ->
                new UnsupportedOperationException("No supported PTY provider. Install oruto-terminal-pty."));
        var transport = backend.spawn(config);
        try {
            return new TerminalSession(transport, config.columns(), config.rows(), 10_000);
        } catch (RuntimeException | Error ex) {
            transport.close();
            throw ex;
        }
    }

    /// Parses bounded chunks without holding the grid lock over blocking reads.
    private void read() {
        var bytes = new byte[65536];
        try {
            while (!closed.get()) {
                int count = transport.read(bytes, 0, bytes.length);
                if (count < 0) break;
                if (count > 0) consume(bytes, count);
            }
        } catch (IOException ex) {
            if (!closed.get()) failure = ex;
        } finally {
            stopTransport();
            finish();
        }
    }

    /// Signals one pending publication regardless of the number of incoming bursts.
    private void consume(byte[] bytes, int length) {
        if (closed.get()) return;
        for (int offset = 0; offset < length; offset += 65536) {
            String response;
            synchronized (buffer) {
                parser.feed(bytes, offset, Math.min(65536, length - offset));
                response = takeReplies();
                revision++;
            }
            if (!response.isEmpty()) sendInput(response);
            changed();
        }
    }

    /// Drains protocol replies in encounter order. Caller holds the grid lock.
    private String takeReplies() {
        if (replies.isEmpty()) return "";
        String text = replies.toString();
        replies.setLength(0);
        return text;
    }

    /// Completes pending UTF-8 input and releases any synchronized-output hold.
    private void finish() {
        synchronized (buffer) {
            parser.finish();
            ended = true;
            revision++;
        }
        changed();
    }

    /// Only the writer may publish signals.
    private void changed() {
        @Nullable var attachment = attached;
        if (attachment != null) attachment.notifyChange();
        else if (!closed.get() && owner == Thread.currentThread()) publish();
    }

    /// Single subscription generation. Old queued work cannot target a remounted view.
    @NotNullByDefault
    private final class Attachment {
        /// Host scheduler for the sync safety fuse.
        private final UiRuntime ui;
        /// Thread-safe UI dispatcher.
        private final Executor executor;
        /// View invalidation callback.
        private final Runnable refresh;
        /// One queued callback or one undrained paint.
        private final AtomicBoolean pending = new AtomicBoolean();
        /// Last delivered batch awaiting a paint. A queued callback cannot be drained prematurely.
        private long delivered = -1;
        /// Timeout of the active synchronized burst.
        private @Nullable DeadlineHandle alarm;
        /// Whether the initial sync wakeup already armed a deadline.
        private volatile boolean held;

        /// Binds a single UI subscription.
        private Attachment(UiRuntime ui, Executor executor, Runnable refresh) {
            this.ui = ui;
            this.executor = executor;
            this.refresh = refresh;
        }

        /// A held burst posts only on release, EOF or timeout.
        private void notifyChange() {
            synchronized (buffer) { if (held && buffer.sync) return; }
            if (pending.compareAndSet(false, true)) executor.execute(this::deliver);
        }

        /// Arms the safety fuse or delivers a coherent guest update.
        private void deliver() {
            if (attached != this || ui.isClosed()) return;
            var phase = ui.currentPhase();
            if (phase != CommitPhase.IDLE && phase != CommitPhase.EVENT_BATCH && phase != CommitPhase.POST_COMMIT_EFFECTS) {
                ui.scheduleAfterCommit(this::deliver);
                return;
            }
            synchronized (buffer) {
                held = buffer.sync;
                if (held) {
                    pending.set(false);
                    if (alarm == null) alarm = ui.deadlines().scheduleAfter(Duration.ofMillis(100), this::flush);
                    return;
                }
                delivered = revision;
            }
            cancel();
            publish();
            refresh.run();
        }

        /// Recovers from an unterminated synchronized update.
        private void flush() {
            alarm = null;
            if (attached != this) return;
            synchronized (buffer) { buffer.sync = false; }
            if (pending.compareAndSet(false, true)) deliver();
        }

        /// Retires the outstanding one-shot wakeup.
        private void cancel() {
            if (alarm != null) alarm.cancel();
            alarm = null;
        }
    }

    /// Subscribes one view to coalesced changes.
    public void attach(UiRuntime ui, Executor executor, Runnable refreshed) {
        detach();
        var link = new Attachment(ui, executor, refreshed);
        attached = link;
        link.notifyChange();
    }

    /// Disconnects the view without terminating a borrowed guest.
    public void detach() {
        @Nullable var old = attached;
        attached = null;
        if (old != null) old.cancel();
    }

    /// Publishes a coherent metadata batch outside the parser lock.
    private void publish() {
        String name, directory;
        TerminalProgress task;
        @Unmodifiable List<TerminalCommandMarker> boundaries;
        synchronized (buffer) {
            if (buffer.sync) return;
            name = buffer.title;
            directory = buffer.cwd;
            task = buffer.progress;
            boundaries = List.copyOf(buffer.screen.markers);
        }
        Signal.batch(() -> {
            title.set(name);
            cwd.set(directory);
            progress.set(task);
            markers.set(boundaries);
            running.set(!ended);
            if (ended) exit.set(transport.exitCode());
        });
    }

    /// Latest viewport at the live tail.
    public TerminalSnapshot snapshot() { return snapshot(Long.MAX_VALUE); }

    /// Drains the notification gate and copies a clamped viewport.
    public TerminalSnapshot snapshot(long firstRow) {
        @Nullable var link = attached;
        boolean late = false;
        TerminalSnapshot snapshot;
        synchronized (buffer) {
            if (link != null && link.delivered >= 0) {
                // Metadata or EOF can arrive between signal publication and painting the viewport.
                late = link.delivered != revision;
                link.delivered = -1;
                link.pending.set(false);
            }
            snapshot = new TerminalSnapshot(buffer, firstRow);
        }
        if (late && link != null) link.notifyChange();
        return snapshot;
    }

    /// Inclusive absolute selection, clamped to retained history.
    public String selectedText(long startRow, int startCol, long endRow, int endCol, boolean rectangular) {
        synchronized (buffer) { return buffer.select(startRow, startCol, endRow, endCol, rectangular); }
    }

    /// First physical row of the logical line containing the supplied row.
    public long logicalStart(long row) {
        synchronized (buffer) {
            var s = buffer.screen;
            row = Math.clamp(row, s.origin, s.first() + s.rows - 1);
            while (row > s.origin && s.line(row - 1).softWrapped) row--;
            return row;
        }
    }

    /// Last physical row of a soft-wrapped line.
    public long logicalEnd(long row) {
        synchronized (buffer) {
            var s = buffer.screen;
            long last = s.first() + s.rows - 1;
            row = Math.clamp(row, s.origin, last);
            while (row < last && s.line(row).softWrapped) row++;
            return row;
        }
    }

    /// Window title from OSC 0 or OSC 2.
    public ReadableSignal<String> title() { return title; }
    /// Guest directory URI.
    public ReadableSignal<String> workingDirectory() { return cwd; }
    /// Guest task progress.
    public ReadableSignal<TerminalProgress> progress() { return progress; }
    /// Guest stream state.
    public ReadableSignal<Boolean> running() { return running; }
    /// Cached guest status when the stream has ended.
    public ReadableSignal<OptionalInt> exitCode() { return exit; }
    /// Shell integration regions of the active screen.
    public ReadableSignal<@Unmodifiable List<TerminalCommandMarker>> commandMarkers() { return markers; }
    /// Underlying endpoint, owned by this session.
    public TerminalTransport transport() { return transport; }
    /// Whether the terminal may still deliver bytes.
    public boolean isAlive() { return !ended && !closed.get(); }
    /// Transport termination cause, or null for a normal EOF.
    public @Nullable IOException failure() { return failure; }

    /// Sets the optional control string receiver.
    public TerminalSession extensionHandler(TerminalExtensionHandler handler) {
        synchronized (buffer) { parser.extensions = Objects.requireNonNull(handler); }
        return this;
    }

    /// Applies new dimensions once per actual grid change.
    public void resize(int columns, int rows) {
        synchronized (buffer) {
            if (buffer.screen.columns == columns && buffer.screen.rows == rows) return;
            buffer.resize(columns, rows);
        }
        if (isAlive()) {
            try { transport.resize(columns, rows); }
            catch (IOException ex) { failure = ex; }
        }
    }

    /// Updates query colors and optionally reports a theme change.
    public void colorScheme(TerminalColorScheme scheme) {
        String response;
        synchronized (buffer) {
            if (parser.scheme == scheme) return;
            parser.scheme = Objects.requireNonNull(scheme);
            if (buffer.reportScheme) parser.reportScheme();
            response = takeReplies();
        }
        if (!response.isEmpty()) sendInput(response);
    }

    /// Changes OSC 52 access. Guest reads are disabled by default.
    public void clipboardPolicy(TerminalClipboardPolicy policy) { this.policy = Objects.requireNonNull(policy); }

    /// Supplies host clipboard operations on the writer thread.
    public void clipboardAsync(Consumer<String> write, Supplier<CompletableFuture<String>> read) {
        copy = write;
        paste = read;
    }

    /// Supplies synchronous host clipboard operations.
    public void clipboard(Consumer<String> write, Supplier<String> read) {
        clipboardAsync(write, () -> CompletableFuture.completedFuture(read.get()));
    }

    /// Rechecks authorization when crossing the UI and asynchronous clipboard boundaries.
    private void clipboardRequest(@Nullable String content) {
        if (policy == TerminalClipboardPolicy.DISABLED || content == null && policy != TerminalClipboardPolicy.READ_WRITE) {
            return;
        }
        @Nullable var link = attached;
        Runnable task = () -> {
            if (attached != link || closed.get() || policy == TerminalClipboardPolicy.DISABLED) return;
            if (content != null) copy.accept(content);
            else if (policy == TerminalClipboardPolicy.READ_WRITE) {
                paste.get().thenAccept(value -> {
                    if (attached == link && policy == TerminalClipboardPolicy.READ_WRITE && value != null) {
                        sendInput("\033]52;c;" + Base64.getEncoder().encodeToString(value.getBytes(UTF_8)) + "\033\\");
                    }
                });
            }
        };
        if (link != null) link.executor.execute(task);
        else if (owner == Thread.currentThread()) task.run();
    }

    /// Sends a complete UTF-8 input or protocol response.
    public void sendInput(String text) {
        if (!isAlive() || text.isEmpty()) return;
        byte[] bytes = text.getBytes(UTF_8);
        try { transport.write(bytes, 0, bytes.length); }
        catch (IOException ex) { failure = ex; }
    }

    /// Encodes a key against current application and keyboard modes.
    public boolean sendKey(KeyEvent event) {
        String text;
        synchronized (buffer) { text = VtKeyEncoder.encode(event, buffer.applicationCursor, buffer.screen.kitty); }
        sendInput(text);
        return !text.isEmpty();
    }

    /// Wraps pasted text when requested by the guest.
    public void pasteText(String text) {
        synchronized (buffer) {
            if (buffer.bracketedPaste) text = "\033[200~" + text.replace("\033", "") + "\033[201~";
        }
        sendInput(text);
    }

    /// Sends focus changes to subscribed guests.
    public void sendFocus(boolean focused) {
        synchronized (buffer) { if (!buffer.focusReporting) return; }
        sendInput(focused ? "\033[I" : "\033[O");
    }

    /// Sends a mouse action using a zero-based cell and xterm button code.
    public void sendMouse(int buttonCode, int col, int row, boolean release, int modifiersMask) {
        sendInput(VtKeyEncoder.mouse(buttonCode, col, row, release, modifiersMask));
    }

    /// Closes the endpoint even when the reader observes EOF first.
    private void stopTransport() {
        try { transport.close(); }
        catch (IOException ex) { if (failure == null) failure = ex; }
    }

    /// Unblocks and joins the reader before relinquishing the transport.
    @Override public void close() {
        @Nullable var link = attached;
        @Nullable var retiring = link == null ? null : link.ui;
        if (!closed.compareAndSet(false, true)) return;
        detach();
        stopTransport();
        if (reader != null && reader != Thread.currentThread()) {
            reader.interrupt();
            boolean interrupted = false;
            while (reader.isAlive()) {
                try { reader.join(); }
                catch (InterruptedException ignored) { interrupted = true; }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
        ended = true;
        if (retiring != null && retiring.currentPhase() != CommitPhase.IDLE) {
            if (!retiring.isClosed()) retiring.scheduleAfterCommit(this::publish);
        } else if (owner == Thread.currentThread()) publish();
    }
}
