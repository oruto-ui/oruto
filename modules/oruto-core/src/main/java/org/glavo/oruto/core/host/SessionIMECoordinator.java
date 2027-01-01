package org.glavo.oruto.core.host;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages native and remote IME editor binding, session fencing, visual anchor updates,
/// surrounding text delivery, and primary text-editing clipboard shortcuts.
@NotNullByDefault
final class SessionIMECoordinator {
    /// Platform host owning the event loop for asynchronous clipboard completions.
    private final PlatformHost host;
    /// Single-writer UI runtime owning focus state.
    private final UIRuntime ui;
    /// Native input method adapter for this surface.
    private final @Nullable IMEInputCapability ime;
    /// Optional native clipboard used by text-editing shortcuts.
    private final @Nullable ClipboardCapability clipboard;
    /// Executes deferred callbacks inside the owning session's guarded input path.
    private final Consumer<Runnable> input;
    /// Reports whether the owning session has begun closing.
    private final BooleanSupplier isClosed;
    /// Reads the latest presented visual pose.
    private final Supplier<PresentedVisualPose> presentation;
    /// Resolves the hit-test snapshot matching a presented pose.
    private final Function<PresentedVisualPose, @Nullable HitTestSnapshot> presentedHits;

    /// Optional browser input method adapter, detached with the last controller.
    private @Nullable IMEInputCapability remoteIME;
    /// Field owning the active composition session.
    private @Nullable TextInputClient editor;
    /// Mode options used to activate the current context.
    private @Nullable IMEInputOptions imeOptions;
    /// Session identity held by active IME callbacks.
    private long imeSession;
    /// Unsubscribe hook for the registered focus listener.
    private @Nullable Runnable focusUnsubscribe;
    /// Suppresses owner IME binding while an owned non-activating popup is open.
    private boolean suspended;

    /// Creates an IME and text-shortcut coordinator for a single window or popup session.
    SessionIMECoordinator(PlatformHost host, UIRuntime ui, @Nullable IMEInputCapability ime,
                          @Nullable ClipboardCapability clipboard, Consumer<Runnable> input,
                          BooleanSupplier isClosed, Supplier<PresentedVisualPose> presentation,
                          Function<PresentedVisualPose, @Nullable HitTestSnapshot> presentedHits) {
        this.host = host;
        this.ui = ui;
        this.ime = ime;
        this.clipboard = clipboard;
        this.input = input;
        this.isClosed = isClosed;
        this.presentation = presentation;
        this.presentedHits = presentedHits;
    }

    /// Whether this surface supplied an IME adapter independent of remote input.
    boolean hasNativeIME() {
        return ime != null;
    }

    /// Registers focus tracking and deactivates any initial native IME state.
    void initialize() {
        if (ime != null) {
            focusUnsubscribe = ui.focusManager().addFocusListener(this::syncEditor);
            ime.setActive(false, IMEInputMode.TEXT);
        }
    }

    /// Detaches the focus listener during constructor rollback.
    void detachFocusListener() {
        if (focusUnsubscribe != null) {
            focusUnsubscribe.run();
            focusUnsubscribe = null;
        }
    }

    /// Installs or removes a remote IME adapter without affecting native clipboard ownership.
    void setRemoteIME(@Nullable IMEInputCapability remote) {
        if (remoteIME != null) disconnectEditor(remoteIME);
        remoteIME = remote;
        if (ime == null) {
            detachFocusListener();
            if (remoteIME != null) {
                focusUnsubscribe = ui.focusManager().addFocusListener(this::syncEditor);
            }
        }
        if (remoteIME == null && ime == null) editor = null;
        if (remoteIME != null) {
            if (editor != null && editor == focusedEditor()) connectEditor(remoteIME, editor, imeSession);
            else syncEditor();
            if (editor != null) remoteIME.updateAnchor(visualAnchor(editor, presentation.get()));
        }
    }

    /// Synchronizes IME state, surrounding text, and anchor geometry after a logical commit.
    void onCommit(PresentedVisualPose visual) {
        if (ime == null && remoteIME == null) return;
        syncEditor();
        if (editor != null) {
            if (ime != null && imeOptions != null && imeOptions.mode() != IMEInputMode.PASSWORD
                    && !editor.isPassword() && ime.needsSurroundingText()) {
                editor.supplySurroundingText(ime);
            }
            updateAnchor(editor, visual);
        }
    }

    /// Follows independent visual pose updates without scheduling a logical commit.
    void onVisualPoseChanged(PresentedVisualPose visual) {
        if (ime == null && remoteIME == null) return;
        syncEditor();
        if (editor != null) updateAnchor(editor, visual);
    }

    /// Only an enabled field in the current modal scope may accept native edits.
    @Nullable TextInputClient focusedEditor() {
        @Nullable var target = ui.focusManager().currentFocus();
        @Nullable var hits = ui.lastHitTestSnapshot();
        return target != null && target.widget() instanceof TextInputClient field && hits != null
                && !hits.isBlocked(target.widget(), null, ui.visualPose()) && field.acceptsEdits() ? field : null;
    }

    /// Focused text input client in the current modal scope, including read-only fields for copy and select-all.
    private @Nullable TextInputClient focusedShortcutClient() {
        @Nullable var target = ui.focusManager().currentFocus();
        @Nullable var hits = ui.lastHitTestSnapshot();
        return target != null && target.widget() instanceof TextInputClient field && hits != null
                && field.supportsHostClipboardShortcuts()
                && target.widget().isMounted() && !hits.isBlocked(target.widget(), null, ui.visualPose()) ? field : null;
    }

    /// Suspends or resumes IME binding on this session without changing focused widget state.
    void setSuspended(boolean value) {
        if (suspended == value) return;
        suspended = value;
        syncEditor();
    }

    /// Disconnects the old listener before cancellation can send synchronous messages.
    void syncEditor() {
        if (ime == null && remoteIME == null) return;
        @Nullable TextInputClient next = isClosed.getAsBoolean() || suspended ? null : focusedEditor();
        @Nullable var options = next == null ? null : next.imeInputOptions();
        if (editor == next && (next == null || Objects.equals(options, imeOptions) && next.sessionId() == imeSession)) {
            return;
        }
        if (editor != null) {
            if (ime != null) disconnectEditor(ime);
            if (remoteIME != null) disconnectEditor(remoteIME);
        }
        editor = next;
        imeOptions = options;
        if (next == null) return;

        long connection = next.sessionId();
        imeSession = connection;
        if (ime != null) connectEditor(ime, next, connection);
        if (remoteIME != null) connectEditor(remoteIME, next, connection);
    }

    /// Cancels only after detaching callbacks from the previous editor.
    private static void disconnectEditor(IMEInputCapability adapter) {
        adapter.setListener(null);
        adapter.cancelComposition();
        adapter.setActive(false, IMEInputMode.TEXT);
    }

    /// Rejects edits that outlive the focused editor session.
    private void connectEditor(IMEInputCapability adapter, TextInputClient next, long connection) {
        adapter.setListener(event -> input.accept(() -> {
            if (next == focusedEditor() && next.sessionId() == connection) next.applyIMEEvent(event);
        }));
        adapter.setActive(true, Objects.requireNonNull(imeOptions));
        if (next instanceof Widget widget && widget.layoutGeometry() != null && ui.lastHitTestSnapshot() != null
                && ui.lastHitTestSnapshot().entry(widget, null) != null) {
            adapter.updateAnchor(visualAnchor(next, presentation.get()));
        }
    }

    /// Resolves both native and remote insertion rectangles against the same displayed pose.
    private void updateAnchor(TextInputClient client, PresentedVisualPose visual) {
        var anchor = visualAnchor(client, visual);
        if (ime != null) ime.updateAnchor(anchor);
        if (remoteIME != null) remoteIME.updateAnchor(anchor);
    }

    /// Editor geometry already includes layout and scroll translations in viewport units.
    private IMEAnchor visualAnchor(TextInputClient client, PresentedVisualPose visual) {
        var anchor = client.imeAnchor();
        @Nullable var hits = presentedHits.apply(visual);
        if (hits == null || !hits.hasVisualTransforms() || !(client instanceof Widget widget)) return anchor;
        var target = anchor.targetClauseLogical();
        return new IMEAnchor(target.isEmpty() ? target : hits.projectBounds(widget, target, visual.pose()),
                hits.projectBounds(widget, anchor.caretLogical(), visual.pose()), anchor.orientation());
    }

    /// Retains the source selection until the platform accepts the copy.
    boolean handleShortcut(KeyEvent event) {
        if (event.action() == KeyAction.UP) return false;
        @Nullable TextInputClient field = focusedShortcutClient();
        if (field == null || field.hasPreedit() || !(field instanceof Widget widget)) return false;
        if (event.modifiersMask() != widget.environment().get(Environment.PRIMARY_MODIFIER_MASK)) return false;
        boolean cutOrPaste = event.physicalKey() == PhysicalKey.X || event.physicalKey() == PhysicalKey.V;
        if (cutOrPaste && !field.acceptsEdits()) return field.isReadOnly();
        @Nullable String text = field.plainText();
        if (text == null) return false;
        int start = field.selectionStartUTF16(), end = field.selectionEndUTF16();
        long revision = field.editRevision(), connection = field.sessionId();
        switch (event.physicalKey()) {
            case A -> {
                field.select(0, text.length());
                return true;
            }
            case C, X -> {
                if (clipboard == null) return false;
                if (!field.isPassword() && start < end) {
                    clipboard.write(DataTransfer.ofText(text.substring(start, end)));
                    if (event.physicalKey() == PhysicalKey.X) {
                        paste(field, connection, revision, start, end, "");
                    }
                }
            }
            case V -> {
                if (clipboard == null) return false;
                clipboard.readAsync().thenAccept(data -> {
                    @Nullable String pasted = data.getText();
                    if (pasted != null) host.eventLoop().post(() ->
                            input.accept(() -> paste(field, connection, revision, start, end, pasted)));
                });
            }
            default -> { return false; }
        }
        return true;
    }

    /// Rejects clipboard completions after an intervening edit, selection change or focus loss.
    private void paste(TextInputClient field, long connection, long revision, int start, int end, String value) {
        if (focusedEditor() != field) return;
        String normalized = field.stripsNewlinesOnPaste()
                ? value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ')
                : value;
        field.applyClipboardReplacement(connection, revision, start, end, normalized);
    }

    /// Detaches focus listeners and cancels active native or remote IME adapters during teardown.
    void close(boolean surfaceClosed) {
        if (ime == null && remoteIME == null) return;
        detachFocusListener();
        if (remoteIME != null) disconnectEditor(remoteIME);
        if (ime != null && !surfaceClosed) disconnectEditor(ime);
        editor = null;
    }
}
