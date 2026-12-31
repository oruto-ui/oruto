package org.glavo.oruto.media;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.style.PseudoState;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;

import static org.glavo.oruto.media.MediaControlsWidget.*;

/// Shared pointer, keyboard and semantic actions for playback controls.
@NotNullByDefault
public final class MediaControlsBehavior implements ControlBehavior<MediaControlsWidget> {
    /// Creates a stateless command handler.
    public MediaControlsBehavior() {}

    /// Buttons can yield to a scroll gesture. The two sliders own their entire drag.
    @Override public void pointer(MediaControlsWidget c, RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.action() != PointerAction.DOWN && e.action() != PointerAction.MOVE
                && e.action() != PointerAction.UP && e.action() != PointerAction.CANCEL) return;
        @Nullable var part = cx.targetPartId();
        if (e.action() == PointerAction.DOWN) {
            if (part == null || c.armed != null || e.button() > 1 || c.player().isClosed()) return;
            if (part == SEEK_BAR && !seekable(c)) return;
            c.runtime().focusManager().requestFocus(new FocusTarget(c, part), false);
            c.runtime().inputDispatcher().setPointerCapture(e.pointerId(), c, part,
                    part == SEEK_BAR || part == VOLUME_BAR ? PointerCaptureMode.EXCLUSIVE : PointerCaptureMode.INTERRUPTIBLE);
            c.pointer = e.pointerId();
            c.armed = part;
            c.setPartPseudoState(part, PseudoState.PRESSED, true);
        }
        part = c.armed;
        if (part == null || c.pointer != e.pointerId()) return;
        var snapshot = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
        @Nullable var hit = snapshot.entry(c, part);
        boolean cancel = e.action() == PointerAction.CANCEL || hit == null || c.player().isClosed();
        if (!cancel && hit != null && (part == SEEK_BAR || part == VOLUME_BAR)) {
            var box = hit.worldBounds();
            float ratio = Math.clamp((e.x() - box.x()) / Math.max(1, box.width()), 0f, 1f);
            if (part == VOLUME_BAR) volume(c, ratio);
            else if (seekable(c)) {
                c.preview = Duration.ofNanos(Math.round(seconds(c.player().duration().peek()) * ratio * 1e9));
                c.markDirty(DirtyDomain.PAINT);
                c.markDirty(DirtyDomain.SEMANTICS);
            }
        }
        if (cancel || e.action() == PointerAction.UP) {
            @Nullable var target = c.preview;
            c.preview = null;
            c.armed = null;
            c.runtime().inputDispatcher().releasePointerCapture(c.pointer);
            c.setPartPseudoState(part, PseudoState.PRESSED, false);
            if (cancel || hit == null) return;
            if (part == SEEK_BAR && target != null && seekable(c)) c.player().seekTo(target);
            else if (hit.worldBounds().intersect(hit.clipBounds()).contains(e.x(), e.y())) activate(c, part);
        }
    }

    /// Seconds including the fractional component.
    static double seconds(Duration value) { return value.getSeconds() + value.getNano() * 1e-9; }

    /// A finite timeline is required for scrubbing.
    private static boolean seekable(MediaControlsWidget c) {
        return c.player().capabilities().seeking() && c.player().duration().peek().isPositive();
    }

    /// Raising gain restores audible output.
    private static void volume(MediaControlsWidget c, float value) {
        c.player().volume(value);
        if (value > 0 && c.player().muted().peek()) c.player().muted(false);
    }

    /// Handles the transport commands shared by all input modalities.
    private static boolean activate(MediaControlsWidget c, PartId part) {
        var p = c.player();
        if (part == PLAY_PAUSE) {
            if (p.state().peek() == MediaState.ENDED && seekable(c)) p.seekTo(Duration.ZERO);
            p.togglePlayPause();
        }
        else if (part == MUTE) p.muted(!p.muted().peek());
        else if (part == RATE && p.capabilities().variablePlaybackRate()) c.cycleRate();
        else if ((part == STEP_FORWARD || part == STEP_BACK) && c.showSteps && p.capabilities().frameStepping()) {
            if (p.state().peek().isActive()) p.pause();
            else return p.stepFrame(part == STEP_FORWARD ? 1 : -1);
        } else if (part == FULLSCREEN && c.fullscreen != null) c.fullscreen.run();
        else return false;
        return true;
    }

    /// Handles shortcuts from any focused part.
    @Override public void key(MediaControlsWidget c, RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (e.action() != KeyAction.DOWN || (e.modifiersMask() & (KeyEvent.CTRL | KeyEvent.META | KeyEvent.ALT)) != 0
                || c.player().isClosed()) return;
        boolean handled = switch (e.physicalKey()) {
            case K, SPACE -> activate(c, PLAY_PAUSE);
            case ENTER -> cx.targetPartId() != null && activate(c, cx.targetPartId());
            case M -> activate(c, MUTE);
            case LEFT, RIGHT -> perform(c, SEEK_BAR, e.physicalKey() == PhysicalKey.RIGHT
                    ? SemanticAction.INCREMENT : SemanticAction.DECREMENT, null);
            case UP, DOWN -> perform(c, VOLUME_BAR, e.physicalKey() == PhysicalKey.UP
                    ? SemanticAction.INCREMENT : SemanticAction.DECREMENT, null);
            case HOME, END -> perform(c, SEEK_BAR, SemanticAction.SET_VALUE,
                    e.physicalKey() == PhysicalKey.HOME ? 0 : seconds(c.player().duration().peek()));
            case COMMA, PERIOD -> c.player().state().peek() == MediaState.PAUSED
                    && activate(c, e.physicalKey() == PhysicalKey.COMMA ? STEP_BACK : STEP_FORWARD);
            default -> false;
        };
        if (handled) cx.preventDefault();
    }

    /// Slider values use seconds and percentage units.
    @Override public boolean perform(MediaControlsWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
        if (part == null || c.player().isClosed()) return false;
        if (action == SemanticAction.CLICK) return activate(c, part);
        boolean time = part == SEEK_BAR;
        if (time ? !seekable(c) : part != VOLUME_BAR) return false;
        double now = time ? seconds(c.displayedPosition()) : c.player().volume().peek() * 100;
        double step = time ? seconds(c.step) : 5;
        double next = switch (action) {
            case INCREMENT -> now + step;
            case DECREMENT -> now - step;
            case SET_VALUE -> arg instanceof Number n ? n.doubleValue() : Double.NaN;
            default -> Double.NaN;
        };
        if (!Double.isFinite(next)) return false;
        if (time) c.player().seekTo(Duration.ofNanos(Math.round(next * 1e9)));
        else volume(c, (float) next / 100);
        return true;
    }
}
