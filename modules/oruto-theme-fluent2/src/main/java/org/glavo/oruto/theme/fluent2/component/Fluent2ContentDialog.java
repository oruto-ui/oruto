package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.DialogController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Fluent2ContentDialogWidget}.
@NotNullByDefault
public final class Fluent2ContentDialog extends AbstractWidgetSpec<Fluent2ContentDialog> {
    private final String title;
    private final WidgetSpec body;
    private final @Nullable ReadableBooleanSignal openSignal;
    private final @Nullable Consumer<Boolean> onOpenChange;
    private final @Nullable DialogController controller;
    private final @Nullable String primaryButtonText;
    private final @Nullable String secondaryButtonText;
    private final @Nullable String closeButtonText;
    private final Fluent2ContentDialogDefaultButton defaultButton;
    private final @Nullable ReadableBooleanSignal primaryEnabled;
    private final @Nullable ReadableBooleanSignal secondaryEnabled;
    private final @Nullable Runnable onPrimaryClick;
    private final @Nullable Runnable onSecondaryClick;
    private final @Nullable Runnable onCloseClick;
    private final @Nullable Consumer<Fluent2ContentDialogResult> onResult;
    private final @Nullable BooleanSupplier onCloseRequest;
    private final float minWidth;
    private final float maxWidth;

    private Fluent2ContentDialog(
            WidgetModifiers modifiers,
            String title,
            WidgetSpec body,
            @Nullable ReadableBooleanSignal openSignal,
            @Nullable Consumer<Boolean> onOpenChange,
            @Nullable DialogController controller,
            @Nullable String primaryButtonText,
            @Nullable String secondaryButtonText,
            @Nullable String closeButtonText,
            Fluent2ContentDialogDefaultButton defaultButton,
            @Nullable ReadableBooleanSignal primaryEnabled,
            @Nullable ReadableBooleanSignal secondaryEnabled,
            @Nullable Runnable onPrimaryClick,
            @Nullable Runnable onSecondaryClick,
            @Nullable Runnable onCloseClick,
            @Nullable Consumer<Fluent2ContentDialogResult> onResult,
            @Nullable BooleanSupplier onCloseRequest,
            float minWidth,
            float maxWidth
    ) {
        super(modifiers);
        this.title = title;
        this.body = body;
        this.openSignal = openSignal;
        this.onOpenChange = onOpenChange;
        this.controller = controller;
        this.primaryButtonText = primaryButtonText;
        this.secondaryButtonText = secondaryButtonText;
        this.closeButtonText = closeButtonText;
        this.defaultButton = defaultButton;
        this.primaryEnabled = primaryEnabled;
        this.secondaryEnabled = secondaryEnabled;
        this.onPrimaryClick = onPrimaryClick;
        this.onSecondaryClick = onSecondaryClick;
        this.onCloseClick = onCloseClick;
        this.onResult = onResult;
        this.onCloseRequest = onCloseRequest;
        this.minWidth = minWidth;
        this.maxWidth = maxWidth;
    }

    /// Creates an uncontrolled WinUI 3 content dialog spec.
    public static Fluent2ContentDialog of(String title, WidgetSpec body) {
        return new Fluent2ContentDialog(WidgetModifiers.EMPTY,
                Objects.requireNonNull(title, "title"), Objects.requireNonNull(body, "body"),
                null, null, null, null, null, "Close",
                Fluent2ContentDialogDefaultButton.PRIMARY, null, null, null, null, null, null, null, 320f, 548f);
    }

    /// Creates a controlled WinUI 3 content dialog spec.
    public static Fluent2ContentDialog controlled(
            ReadableBooleanSignal open, Consumer<Boolean> onOpenChange, String title, WidgetSpec body) {
        return new Fluent2ContentDialog(WidgetModifiers.EMPTY,
                Objects.requireNonNull(title, "title"), Objects.requireNonNull(body, "body"),
                Objects.requireNonNull(open, "open"), Objects.requireNonNull(onOpenChange, "onOpenChange"),
                null, null, null, "Close", Fluent2ContentDialogDefaultButton.PRIMARY,
                null, null, null, null, null, null, null, 320f, 548f);
    }

    /// Creates a content dialog spec bound to a {@link DialogController}.
    public static Fluent2ContentDialog of(DialogController controller, String title, WidgetSpec body) {
        Objects.requireNonNull(controller, "controller");
        return new Fluent2ContentDialog(WidgetModifiers.EMPTY,
                Objects.requireNonNull(title, "title"), Objects.requireNonNull(body, "body"),
                controller.isOpenSignal(), controller::setOpen,
                controller, null, null, "Close", Fluent2ContentDialogDefaultButton.PRIMARY,
                null, null, null, null, null, null, null, 320f, 548f);
    }

    @Override
    protected Fluent2ContentDialog withModifiers(WidgetModifiers next) {
        return new Fluent2ContentDialog(next, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy setting the primary button label.
    public Fluent2ContentDialog primaryButtonText(@Nullable String text) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                text, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy setting the secondary button label.
    public Fluent2ContentDialog secondaryButtonText(@Nullable String text) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, text, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy setting the close button label.
    public Fluent2ContentDialog closeButtonText(@Nullable String text) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, text, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy designating the default Enter-activated button.
    public Fluent2ContentDialog defaultButton(Fluent2ContentDialogDefaultButton value) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, Objects.requireNonNull(value, "value"),
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy binding reactive enabled state for the primary button.
    public Fluent2ContentDialog primaryEnabled(ReadableBooleanSignal signal) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                Objects.requireNonNull(signal, "signal"), secondaryEnabled, onPrimaryClick, onSecondaryClick,
                onCloseClick, onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy binding reactive enabled state for the secondary button.
    public Fluent2ContentDialog secondaryEnabled(ReadableBooleanSignal signal) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, Objects.requireNonNull(signal, "signal"), onPrimaryClick, onSecondaryClick,
                onCloseClick, onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy attaching the primary click listener.
    public Fluent2ContentDialog onPrimaryClick(Runnable action) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, Objects.requireNonNull(action, "action"), onSecondaryClick,
                onCloseClick, onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy attaching the secondary click listener.
    public Fluent2ContentDialog onSecondaryClick(Runnable action) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, Objects.requireNonNull(action, "action"),
                onCloseClick, onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy attaching the close click listener.
    public Fluent2ContentDialog onCloseClick(Runnable action) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick,
                Objects.requireNonNull(action, "action"), onResult, onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy attaching a result callback.
    public Fluent2ContentDialog onResult(Consumer<Fluent2ContentDialogResult> listener) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                Objects.requireNonNull(listener, "listener"), onCloseRequest, minWidth, maxWidth);
    }

    /// Returns a copy installing a dismissal veto callback.
    public Fluent2ContentDialog onCloseRequest(BooleanSupplier allow) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                onResult, Objects.requireNonNull(allow, "allow"), minWidth, maxWidth);
    }

    /// Returns a copy adjusting dialog width bounds.
    public Fluent2ContentDialog widthBounds(float minWidth, float maxWidth) {
        return new Fluent2ContentDialog(modifiers, title, body, openSignal, onOpenChange, controller,
                primaryButtonText, secondaryButtonText, closeButtonText, defaultButton,
                primaryEnabled, secondaryEnabled, onPrimaryClick, onSecondaryClick, onCloseClick,
                onResult, onCloseRequest, minWidth, maxWidth);
    }

    @Override
    protected Widget createWidget() {
        Fluent2ContentDialogWidget widget = openSignal != null
                ? Fluent2ContentDialogWidget.controlled(openSignal, Objects.requireNonNull(onOpenChange), title, body)
                : Fluent2ContentDialogWidget.of(title, body);
        widget.controller(controller)
                .primaryButtonText(primaryButtonText)
                .secondaryButtonText(secondaryButtonText)
                .closeButtonText(closeButtonText)
                .defaultButton(defaultButton)
                .widthBounds(minWidth, maxWidth);
        if (primaryEnabled != null) widget.primaryEnabled(primaryEnabled);
        if (secondaryEnabled != null) widget.secondaryEnabled(secondaryEnabled);
        if (onPrimaryClick != null) widget.onPrimaryClick(onPrimaryClick);
        if (onSecondaryClick != null) widget.onSecondaryClick(onSecondaryClick);
        if (onCloseClick != null) widget.onCloseClick(onCloseClick);
        if (onResult != null) widget.onResult(onResult);
        if (onCloseRequest != null) widget.onCloseRequest(onCloseRequest);
        return widget;
    }
}
