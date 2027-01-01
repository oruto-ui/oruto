package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link DrawerWidget}.
@NotNullByDefault
public final class Drawer extends AbstractWidgetSpec<Drawer> {
    /// Optional formal controller.
    private final @Nullable DrawerController controller;
    /// Authoritative open state signal.
    private final ReadableBooleanSignal open;
    /// Visibility change callback.
    private final Consumer<Boolean> onOpenChange;
    /// Drawer header title.
    private final String title;
    /// Drawer body builder.
    private final Supplier<? extends WidgetSpec> content;
    /// Optional docking edge.
    private final @Nullable DrawerSide side;
    /// Optional requested extent in logical units.
    private final @Nullable Float extent;
    /// Optional modal scrim and focus trap flag.
    private final @Nullable Boolean modal;
    /// Optional header visibility flag.
    private final @Nullable Boolean showHeader;
    /// Optional pinned footer spec.
    private final @Nullable WidgetSpec footer;
    /// Optional optical glass surface specification.
    private final @Nullable OpticalGlassSpec opticalGlass;
    /// Optional backdrop-click dismissal override.
    private final @Nullable Boolean dismissOnBackdropClick;
    /// Optional Escape-key dismissal override.
    private final @Nullable Boolean dismissOnEscape;
    /// Optional swipe-to-dismiss override.
    private final @Nullable Boolean swipeToDismiss;
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;

    /// Full immutable constructor.
    private Drawer(
            WidgetModifiers modifiers,
            @Nullable DrawerController controller,
            ReadableBooleanSignal open,
            Consumer<Boolean> onOpenChange,
            String title,
            Supplier<? extends WidgetSpec> content,
            @Nullable DrawerSide side,
            @Nullable Float extent,
            @Nullable Boolean modal,
            @Nullable Boolean showHeader,
            @Nullable WidgetSpec footer,
            @Nullable OpticalGlassSpec opticalGlass,
            @Nullable Boolean dismissOnBackdropClick,
            @Nullable Boolean dismissOnEscape,
            @Nullable Boolean swipeToDismiss,
            @Nullable BooleanSupplier onCloseRequest
    ) {
        super(modifiers);
        this.controller = controller;
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.title = Objects.requireNonNull(title, "title");
        this.content = Objects.requireNonNull(content, "content");
        this.side = side;
        this.extent = extent;
        this.modal = modal;
        this.showHeader = showHeader;
        this.footer = footer;
        this.opticalGlass = opticalGlass;
        this.dismissOnBackdropClick = dismissOnBackdropClick;
        this.dismissOnEscape = dismissOnEscape;
        this.swipeToDismiss = swipeToDismiss;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a drawer bound to {@code controller}.
    public static Drawer of(DrawerController controller, String title, Supplier<? extends WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        return new Drawer(WidgetModifiers.EMPTY, controller, controller.isOpenSignal(),
                controller::setOpen, title, content, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled drawer driven by external open state (state first).
    public static Drawer controlled(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                    String title, Supplier<? extends WidgetSpec> content) {
        return new Drawer(WidgetModifiers.EMPTY, null, open, onOpenChange, title, content,
                null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected Drawer withModifiers(WidgetModifiers next) {
        return new Drawer(next, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy docking the drawer to {@code side}.
    public Drawer side(DrawerSide side) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                Objects.requireNonNull(side, "side"), extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy setting the requested logical width or height.
    public Drawer extent(float extent) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy enabling or disabling the modal scrim and focus trap.
    public Drawer modal(boolean modal) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy showing or hiding the default title bar header.
    public Drawer showHeader(boolean showHeader) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy pinning {@code footer} below the scrolling body.
    public Drawer footer(@Nullable WidgetSpec footer) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy replacing the opaque panel surface with optical glass.
    public Drawer opticalGlass(@Nullable OpticalGlassSpec glass) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, glass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy toggling dismissal on backdrop clicks.
    public Drawer dismissOnBackdropClick(boolean enabled) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                enabled, dismissOnEscape, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy toggling dismissal on Escape.
    public Drawer dismissOnEscape(boolean enabled) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, enabled, swipeToDismiss, onCloseRequest);
    }

    /// Returns a copy enabling or disabling edge swipe-to-dismiss.
    public Drawer swipeToDismiss(boolean enabled) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, enabled, onCloseRequest);
    }

    /// Returns a copy registering a close veto callback.
    public Drawer onCloseRequest(@Nullable BooleanSupplier allowClose) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                side, extent, modal, showHeader, footer, opticalGlass,
                dismissOnBackdropClick, dismissOnEscape, swipeToDismiss, allowClose);
    }

    @Override
    protected Widget createWidget() {
        var drawer = DrawerWidget.controlled(open, onOpenChange, title, () -> content.get().materialize());
        if (side != null) drawer.side(side);
        if (extent != null) drawer.extent(extent);
        if (modal != null) drawer.modal(modal);
        if (showHeader != null) drawer.showHeader(showHeader);
        if (footer != null) drawer.footer(footer.materialize());
        if (opticalGlass != null) drawer.opticalGlass(opticalGlass);
        if (dismissOnBackdropClick != null) drawer.dismissOnBackdropClick(dismissOnBackdropClick);
        if (dismissOnEscape != null) drawer.dismissOnEscape(dismissOnEscape);
        if (swipeToDismiss != null) drawer.swipeToDismiss(swipeToDismiss);
        if (onCloseRequest != null) drawer.onCloseRequest(onCloseRequest);
        if (controller != null) {
            var ctrl = controller;
            drawer.attachMountEffect(scope -> {
                var mountId = ctrl.attach(drawer, drawer::close);
                scope.onDispose(() -> ctrl.detach(drawer, mountId));
            });
        }
        return drawer;
    }
}
