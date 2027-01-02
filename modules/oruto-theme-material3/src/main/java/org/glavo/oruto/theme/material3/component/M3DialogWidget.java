package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.PortalKey;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ContentSlotWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.ModalWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 modal or full-screen dialog composing {@link DialogWidget} and {@link ModalWidget}
/// for focus trapping, focus restoration, Escape/Back dismissal, close vetoing, and adaptive switching at `600dp`.
@NotNullByDefault
public final class M3DialogWidget extends Component {
    /// Width threshold below which adaptive dialogs present in full-screen mode.
    public static final float FULL_SCREEN_BREAKPOINT = 600f;

    /// Dialog headline title.
    private final String title;
    /// Dialog body content widget.
    private final Widget body;
    /// Controlled open signal.
    private final ReadableBooleanSignal open;
    /// Callback invoked on dismissal request.
    private final Runnable onDismiss;
    /// Optional centered top icon.
    private @Nullable Widget icon;
    /// Confirm button label.
    private String confirmLabel = "OK";
    /// Optional cancel button label.
    private @Nullable String cancelLabel = "Cancel";
    /// Semantic role for the confirmation action.
    private ActionRole confirmRole = ActionRole.PRIMARY;
    /// Confirm callback invoked before dismissal.
    private @Nullable Runnable onConfirm;
    /// Optional close veto callback forwarded to the active modal host.
    private BooleanSupplier allowClose = () -> true;
    /// Whether full-screen presentation is forced regardless of viewport width.
    private boolean fullScreen;
    /// Whether full-screen presentation engages below `600dp` and falls back to modal dialog at or above `600dp`.
    private boolean adaptiveFullScreen;
    /// Trailing primary text button label in full-screen mode.
    private String saveLabel = "Save";
    /// Optional secondary action widgets placed in the full-screen top app bar.
    private @Unmodifiable List<Widget> topBarActions = List.of();
    /// Composed core dialog used for centered modal presentation.
    private @Nullable DialogWidget delegate;
    /// Composed modal host used for full-screen presentation.
    private @Nullable ModalWidget fullScreenModal;
    /// Adaptive breakpoint switch active when {@link #adaptiveFullScreen} is enabled.
    private @Nullable BreakpointSwitchWidget<Boolean> adaptiveSwitch;
    /// Scoped portal key allowing body content to preserve state across reopen and adaptive switches.
    private final PortalKey bodyKey = PortalKey.of("M3Dialog.body");
    /// Scoped portal keys preserving optional top-bar action widgets across reopen and adaptive switches.
    private @Unmodifiable List<PortalKey> topBarActionKeys = List.of();

    /// Constructs a controlled MD3 dialog.
    public M3DialogWidget(String title, Widget body, ReadableBooleanSignal open, Runnable onDismiss) {
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        this.open = Objects.requireNonNull(open, "open");
        this.onDismiss = Objects.requireNonNull(onDismiss, "onDismiss");
        semanticName(title);
    }

    /// Creates a controlled MD3 dialog bound to {@code open}.
    public static M3DialogWidget controlled(String title, Widget body, ReadableBooleanSignal open, Runnable onDismiss) {
        return new M3DialogWidget(title, body, open, onDismiss);
    }

    /// Creates a full-screen MD3 dialog bound to {@code open}.
    public static M3DialogWidget fullScreen(String title, Widget body, ReadableBooleanSignal open, Runnable onDismiss) {
        return new M3DialogWidget(title, body, open, onDismiss).fullScreen(true);
    }

    /// Sets an optional centered icon rendered above the body content in centered modal mode.
    public M3DialogWidget icon(@Nullable Widget widget) {
        checkBeforeMount();
        icon = widget;
        return this;
    }

    /// Configures confirm and optional cancel button labels for centered modal mode.
    public M3DialogWidget actions(String confirm, @Nullable String cancel) {
        checkBeforeMount();
        confirmLabel = Objects.requireNonNull(confirm, "confirm");
        cancelLabel = cancel;
        return this;
    }

    /// Configures the confirmation button semantic role.
    public M3DialogWidget confirmRole(ActionRole role) {
        checkBeforeMount();
        confirmRole = Objects.requireNonNull(role, "role");
        return this;
    }

    /// Enables or disables forced full-screen presentation.
    public M3DialogWidget fullScreen(boolean enabled) {
        checkBeforeMount();
        fullScreen = enabled;
        return this;
    }

    /// Enables or disables adaptive switching between full-screen (`< 600dp`) and centered modal (`>= 600dp`).
    public M3DialogWidget adaptiveFullScreen(boolean enabled) {
        checkBeforeMount();
        adaptiveFullScreen = enabled;
        return this;
    }

    /// Configures the trailing primary button label in full-screen mode (default {@code "Save"}).
    public M3DialogWidget saveLabel(String label) {
        checkBeforeMount();
        saveLabel = Objects.requireNonNull(label, "label");
        return this;
    }

    /// Sets optional secondary action widgets rendered before the save button in the full-screen top app bar.
    public M3DialogWidget topBarActions(List<Widget> actions) {
        checkBeforeMount();
        topBarActions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        var keys = new ArrayList<PortalKey>(topBarActions.size());
        for (int i = 0; i < topBarActions.size(); i++) {
            keys.add(PortalKey.of("M3Dialog.action." + i));
        }
        topBarActionKeys = List.copyOf(keys);
        return this;
    }

    /// Registers a callback executed when the user confirms or activates the save action.
    public M3DialogWidget onConfirm(@Nullable Runnable handler) {
        checkMutation();
        onConfirm = handler;
        if (delegate != null) delegate.onConfirm(handler == null ? () -> {} : handler);
        return this;
    }

    /// Registers a dismissal veto callback forwarded to the active modal host.
    public M3DialogWidget onCloseRequest(BooleanSupplier allow) {
        checkMutation();
        allowClose = Objects.requireNonNull(allow, "allow");
        if (delegate != null) delegate.onCloseRequest(allow);
        if (fullScreenModal != null) fullScreenModal.onCloseRequest(allow);
        return this;
    }

    /// Requests dismissal through the active modal veto contract.
    public boolean close() {
        checkMutation();
        if (adaptiveSwitch != null) {
            boolean compact = adaptiveSwitch.activeKey().peek();
            return compact
                    ? (fullScreenModal != null && fullScreenModal.close())
                    : (delegate != null && delegate.close());
        }
        if (fullScreen) return fullScreenModal != null && fullScreenModal.close();
        return delegate != null && delegate.close();
    }

    /// Reports whether the dialog is currently presenting in full-screen mode.
    public boolean isShowingFullScreen() {
        if (adaptiveSwitch != null) return adaptiveSwitch.activeKey().peek();
        return fullScreen;
    }

    /// Identifies this widget as a modal overlay when open (inner ModalWidget/FullScreenFrame exposes DIALOG/MODAL semantics).
    @Override
    public boolean isOverlay() { return open.peek(); }

    /// Creates a hidden portal owner hosting {@link #body} and optional {@link #topBarActions}.
    private ContainerWidget createPortalOwner() {
        var portalOwner = new ContainerWidget();
        var portals = new ArrayList<Widget>(topBarActions.size() + 1);
        portals.add(PortalWidget.to(bodyKey, body));
        for (int i = 0; i < topBarActions.size(); i++) {
            portals.add(PortalWidget.to(topBarActionKeys.get(i), topBarActions.get(i)));
        }
        portalOwner.children(portals.toArray(Widget[]::new));
        return portalOwner;
    }

    /// Builds centered modal, full-screen modal, or adaptive breakpoint-switched dialog.
    @Override
    protected Widget build(BuildContext cx) {
        watchPaint(open::get);
        if (body instanceof TextWidget textBody) {
            M3Typography.apply(textBody, Material3TypeScale::bodyMedium);
        }
        if (adaptiveFullScreen) {
            var portalOwner = createPortalOwner();
            var sw = BreakpointSwitchWidget.ofContext(false,
                    ctx -> ctx.isWidthBelow(FULL_SCREEN_BREAKPOINT),
                    compact -> compact
                            ? buildFullScreenModal(() -> PortalTargetWidget.stack(bodyKey).fill(true))
                            : buildCenteredDialog(PortalTargetWidget.stack(bodyKey).fill(true)));
            adaptiveSwitch = sw;
            return new PortalScopeWidget(new ContainerWidget().children(portalOwner, sw));
        }
        adaptiveSwitch = null;
        if (fullScreen) {
            var portalOwner = createPortalOwner();
            var modal = buildFullScreenModal(() -> PortalTargetWidget.stack(bodyKey).fill(true));
            return new PortalScopeWidget(new ContainerWidget().children(portalOwner, modal));
        }
        return buildCenteredDialog(body);
    }

    /// Builds the centered MD3 modal dialog backed by {@link DialogWidget}.
    private Widget buildCenteredDialog(Widget bodyNode) {
        Widget content = bodyNode;
        if (icon != null) {
            var iconWidget = icon;
            iconWidget.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().secondary()));
            content = ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(new ContentSlotWidget(iconWidget),
                            new ContentSlotWidget(content));
        }
        var dialog = DialogWidget.controlled(open, next -> {
            if (!next) onDismiss.run();
        }, title, content);
        dialog.actions(confirmLabel, cancelLabel);
        dialog.confirmRole(confirmRole);
        dialog.onCloseRequest(allowClose);
        if (onConfirm != null) dialog.onConfirm(onConfirm);
        delegate = dialog;
        postEffect(() -> dialog.surfaceCornerRadius(
                Material3Tokens.from(environment()).shapes().extraLarge()));
        return dialog;
    }

    /// Builds the edge-to-edge MD3 full-screen dialog backed by {@link ModalWidget}.
    private Widget buildFullScreenModal(java.util.function.Supplier<Widget> bodySupplier) {
        var modal = ModalWidget.controlled(open, next -> {
                    if (!next) onDismiss.run();
                }, () -> buildFullScreenSurface(bodySupplier.get()))
                .title(title)
                .fullScreen(true)
                .scrimColor(Color.TRANSPARENT)
                .dismissOnBackdropClick(false)
                .onCloseRequest(allowClose);
        fullScreenModal = modal;
        return modal;
    }

    /// Invokes confirmation and closes the full-screen dialog.
    private void confirmAndClose() {
        if (onConfirm != null) onConfirm.run();
        onDismiss.run();
    }

    /// Builds the `surface`-filled full-screen container with top app bar, scrolled divider, and scrollable body.
    private Widget buildFullScreenSurface(Widget bodyNode) {
        var scroll = ScrollViewWidget.of(bodyNode).fitWidth(true);
        FlexLayoutData.grow(1f).applyTo(scroll);

        var closeBtn = IconButtonWidget.of(StandardIcon.CLOSE, "Close", this::close)
                .size(ControlSize.M)
                .controlStyle(ControlStyle.QUIET);
        closeBtn.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurface()));

        var headline = TextWidget.of(title).maxLines(1);
        M3Typography.apply(headline, Material3TypeScale::titleLarge);
        headline.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurface()));
        FlexLayoutData.grow(1f).applyTo(headline);

        var saveBtn = ActionButtonWidget.of(saveLabel, this::confirmAndClose)
                .controlStyle(ControlStyle.QUIET)
                .variant(ControlVariant.ACCENT)
                .size(ControlSize.M);
        saveBtn.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().primary()));

        var barChildren = new ArrayList<Widget>(topBarActionKeys.size() + 3);
        barChildren.add(closeBtn);
        barChildren.add(headline);
        for (var key : topBarActionKeys) {
            barChildren.add(PortalTargetWidget.stack(key));
        }
        barChildren.add(saveBtn);

        var barRow = RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(barChildren.toArray(Widget[]::new));
        var topBar = new FullScreenTopBar(barRow, scroll);

        var content = ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(topBar, scroll);
        return new FullScreenFrame(title, content);
    }

    /// Full-viewport `surface` frame padded internally by {@link Environment#SAFE_INSETS} with zero corner radius.
    @NotNullByDefault
    private static final class FullScreenFrame extends ContainerWidget {
        /// Vertical column holding top bar and scrollable body.
        private final Widget content;

        FullScreenFrame(String accessibleTitle, Widget content) {
            this.content = content;
            children(content);
            semanticName(accessibleTitle);
            style(s -> s
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.ZERO)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                            Material3Tokens.from(environment()).colors().surface())));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
            Rect insets = environment().get(Environment.SAFE_INSETS);
            float left = Math.max(0f, insets.x());
            float top = Math.max(0f, insets.y());
            float right = Math.max(0f, insets.width());
            float bottom = Math.max(0f, insets.height());
            float innerW = Math.max(0f, w - left - right);
            float innerH = Math.max(0f, h - top - bottom);
            cx.layout(content, BoxConstraints.tightFor(innerW, innerH), false);
            cx.place(content, left, top);
            return LayoutMetrics.of(w, h);
        }
    }

    /// `56dp` (`64dp` expressive) top app bar showing a bottom `outlineVariant` hairline divider when scrolled.
    @NotNullByDefault
    private static final class FullScreenTopBar extends ContainerWidget implements OverlayPainter {
        /// Bar row holding close icon, headline, optional actions, and save button.
        private final Widget row;
        /// Body scroll view inspected for divider visibility.
        private final ScrollViewWidget scroll;

        FullScreenTopBar(Widget row, ScrollViewWidget scroll) {
            this.row = row;
            this.scroll = scroll;
            children(row);
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> scroll.verticalScrollPosition().metricsSignal().get());
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float h = Material3Tokens.from(environment()).motion().expressive() ? 64f : 56f;
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            float padX = 8f;
            var m = cx.layout(row, BoxConstraints.tightFor(Math.max(0f, w - padX * 2f), h), false);
            cx.place(row, padX, (h - m.height()) / 2f);
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty() || scroll.scrollY() <= 0.5) return;
            var colors = Material3Tokens.from(environment()).colors();
            canvas.fillRect(new Rect(bounds.x(), bounds.maxY() - 1f, bounds.width(), 1f),
                    Brush.solid(colors.outlineVariant()));
        }
    }
}
