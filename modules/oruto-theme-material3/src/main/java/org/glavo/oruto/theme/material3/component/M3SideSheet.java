package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.DrawerSide;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link M3SideSheetWidget} (Standard co-planar and Modal MD3 side sheets).
@NotNullByDefault
public final class M3SideSheet extends AbstractWidgetSpec<M3SideSheet> {
    /// Optional formal single-owner controller.
    private final @Nullable M3SideSheetController controller;
    /// Sheet mode (`STANDARD` or `MODAL`).
    private final M3SideSheetWidget.Mode mode;
    /// Accessible and visible header title.
    private final String title;
    /// Authoritative open state signal.
    private final ReadableBooleanSignal open;
    /// Requested open state change handler.
    private final Consumer<Boolean> onOpenChange;
    /// Optional primary content placed beside a standard side sheet.
    private final @Nullable WidgetSpec primaryContent;
    /// Sheet body content spec.
    private final WidgetSpec sheetContent;
    /// Optional docking edge (`START` or `END`).
    private final @Nullable DrawerSide side;
    /// Optional preferred sheet width in dp.
    private final @Nullable Float width;
    /// Optional leading header back callback.
    private final @Nullable Runnable onBack;
    /// Whether the close button is visible.
    private final boolean showCloseButton;
    /// Optional pinned bottom footer spec.
    private final @Nullable WidgetSpec footer;
    /// Optional dismissal veto predicate.
    private final @Nullable BooleanSupplier onCloseRequest;
    /// Optional swipe-to-dismiss override.
    private final @Nullable Boolean swipeToDismiss;

    private M3SideSheet(WidgetModifiers modifiers, @Nullable M3SideSheetController controller,
                        M3SideSheetWidget.Mode mode, String title, ReadableBooleanSignal open,
                        Consumer<Boolean> onOpenChange, @Nullable WidgetSpec primaryContent,
                        WidgetSpec sheetContent, @Nullable DrawerSide side, @Nullable Float width,
                        @Nullable Runnable onBack, boolean showCloseButton,
                        @Nullable WidgetSpec footer, @Nullable BooleanSupplier onCloseRequest,
                        @Nullable Boolean swipeToDismiss) {
        super(modifiers);
        this.controller = controller;
        this.mode = Objects.requireNonNull(mode, "mode");
        this.title = Objects.requireNonNull(title, "title");
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.primaryContent = primaryContent;
        this.sheetContent = Objects.requireNonNull(sheetContent, "sheetContent");
        this.side = side;
        this.width = width;
        this.onBack = onBack;
        this.showCloseButton = showCloseButton;
        this.footer = footer;
        this.onCloseRequest = onCloseRequest;
        this.swipeToDismiss = swipeToDismiss;
    }

    /// Creates a modal MD3 side sheet spec bound to {@code controller}.
    public static M3SideSheet modal(M3SideSheetController controller, String title, WidgetSpec content) {
        Objects.requireNonNull(controller, "controller");
        return new M3SideSheet(WidgetModifiers.EMPTY, controller, M3SideSheetWidget.Mode.MODAL,
                title, controller.isOpenSignal(), controller::setOpen, null, content,
                null, null, null, true, null, null, null);
    }

    /// Creates a controlled modal MD3 side sheet spec.
    public static M3SideSheet modal(String title, ReadableBooleanSignal open,
                                    Consumer<Boolean> onOpenChange, WidgetSpec content) {
        return new M3SideSheet(WidgetModifiers.EMPTY, null, M3SideSheetWidget.Mode.MODAL,
                title, open, onOpenChange, null, content,
                null, null, null, true, null, null, null);
    }

    /// Creates a standard co-planar MD3 side sheet spec beside {@code primaryContent}.
    public static M3SideSheet standard(String title, ReadableBooleanSignal open,
                                       Consumer<Boolean> onOpenChange,
                                       WidgetSpec primaryContent, WidgetSpec sheetContent) {
        return new M3SideSheet(WidgetModifiers.EMPTY, null, M3SideSheetWidget.Mode.STANDARD,
                title, open, onOpenChange, Objects.requireNonNull(primaryContent, "primaryContent"),
                sheetContent, null, null, null, true, null, null, null);
    }

    /// Creates a standalone standard co-planar MD3 side sheet pane bound to {@code controller}.
    public static M3SideSheet standard(M3SideSheetController controller, String title, WidgetSpec sheetContent) {
        Objects.requireNonNull(controller, "controller");
        return new M3SideSheet(WidgetModifiers.EMPTY, controller, M3SideSheetWidget.Mode.STANDARD,
                title, controller.isOpenSignal(), controller::setOpen, null, sheetContent,
                null, null, null, true, null, null, null);
    }

    /// Returns a copy docking the sheet at {@code START} or {@code END}.
    public M3SideSheet side(DrawerSide value) {
        return new M3SideSheet(modifiers, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, Objects.requireNonNull(value, "value"), width, onBack, showCloseButton,
                footer, onCloseRequest, swipeToDismiss);
    }

    /// Returns a copy requesting a preferred width in dp (`256..400dp`).
    public M3SideSheet width(float dp) {
        return new M3SideSheet(modifiers, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, side, dp, onBack, showCloseButton, footer, onCloseRequest, swipeToDismiss);
    }

    /// Returns a copy adding a leading back button in the header.
    public M3SideSheet onBack(@Nullable Runnable action) {
        return new M3SideSheet(modifiers, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, side, width, action, showCloseButton, footer, onCloseRequest, swipeToDismiss);
    }

    /// Returns a copy toggling the trailing close button.
    public M3SideSheet showCloseButton(boolean show) {
        return new M3SideSheet(modifiers, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, side, width, onBack, show, footer, onCloseRequest, swipeToDismiss);
    }

    /// Returns a copy pinning a footer bar at the bottom of the sheet.
    public M3SideSheet footer(@Nullable WidgetSpec value) {
        return new M3SideSheet(modifiers, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, side, width, onBack, showCloseButton, value, onCloseRequest, swipeToDismiss);
    }

    /// Returns a copy installing a dismissal veto predicate.
    public M3SideSheet onCloseRequest(@Nullable BooleanSupplier allow) {
        return new M3SideSheet(modifiers, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, side, width, onBack, showCloseButton, footer, allow, swipeToDismiss);
    }

    /// Returns a copy enabling or disabling edge swipe-to-dismiss.
    public M3SideSheet swipeToDismiss(boolean enabled) {
        return new M3SideSheet(modifiers, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, side, width, onBack, showCloseButton, footer, onCloseRequest, enabled);
    }

    @Override
    protected M3SideSheet withModifiers(WidgetModifiers next) {
        return new M3SideSheet(next, controller, mode, title, open, onOpenChange, primaryContent,
                sheetContent, side, width, onBack, showCloseButton, footer, onCloseRequest, swipeToDismiss);
    }

    @Override
    protected Widget createWidget() {
        var sheet = new M3SideSheetWidget(mode, title, open, onOpenChange,
                primaryContent == null ? null : primaryContent.materialize(),
                sheetContent.materialize());
        if (side != null) sheet.side(side);
        if (width != null) sheet.width(width);
        if (onBack != null) sheet.onBack(onBack);
        sheet.showCloseButton(showCloseButton);
        if (footer != null) sheet.footer(footer.materialize());
        if (onCloseRequest != null) sheet.onCloseRequest(onCloseRequest);
        if (swipeToDismiss != null) sheet.swipeToDismiss(swipeToDismiss);
        if (controller != null) {
            var ctrl = controller;
            sheet.attachMountEffect(scope -> {
                var mountId = ctrl.attach(sheet, new M3SideSheetController.SideSheetHandle() {
                    @Override public void open() { sheet.open(); }
                    @Override public boolean closeWithVeto() { return sheet.close(); }
                });
                scope.onDispose(() -> ctrl.detach(sheet, mountId));
            });
        }
        return sheet;
    }
}
