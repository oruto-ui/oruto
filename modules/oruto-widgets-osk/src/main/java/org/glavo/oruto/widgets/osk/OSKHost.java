package org.glavo.oruto.widgets.osk;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative spec materializing an {@link OSKHostWidget}.
@NotNullByDefault
public final class OSKHost extends AbstractWidgetSpec<OSKHost> {
    /// Content subtree hosted above the keyboard tray.
    private final WidgetSpec content;
    /// Automatic display policy.
    private final OSKTriggerPolicy triggerPolicy;
    /// Controls whether gamepad focus opens the tray immediately or waits for CONFIRM.
    private final OSKGamepadTriggerMode gamepadTriggerMode;
    /// Installed pure-Java input method engines.
    private final @Unmodifiable List<OSKInputMethodEngine> inputMethods;
    /// Optional resolver mapping input modes to keyboard layouts.
    private final @Nullable Function<IMEInputMode, OSKLayout> layoutResolver;
    /// Whether bottom safe-area insets are applied to the tray.
    private final boolean safeArea;

    /// Creates an OSK host spec with the supplied configuration and modifiers.
    private OSKHost(WidgetSpec content,
                    OSKTriggerPolicy triggerPolicy,
                    OSKGamepadTriggerMode gamepadTriggerMode,
                    @Unmodifiable List<OSKInputMethodEngine> inputMethods,
                    @Nullable Function<IMEInputMode, OSKLayout> layoutResolver,
                    boolean safeArea,
                    WidgetModifiers modifiers) {
        super(modifiers);
        this.content = Objects.requireNonNull(content, "content");
        this.triggerPolicy = Objects.requireNonNull(triggerPolicy, "triggerPolicy");
        this.gamepadTriggerMode = Objects.requireNonNull(gamepadTriggerMode, "gamepadTriggerMode");
        this.inputMethods = List.copyOf(Objects.requireNonNull(inputMethods, "inputMethods"));
        this.layoutResolver = layoutResolver;
        this.safeArea = safeArea;
    }

    /// Creates an OSK host spec wrapping {@code content}.
    public static OSKHost of(WidgetSpec content) {
        return new OSKHost(content, OSKTriggerPolicy.AUTO_WHEN_NO_NATIVE_IME, OSKGamepadTriggerMode.ON_CONFIRM,
                List.of(), null, true, WidgetModifiers.EMPTY);
    }

    /// Returns a copy configured with the supplied automatic display policy.
    public OSKHost triggerPolicy(OSKTriggerPolicy policy) {
        return new OSKHost(content, policy, gamepadTriggerMode, inputMethods, layoutResolver, safeArea, modifiers);
    }

    /// Returns a copy configured with the supplied gamepad trigger mode.
    public OSKHost gamepadTriggerMode(OSKGamepadTriggerMode mode) {
        return new OSKHost(content, triggerPolicy, mode, inputMethods, layoutResolver, safeArea, modifiers);
    }

    /// Returns a copy configured with the supplied pure-Java input method engines.
    public OSKHost inputMethods(List<OSKInputMethodEngine> engines) {
        return new OSKHost(content, triggerPolicy, gamepadTriggerMode, engines, layoutResolver, safeArea, modifiers);
    }

    /// Returns a copy overriding the {@link IMEInputMode} to {@link OSKLayout} resolver.
    public OSKHost layoutResolver(Function<IMEInputMode, OSKLayout> resolver) {
        return new OSKHost(content, triggerPolicy, gamepadTriggerMode, inputMethods,
                Objects.requireNonNull(resolver, "resolver"), safeArea, modifiers);
    }

    /// Returns a copy controlling bottom safe-area inset application.
    public OSKHost safeArea(boolean enabled) {
        return new OSKHost(content, triggerPolicy, gamepadTriggerMode, inputMethods, layoutResolver, enabled, modifiers);
    }

    /// Returns a copy applying updated base widget modifiers.
    @Override
    protected OSKHost withModifiers(WidgetModifiers next) {
        return new OSKHost(content, triggerPolicy, gamepadTriggerMode, inputMethods, layoutResolver, safeArea, next);
    }

    /// Materializes a fresh {@link OSKHostWidget}.
    @Override
    protected Widget createWidget() {
        var host = OSKHostWidget.of(content.materialize())
                .triggerPolicy(triggerPolicy)
                .gamepadTriggerMode(gamepadTriggerMode)
                .safeArea(safeArea);
        if (!inputMethods.isEmpty()) {
            host.inputMethods(inputMethods);
        }
        if (layoutResolver != null) {
            host.layoutResolver(layoutResolver);
        }
        return host;
    }
}
