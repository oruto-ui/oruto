package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.ModalWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Authentic WinUI 3 two-zone `ContentDialog` built on {@link ModalWidget} with equal-width
/// three-action footer, `defaultButton` Enter shortcut, `onCloseRequest` veto, and focus restoration.
@NotNullByDefault
public final class Fluent2ContentDialogWidget extends Component {
    /// Dialog heading text.
    private final String title;
    /// Scrollable content source.
    private final WidgetSource body;
    /// Local open state for uncontrolled dialogs.
    private final BooleanSignal localOpen = Signal.ofBoolean(false);
    /// Authoritative open state signal.
    private ReadableBooleanSignal visible = localOpen;
    /// Open state change handler.
    private Consumer<Boolean> onOpenChange = localOpen::set;
    /// Optional imperative dialog controller.
    private @Nullable DialogController controller;
    /// Attached controller mount generation.
    private @Nullable MountId controllerMountId;
    /// Primary button caption, or null to omit.
    private @Nullable String primaryButtonText;
    /// Secondary button caption, or null to omit.
    private @Nullable String secondaryButtonText;
    /// Close button caption, or null to omit.
    private @Nullable String closeButtonText = "Close";
    /// Default accented button activated on Enter.
    private Fluent2ContentDialogDefaultButton defaultButton = Fluent2ContentDialogDefaultButton.PRIMARY;
    /// Reactive enabled flag for the primary button.
    private ReadableBooleanSignal primaryEnabled = Signal.ofBoolean(true);
    /// Reactive enabled flag for the secondary button.
    private ReadableBooleanSignal secondaryEnabled = Signal.ofBoolean(true);
    /// Primary click listener.
    private Runnable onPrimaryClick = () -> {};
    /// Secondary click listener.
    private Runnable onSecondaryClick = () -> {};
    /// Close click listener.
    private Runnable onCloseClick = () -> {};
    /// Optional outcome callback receiving the button result.
    private Consumer<Fluent2ContentDialogResult> onResult = _ -> {};
    /// Close veto guard consulted on Escape, Close button, or controller close.
    private BooleanSupplier allowClose = () -> true;
    /// Minimum card width in dp.
    private float minWidth = 320f;
    /// Maximum card width in dp.
    private float maxWidth = 548f;

    /// Constructs an uncontrolled dialog with {@code title} and {@code body}.
    private Fluent2ContentDialogWidget(String title, WidgetSource body) {
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        semanticName(title);
    }

    /// Creates an uncontrolled WinUI 3 content dialog.
    public static Fluent2ContentDialogWidget of(String title, WidgetSource body) {
        return new Fluent2ContentDialogWidget(title, body);
    }

    /// Creates a controlled WinUI 3 content dialog bound to {@code open}.
    public static Fluent2ContentDialogWidget controlled(
            ReadableBooleanSignal open, Consumer<Boolean> onOpenChange, String title, WidgetSource body) {
        var dialog = new Fluent2ContentDialogWidget(title, body);
        dialog.visible = Objects.requireNonNull(open, "open");
        dialog.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        return dialog;
    }

    /// Binds an optional {@link DialogController}.
    public Fluent2ContentDialogWidget controller(@Nullable DialogController value) {
        checkBeforeMount();
        this.controller = value;
        return this;
    }

    /// Sets the primary button label (`null` omits it).
    public Fluent2ContentDialogWidget primaryButtonText(@Nullable String text) {
        checkBeforeMount();
        this.primaryButtonText = text;
        return this;
    }

    /// Sets the secondary button label (`null` omits it).
    public Fluent2ContentDialogWidget secondaryButtonText(@Nullable String text) {
        checkBeforeMount();
        this.secondaryButtonText = text;
        return this;
    }

    /// Sets the close button label (`null` omits it).
    public Fluent2ContentDialogWidget closeButtonText(@Nullable String text) {
        checkBeforeMount();
        this.closeButtonText = text;
        return this;
    }

    /// Designates which button uses Accent fill and responds to Enter.
    public Fluent2ContentDialogWidget defaultButton(Fluent2ContentDialogDefaultButton value) {
        checkBeforeMount();
        this.defaultButton = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Binds reactive enabled state for the primary button.
    public Fluent2ContentDialogWidget primaryEnabled(ReadableBooleanSignal signal) {
        checkBeforeMount();
        this.primaryEnabled = Objects.requireNonNull(signal, "signal");
        return this;
    }

    /// Binds reactive enabled state for the secondary button.
    public Fluent2ContentDialogWidget secondaryEnabled(ReadableBooleanSignal signal) {
        checkBeforeMount();
        this.secondaryEnabled = Objects.requireNonNull(signal, "signal");
        return this;
    }

    /// Registers a callback fired when the primary action completes.
    public Fluent2ContentDialogWidget onPrimaryClick(Runnable action) {
        checkMutation();
        this.onPrimaryClick = Objects.requireNonNull(action, "action");
        return this;
    }

    /// Registers a callback fired when the secondary action completes.
    public Fluent2ContentDialogWidget onSecondaryClick(Runnable action) {
        checkMutation();
        this.onSecondaryClick = Objects.requireNonNull(action, "action");
        return this;
    }

    /// Registers a callback fired when the close button completes.
    public Fluent2ContentDialogWidget onCloseClick(Runnable action) {
        checkMutation();
        this.onCloseClick = Objects.requireNonNull(action, "action");
        return this;
    }

    /// Registers a callback receiving the final {@link Fluent2ContentDialogResult}.
    public Fluent2ContentDialogWidget onResult(Consumer<Fluent2ContentDialogResult> listener) {
        checkMutation();
        this.onResult = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Installs a dismissal veto callback consulted on close requests.
    public Fluent2ContentDialogWidget onCloseRequest(BooleanSupplier allow) {
        checkMutation();
        this.allowClose = Objects.requireNonNull(allow, "allow");
        return this;
    }

    /// Configures card width bounds (defaults to WinUI 3 `[320, 548]`).
    public Fluent2ContentDialogWidget widthBounds(float minWidth, float maxWidth) {
        checkBeforeMount();
        if (!(minWidth > 0f && maxWidth >= minWidth && Float.isFinite(maxWidth))) {
            throw new IllegalArgumentException("Invalid dialog width bounds");
        }
        this.minWidth = minWidth;
        this.maxWidth = maxWidth;
        return this;
    }

    /// Opens the dialog if closed.
    public void open() {
        checkMutation();
        if (!org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this) && !isOpen()) onOpenChange.accept(true);
    }

    /// Attempts to close the dialog respecting {@link #allowClose}.
    public boolean close() {
        checkMutation();
        if (!isOpen() || !allowClose.getAsBoolean()) return false;
        onOpenChange.accept(false);
        onResult.accept(Fluent2ContentDialogResult.NONE);
        return true;
    }

    /// Returns whether the dialog is currently visible.
    public boolean isOpen() {
        return visible.peek();
    }

    @Override
    public boolean isOverlay() {
        return isOpen();
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (isOpen() && Float.isFinite(limits.maxWidth()) && Float.isFinite(limits.maxHeight())) {
            limits = BoxConstraints.tightFor(limits.maxWidth(), limits.maxHeight());
        }
        return super.measure(cx, limits);
    }

    @Override
    protected Widget build(BuildContext cx) {
        if (controller != null) {
            controllerMountId = controller.attach(this, this::close);
            cx.scope().onDispose(() -> {
                if (controller != null && controllerMountId != null) {
                    controller.detach(this, controllerMountId);
                    controllerMountId = null;
                }
            });
        }
        watchPaint(visible::get);
        var modal = ModalWidget.controlled(visible, next -> {
                    if (!next) {
                        onOpenChange.accept(false);
                        onResult.accept(Fluent2ContentDialogResult.NONE);
                    } else {
                        onOpenChange.accept(true);
                    }
                }, this::buildCard)
                .title(title)
                .framed(false)
                .dismissOnBackdropClick(false)
                .dismissOnEscape(true)
                .maxWidth(maxWidth)
                .onCloseRequest(allowClose);
        modal.onKey(EventPhase.BUBBLING, this::handleEnterKey);
        modal.onKey(EventPhase.AT_TARGET, this::handleEnterKey);
        return modal;
    }

    /// Invokes the configured `defaultButton` when Enter is pressed outside an already-focused button.
    private void handleEnterKey(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (cx.isDefaultPrevented() || cx.event().action() != KeyAction.DOWN
                || cx.event().physicalKey() != PhysicalKey.ENTER) {
            return;
        }
        var focused = runtime().focusManager().currentFocus();
        if (focused != null && focused.widget() instanceof ActionButtonWidget) {
            return;
        }
        switch (defaultButton) {
            case PRIMARY -> {
                if (primaryButtonText != null && primaryEnabled.peek()) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    triggerPrimary();
                }
            }
            case SECONDARY -> {
                if (secondaryButtonText != null && secondaryEnabled.peek()) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    triggerSecondary();
                }
            }
            case CLOSE -> {
                if (closeButtonText != null) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    triggerClose();
                }
            }
            case NONE -> {}
        }
    }

    private void triggerPrimary() {
        if (!allowClose.getAsBoolean()) return;
        onOpenChange.accept(false);
        onPrimaryClick.run();
        onResult.accept(Fluent2ContentDialogResult.PRIMARY);
    }

    private void triggerSecondary() {
        if (!allowClose.getAsBoolean()) return;
        onOpenChange.accept(false);
        onSecondaryClick.run();
        onResult.accept(Fluent2ContentDialogResult.SECONDARY);
    }

    private void triggerClose() {
        if (!allowClose.getAsBoolean()) return;
        onOpenChange.accept(false);
        onCloseClick.run();
        onResult.accept(Fluent2ContentDialogResult.NONE);
    }

    /// Builds the WinUI 3 two-zone card: elevated content zone above a `1dp` divider and subtle action footer.
    private Widget buildCard() {
        Widget heading = environment().containsLocal(TextWidget.FONTS)
                ? Fluent2Text.of(title, Fluent2TypeScale.SUBTITLE).materialize()
                : BoxWidget.create();
        var bodyScroll = ScrollViewWidget.of(body.materialize()).fitWidth(true);
        var topZone = BoxWidget.create()
                .style(s -> s.paddingInline(24f).paddingBlock(24f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                        .set(StyleKey.CORNER_RADII, new CornerRadii(8f, 8f, 0f, 0f)))
                .child(ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(heading, bodyScroll));

        var buttons = new ArrayList<Widget>(3);
        if (primaryButtonText != null) {
            boolean isDefault = defaultButton == Fluent2ContentDialogDefaultButton.PRIMARY;
            var btn = ActionButtonWidget.of(primaryButtonText, this::triggerPrimary)
                    .variant(isDefault ? ControlVariant.ACCENT : ControlVariant.SECONDARY)
                    .controlStyle(isDefault ? ControlStyle.FILL : ControlStyle.OUTLINE)
                    .size(ControlSize.M)
                    .disabled(!primaryEnabled.peek());
            btn.whenActive(scope -> scope.effect(() -> {
                boolean enabled = primaryEnabled.get();
                btn.runtime().scheduleAfterCommit(() -> {
                    if (btn.isMounted()) btn.disabled(!enabled);
                });
            }));
            buttons.add(FlexLayoutData.grow(1f).applyTo(btn));
        }
        if (secondaryButtonText != null) {
            boolean isDefault = defaultButton == Fluent2ContentDialogDefaultButton.SECONDARY;
            var btn = ActionButtonWidget.of(secondaryButtonText, this::triggerSecondary)
                    .variant(isDefault ? ControlVariant.ACCENT : ControlVariant.SECONDARY)
                    .controlStyle(isDefault ? ControlStyle.FILL : ControlStyle.OUTLINE)
                    .size(ControlSize.M)
                    .disabled(!secondaryEnabled.peek());
            btn.whenActive(scope -> scope.effect(() -> {
                boolean enabled = secondaryEnabled.get();
                btn.runtime().scheduleAfterCommit(() -> {
                    if (btn.isMounted()) btn.disabled(!enabled);
                });
            }));
            buttons.add(FlexLayoutData.grow(1f).applyTo(btn));
        }
        if (closeButtonText != null) {
            boolean isDefault = defaultButton == Fluent2ContentDialogDefaultButton.CLOSE;
            var btn = ActionButtonWidget.of(closeButtonText, this::triggerClose)
                    .variant(isDefault ? ControlVariant.ACCENT : ControlVariant.SECONDARY)
                    .controlStyle(isDefault ? ControlStyle.FILL : ControlStyle.OUTLINE)
                    .size(ControlSize.M);
            buttons.add(FlexLayoutData.grow(1f).applyTo(btn));
        }

        var footerRow = RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(buttons.toArray(Widget[]::new));
        var bottomZone = BoxWidget.create()
                .style(s -> s.paddingInline(24f).paddingBlock(24f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceSubtle()))
                        .set(StyleKey.CORNER_RADII, new CornerRadii(0f, 0f, 8f, 8f)))
                .child(footerRow);

        var card = BoxWidget.create()
                .style(s -> s.borderWidth(1f)
                        .set(StyleKey.CORNER_RADII, CornerRadii.all(8f))
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                        .bind(StyleKey.BORDER_COLOR, () -> {
                            var t = Theme.from(environment());
                            return t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                    ? t.palette().border() : t.palette().borderSubtle();
                        })
                        .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationLg()))
                .child(ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(topZone, DividerWidget.horizontal(), bottomZone));

        return new ContainerWidget() {
            { children(card); }
            @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                float availW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : maxWidth;
                float w = Math.max(Math.min(minWidth, availW), Math.min(maxWidth, availW));
                var m = cx.layout(card, new BoxConstraints(w, w, 0f, limits.maxHeight()), false);
                cx.place(card, 0f, 0f);
                return m;
            }
        };
    }
}
