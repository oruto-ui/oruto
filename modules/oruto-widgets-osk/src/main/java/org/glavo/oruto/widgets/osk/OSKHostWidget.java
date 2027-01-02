package org.glavo.oruto.widgets.osk;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEvent;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.NavigationActionPhase;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.SafeAreaWidget;
import org.glavo.oruto.spi.controller.HapticCue;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Container that docks an {@link OSKKeyboardWidget} at the bottom whenever an editable {@link TextInputClient}
/// inside its content subtree gains focus under the active {@link OSKTriggerPolicy}.
@NotNullByDefault
public final class OSKHostWidget extends ContainerWidget {
    /// Application content mounted above the keyboard tray.
    private final Widget content;
    /// Environment scope publishing dynamic {@link Environment#IME_INSETS} and {@link Environment#INPUT_PANE_RECT}
    /// to {@link #content} while the software keyboard tray is visible.
    private final EnvironmentProvider contentScope;
    /// Last published dynamic IME insets sent to {@link #contentScope}.
    private Rect publishedImeInsets = Rect.EMPTY;
    /// Last published occluded rectangle sent to {@link #contentScope}.
    private Rect publishedInputPaneRect = Rect.EMPTY;
    /// Guards against queuing redundant post-commit environment updates from {@link #measure}.
    private boolean pendingInputPaneSync;
    /// Pending IME insets to publish after the current commit.
    private Rect pendingImeInsets = Rect.EMPTY;
    /// Pending occluded rectangle to publish after the current commit.
    private Rect pendingInputPaneRect = Rect.EMPTY;
    /// Bottom-docked virtual keyboard widget.
    private final OSKKeyboardWidget keyboard;
    /// Optional safe-area wrapper applied to the keyboard tray.
    private final SafeAreaWidget safeTray;
    /// Hibernates the keyboard tray subtree when hidden.
    private final org.glavo.oruto.core.widgets.ActivityWidget trayActivity;
    /// Whether the bottom keyboard tray is currently displayed.
    private final BooleanSignal visible = Signal.ofBoolean(false);
    /// Active trigger policy controlling automatic opening.
    private OSKTriggerPolicy triggerPolicy = OSKTriggerPolicy.AUTO_WHEN_NO_NATIVE_IME;
    /// Contextual gamepad hints surfaced while the on-screen keyboard tray is visible.
    private static final List<org.glavo.oruto.core.focus.GamepadHint> OPEN_HINTS = List.of(
            org.glavo.oruto.core.focus.GamepadHint.of(
                    org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, "Type"),
            org.glavo.oruto.core.focus.GamepadHint.of(
                    org.glavo.oruto.spi.controller.UINavigationAction.SECONDARY, "Backspace"),
            org.glavo.oruto.core.focus.GamepadHint.of(
                    org.glavo.oruto.spi.controller.UINavigationAction.TERTIARY, "Space"),
            org.glavo.oruto.core.focus.GamepadHint.of(
                    org.glavo.oruto.spi.controller.UINavigationAction.MENU, "Done"),
            org.glavo.oruto.core.focus.GamepadHint.of(
                    org.glavo.oruto.spi.controller.UINavigationAction.CANCEL, "Close"));
    /// Controls whether gamepad focus opens the tray immediately or waits for CONFIRM.
    private OSKGamepadTriggerMode gamepadTriggerMode = OSKGamepadTriggerMode.ON_CONFIRM;
    /// Maps focused input modes to keyboard layouts.
    private Function<IMEInputMode, OSKLayout> layoutResolver = OSKLayouts::forInputMode;
    /// Currently focused editable client within {@link #content}.
    private @Nullable TextInputClient activeClient;
    /// Active LIFO Back handler registration while visible.
    private @Nullable Runnable backRegistration;

    /// Wraps {@code content} with a bottom-docked {@link OSKKeyboardWidget}.
    private OSKHostWidget(Widget content) {
        this.content = Objects.requireNonNull(content);
        this.contentScope = new EnvironmentProvider(Environment.empty(), content);
        this.keyboard = new OSKKeyboardWidget(this::activeClient).onDismiss(this::hide);
        this.safeTray = SafeAreaWidget.of(keyboard).left(false).top(false).right(false).bottom(true);
        this.trayActivity = org.glavo.oruto.core.widgets.ActivityWidget.of(
                org.glavo.oruto.base.reactive.Signal.computed(() -> visible.get()
                        ? org.glavo.oruto.core.widgets.ActivityMode.VISIBLE
                        : org.glavo.oruto.core.widgets.ActivityMode.HIDDEN),
                safeTray);
        children(contentScope, trayActivity);
        onFocusIn(this::handleFocusIn);
        onFocusOut(this::handleFocusOut);
        onNavigation(EventPhase.CAPTURING, this::handleNavigation);
    }

    /// Creates an {@link OSKHostWidget} wrapping {@code content}.
    public static OSKHostWidget of(Widget content) {
        return new OSKHostWidget(content);
    }

    /// Sets the automatic display policy.
    public OSKHostWidget triggerPolicy(OSKTriggerPolicy policy) {
        checkMutation();
        this.triggerPolicy = Objects.requireNonNull(policy);
        return this;
    }

    /// Sets how gamepad focus triggers the keyboard tray (defaults to {@link OSKGamepadTriggerMode#ON_CONFIRM}).
    public OSKHostWidget gamepadTriggerMode(OSKGamepadTriggerMode mode) {
        checkMutation();
        this.gamepadTriggerMode = Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Returns the active gamepad trigger mode.
    public OSKGamepadTriggerMode gamepadTriggerMode() {
        return gamepadTriggerMode;
    }

    /// Installs pluggable pure-Java input method engines (first engine is active initially).
    public OSKHostWidget inputMethods(List<OSKInputMethodEngine> engines) {
        checkMutation();
        keyboard.inputMethods(engines);
        return this;
    }

    /// Overrides the mapping from {@link IMEInputMode} to {@link OSKLayout}.
    public OSKHostWidget layoutResolver(Function<IMEInputMode, OSKLayout> resolver) {
        checkMutation();
        this.layoutResolver = Objects.requireNonNull(resolver);
        return this;
    }

    /// Controls whether bottom {@link SafeAreaWidget} insets are applied inside the keyboard tray.
    public OSKHostWidget safeArea(boolean enabled) {
        checkMutation();
        safeTray.bottom(enabled);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the hosted {@link OSKKeyboardWidget}.
    public OSKKeyboardWidget keyboard() {
        return keyboard;
    }

    /// Reactive visibility state of the keyboard tray.
    public ReadableBooleanSignal isVisible() {
        return visible;
    }

    /// Shows the keyboard tray and registers a LIFO Back handler when hosted inside a {@link WindowHostSession}.
    public void show() {
        if (visible.peek()) {
            return;
        }
        visible.set(true);
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, OPEN_HINTS);
        registerBackHandler();
        if (isMounted()) {
            markDirty(DirtyDomain.LAYOUT);
        }
    }

    /// Hides the keyboard tray, resets any active composition, and removes the Back handler.
    public void hide() {
        unregisterBackHandler();
        keyboard.resetComposition();
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, null);
        if (!visible.peek()) {
            applyContentInputPane(Rect.EMPTY, Rect.EMPTY);
            return;
        }
        visible.set(false);
        pendingImeInsets = Rect.EMPTY;
        pendingInputPaneRect = Rect.EMPTY;
        applyContentInputPane(Rect.EMPTY, Rect.EMPTY);
        if (isMounted()) {
            markDirty(DirtyDomain.LAYOUT);
        }
    }

    /// Publishes dynamic {@link Environment#IME_INSETS} and {@link Environment#INPUT_PANE_RECT} to {@link #contentScope}.
    private void applyContentInputPane(Rect imeInsets, Rect occludedRect) {
        if (publishedImeInsets.equals(imeInsets) && publishedInputPaneRect.equals(occludedRect)) {
            return;
        }
        publishedImeInsets = imeInsets;
        publishedInputPaneRect = occludedRect;
        contentScope.setOverrides(Environment.empty()
                .with(Environment.IME_INSETS, imeInsets)
                .with(Environment.INPUT_PANE_RECT, occludedRect));
    }

    /// Defers publishing input-pane geometry from {@link #measure} until phase 8 (post-commit).
    private void scheduleContentInputPane(Rect imeInsets, Rect occludedRect) {
        pendingImeInsets = imeInsets;
        pendingInputPaneRect = occludedRect;
        if (!isMounted() || pendingInputPaneSync) return;
        pendingInputPaneSync = true;
        var guard = mountGuard();
        runtime().scheduleAfterCommit(() -> {
            pendingInputPaneSync = false;
            if (!guard.isAlive()) return;
            if (!visible.peek()) {
                applyContentInputPane(Rect.EMPTY, Rect.EMPTY);
            } else {
                applyContentInputPane(pendingImeInsets, pendingInputPaneRect);
            }
        });
    }

    /// Tracks visibility changes for layout invalidation.
    @Override protected void onMount() {
        super.onMount();
        watchLayout(visible::get);
        if (visible.peek()) {
            registerBackHandler();
        }
    }

    /// Cleans up active composition and Back handler registrations on unmount.
    @Override protected void onUnmount() {
        unregisterBackHandler();
        keyboard.resetComposition();
        activeClient = null;
        super.onUnmount();
    }

    /// Returns the currently focused editable client, if still active.
    private @Nullable TextInputClient activeClient() {
        return activeClient != null && activeClient.acceptsEdits() ? activeClient : null;
    }

    /// Reacts to focus entering an editable control inside {@link #content}.
    private void handleFocusIn(FocusEvent event) {
        if (!(event.target().widget() instanceof TextInputClient client) || !client.acceptsEdits()) {
            return;
        }
        activeClient = client;
        var mode = client.isPassword() ? IMEInputMode.PASSWORD : client.imeInputOptions().mode();
        keyboard.setLayout(layoutResolver.apply(mode));
        if (shouldAutoShow()) {
            show();
        }
    }

    /// Reacts to focus leaving an editing control; dismisses when no editable descendant keeps focus.
    private void handleFocusOut(FocusEvent event) {
        @Nullable var next = event.relatedTarget();
        if (next != null && next.widget() instanceof TextInputClient nextClient
                && nextClient.acceptsEdits() && isDescendant(next.widget(), content)) {
            return;
        }
        activeClient = null;
        keyboard.resetComposition();
        hide();
    }

    /// Checks whether {@code candidate} is located within {@code ancestor}.
    private static boolean isDescendant(Widget candidate, Widget ancestor) {
        for (@Nullable Widget w = candidate; w != null; w = w.parent()) {
            if (w == ancestor) {
                return true;
            }
        }
        return false;
    }

    /// Intercepts gamepad navigation at the host boundary to open on CONFIRM or drive the visible keyboard.
    private void handleNavigation(RoutedEventContext<UINavigationEvent> ctx) {
        var event = ctx.event();
        if (!visible.peek()) {
            @Nullable var client = activeClient();
            if (client == null || triggerPolicy == OSKTriggerPolicy.MANUAL) {
                return;
            }
            if (environment().get(Environment.INPUT_MODALITY) != InputModality.GAMEPAD) {
                return;
            }
            if (event.action() == org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM
                    && event.phase() == NavigationActionPhase.PRESSED) {
                var mode = client.isPassword() ? IMEInputMode.PASSWORD : client.imeInputOptions().mode();
                keyboard.setLayout(layoutResolver.apply(mode));
                show();
                keyboard.activateGamepadCursor();
                @Nullable var session = environment().get(WindowHostSession.CURRENT);
                if (session != null) {
                    session.triggerHaptic(event.controllerId(), HapticCue.CONFIRM);
                }
                ctx.preventDefault();
                ctx.stopPropagation();
            }
            return;
        }
        if (keyboard.handleGamepadNavigation(event)) {
            ctx.preventDefault();
            ctx.stopPropagation();
        }
    }

    /// Evaluates {@link #triggerPolicy} and {@link #gamepadTriggerMode} against the active session and modality.
    private boolean shouldAutoShow() {
        var modality = environment().get(Environment.INPUT_MODALITY);
        return switch (triggerPolicy) {
            case ALWAYS -> true;
            case MANUAL -> false;
            case TOUCH_OR_GAMEPAD -> modality == InputModality.TOUCH
                    || (modality == InputModality.GAMEPAD && gamepadTriggerMode == OSKGamepadTriggerMode.ON_FOCUS);
            case AUTO_WHEN_NO_NATIVE_IME -> {
                if (modality == InputModality.GAMEPAD && gamepadTriggerMode == OSKGamepadTriggerMode.ON_CONFIRM) {
                    yield false;
                }
                @Nullable var session = environment().get(WindowHostSession.CURRENT);
                yield session == null || !session.hasNativeIME();
            }
        };
    }

    /// Registers a LIFO Back handler with the enclosing {@link WindowHostSession}, if available.
    private void registerBackHandler() {
        if (backRegistration != null || !isMounted()) {
            return;
        }
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session != null) {
            backRegistration = session.pushBackHandler(() -> {
                if (!visible.peek()) {
                    return false;
                }
                hide();
                return true;
            });
        }
    }

    /// Removes the previously registered Back handler, if any.
    private void unregisterBackHandler() {
        if (backRegistration != null) {
            backRegistration.run();
            backRegistration = null;
        }
    }

    /// Shrinks the content viewport above the keyboard tray while visible.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean boundedWidth = Float.isFinite(limits.maxWidth());
        boolean boundedHeight = Float.isFinite(limits.maxHeight());
        float width = boundedWidth ? limits.maxWidth() : 0f;
        float height = boundedHeight ? limits.maxHeight() : 0f;
        if (!visible.peek()) {
            var contentMetrics = cx.layout(contentScope, limits);
            cx.place(contentScope, 0f, 0f);
            cx.layout(trayActivity, BoxConstraints.tightFor(0f, 0f));
            cx.place(trayActivity, 0f, contentMetrics.height());
            scheduleContentInputPane(Rect.EMPTY, Rect.EMPTY);
            var size = limits.constrain(new Size(contentMetrics.width(), contentMetrics.height()));
            return LayoutMetrics.of(size.width(), size.height());
        }
        float maxTrayHeight = boundedHeight ? limits.maxHeight() * 0.55f : Float.POSITIVE_INFINITY;
        var trayConstraints = boundedWidth
                ? new BoxConstraints(width, width, 0f, maxTrayHeight)
                : BoxConstraints.loose(new Size(Float.POSITIVE_INFINITY, maxTrayHeight));
        var trayMetrics = cx.layout(trayActivity, trayConstraints);
        float contentMaxHeight = boundedHeight
                ? Math.max(0f, height - trayMetrics.height())
                : Float.POSITIVE_INFINITY;
        var contentMetrics = cx.layout(contentScope, BoxConstraints.loose(new Size(
                boundedWidth ? width : Float.POSITIVE_INFINITY,
                contentMaxHeight)));
        float finalWidth = boundedWidth ? width : Math.max(contentMetrics.width(), trayMetrics.width());
        float finalHeight = boundedHeight ? height : contentMetrics.height() + trayMetrics.height();
        float trayTop = Math.max(0f, finalHeight - trayMetrics.height());
        cx.place(contentScope, 0f, 0f);
        cx.place(trayActivity, 0f, trayTop);
        Rect imeInsets = trayMetrics.height() > 0f ? new Rect(0f, 0f, 0f, trayMetrics.height()) : Rect.EMPTY;
        Rect occluded = trayMetrics.height() > 0f ? new Rect(0f, trayTop, finalWidth, trayMetrics.height()) : Rect.EMPTY;
        scheduleContentInputPane(imeInsets, occluded);
        return LayoutMetrics.of(finalWidth, finalHeight);
    }
}
