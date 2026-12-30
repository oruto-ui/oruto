package org.glavo.oruto.widgets.spec;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.Sheet;
import org.glavo.oruto.widgets.SheetController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Sheet}.
@NotNullByDefault
public final class SheetSpec extends AbstractWidgetSpec<SheetSpec> {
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
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;

    /// Full immutable constructor.
    private SheetSpec(
            WidgetModifiers modifiers,
            @Nullable SheetController controller,
            ReadableSignal<@Nullable PresentationDetent> activeDetent,
            Consumer<@Nullable PresentationDetent> onDetentChange,
            WidgetSpec content,
            @Nullable @Unmodifiable List<PresentationDetent> detents,
            @Nullable PresentationDetent largestUndimmedDetent,
            @Nullable Boolean showDragHandle,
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
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a sheet spec bound to {@code controller}.
    public static SheetSpec of(SheetController controller, WidgetSpec content) {
        Objects.requireNonNull(controller, "controller");
        return new SheetSpec(WidgetModifiers.EMPTY, controller, controller.activeDetentSignal(),
                controller::setActiveDetent, content, null, null, null, null);
    }

    /// Creates a controlled sheet spec driven by external detent state.
    public static SheetSpec controlled(ReadableSignal<@Nullable PresentationDetent> activeDetent,
                                       Consumer<@Nullable PresentationDetent> onDetentChange,
                                       WidgetSpec content) {
        return new SheetSpec(WidgetModifiers.EMPTY, null, activeDetent, onDetentChange,
                content, null, null, null, null);
    }

    @Override
    protected SheetSpec withModifiers(WidgetModifiers next) {
        return new SheetSpec(next, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, showDragHandle, onCloseRequest);
    }

    /// Returns a copy configuring resting detents.
    public SheetSpec detents(PresentationDetent... values) {
        return new SheetSpec(modifiers, controller, activeDetent, onDetentChange, content,
                List.of(values), largestUndimmedDetent, showDragHandle, onCloseRequest);
    }

    /// Returns a copy setting the largest undimmed pass-through detent.
    public SheetSpec largestUndimmedDetent(@Nullable PresentationDetent detent) {
        return new SheetSpec(modifiers, controller, activeDetent, onDetentChange, content,
                detents, detent, showDragHandle, onCloseRequest);
    }

    /// Returns a copy toggling the drag handle pill.
    public SheetSpec showDragHandle(boolean enabled) {
        return new SheetSpec(modifiers, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, enabled, onCloseRequest);
    }

    /// Returns a copy registering the dismissal veto callback.
    public SheetSpec onCloseRequest(BooleanSupplier allow) {
        return new SheetSpec(modifiers, controller, activeDetent, onDetentChange, content,
                detents, largestUndimmedDetent, showDragHandle, Objects.requireNonNull(allow, "allow"));
    }

    @Override
    protected Widget createWidget() {
        var sheet = Sheet.controlled(content.materialize(), activeDetent, onDetentChange);
        if (detents != null) sheet.detents(detents);
        if (largestUndimmedDetent != null) sheet.largestUndimmedDetent(largestUndimmedDetent);
        if (showDragHandle != null) sheet.showDragHandle(showDragHandle);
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
