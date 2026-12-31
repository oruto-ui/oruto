package org.glavo.oruto.widgets;

import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A modal viewport overlay. Mount as the last child of a bounded stack.
@NotNullByDefault
public final class DialogWidget extends Component {
    /// Prefer the non-destructive action on entry.
    private boolean preferCancel;
    /// Whether the caller explicitly called {@link #autoFocusCancel(boolean)}.
    private boolean explicitAutoFocusCancel;
    /// Semantic role assigned to the confirmation button.
    private ActionRole confirmRole = ActionRole.PRIMARY;

    /// Requests initial focus on the cancel action.
    public DialogWidget autoFocusCancel(boolean enabled) {
        checkBeforeMount();
        preferCancel = enabled;
        explicitAutoFocusCancel = true;
        return this;
    }

    /// Sets the confirmation button's semantic role, defaulting destructive dialogs to focus cancel.
    public DialogWidget confirmRole(ActionRole role) {
        checkBeforeMount();
        Objects.requireNonNull(role, "role");
        if (role == ActionRole.CANCEL) {
            throw new IllegalArgumentException("Confirmation role cannot be CANCEL");
        }
        confirmRole = role;
        if (role == ActionRole.DESTRUCTIVE && !explicitAutoFocusCancel) {
            preferCancel = true;
        }
        return this;
    }

    /// Cause retained across the modal barrier.
    private FocusOrigin previousOrigin = FocusOrigin.PROGRAMMATIC;

    /// Accessible caption.
    private final String title;
    /// Content retained across openings.
    private final Widget body;
    /// Local visibility for an uncontrolled dialog.
    private final BooleanSignal local = Signal.ofBoolean(false);
    /// Authoritative visibility source.
    private ReadableBooleanSignal visible = local;
    /// Visibility requests sent to the owner.
    private Consumer<Boolean> change = local::set;
    /// Permission to dismiss the panel.
    private BooleanSupplier allowClose = () -> true;
    /// Accepted confirmation action.
    private Runnable confirm = () -> {};
    /// Optional multi-role typed dialog actions rendered through {@link ButtonBarWidget}.
    private @Nullable @Unmodifiable List<DialogAction<?>> typedActions;
    /// Optional callback invoked when a closing typed action succeeds after veto check.
    private @Nullable Consumer<@Nullable Object> onTypedResult;
    /// Affirmative button label.
    private String accept = "OK";
    /// Optional dismissal button label; null omits the cancel button (single-action mode).
    private @Nullable String cancel = "Cancel";
    /// Previously focused widget or subpart.
    private @Nullable FocusTarget previous;
    /// Whether the previous target had keyboard focus ring visible.
    private boolean previousVisible;
    /// Prevents focus restoration to a recycled target.
    private @Nullable MountGuard guard;

    /// Creates a closed modal.
    private DialogWidget(String title, Widget body) {
        this.title = title;
        this.body = body;
    }

    /// Uses local visibility.
    public static DialogWidget of(String title, Widget body) {
        return new DialogWidget(title, body);
    }

    /// Delegates visibility decisions to the caller.
    public static DialogWidget controlled(String title, Widget body, ReadableBooleanSignal visible, Consumer<Boolean> change) {
        var dialog = of(title, body);
        dialog.visible = visible;
        dialog.change = change;
        return dialog;
    }

    /// Sets labels for subsequent openings; a null {@code cancel} renders a single-action dialog.
    public DialogWidget actions(String confirm, @Nullable String cancel) {
        checkBeforeMount();
        this.accept = Objects.requireNonNull(confirm, "confirm");
        this.cancel = cancel;
        return this;
    }

    /// Registers an action for accepted confirmation.
    public DialogWidget onConfirm(Runnable action) {
        checkMutation();
        confirm = action;
        return this;
    }

    /// Allows dismissal to be vetoed.
    public DialogWidget onCloseRequest(BooleanSupplier allow) {
        checkMutation();
        allowClose = allow;
        return this;
    }

    /// Configures multi-role typed dialog actions rendered via {@link ButtonBarWidget}.
    public DialogWidget buttonBar(List<? extends DialogAction<?>> actions) {
        checkBeforeMount();
        Objects.requireNonNull(actions, "actions");
        this.typedActions = List.copyOf(actions);
        if (!explicitAutoFocusCancel) {
            for (var action : this.typedActions) {
                if (action.role() == ActionRole.DESTRUCTIVE) {
                    preferCancel = true;
                    break;
                }
            }
        }
        return this;
    }

    /// Registers the callback invoked when a closing typed result action is accepted.
    void onTypedResult(Consumer<@Nullable Object> callback) {
        this.onTypedResult = Objects.requireNonNull(callback, "callback");
    }

    /// Consults the dismissal veto callback without mutating visibility state.
    boolean canClose() {
        return isOpen() && allowClose.getAsBoolean();
    }

    /// Requests presentation.
    public void open() {
        checkMutation();
        if (!isDisabled() && !isOpen()) change.accept(true);
    }

    /// Requests dismissal after consulting the veto callback.
    public boolean close() {
        checkMutation();
        if (!isOpen() || !allowClose.getAsBoolean()) return false;
        change.accept(false);
        return true;
    }

    /// Current authoritative visibility.
    public boolean isOpen() {
        return visible.peek();
    }

    /// Presents the modal above regular content.
    @Override
    public boolean isOverlay() {
        return isOpen();
    }

    /// Reserves the available surface only while showing the scrim.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (isOpen() && Float.isFinite(limits.maxWidth()) && Float.isFinite(limits.maxHeight())) {
            limits = BoxConstraints.tightFor(limits.maxWidth(), limits.maxHeight());
        }
        return super.measure(cx, limits);
    }

    /// Changes focus only after the new barrier state has been published.
    @Override
    protected Widget build(BuildContext cx) {
        var ui = cx.runtime();
        var focus = ui.focusManager();
        watchPaint(visible::get);
        cx.scope().effect(() -> {
            if (visible.get()) {
                previous = focus.currentFocus();
                guard = previous == null ? null : previous.widget().mountGuard();
                previousVisible = focus.isFocusVisible();
                previousOrigin = java.util.Objects.requireNonNullElse(focus.currentFocusOrigin(), FocusOrigin.PROGRAMMATIC);
                ui.scheduleAfterCommit(() -> {
                    if (isMounted() && isOpen()) focus.focusInitial(this, FocusOrigin.PROGRAMMATIC);
                });
            } else if (previous != null) {
                FocusTarget target = previous;
                @Nullable MountGuard mount = guard;
                boolean showRing = previousVisible;
                var cause = previousOrigin;
                previous = null;
                guard = null;
                previousVisible = false;
                ui.scheduleAfterCommit(() -> {
                    if (!isOpen() && mount != null && mount.isAlive()) focus.requestFocus(target, cause, showRing);
                });
            }
        });
        return ShowWidget.when(visible, this::panel);
    }

    /// Releases saved focus references when the dialog unmounts while open.
    @Override protected void onUnmount() {
        previous = null;
        guard = null;
        previousVisible = false;
    }

    /// Leaves Escape to a nested control when it has already handled the key; handles Enter default action.
    private void dialogKey(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> event) {
        if (event.event().action() != KeyAction.DOWN || event.isDefaultPrevented()) {
            return;
        }
        var key = event.event().physicalKey();
        if (key == PhysicalKey.ESCAPE) {
            event.preventDefault();
            event.stopPropagation();
            close();
        } else if (key == PhysicalKey.ENTER && typedActions != null) {
            var focused = runtime().focusManager().currentFocus();
            if (focused != null && focused.widget() instanceof ActionButtonWidget) {
                return;
            }
            for (var action : typedActions) {
                if (action.closesDialog() && action.role() == ActionRole.PRIMARY) {
                    if (action.disabled() != null && action.disabled().peek()) return;
                    event.preventDefault();
                    event.stopPropagation();
                    triggerTypedAction(action);
                    return;
                }
            }
        }
    }

    /// Executes a typed dialog action respecting non-closing flags and dismissal vetoes.
    private void triggerTypedAction(DialogAction<?> action) {
        if (!action.closesDialog()) {
            if (action.onTrigger() != null) action.onTrigger().run();
            return;
        }
        if (action.role() == ActionRole.CANCEL) {
            if (close() && action.onTrigger() != null) {
                action.onTrigger().run();
            }
            return;
        }
        if (canClose()) {
            @Nullable Object result = action.resultSupplier().get();
            if (onTypedResult != null) {
                onTypedResult.accept(result);
            } else {
                change.accept(false);
            }
            if (action.onTrigger() != null) {
                action.onTrigger().run();
            }
        }
    }

    /// Builds the footer {@link ButtonBarWidget} for either legacy binary actions or typed N-button actions.
    private ButtonBarWidget buildFooter() {
        var items = new ArrayList<ButtonBarItem>();
        if (typedActions != null) {
            for (var action : typedActions) {
                items.add(new ButtonBarItem(
                        action.id(),
                        action.label(),
                        action.role(),
                        () -> triggerTypedAction(action),
                        action.disabled(),
                        null
                ));
            }
        } else {
            items.add(new ButtonBarItem(accept, accept, confirmRole, () -> {
                if (close()) confirm.run();
            }, null, null));
            if (cancel != null) {
                items.add(new ButtonBarItem(cancel, cancel, ActionRole.CANCEL, this::close, null, null));
            }
        }
        var bar = ButtonBarWidget.of(items).minButtonWidth(ButtonBarWidget.DEFAULT_MIN_BUTTON_WIDTH).gap(10);
        if (preferCancel) {
            bar.autoFocusCancel(true);
        }
        return bar;
    }

    /// Provides a centered panel and a full-window modal barrier.
    private Widget panel() {
        var env = environment();
        var actions = buildFooter();
        Widget heading = env.containsLocal(TextWidget.FONTS)
                ? TextWidget.of(title).style(s -> s.bind(StyleKey.FONT_SIZE,
                        () -> Theme.from(environment()).fontSize(org.glavo.oruto.theme.ControlSize.XL))
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textPrimary()))
                : BoxWidget.create();
        var extent = BoxWidget.create();
        var card = extent.borderWidth(org.glavo.oruto.core.layout.BorderWidth.dp(1))
                .style(s -> s.paddingInline(24).paddingBlock(24)
                        .bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textPrimary())
                        .bind(StyleKey.CORNER_RADII, () -> org.glavo.oruto.base.geometry.CornerRadii.all(
                                Theme.from(environment()).metrics().radiusLg()))
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                        .bind(StyleKey.BORDER_COLOR, () -> {
                            var current = Theme.from(environment());
                            return current.appearance() == org.glavo.oruto.theme.ThemeAppearance.HIGH_CONTRAST
                                    ? current.palette().border() : current.palette().borderSubtle();
                        })
                        .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationLg()))
                .child(FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.STRETCH)
                        .gap(18).children(heading, new ContentSlotWidget(body), actions));
        var cardSlot = new org.glavo.oruto.core.component.ContainerWidget() {
            { children(card); }
            @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                boolean vertical = cx.writingMode().isVertical();
                float maxW = Float.isFinite(limits.maxWidth()) ? Math.max(0, limits.maxWidth() - 32) : 400;
                float maxH = Float.isFinite(limits.maxHeight()) ? Math.max(0, limits.maxHeight() - 32) : 400;
                var tight = vertical
                        ? new BoxConstraints(0, maxW, Math.min(400, maxH), Math.min(400, maxH))
                        : new BoxConstraints(Math.min(400, maxW), Math.min(400, maxW), 0, maxH);
                var m = cx.layout(card, tight, false);
                cx.place(card, 0, 0);
                return m;
            }
        };
        var scrim = BoxWidget.create().style(s -> s.bind(StyleKey.BACKGROUND,
                        () -> Brush.solid(Theme.from(environment()).palette().overlayScrim())))
                .child(StackWidget.create().alignment(Alignment.CENTER).children(cardSlot));
        return scrim.semanticName(title).focusScope(new FocusScopeConfig(true, 0))
                .hitTestPolicy(HitTestPolicy.MODAL_BARRIER)
                .onKey(EventPhase.BUBBLING, this::dialogKey)
                .onKey(EventPhase.AT_TARGET, this::dialogKey);
    }
}
