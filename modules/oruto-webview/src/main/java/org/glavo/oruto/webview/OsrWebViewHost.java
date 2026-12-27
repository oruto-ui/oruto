package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.ExternalSurfaceWidget;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.webview.spi.OsrWebViewEngine;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/// Focusable offscreen browser and versioned IME client.
@NotNullByDefault
@SuppressWarnings("exports")
public final class OsrWebViewHost extends ExternalSurfaceWidget implements TextInputClient {
    /// Unique editor sessions across remounts.
    private static final AtomicLong IDS = new AtomicLong();
    /// Connection identity.
    private final long session = IDS.incrementAndGet();
    /// Current document revision and last transaction.
    private long revision, sequence = -1;
    /// Engine callbacks.
    private final WebViewController controller;
    /// Live browser.
    private final OsrWebViewEngine engine;
    /// Placement observer.
    private @Nullable Runnable remove;
    /// Last published geometry.
    private Rect bounds = Rect.EMPTY;
    /// Current pixel scale.
    private float scale;
    /// Focus and composition flags.
    private boolean focused, composing;
    /// Active drag pointer captured by this browser surface, or -1.
    private int dragPointer = -1;
    /// True after {@link #onUnmount()} detaches the host from the UI thread.
    private volatile boolean unmounted;
    /// Owner UI thread recorded during mount for synchronous same-thread cursor updates.
    private volatile @Nullable Thread uiThread;
    /// UI executor captured during mount for safe off-thread cursor updates.
    private volatile @Nullable java.util.concurrent.Executor uiExecutor;
    /// Candidate placement.
    ImeAnchor anchor = new ImeAnchor(Rect.EMPTY, Rect.EMPTY, ImeTextOrientation.HORIZONTAL);

    /// Connects input to a private mailbox.
    OsrWebViewHost(WebViewController controller, OsrWebViewEngine engine) {
        super(new ExternalSurfaceChannel());
        this.controller = controller;
        this.engine = engine;
        focusable(true);
        onPointer(EventPhase.AT_TARGET, context -> {
            var p = context.event();
            if (p.action() == PointerAction.DOWN && p.button() == 1 && dragPointer == -1) {
                dragPointer = p.pointerId();
                runtime().inputDispatcher().setPointerCapture(dragPointer, this, null);
            } else if ((p.action() == PointerAction.CANCEL
                    || (p.action() == PointerAction.UP && (p.buttonsMask() == 0 || p.button() == 1)))
                    && p.pointerId() == dragPointer) {
                runtime().inputDispatcher().releasePointerCapture(dragPointer);
                dragPointer = -1;
            }
            engine.sendPointerEvent(new PointerEvent(p.pointerId(), p.kind(), p.tool(), p.action(),
                    p.x() - bounds.x(), p.y() - bounds.y(), p.pressure(), p.scrollDeltaX(), p.scrollDeltaY(),
                    p.scrollSource(), p.scrollPhase(), p.preciseScroll(), p.momentumScroll(),
                    p.button(), p.buttonsMask(), p.modifiersMask(), p.timestampNanos(),
                    p.surfaceGeneration(), p.presentedCommitVersion(), p.predictedScrollEpoch(), p.scrollEpoch(),
                    p.gestureScale(), p.gestureRotationRadians()));
            context.stopPropagation();
        });
        onKey(EventPhase.AT_TARGET, this::handleKey);
    }

    /// Attaches both the input and rendering endpoints.
    @Override protected void onMount() {
        super.onMount();
        unmounted = false;
        uiThread = Thread.currentThread();
        uiExecutor = environment().get(org.glavo.oruto.core.environment.Environment.UI_EXECUTOR);
        controller.osr = this;
        var window = Objects.requireNonNull(environment().get(WindowHostSession.CURRENT));
        @Nullable var views = window.nativeViews();
        engine.attach(channel, views == null ? 0 : views.parentNativeHandle());
        remove = window.observeEmbedding(this::sync);
    }

    /// Synchronizes viewport and keyboard focus after layout.
    private void sync() {
        if (controller.osr != this) return;
        @Nullable var hits = runtime().hitTestSnapshot(runtime().commitVersion());
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        if (entry == null) return;
        boolean initial = scale == 0;
        var r = entry.worldBounds();
        float next = Objects.requireNonNull(environment().get(WindowHostSession.CURRENT)).surfaceScaleFactor();
        boolean resize = bounds.width() != r.width() || bounds.height() != r.height() || next != scale;
        bounds = r;
        scale = next;
        if (resize && !r.isEmpty()) engine.resize(r.width(), r.height(), next);
        if (initial) controller.start();
        @Nullable var target = runtime().focusManager().currentFocus();
        boolean active = target != null && target.widget() == this;
        if (active != focused) engine.setFocused(focused = active);
    }

    /// Removes all producer endpoints.
    @Override protected void onUnmount() {
        unmounted = true;
        if (remove != null) {
            remove.run();
            remove = null;
        }
        if (dragPointer >= 0) {
            runtime().inputDispatcher().releasePointerCapture(dragPointer);
            dragPointer = -1;
        }
        uiThread = null;
        uiExecutor = null;
        super.onUnmount();
        controller.disconnect();
        channel.close();
    }
    /// Updates the browser cursor synchronously on the UI thread, or marshals from worker threads.
    public void cursorShape(CursorShape value) {
        if (unmounted) return;
        @Nullable Thread owner = uiThread;
        if (owner != Thread.currentThread()) {
            if (owner == null) return;
            @Nullable var exec = uiExecutor;
            if (exec != null) {
                exec.execute(() -> {
                    if (!unmounted && isMounted()) style(s -> s.cursor(value));
                });
            }
            return;
        }
        if (!isMounted()) {
            style(s -> s.cursor(value));
            return;
        }
        var phase = runtime().currentPhase();
        if (phase == org.glavo.oruto.core.CommitPhase.IDLE
                || phase == org.glavo.oruto.core.CommitPhase.EVENT_BATCH
                || phase == org.glavo.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
            style(s -> s.cursor(value));
            return;
        }
        @Nullable var exec = uiExecutor;
        if (exec != null) {
            exec.execute(() -> {
                if (!unmounted && isMounted()) style(s -> s.cursor(value));
            });
        }
    }
    /// Browser accepts native edits.
    @Override public boolean acceptsEdits() { return true; }
    /// Current preedit status.
    @Override public boolean hasPreedit() { return composing; }
    /// Delivers physical keys exactly once while letting Tab traverse focus without getting stuck.
    @Override public void handleKey(RoutedEventContext<KeyEvent> context) {
        if (context.event().physicalKey() == PhysicalKey.TAB) return;
        engine.sendKeyEvent(context.event());
        context.preventDefault();
    }
    /// Cancels transient input on blur.
    @Override public void focusLost() { composing = focused = false; engine.setFocused(false); }
    /// Input connection.
    @Override public long sessionId() { return session; }
    /// Committed edit revision.
    @Override public long editRevision() { return revision; }
    /// Forwards preedit and commit events.
    @Override public void applyImeEvent(ImeEvent event) {
        composing = event.kind() == ImeEventKind.START_COMPOSITION || event.kind() == ImeEventKind.UPDATE_PREEDIT;
        if (event.kind() == ImeEventKind.COMMIT) revision++;
        engine.sendImeEvent(event);
    }
    /// Rejects stale transactions before touching the engine.
    @Override public EditApplyResult applyTextEdit(TextEditTransaction tx) {
        if (tx.sessionId() != session) return EditApplyResult.REJECTED_INVALID_SESSION;
        if (tx.opSequence() <= sequence) return EditApplyResult.DUPLICATE_IGNORED;
        if (tx.baseEditRevision() != revision) return EditApplyResult.REJECTED_STALE;
        sequence = tx.opSequence();
        applyImeEvent(new ImeEvent(ImeEventKind.COMMIT, tx.commitText(), tx.replaceStartUtf16(),
                tx.replaceEndUtf16(), List.of(), tx.newSelectionStart(), tx.newSelectionEnd()));
        if (!tx.preeditText().isEmpty()) applyImeEvent(new ImeEvent(ImeEventKind.UPDATE_PREEDIT,
                tx.preeditText(), -1, -1, List.of(), 0, 0));
        return EditApplyResult.APPLIED;
    }
    /// Last engine-provided caret translated into window coordinates.
    @Override public ImeAnchor imeAnchor() {
        var caret = anchor.caretLogical();
        var clause = anchor.targetClauseLogical();
        return new ImeAnchor(
                clause.isEmpty() ? Rect.EMPTY : new Rect(bounds.x() + clause.x(), bounds.y() + clause.y(), clause.width(), clause.height()),
                caret.isEmpty() ? Rect.EMPTY : new Rect(bounds.x() + caret.x(), bounds.y() + caret.y(), caret.width(), caret.height()),
                anchor.orientation());
    }
}
