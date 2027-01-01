package org.glavo.oruto.core.host;

import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.DeviceNavigationBindings;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.spi.surface.CursorCapability;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Synchronizes controller navigation, input modality and native cursor feedback.
@NotNullByDefault
final class SessionControllerAndCursorCoordinator {
    /// Owner of presentation snapshots and pointer lock.
    private final WindowHostSession session;
    /// Runtime receiving pointer and navigation events.
    private final UIRuntime ui;
    /// Publishes modality changes before notifying application listeners.
    private final SessionEnvironmentCoordinator envCoordinator;
    /// Tracks the editor anchor in the same visual pose as the cursor.
    private final SessionIMECoordinator imeCoordinator;
    /// Window-local controller state.
    final ControllerRouter router;
    /// Registry mapping device channels to navigation groups.
    final DeviceNavigationBindings navigationBindings;
    /// Optional feedback for hover-capable pointers.
    private final @Nullable CursorCapability cursor;
    /// Reactive snapshot of connected local and mirror controllers.
    private final Signal<@Unmodifiable List<ControllerInfo>> connectedControllersSignal = Signal.of(List.of());
    /// Ticker lifetime survives root replacement.
    private final EffectScope controllerScope = new EffectScope();
    /// Last composition sample used for native cursor and editor feedback.
    private PresentedVisualPose feedback = PresentedVisualPose.EMPTY;
    /// Last non-touch sample inside the surface, for stationary pointers during commits.
    private @Nullable PointerEvent hover;
    /// Most recent shape sent to the surface.
    private CursorShape lastCursor = CursorShape.DEFAULT;
    /// Hides the mouse cursor automatically while {@link InputModality#GAMEPAD} is active.
    private boolean hideCursorInGamepadMode = true;
    /// Current prompt mode.
    private InputModality modality = InputModality.MOUSE_KEYBOARD;
    /// Active device glyphs.
    private ControllerGlyphStyle glyphs = ControllerGlyphStyle.GENERIC;
    /// Application prompt observers.
    private final java.util.List<Consumer<InputModality>> modalityListeners = new java.util.ArrayList<>();

    /// Binds the controller router and group registry to the session's writer.
    SessionControllerAndCursorCoordinator(WindowHostSession session, @Nullable CursorCapability cursor,
                                          SessionEnvironmentCoordinator environment, SessionIMECoordinator ime) {
        this.session = session;
        this.ui = session.runtime();
        this.cursor = cursor;
        this.envCoordinator = environment;
        this.imeCoordinator = ime;
        router = new ControllerRouter(session);
        navigationBindings = new DeviceNavigationBindings(ui::checkThread, this::onNavigationBindingsChanged);
    }

    /// Enables repeated navigation only for sessions accepting controller input.
    void attachTicker(ControllerSelectionPolicy policy) {
        if (policy != ControllerSelectionPolicy.disabled()) ui.addTicker(controllerScope, router);
    }

    /// Ends the ticker lifetime, including on failed session setup.
    void detachTicker() {
        controllerScope.close();
    }

    /// Copies prompt state before the popup's first mount without notifying listeners.
    void inheritModality(SessionControllerAndCursorCoordinator parent) {
        modality = parent.modality;
        glyphs = parent.glyphs;
    }

    /// Re-evaluates hover after a new commit, even if the pointer did not move.
    void onCommit(PresentedVisualPose visual) {
        if (hover != null) {
            ui.inputDispatcher().refreshHover(hover.x(), hover.y(), hover.kind(), session.platformHost().nanoTime(),
                    session.presentedHits(visual), visual.pose());
        }
        feedback = visual;
        syncCursor(visual);
        imeCoordinator.onCommit(visual);
    }

    /// Updates native feedback after routing one pointer sample.
    void onPointer(PointerEvent sample, PresentedVisualPose visual) {
        if (sample.kind() != PointerKind.TOUCH) {
            hover = sample.action() == PointerAction.LEAVE || sample.action() == PointerAction.CANCEL ? null : sample;
            if (feedback == visual) syncCursor(visual);
        }
        syncVisualFeedback(visual);
    }

    /// Forgets the pointer location on focus loss or modal blocking.
    void clearHover() {
        hover = null;
    }

    /// Releases the last presentation snapshot at shutdown.
    void clearFeedback() {
        feedback = PresentedVisualPose.EMPTY;
    }

    /// Follows independent frames at existing UI synchronization points, without posting a commit.
    void syncVisualFeedback(PresentedVisualPose visual) {
        if (feedback == visual) return;
        feedback = visual;
        syncCursor(visual);
        imeCoordinator.onVisualPoseChanged(visual);
    }

    /// Capture wins over geometry until release; gamepad mode hides the cursor when enabled.
    private void syncCursor(PresentedVisualPose visual) {
        if (cursor == null || session.isPointerLocked()) return;
        CursorShape next;
        if (hideCursorInGamepadMode && modality == InputModality.GAMEPAD) {
            next = CursorShape.NONE;
        } else {
            next = CursorShape.DEFAULT;
            var drag = ui.dragManager();
            if (drag.isDragging().peek()) {
                next = drag.activeEffect().toCursorShape();
            } else {
                @Nullable var hits = session.presentedHits(visual);
                if (hover != null && hits != null) {
                    @Nullable var capture = ui.inputDispatcher().capturedTarget(hover.pointerId());
                    @Nullable var entry = capture == null
                            ? hits.hitTest(hover.x(), hover.y(), hover.kind(), visual.pose())
                            : hits.entry(capture.widget(), capture.partId());
                    if (entry != null && entry.widget().isMounted() && entry.mountId().equals(entry.widget().mountId())) {
                        next = entry.widget().cursorShape(entry.partId(), entry.disabled(), capture != null);
                    }
                }
            }
        }
        if (next != lastCursor) {
            cursor.setCursor(next);
            lastCursor = next;
        }
    }

    /// Reapplies the hovered cursor after releasing pointer lock.
    void restoreCursor() {
        if (cursor == null) return;
        lastCursor = CursorShape.DEFAULT;
        cursor.setCursor(lastCursor);
        syncCursor(session.presentation());
    }

    /// Synchronizes group ring styles and clears detached cursors when bindings change.
    private void onNavigationBindingsChanged(@Nullable NavigationGroupId group) {
        if (group != null) {
            var fm = ui.focusManager();
            fm.setGroupRingStyle(group, navigationBindings.ringStyle(group));
            if (!navigationBindings.hasBindingsFor(group)) {
                fm.clearGroupCursor(group);
            }
        }
        router.onBindingsChanged();
    }

    /// Observes connected local and mirror devices.
    ReadableSignal<@Unmodifiable List<ControllerInfo>> connectedControllersSignal() {
        return connectedControllersSignal;
    }

    /// Publishes only changes to the controller snapshot.
    void syncConnectedControllers(@Unmodifiable List<ControllerInfo> next) {
        if (!connectedControllersSignal.peek().equals(next)) connectedControllersSignal.set(next);
    }

    /// Most recent input family.
    InputModality inputModality() { return modality; }
    /// Active controller prompt family.
    ControllerGlyphStyle controllerGlyphStyle() { return glyphs; }
    /// Subscribes to prompt changes including active glyph changes.
    Runnable addInputModalityListener(Consumer<InputModality> listener) {
        java.util.Objects.requireNonNull(listener, "listener");
        modalityListeners.add(listener);
        return () -> modalityListeners.remove(listener);
    }

    /// Returns whether the mouse cursor is automatically hidden in {@link InputModality#GAMEPAD} mode.
    boolean hideCursorInGamepadMode() { return hideCursorInGamepadMode; }
    /// Enables or disables automatic cursor hiding in {@link InputModality#GAMEPAD} mode.
    void setHideCursorInGamepadMode(boolean enabled) {
        if (hideCursorInGamepadMode == enabled) return;
        hideCursorInGamepadMode = enabled;
        syncCursor(session.presentation());
    }
    /// Publishes prompt changes in the current event batch and updates cursor visibility immediately.
    void modality(InputModality next, @Nullable ControllerGlyphStyle style) {
        if (next == modality && (style == null || style == glyphs)) return;
        modality = next;
        if (style != null) glyphs = style;
        if (next != InputModality.GAMEPAD) router.reset();
        envCoordinator.updateModality(next, glyphs);
        syncCursor(session.presentation());
        if (!modalityListeners.isEmpty()) {
            for (var listener : java.util.List.copyOf(modalityListeners)) {
                listener.accept(next);
            }
        }
    }
    /// Stops repeated navigation before closing surfaces.
    void detachControllers(SessionMirrorCoordinator mirrors, ControllerSubscriptions pads, boolean owner) {
        router.reset();
        router.clearSlots();
        mirrors.detachRemotePads(owner);
        controllerScope.close();
        pads.remove(router);
        if (!connectedControllersSignal.peek().isEmpty()) {
            connectedControllersSignal.set(List.of());
        }
    }
}
