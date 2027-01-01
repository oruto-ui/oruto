package org.glavo.oruto.core.host;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves Back requests through popups, overlays and nested navigation handlers.
@NotNullByDefault
final class SessionBackNavigation {
    /// Routes Back to the most recently opened eligible window.
    private static final SharedCapabilitySubscription<SystemBackCapability, Supplier<@Nullable Boolean>> BACK_SUBS =
            new SharedCapabilitySubscription<>(group -> () -> {
                for (var action : group.reversed()) {
                    @Nullable var handled = action.get();
                    if (handled != null) return handled;
                }
                return false;
            }, (back, listener) -> back.setBackHandler(
                    listener == null ? null : () -> Boolean.TRUE.equals(listener.get())));

    /// Session whose focus and surface state determine whether to handle Back.
    private final WindowHostSession session;
    /// UI writer receiving synthetic Escape events.
    private final UIRuntime ui;
    /// Application navigation handler invoked after transient surfaces decline Back.
    private @Nullable BooleanSupplier backHandler;
    /// Nested navigation handlers in registration order.
    private final List<BooleanSupplier> backStack = new ArrayList<>();

    /// Creates an empty handler stack.
    SessionBackNavigation(WindowHostSession session) {
        this.session = session;
        this.ui = session.runtime();
    }

    /// Observes the platform Back capability until the window unsubscribes.
    void attach(EffectScope subscriptions) {
        @Nullable var back = session.platformHost().queryCapability(SystemBackCapability.class);
        if (back != null) subscriptions.onDispose(BACK_SUBS.observe(back, this::systemBack));
    }

    /// Clears the session-local Back handler after teardown finishes.
    void clearBackHandler() {
        backHandler = null;
        backStack.clear();
    }

    /// Installs or clears the application Back action.
    void setBackHandler(@Nullable BooleanSupplier handler) {
        backHandler = handler;
    }

    /// Each registration owns a distinct removable entry, even for repeated handlers.
    Runnable pushBackHandler(BooleanSupplier handler) {
        BooleanSupplier entry = Objects.requireNonNull(handler)::getAsBoolean;
        backStack.add(entry);
        return () -> backStack.remove(entry);
    }

    /// Returns null for an ineligible window and false to delegate to the OS without trying another window.
    private @Nullable Boolean systemBack() {
        return dispatchBack(false);
    }

    /// Offers Back to the frontmost eligible target before the application fallback.
    @Nullable Boolean dispatchBack(boolean fromEventBatch) {
        if (session.isClosed() || !session.isSurfaceActive()) return null;
        if (!fromEventBatch && ui.currentPhase() != CommitPhase.IDLE) return null;
        if (session.dismissPopup()) return true;
        if (!fromEventBatch && !session.isWindowFocused()) return null;
        if (!fromEventBatch) {
            @Nullable var frame = ui.lastHitTestSnapshot();
            if (frame != null && !frame.overlays().isEmpty() && shouldSendEscape()) {
                var escape = new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE,
                        LogicalKey.named(PhysicalKey.ESCAPE), null, false, null, 0, session.platformHost().nanoTime());
                if (ui.inputDispatcher().dispatchConsumed(escape)) return true;
            }
        }
        // A handler may unmount a subtree or register another handler during dispatch.
        for (var entry : List.copyOf(backStack).reversed()) {
            if (backStack.contains(entry) && entry.getAsBoolean()) return true;
        }
        return backHandler != null && backHandler.getAsBoolean();
    }

    /// Only the overlay receiving the key can defer dismissal to the Back stack.
    private boolean shouldSendEscape() {
        @Nullable var focus = ui.focusManager().currentFocus();
        for (@Nullable Widget node = focus == null ? null : focus.widget(); node != null; node = node.parent()) {
            if (node.isOverlay()) return node.isEscapeOnBackEnabled();
        }
        return true;
    }
}
