package org.glavo.oruto.core.component;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.BringIntoViewParticipant;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes reveal requests through viewports and tracks effective viewport observations.
@NotNullByDefault
final class WidgetBringIntoViewSupport {
    /// Optional bubbling bring-into-view handler.
    private static final PropertyKey<Consumer<BringIntoViewEvent>> BRING_INTO_VIEW = new PropertyKey<>();
    /// Optional effective-viewport visibility listener.
    static final PropertyKey<Consumer<EffectiveViewport>> EFFECTIVE_VIEWPORT_LISTENER = new PropertyKey<>();
    /// Optional lazily created signal for effective-viewport visibility.
    static final PropertyKey<Signal<EffectiveViewport>> EFFECTIVE_VIEWPORT_SIGNAL = new PropertyKey<>();

    /// Static operations on the owning widget.
    private WidgetBringIntoViewSupport() {}

    /// Installs or clears a handler invoked during bubbling [Widget#bringIntoView()] traversal.
    static Widget onBringIntoView(Widget widget, @Nullable Consumer<BringIntoViewEvent> handler) {
        widget.checkMutation();
        widget.store(BRING_INTO_VIEW, handler);
        return widget;
    }

    /// Registers or clears an opt-in callback notified after commit when clipped visibility changes.
    static Widget onEffectiveViewportChanged(Widget widget, @Nullable Consumer<EffectiveViewport> listener) {
        widget.checkMutation();
        widget.store(EFFECTIVE_VIEWPORT_LISTENER, listener);
        if (widget.isMounted()) widget.runtime().syncEffectiveViewportObserver(widget);
        return widget;
    }

    /// Returns a lazily created reactive signal tracking this widget's effective viewport.
    static ReadableSignal<EffectiveViewport> effectiveViewportSignal(Widget widget) {
        @Nullable Signal<EffectiveViewport> signal = widget.property(EFFECTIVE_VIEWPORT_SIGNAL);
        if (signal == null) {
            signal = Signal.of(EffectiveViewport.EMPTY);
            widget.store(EFFECTIVE_VIEWPORT_SIGNAL, signal);
            if (widget.isMounted()) widget.runtime().syncEffectiveViewportObserver(widget);
        }
        return signal;
    }

    /// Executes synchronous bubbling reveal traversal with optional one-shot deferral.
    static void dispatchBringIntoView(Widget widget, BringIntoViewOptions options, boolean allowDefer) {
        if (!widget.isMounted()) throw new IllegalStateException("Detached widget");
        widget.host().checkThread();
        @Nullable LayoutGeometry geo = widget.layoutGeometry();
        if (geo == null) {
            // Allow hidden containers (e.g., collapsed Activity-backed Disclosure) to expand before layout.
            for (@Nullable Widget ancestor = widget.parent; ancestor != null; ancestor = ancestor.parent) {
                @Nullable Consumer<BringIntoViewEvent> handler = ancestor.property(BRING_INTO_VIEW);
                if (handler != null) {
                    Rect fallback = options.targetRect() != null ? options.targetRect() : new Rect(0f, 0f, 0f, 0f);
                    var event = new BringIntoViewEvent(widget, fallback, options);
                    handler.accept(event);
                    if (event.isHandled()) return;
                }
            }
            if (allowDefer) {
                var guard = widget.mountGuard();
                widget.runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) dispatchBringIntoView(widget, options, false);
                });
            }
            return;
        }
        Rect initial = options.targetRect() != null
                ? options.targetRect()
                : new Rect(0f, 0f, geo.logicalBounds().width(), geo.logicalBounds().height());
        var event = new BringIntoViewEvent(widget, initial, options);
        Widget child = widget;
        for (@Nullable Widget ancestor = child.parent; ancestor != null; child = ancestor, ancestor = ancestor.parent) {
            Rect rect = event.targetRect();
            if (child.layoutGeometry() != null) {
                Rect cb = PaintOrder.bounds(child);
                rect = new Rect(rect.x() + cb.x(), rect.y() + cb.y(), rect.width(), rect.height());
            }
            if (ancestor instanceof ScrollableViewport vp) {
                rect = new Rect(
                        rect.x() - (float) vp.scrollTranslationX(),
                        rect.y() - (float) vp.scrollTranslationY(),
                        rect.width(), rect.height());
            }
            event.setTargetRect(rect);
            @Nullable Consumer<BringIntoViewEvent> handler = ancestor.property(BRING_INTO_VIEW);
            if (handler != null) {
                handler.accept(event);
                if (event.isHandled()) return;
            }
            if (ancestor instanceof BringIntoViewParticipant participant) {
                participant.handleBringIntoView(event);
                if (event.isHandled()) return;
            }
        }
    }
}
