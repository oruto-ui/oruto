package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.UITaskContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for stale-while-loading {@link TransitionSwitchWidget}.
@NotNullByDefault
public final class TransitionSwitch<K, D extends @Nullable Object> extends AbstractWidgetSpec<TransitionSwitch<K, D>> {
    /// Reactive branch selector.
    private final ReadableSignal<K> selector;
    /// Background loader producing data for each key.
    private final BiFunction<? super K, UITaskContext, ? extends D> loader;
    /// UI-thread branch builder invoked once loading succeeds.
    private final BiFunction<? super K, ? super D, ? extends WidgetSpec> builder;
    /// Optional external controller.
    private final @Nullable TransitionSwitchController controller;
    /// Optional placeholder displayed before the first load completes.
    private final @Nullable Supplier<? extends WidgetSpec> initialLoading;
    /// Optional non-blocking overlay layered above live content while loading.
    private final @Nullable Supplier<? extends WidgetSpec> pendingOverlay;
    /// Optional error fallback builder.
    private final @Nullable BiFunction<? super K, Throwable, @Nullable WidgetSpec> errorHandler;
    /// Optional progress delivery policy.
    private final @Nullable ProgressDeliveryPolicy progressPolicy;
    /// Whether superseding or cancelling a transition interrupts its worker thread.
    private final boolean interruptOnCancel;

    /// Full immutable constructor.
    private TransitionSwitch(
            WidgetModifiers modifiers,
            ReadableSignal<K> selector,
            BiFunction<? super K, UITaskContext, ? extends D> loader,
            BiFunction<? super K, ? super D, ? extends WidgetSpec> builder,
            @Nullable TransitionSwitchController controller,
            @Nullable Supplier<? extends WidgetSpec> initialLoading,
            @Nullable Supplier<? extends WidgetSpec> pendingOverlay,
            @Nullable BiFunction<? super K, Throwable, @Nullable WidgetSpec> errorHandler,
            @Nullable ProgressDeliveryPolicy progressPolicy,
            boolean interruptOnCancel
    ) {
        super(modifiers);
        this.selector = Objects.requireNonNull(selector, "selector");
        this.loader = Objects.requireNonNull(loader, "loader");
        this.builder = Objects.requireNonNull(builder, "builder");
        this.controller = controller;
        this.initialLoading = initialLoading;
        this.pendingOverlay = pendingOverlay;
        this.errorHandler = errorHandler;
        this.progressPolicy = progressPolicy;
        this.interruptOnCancel = interruptOnCancel;
    }

    /// Creates a transition switch spec driven by {@code selector}, {@code loader}, and {@code builder}.
    public static <K, D extends @Nullable Object> TransitionSwitch<K, D> of(
            ReadableSignal<K> selector,
            BiFunction<? super K, UITaskContext, ? extends D> loader,
            BiFunction<? super K, ? super D, ? extends WidgetSpec> builder
    ) {
        return new TransitionSwitch<>(WidgetModifiers.EMPTY, selector, loader, builder,
                null, null, null, null, null, true);
    }

    /// Returns a copy attaching an external {@link TransitionSwitchController}.
    public TransitionSwitch<K, D> controller(@Nullable TransitionSwitchController controller) {
        return new TransitionSwitch<>(modifiers, selector, loader, builder,
                controller, initialLoading, pendingOverlay, errorHandler, progressPolicy, interruptOnCancel);
    }

    /// Returns a copy configuring the placeholder shown before the first load completes.
    public TransitionSwitch<K, D> initialLoading(@Nullable Supplier<? extends WidgetSpec> placeholder) {
        return new TransitionSwitch<>(modifiers, selector, loader, builder,
                controller, placeholder, pendingOverlay, errorHandler, progressPolicy, interruptOnCancel);
    }

    /// Returns a copy configuring the non-blocking overlay shown above live content while loading.
    public TransitionSwitch<K, D> pendingOverlay(@Nullable Supplier<? extends WidgetSpec> overlay) {
        return new TransitionSwitch<>(modifiers, selector, loader, builder,
                controller, initialLoading, overlay, errorHandler, progressPolicy, interruptOnCancel);
    }

    /// Returns a copy configuring the optional error fallback handler.
    public TransitionSwitch<K, D> onError(
            @Nullable BiFunction<? super K, Throwable, @Nullable WidgetSpec> errorHandler) {
        return new TransitionSwitch<>(modifiers, selector, loader, builder,
                controller, initialLoading, pendingOverlay, errorHandler, progressPolicy, interruptOnCancel);
    }

    /// Returns a copy configuring the progress delivery policy.
    public TransitionSwitch<K, D> progressPolicy(@Nullable ProgressDeliveryPolicy policy) {
        return new TransitionSwitch<>(modifiers, selector, loader, builder,
                controller, initialLoading, pendingOverlay, errorHandler, policy, interruptOnCancel);
    }

    /// Returns a copy configuring whether cancellation interrupts worker threads.
    public TransitionSwitch<K, D> interruptOnCancel(boolean interrupt) {
        return new TransitionSwitch<>(modifiers, selector, loader, builder,
                controller, initialLoading, pendingOverlay, errorHandler, progressPolicy, interrupt);
    }

    @Override
    protected TransitionSwitch<K, D> withModifiers(WidgetModifiers next) {
        return new TransitionSwitch<>(next, selector, loader, builder,
                controller, initialLoading, pendingOverlay, errorHandler, progressPolicy, interruptOnCancel);
    }

    @Override
    protected Widget createWidget() {
        var widget = TransitionSwitchWidget.of(selector, loader, builder);
        if (controller != null) widget.controller(controller);
        if (initialLoading != null) widget.initialLoading(initialLoading);
        if (pendingOverlay != null) widget.pendingOverlay(pendingOverlay);
        if (errorHandler != null) widget.onError(errorHandler);
        if (progressPolicy != null) widget.progressPolicy(progressPolicy);
        if (!interruptOnCancel) widget.interruptOnCancel(false);
        return widget;
    }
}
