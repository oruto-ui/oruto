package org.glavo.oruto.theme.material3.component;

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
import org.glavo.oruto.widgets.SheetController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 bottom sheet spec backed by {@link M3BottomSheetWidget} and {@code SheetWidget}.
@NotNullByDefault
public final class M3BottomSheet extends AbstractWidgetSpec<M3BottomSheet> {
    /// Optional formal sheet controller.
    private final @Nullable SheetController controller;
    /// Presentation mode.
    private final M3BottomSheetWidget.Mode mode;
    /// Sheet body spec.
    private final WidgetSpec content;
    /// Controlled detent signal (`null` = dismissed).
    private final ReadableSignal<@Nullable PresentationDetent> detent;
    /// Detent change listener.
    private final Consumer<@Nullable PresentationDetent> onDetentChange;
    /// Optional custom detent stops.
    private final @Nullable @Unmodifiable List<PresentationDetent> detents;
    /// Optional drag-handle visibility override.
    private final @Nullable Boolean showDragHandle;
    /// Optional dismissal veto predicate.
    private final @Nullable BooleanSupplier onCloseRequest;

    private M3BottomSheet(WidgetModifiers modifiers, @Nullable SheetController controller,
                          M3BottomSheetWidget.Mode mode, WidgetSpec content,
                          ReadableSignal<@Nullable PresentationDetent> detent,
                          Consumer<@Nullable PresentationDetent> onDetentChange,
                          @Nullable List<PresentationDetent> detents,
                          @Nullable Boolean showDragHandle,
                          @Nullable BooleanSupplier onCloseRequest) {
        super(modifiers);
        this.controller = controller;
        this.mode = Objects.requireNonNull(mode, "mode");
        this.content = Objects.requireNonNull(content, "content");
        this.detent = Objects.requireNonNull(detent, "detent");
        this.onDetentChange = Objects.requireNonNull(onDetentChange, "onDetentChange");
        this.detents = detents == null ? null : List.copyOf(detents);
        this.showDragHandle = showDragHandle;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a modal Material 3 bottom sheet spec bound to {@code controller}.
    public static M3BottomSheet of(SheetController controller, WidgetSpec content) {
        Objects.requireNonNull(controller, "controller");
        return new M3BottomSheet(WidgetModifiers.EMPTY, controller, M3BottomSheetWidget.Mode.MODAL,
                content, controller.activeDetentSignal(), controller::setActiveDetent, null, null, null);
    }

    /// Creates a modal Material 3 bottom sheet spec controlled by {@code detent}.
    public static M3BottomSheet modal(WidgetSpec content,
                                      ReadableSignal<@Nullable PresentationDetent> detent,
                                      Consumer<@Nullable PresentationDetent> onDetentChange) {
        return new M3BottomSheet(WidgetModifiers.EMPTY, null, M3BottomSheetWidget.Mode.MODAL,
                content, detent, onDetentChange, null, null, null);
    }

    /// Creates a standard non-blocking Material 3 bottom sheet spec.
    public static M3BottomSheet standard(WidgetSpec content,
                                         ReadableSignal<@Nullable PresentationDetent> detent,
                                         Consumer<@Nullable PresentationDetent> onDetentChange) {
        return new M3BottomSheet(WidgetModifiers.EMPTY, null, M3BottomSheetWidget.Mode.STANDARD,
                content, detent, onDetentChange, null, null, null);
    }

    /// Returns a copy configuring custom {@link PresentationDetent} stops.
    public M3BottomSheet detents(List<PresentationDetent> values) {
        return new M3BottomSheet(modifiers, controller, mode, content, detent, onDetentChange,
                Objects.requireNonNull(values, "values"), showDragHandle, onCloseRequest);
    }

    /// Returns a copy showing or hiding the drag handle.
    public M3BottomSheet showDragHandle(boolean value) {
        return new M3BottomSheet(modifiers, controller, mode, content, detent, onDetentChange,
                detents, value, onCloseRequest);
    }

    /// Returns a copy installing a dismissal veto predicate.
    public M3BottomSheet onCloseRequest(@Nullable BooleanSupplier allow) {
        return new M3BottomSheet(modifiers, controller, mode, content, detent, onDetentChange,
                detents, showDragHandle, allow);
    }

    @Override
    protected M3BottomSheet withModifiers(WidgetModifiers next) {
        return new M3BottomSheet(next, controller, mode, content, detent, onDetentChange,
                detents, showDragHandle, onCloseRequest);
    }

    @Override
    protected Widget createWidget() {
        var sheet = new M3BottomSheetWidget(mode, content.materialize(), detent, onDetentChange);
        if (detents != null) sheet.detents(detents);
        if (showDragHandle != null) sheet.showDragHandle(showDragHandle);
        if (onCloseRequest != null) sheet.onCloseRequest(onCloseRequest);
        if (controller != null) {
            var ctrl = controller;
            var delegate = sheet.sheet();
            sheet.attachMountEffect(scope -> {
                var mountId = ctrl.attach(sheet, new SheetController.SheetHandle() {
                    @Override public void openDefault() { delegate.open(); }
                    @Override public void openDetent(PresentationDetent d) { delegate.open(d); }
                    @Override public boolean closeWithVeto() { return delegate.close(); }
                });
                scope.onDispose(() -> ctrl.detach(sheet, mountId));
            });
        }
        return sheet;
    }
}
