package org.glavo.oruto.widgets.osk;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEvent;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.SafeAreaWidget;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Container that docks an {@link OSKKeyboard} at the bottom whenever an editable {@link TextInputClient}
/// inside its content subtree gains focus under the active {@link OSKTriggerPolicy}.
@NotNullByDefault
public final class OSKHost extends ContainerWidget {
    /// Application content mounted above the keyboard tray.
    private final Widget content;
    /// Bottom-docked virtual keyboard widget.
    private final OSKKeyboard keyboard;
    /// Optional safe-area wrapper applied to the keyboard tray.
    private final SafeAreaWidget safeTray;
    /// Whether the bottom keyboard tray is currently displayed.
    private final BooleanSignal visible = Signal.ofBoolean(false);
    /// Active trigger policy controlling automatic opening.
    private OSKTriggerPolicy triggerPolicy = OSKTriggerPolicy.AUTO_WHEN_NO_NATIVE_IME;
    /// Maps focused input modes to keyboard layouts.
    private Function<IMEInputMode, OSKLayout> layoutResolver = OSKLayouts::forInputMode;
    /// Whether bottom safe insets are applied inside the keyboard tray.
    private boolean useSafeArea = true;
    /// Currently focused editable client within {@link #content}.
    private @Nullable TextInputClient activeClient;
    /// Active LIFO Back handler registration while visible.
    private @Nullable Runnable backRegistration;

    /// Wraps `content` with a bottom-docked {@link OSKKeyboard}.
    private OSKHost(Widget content) {
        this.content = Objects.requireNonNull(content);
        this.keyboard = new OSKKeyboard(this::activeClient).onDismiss(this::hide);
        this.safeTray = SafeAreaWidget.of(keyboard).left(false).top(false).right(false).bottom(true);
        children(content, safeTray);
        onFocusIn(this::handleFocusIn);
        onFocusOut(this::handleFocusOut);
    }

    /// Creates an {@link OSKHost} wrapping `content`.
    public static OSKHost of(Widget content) {
        return new OSKHost(content);
    }

    /// Sets the automatic display policy.
    public OSKHost triggerPolicy(OSKTriggerPolicy policy) {
        this.triggerPolicy = Objects.requireNonNull(policy);
        return this;
    }

    /// Installs pluggable pure-Java input method engines (first engine is active initially).
    public OSKHost inputMethods(List<OSKInputMethodEngine> engines) {
        keyboard.inputMethods(engines);
        return this;
    }

    /// Overrides the mapping from {@link IMEInputMode} to {@link OSKLayout}.
    public OSKHost layoutResolver(Function<IMEInputMode, OSKLayout> resolver) {
        this.layoutResolver = Objects.requireNonNull(resolver);
        return this;
    }

    /// Controls whether bottom {@link SafeAreaWidget} insets are applied inside the keyboard tray.
    public OSKHost safeArea(boolean enabled) {
        checkMutation();
        useSafeArea = enabled;
        safeTray.bottom(enabled);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the hosted {@link OSKKeyboard}.
    public OSKKeyboard keyboard() {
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
        registerBackHandler();
        if (isMounted()) {
            markDirty(DirtyDomain.LAYOUT);
        }
    }

    /// Hides the keyboard tray, resets any active composition, and removes the Back handler.
    public void hide() {
        unregisterBackHandler();
        keyboard.resetComposition();
        if (!visible.peek()) {
            return;
        }
        visible.set(false);
        if (isMounted()) {
            markDirty(DirtyDomain.LAYOUT);
        }
    }

    /// Tracks visibility changes for layout invalidation.
    @Override protected void onMount() {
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

    /// Checks whether `candidate` is located within `ancestor`.
    private static boolean isDescendant(Widget candidate, Widget ancestor) {
        for (@Nullable Widget w = candidate; w != null; w = w.parent()) {
            if (w == ancestor) {
                return true;
            }
        }
        return false;
    }

    /// Evaluates {@link #triggerPolicy} against the active session and input modality.
    private boolean shouldAutoShow() {
        return switch (triggerPolicy) {
            case ALWAYS -> true;
            case MANUAL -> false;
            case TOUCH_OR_GAMEPAD -> {
                var modality = environment().get(Environment.INPUT_MODALITY);
                yield modality == InputModality.TOUCH || modality == InputModality.GAMEPAD;
            }
            case AUTO_WHEN_NO_NATIVE_IME -> {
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
            var contentMetrics = cx.layout(content, limits);
            cx.place(content, 0f, 0f);
            cx.layout(safeTray, BoxConstraints.tightFor(0f, 0f));
            cx.place(safeTray, 0f, contentMetrics.height());
            var size = limits.constrain(new Size(contentMetrics.width(), contentMetrics.height()));
            return LayoutMetrics.of(size.width(), size.height());
        }
        float maxTrayHeight = boundedHeight ? limits.maxHeight() * 0.55f : Float.POSITIVE_INFINITY;
        var trayMetrics = cx.layout(safeTray, BoxConstraints.loose(new Size(
                boundedWidth ? width : Float.POSITIVE_INFINITY,
                maxTrayHeight)));
        float contentMaxHeight = boundedHeight
                ? Math.max(0f, height - trayMetrics.height())
                : Float.POSITIVE_INFINITY;
        var contentMetrics = cx.layout(content, BoxConstraints.loose(new Size(
                boundedWidth ? width : Float.POSITIVE_INFINITY,
                contentMaxHeight)));
        float finalWidth = boundedWidth ? width : Math.max(contentMetrics.width(), trayMetrics.width());
        float finalHeight = boundedHeight ? height : contentMetrics.height() + trayMetrics.height();
        if (trayMetrics.width() < finalWidth) {
            trayMetrics = cx.layout(safeTray, new BoxConstraints(finalWidth, finalWidth, 0f, maxTrayHeight));
        }
        cx.place(content, 0f, 0f);
        cx.place(safeTray, 0f, Math.max(0f, finalHeight - trayMetrics.height()));
        return LayoutMetrics.of(finalWidth, finalHeight);
    }
}
