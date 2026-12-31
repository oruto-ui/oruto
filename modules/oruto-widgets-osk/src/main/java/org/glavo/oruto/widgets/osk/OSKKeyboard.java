package org.glavo.oruto.widgets.osk;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative spec materializing a {@link OSKKeyboardWidget}.
@NotNullByDefault
public final class OSKKeyboard extends AbstractWidgetSpec<OSKKeyboard> {
    /// Resolves the active text input client without moving focus.
    private final @Nullable Supplier<@Nullable TextInputClient> targetResolver;
    /// Initial keyboard layout.
    private final OSKLayout layout;
    /// Installed pure-Java input method engines.
    private final @Unmodifiable List<OSKInputMethodEngine> inputMethods;
    /// Optional dismissal callback.
    private final @Nullable Runnable onDismiss;

    /// Creates a keyboard spec with the provided fields and modifiers.
    private OSKKeyboard(@Nullable Supplier<@Nullable TextInputClient> targetResolver,
                        OSKLayout layout,
                        @Unmodifiable List<OSKInputMethodEngine> inputMethods,
                        @Nullable Runnable onDismiss,
                        WidgetModifiers modifiers) {
        super(modifiers);
        this.targetResolver = targetResolver;
        this.layout = Objects.requireNonNull(layout, "layout");
        this.inputMethods = List.copyOf(Objects.requireNonNull(inputMethods, "inputMethods"));
        this.onDismiss = onDismiss;
    }

    /// Creates a standalone keyboard spec targeting the currently focused widget in its runtime.
    public static OSKKeyboard create() {
        return new OSKKeyboard(null, OSKLayouts.qwerty(), List.of(), null, WidgetModifiers.EMPTY);
    }

    /// Creates a keyboard spec targeting the client supplied by {@code targetResolver}.
    public static OSKKeyboard of(Supplier<@Nullable TextInputClient> targetResolver) {
        return new OSKKeyboard(Objects.requireNonNull(targetResolver, "targetResolver"),
                OSKLayouts.qwerty(), List.of(), null, WidgetModifiers.EMPTY);
    }

    /// Returns a copy configured with the supplied initial layout.
    public OSKKeyboard layout(OSKLayout value) {
        return new OSKKeyboard(targetResolver, value, inputMethods, onDismiss, modifiers);
    }

    /// Returns a copy configured with the supplied pure-Java input method engines.
    public OSKKeyboard inputMethods(List<OSKInputMethodEngine> engines) {
        return new OSKKeyboard(targetResolver, layout, engines, onDismiss, modifiers);
    }

    /// Returns a copy invoking {@code callback} when the dismiss key is pressed.
    public OSKKeyboard onDismiss(Runnable callback) {
        return new OSKKeyboard(targetResolver, layout, inputMethods, Objects.requireNonNull(callback, "callback"), modifiers);
    }

    /// Returns a copy applying updated base widget modifiers.
    @Override
    protected OSKKeyboard withModifiers(WidgetModifiers next) {
        return new OSKKeyboard(targetResolver, layout, inputMethods, onDismiss, next);
    }

    /// Materializes a fresh {@link OSKKeyboardWidget}.
    @Override
    protected Widget createWidget() {
        var widget = targetResolver == null
                ? OSKKeyboardWidget.create()
                : new OSKKeyboardWidget(targetResolver, layout);
        if (targetResolver == null) {
            widget.setLayout(layout);
        }
        if (!inputMethods.isEmpty()) {
            widget.inputMethods(inputMethods);
        }
        if (onDismiss != null) {
            widget.onDismiss(onDismiss);
        }
        return widget;
    }
}
