package cloud.oruto.webview;

import org.jetbrains.annotations.*;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.control.*;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.input.*;
import cloud.oruto.core.widgets.ExternalSurfaceWidget;
import cloud.oruto.spi.external.ExternalSurfaceChannel;
import cloud.oruto.spi.ime.*;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.webview.spi.OsrWebViewEngine;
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
            engine.sendPointerEvent(new PointerEvent(p.pointerId(), p.kind(), p.tool(), p.action(),
                    p.x() - bounds.x(), p.y() - bounds.y(), p.pressure(), p.scrollDeltaX(), p.scrollDeltaY(),
                    p.momentumScroll(), p.button(), p.buttonsMask(), p.modifiersMask(), p.timestampNanos(),
                    p.surfaceGeneration(), p.presentedCommitVersion(), p.predictedScrollEpoch(), p.scrollEpoch()));
            context.stopPropagation();
        });
        onKey(EventPhase.AT_TARGET, this::handleKey);
    }

    /// Attaches both the input and rendering endpoints.
    @Override protected void onMount() {
        super.onMount();
        controller.osr = this;
        engine.attach(channel);
        remove = Objects.requireNonNull(environment().get(WindowHostSession.CURRENT)).observeEmbedding(this::sync);

    }

    /// Synchronizes viewport and keyboard focus after layout.
    private void sync() {
        if (controller.osr != this) return;
        @Nullable var hits = runtime().hitTestSnapshot(runtime().commitVersion());
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        if (entry == null) return;
        if (scale == 0) controller.start();
        var r = entry.worldBounds();
        float next = Objects.requireNonNull(environment().get(WindowHostSession.CURRENT)).surfaceScaleFactor();
        boolean resize = bounds.width() != r.width() || bounds.height() != r.height() || next != scale;
        bounds = r;
        scale = next;
        if (resize && !r.isEmpty()) engine.resize(r.width(), r.height(), next);
        @Nullable var target = runtime().focusManager().currentFocus();
        boolean active = target != null && target.widget() == this;
        if (active != focused) engine.setFocused(focused = active);
    }

    /// Removes all producer endpoints.
    @Override protected void onUnmount() {
        if (remove != null) remove.run();
        super.onUnmount();
        controller.disconnect();
        channel.close();
    }
    /// Updates the browser cursor.
    public void cursorShape(CursorShape value) { style(s -> s.cursor(value)); }
    /// Browser accepts native edits.
    @Override public boolean acceptsEdits() { return true; }
    /// Current preedit status.
    @Override public boolean hasPreedit() { return composing; }
    /// Delivers physical keys exactly once.
    @Override public void handleKey(RoutedEventContext<KeyEvent> context) {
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
    /// Last engine-provided window-relative caret.
    @Override public ImeAnchor imeAnchor() { return anchor; }
}
