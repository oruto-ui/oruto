package cloud.oruto.widgets;

import cloud.oruto.base.reactive.BooleanSignal;
import cloud.oruto.base.reactive.ReadableBooleanSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.MountGuard;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.Show;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.focus.FocusScopeConfig;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.HitTestPolicy;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Alignment;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.MainAxisAlignment;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.PlatformEtiquette;
import cloud.oruto.widgets.theme.Theme;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A modal viewport overlay. Mount as the last child of a bounded stack.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Dialog extends Component {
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
    /// Affirmative button label.
    private String accept = "OK";
    /// Dismissal button label.
    private String cancel = "Cancel";
    /// Previously focused widget or subpart.
    private @Nullable FocusTarget previous;
    /// Prevents focus restoration to a recycled target.
    private @Nullable MountGuard guard;

    /// Creates a closed modal.
    private Dialog(String title, Widget body) {
        this.title = title;
        this.body = body;
    }

    /// Uses local visibility.
    public static Dialog of(String title, Widget body) {
        return new Dialog(title, body);
    }

    /// Delegates visibility decisions to the caller.
    public static Dialog controlled(String title, Widget body, ReadableBooleanSignal visible, Consumer<Boolean> change) {
        var dialog = of(title, body);
        dialog.visible = visible;
        dialog.change = change;
        return dialog;
    }

    /// Sets labels for subsequent openings.
    public Dialog actions(String confirm, String cancel) {
        this.accept = confirm;
        this.cancel = cancel;
        return this;
    }

    /// Registers an action for accepted confirmation.
    public Dialog onConfirm(Runnable action) {
        confirm = action;
        return this;
    }

    /// Allows dismissal to be vetoed.
    public Dialog onCloseRequest(BooleanSupplier allow) {
        allowClose = allow;
        return this;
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
        cx.scope().effect(() -> {
            if (visible.get()) {
                previous = focus.currentFocus();
                guard = previous == null ? null : previous.widget().mountGuard();
                ui.scheduleAfterCommit(() -> {
                    if (isMounted() && isOpen()) focus.moveFocusNext();
                });
            } else if (previous != null) {
                FocusTarget target = previous;
                @Nullable MountGuard mount = guard;
                previous = null;
                guard = null;
                ui.scheduleAfterCommit(() -> {
                    if (!isOpen() && mount != null && mount.isAlive()) focus.requestFocus(target, true);
                });
            }
        });
        return Show.when(visible, this::panel);
    }

    /// Provides a centered panel and a full-window modal barrier.
    private Widget panel() {
        var env = environment();
        var primary = ActionButton.of(accept, () -> {
            if (close()) confirm.run();
        }).variant(ControlVariant.ACCENT);
        var secondary = ActionButton.of(cancel, this::close).controlStyle(ControlStyle.OUTLINE);
        boolean first = env.get(PlatformEtiquette.KEY).confirmButtonFirst();
        var actions = Row.create().gap(10).mainAxisAlignment(MainAxisAlignment.END)
                .children(first ? primary : secondary, first ? secondary : primary);
        Widget heading = env.containsLocal(TextWidget.FONTS)
                ? TextWidget.of(title).style(s -> s.fontSize(19)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(env).palette().textPrimary()))
                : Box.create();
        var card = Box.create().width(380).style(s -> s.paddingInline(24).paddingBlock(24)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(env).palette().textPrimary())
                .rounded(Theme.from(env).metrics().radiusLg())
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(env).palette().surfaceElevated()))
                .bind(StyleKey.SHADOW, () -> Theme.from(env).metrics().elevationLg()))
                .child(Column.create().gap(18).children(heading, new ContentSlot(body), actions));
        var scrim = Box.create().style(s -> s.bind(StyleKey.BACKGROUND,
                        () -> Brush.solid(Theme.from(env).palette().overlayScrim())))
                .child(Stack.create().alignment(Alignment.CENTER).children(card));
        return scrim.semanticName(title).focusScope(new FocusScopeConfig(true, 0))
                .hitTestPolicy(HitTestPolicy.MODAL_BARRIER).onKey(EventPhase.BUBBLING, event -> {
                    if (event.event().physicalKey() == PhysicalKey.ESCAPE && event.event().action() == KeyAction.DOWN
                            && !event.isDefaultPrevented()) {
                        event.preventDefault();
                        event.stopPropagation();
                        close();
                    }
                });
    }
}
