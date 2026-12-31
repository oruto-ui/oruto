package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link SheetWidget}.
@NotNullByDefault
public final class Sheet extends AbstractWidgetSpec<Sheet> {
    /// Optional formal controller.
    private final @Nullable SheetController controller;
    /// Authoritative active detent signal.
    private final ReadableSignal<@Nullable PresentationDetent> activeDetent;
    /// Detent change callback.
    private final Consumer<@Nullable PresentationDetent> onDetentChange;
    /// Sheet body content spec.
    private final WidgetSpec content;
    /// Optional allowed resting detents.
    private final @Nullable @Unmodifiable List<PresentationDetent> detents;
    /// Optional undimmed detent threshold.
    private final @Nullable PresentationDetent largestUndimmedDetent;
    /// Optional drag handle toggle.
    private final @Nullable Boolean showDragHandle;
    /// Optional flag controlling whether clicking/activating the drag handle cycles detents.
    private final @Nullable Boolean dragHandleTogglesDetents;
    /// Optional detent transition spring override.
    private final @Nullable SpringSpec spring;
    /// Optional panel top corner radius override.
    private final @Nullable Float surfaceCornerRadius;
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;

    /// Full immutable constructor.
    private Sheet(
            WidgetModifiers modifiers,
            @Nullable SheetController controller,
            ReadableSignal<@Nullable PresentationDetent> activeDetent,
            Consumer<@Nullable PresentationDetent> onDetentChange,
            WidgetSpec content,
            @Nullable @Unmodifiable List<PresentationDetent> detents,
            @Nullable PresentationDetent largestUndimmedDetent,
            @Nullable Boolean showDragHandle,
            @Nullable Boolean dragHandleTogglesDetents,
            @Nullable SpringSpec spring,
            @Nullable Float surfaceCornerRadius,
            @Nullable BooleanSupplier onCloseRequest
    ) {
        super(modifiers);
        this.controller = controller;
        this.activeDetent = Objects.requireNonNull(activeDetent, "activeDetent");
        this.onDetentChange = Objects.requireNonNull(onDetentChange, "onDetentChange");
        this.content = Objects.requireNonNull(content, "content");
        this.detents = detents;
        this.largestUndimmedDetent = largestUndimmedDetent;
        this.showDragHandle = showDragHandle;
        this.dragHandleTogglesDetents = dragHandleTogglesDetents;
        this.spring = spring;
        this.surfaceCornerRadius = surfaceCornerRadius;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a sheet spec bound to {@code controller}.
    public static Sheet of(SheetController controller, WidgetSpec content) {
        Objects.requireNonNull(controller, "controller");
        return new Sheet(WidgetModifiers.EMPTY, controller, controller.activeDetentSignal(),
                controller::setActiveDetent, content, null, null, null, null, null, null, null);
    }

    /// Creates a controlled sheet spec driven by external detent state.
    public static Sheet controlled(ReadableSignal<@Nullable PresentationDetent> activeDetent,
                                       Consumer<@Nullable PresentationDetent> onDetentChange,
                                       WidgetSpec content) {
        return new Sheet(WidgetModifiers.EMPTY, null, activeDetent, onDetentChange,
                content, null, null, null, null, null, null, null);
    }

    @Override
    protected Sheet withModifiers(WidgetModifiers next) {
        return new Sheet(next, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, showDragHandle, dragHandleTogglesDetents,
                spring, surfaceCornerRadius, onCloseRequest);
    }

    /// Returns a copy configuring resting detents.
    public Sheet detents(PresentationDetent... values) {
        return new Sheet(modifiers, controller, activeDetent, onDetentChange, content,
                List.of(values), largestUndimmedDetent, showDragHandle, dragHandleTogglesDetents,
                spring, surfaceCornerRadius, onCloseRequest);
    }

    /// Returns a copy setting the largest undimmed pass-through detent.
    public Sheet largestUndimmedDetent(@Nullable PresentationDetent detent) {
        return new Sheet(modifiers, controller, activeDetent, onDetentChange, content,
                detents, detent, showDragHandle, dragHandleTogglesDetents,
                spring, surfaceCornerRadius, onCloseRequest);
    }

    /// Returns a copy toggling the drag handle pill.
    public Sheet showDragHandle(boolean enabled) {
        return new Sheet(modifiers, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, enabled, dragHandleTogglesDetents,
                spring, surfaceCornerRadius, onCloseRequest);
    }

    /// Returns a copy controlling whether activating the drag handle toggles detents.
    public Sheet dragHandleTogglesDetents(boolean enabled) {
        return new Sheet(modifiers, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, showDragHandle, enabled,
                spring, surfaceCornerRadius, onCloseRequest);
    }

    /// Returns a copy configuring detent transition spring physics.
    public Sheet spring(SpringSpec spec) {
        return new Sheet(modifiers, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, showDragHandle, dragHandleTogglesDetents,
                Objects.requireNonNull(spec, "spec"), surfaceCornerRadius, onCloseRequest);
    }

    /// Returns a copy overriding the panel top corner radius.
    public Sheet surfaceCornerRadius(float radius) {
        return new Sheet(modifiers, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, showDragHandle, dragHandleTogglesDetents,
                spring, radius, onCloseRequest);
    }

    /// Returns a copy registering the dismissal veto callback.
    public Sheet onCloseRequest(BooleanSupplier allow) {
        return new Sheet(modifiers, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, showDragHandle, dragHandleTogglesDetents,
                spring, surfaceCornerRadius, Objects.requireNonNull(allow, "allow"));
    }

    @Override
    protected Widget createWidget() {
        var sheet = SheetWidget.controlled(content.materialize(), activeDetent, onDetentChange);
        if (detents != null) sheet.detents(detents);
        if (largestUndimmedDetent != null) sheet.largestUndimmedDetent(largestUndimmedDetent);
        if (showDragHandle != null) sheet.showDragHandle(showDragHandle);
        if (dragHandleTogglesDetents != null) sheet.dragHandleTogglesDetents(dragHandleTogglesDetents);
        if (spring != null) sheet.spring(spring);
        if (surfaceCornerRadius != null) sheet.surfaceCornerRadius(surfaceCornerRadius);
        if (onCloseRequest != null) sheet.onCloseRequest(onCloseRequest);
        if (controller != null) {
            var ctrl = controller;
            sheet.attachMountEffect(scope -> {
                var mountId = ctrl.attach(sheet, new SheetController.SheetHandle() {
                    @Override public void openDefault() { sheet.open(); }
                    @Override public void openDetent(PresentationDetent detent) { sheet.open(detent); }
                    @Override public boolean closeWithVeto() { return sheet.close(); }
                });
                scope.onDispose(() -> ctrl.detach(sheet, mountId));
            });
        }
        return sheet;
    }
}
