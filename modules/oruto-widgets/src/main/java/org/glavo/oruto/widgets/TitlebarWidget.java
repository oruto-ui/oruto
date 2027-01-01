package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Merged window caption with optional client-owned slots. Configure before mounting.
@NotNullByDefault
public final class TitlebarWidget extends Component {
    /// Tracks the latest live owner per native titlebar capability for atomic handoff across replacements.
    private static final Map<TitlebarCapability, TitlebarWidget> ACTIVE_OWNERS = new WeakHashMap<>();
    /// Window title.
    private final String title;
    /// Native frame adapter.
    private @Nullable TitlebarCapability capability;
    /// Prefix content.
    private @Nullable Widget leading;
    /// Suffix content.
    private @Nullable Widget trailing;
    /// Minimize action for keyboard and semantic activation.
    private Runnable minimize = () -> activate(NonClientHitRegion.MINIMIZE_BUTTON);
    /// Maximize or restore action.
    private Runnable maximize = () -> activate(NonClientHitRegion.MAXIMIZE_BUTTON);
    /// Window close request.
    private Runnable close = () -> activate(NonClientHitRegion.CLOSE_BUTTON);
    /// Whether the maximize command should show its restore glyph.
    private final Signal<Boolean> maximized = Signal.of(false);
    /// Reactively tracks the host capability's reserved caption-controls inset without remounting.
    private Signal<Rect> reservedInset = Signal.of(Rect.EMPTY);
    /// Last logical bar height reported to the bound host capability.
    private float lastReportedHeight = -1f;
    /// Interactive minimize bounds.
    private @Nullable Widget minimizeButton;
    /// Interactive maximize bounds.
    private @Nullable Widget maximizeButton;
    /// Interactive close bounds.
    private @Nullable Widget closeButton;

    /// Creates an unbound caption.
    private TitlebarWidget(String title) {
        this.title = title;
    }

    /// Creates a caption with native button placement selected by the environment.
    public static TitlebarWidget of(String title) {
        return new TitlebarWidget(title);
    }

    /// Enables merging while mounted if supported by the surface.
    public TitlebarWidget bind(@Nullable TitlebarCapability capability) {
        this.capability = capability;
        if (!isMounted()) {
            reservedInset = Signal.of(capability == null ? Rect.EMPTY : capability.captionControlsInset());
        }
        return this;
    }

    /// Sets an interactive prefix.
    public TitlebarWidget leading(Widget widget) {
        leading = widget;
        return this;
    }

    /// Sets an interactive suffix.
    public TitlebarWidget trailing(Widget widget) {
        trailing = widget;
        return this;
    }

    /// Chooses the restore glyph when maximized.
    public TitlebarWidget maximized(boolean value) {
        checkMutation();
        maximized.set(value);
        return this;
    }

    /// Returns the most recently observed logical caption-controls inset from the bound host capability.
    public Rect reservedCaptionInset() {
        return reservedInset.peek();
    }

    /// Delegates to the host when the application has not supplied its own command.
    private void activate(NonClientHitRegion button) {
        if (capability != null) capability.activateCaptionButton(button);
    }

    /// Registers the minimize command.
    public TitlebarWidget onMinimize(Runnable action) {
        minimize = action;
        return this;
    }

    /// Registers the maximize or restore command.
    public TitlebarWidget onMaximize(Runnable action) {
        maximize = action;
        return this;
    }

    /// Registers the close command.
    public TitlebarWidget onClose(Runnable action) {
        close = action;
        return this;
    }

    /// Resolves all native regions against one presentation.
    private static boolean contains(HitTestSnapshot hits, EvaluatedPose pose, @Nullable Widget widget,
                                    float x, float y, boolean allowBlocked) {
        if (widget == null) return false;
        @Nullable var entry = hits.entry(widget, null);
        return entry != null && hits.inside(entry, x, y, PointerKind.MOUSE, pose)
                && (allowBlocked || !hits.isBlocked(widget, null, pose));
    }

    /// Maps window client coordinates to native caption semantics, deferring to overlays above the bar.
    public NonClientHitRegion hitTest(float logicalX, float logicalY) {
        if (!isMounted()) return NonClientHitRegion.CLIENT;
        @Nullable var hits = runtime().lastHitTestSnapshot();
        if (hits == null) return NonClientHitRegion.CLIENT;
        var pose = runtime().visualPose();
        if (!contains(hits, pose, this, logicalX, logicalY, false)
                || contains(hits, pose, leading, logicalX, logicalY, true)
                || contains(hits, pose, trailing, logicalX, logicalY, true)) return NonClientHitRegion.CLIENT;
        @Nullable var top = hits.hitTest(logicalX, logicalY, PointerKind.MOUSE, pose);
        if (top != null) {
            for (var overlay : hits.overlays()) {
                for (@Nullable Widget w = top.widget(); w != null; w = w.parent()) {
                    if (w == overlay) return NonClientHitRegion.CLIENT;
                }
            }
        }
        if (contains(hits, pose, minimizeButton, logicalX, logicalY, false)) return NonClientHitRegion.MINIMIZE_BUTTON;
        if (contains(hits, pose, maximizeButton, logicalX, logicalY, false)) return NonClientHitRegion.MAXIMIZE_BUTTON;
        if (contains(hits, pose, closeButton, logicalX, logicalY, false)) return NonClientHitRegion.CLOSE_BUTTON;
        return NonClientHitRegion.DRAG_AREA;
    }

    /// Makes the native button independently keyboard accessible with neutral theme ink.
    private static Widget button(StandardIcon icon, String name, Runnable action, float width, float height) {
        return ActionButtonWidget.of("", action).leadingIcon(icon)
                .variant(org.glavo.oruto.theme.ControlVariant.PRIMARY)
                .controlStyle(ControlStyle.QUIET)
                .size(org.glavo.oruto.theme.ControlSize.S)
                .semanticName(name).fixedSize(width, height);
    }

    /// Binds only after the initial geometry is committed.
    @Override
    protected Widget build(BuildContext cx) {
        var env = cx.environment();
        @Nullable var adapter = capability;
        lastReportedHeight = -1f;
        if (adapter != null) {
            synchronized (ACTIVE_OWNERS) {
                ACTIVE_OWNERS.put(adapter, this);
            }
            var guard = cx.mountGuard();
            cx.scope().onDispose(() -> {
                boolean stillOwner;
                synchronized (ACTIVE_OWNERS) {
                    stillOwner = ACTIVE_OWNERS.remove(adapter, this);
                }
                if (!stillOwner) return;
                Runnable restore = () -> {
                    synchronized (ACTIVE_OWNERS) {
                        if (ACTIVE_OWNERS.containsKey(adapter)) return;
                    }
                    try {
                        adapter.setCaptionControlsInsetListener(null);
                        adapter.setHitTestHandler(null);
                        adapter.setTitlebarMode(TitlebarMode.SYSTEM);
                    } catch (IllegalStateException retired) {
                        // A native close can retire the surface before the UI tree.
                    }
                };
                if (cx.runtime().isClosed() || cx.runtime().currentPhase() == org.glavo.oruto.core.CommitPhase.IDLE) {
                    restore.run();
                } else {
                    // Defer SYSTEM fallback until after the commit finishes so same-commit replacements
                    // never trigger transient SWP_FRAMECHANGED resize oscillation.
                    cx.runtime().scheduleAfterCommit(restore);
                }
            });
            cx.runtime().scheduleAfterCommit(() -> {
                if (!guard.isAlive()) return;
                synchronized (ACTIVE_OWNERS) {
                    if (ACTIVE_OWNERS.get(adapter) != this) return;
                }
                adapter.setHitTestHandler(this::hitTest);
                adapter.setCaptionControlsInsetListener(next -> {
                    synchronized (ACTIVE_OWNERS) {
                        if (ACTIVE_OWNERS.get(adapter) != this) return;
                    }
                    if (!next.equals(reservedInset.peek())) reservedInset.set(next);
                });
                adapter.setTitlebarMode(TitlebarMode.MERGED);
                var refreshed = adapter.captionControlsInset();
                if (!refreshed.equals(reservedInset.peek())) reservedInset.set(refreshed);
            });
        }
        var activeTheme = Theme.from(env);
        boolean right = PlatformEtiquette.from(env).windowControlsOnRight();
        var buttons = SwitchWidget.of(reservedInset, reserved -> {
            float w = Math.max(44f, reserved.width() / 3f);
            float h = Math.max(40f, Math.max(reserved.height(),
                    activeTheme.height(org.glavo.oruto.theme.ControlSize.M) + 8));
            if (adapter != null && Float.compare(h, lastReportedHeight) != 0) {
                lastReportedHeight = h;
                adapter.setTitlebarHeight(h);
            }
            var minBtn = button(StandardIcon.WINDOW_MINIMIZE, "Minimize", () -> minimize.run(), w, h);
            minimizeButton = minBtn;
            var maximizeSlot = SwitchWidget.of(maximized, isMax -> {
                var current = button(isMax ? StandardIcon.WINDOW_RESTORE : StandardIcon.WINDOW_MAXIMIZE,
                        isMax ? "Restore" : "Maximize", () -> maximize.run(), w, h);
                maximizeButton = current;
                return current;
            });
            var closeBtn = button(StandardIcon.WINDOW_CLOSE, "Close", () -> close.run(), w, h);
            closeButton = closeBtn;
            return right ? RowWidget.create().children(minBtn, maximizeSlot, closeBtn)
                    : RowWidget.create().children(closeBtn, minBtn, maximizeSlot);
        });
        var content = new ArrayList<Widget>();
        if (!right) content.add(buttons);
        if (leading != null) content.add(BoxWidget.create().style(s -> s.paddingInline(4).paddingBlock(4))
                .child(new ContentSlotWidget(leading)));
        var caption = BoxWidget.create().clipContent(true).style(s -> s.paddingInline(14));
        if (env.containsLocal(TextWidget.FONTS)) {
            var label = TextWidget.of(title).maxLines(1);
            label.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textPrimary()));
            caption.child(label);
        }
        content.add(FlexLayoutData.grow(1).applyTo(caption));
        if (trailing != null) content.add(BoxWidget.create().style(s -> s.paddingInline(8).paddingBlock(4))
                .child(new ContentSlotWidget(trailing)));
        if (right) content.add(buttons);
        var divider = BoxWidget.create().height(1);
        divider.style(s -> s.bind(StyleKey.BACKGROUND, () -> {
            var current = Theme.from(divider.environment());
            return Brush.solid(current.appearance() == org.glavo.oruto.theme.ThemeAppearance.HIGH_CONTRAST
                    ? current.palette().border() : current.palette().borderSubtle());
        }));
        var bar = RowWidget.create().gap(4).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(content.toArray(Widget[]::new));
        var root = BoxWidget.create().child(org.glavo.oruto.core.widgets.ColumnWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(bar, divider));
        root.style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(root.environment()).palette().surface())));
        return root;
    }
}
