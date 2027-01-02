package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 docked Bottom App Bar (`80dp`, `surfaceContainer`) hosting leading action
/// slots and an optional trailing vertically centered {@link M3FabWidget}, with optional
/// {@link M3BottomAppBarScrollBehavior} scroll-hide translation.
@NotNullByDefault
public final class M3BottomAppBarWidget extends ContainerWidget implements UnderlayPainter {
    /// Standard Material 3 bottom app bar height in logical pixels.
    public static final float HEIGHT = 80f;
    /// Horizontal edge padding matching Material 3 Bottom App Bar specifications.
    private static final float PAD_START = 4f;
    /// Trailing edge padding around the optional FAB container.
    private static final float PAD_END = 16f;

    /// Leading action widgets.
    private @Unmodifiable List<Widget> actions = List.of();
    /// Optional trailing FAB widget.
    private @Nullable Widget fab;
    /// Optional nested scroll hide behavior.
    private @Nullable M3BottomAppBarScrollBehavior scrollBehavior;
    /// Row container holding leading actions.
    private FlexWidget actionsRow = FlexWidget.create(FlexDirection.INLINE)
            .gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);

    /// Creates an empty Material 3 bottom app bar.
    public M3BottomAppBarWidget() {
        semanticRole(SemanticRole.TOOLBAR);
        semanticName("Bottom app bar");
        focusScope(FocusScopeConfig.toolbar());
        hitTestPolicy(HitTestPolicy.OPAQUE);
        style(s -> s.bind(StyleKey.TRANSLATE_Y, () -> {
            @Nullable var b = scrollBehavior;
            return b == null ? 0f : b.offsetSignal().get();
        }));
        rebuildChildren();
    }

    /// Creates an empty Material 3 bottom app bar.
    public static M3BottomAppBarWidget create() {
        return new M3BottomAppBarWidget();
    }

    /// Replaces the leading action widgets.
    public M3BottomAppBarWidget actions(Widget... widgets) {
        checkMutation();
        actions = List.of(Objects.requireNonNull(widgets, "widgets"));
        actionsRow.children(List.of());
        actionsRow.children(actions.toArray(Widget[]::new));
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Replaces the leading action widgets from a list.
    public M3BottomAppBarWidget actions(List<Widget> widgets) {
        checkMutation();
        actions = List.copyOf(Objects.requireNonNull(widgets, "widgets"));
        actionsRow.children(List.of());
        actionsRow.children(actions.toArray(Widget[]::new));
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets or clears the optional trailing FAB widget.
    public M3BottomAppBarWidget fab(@Nullable Widget widget) {
        checkMutation();
        fab = widget;
        rebuildChildren();
        return this;
    }

    /// Attaches or clears the scroll behavior.
    public M3BottomAppBarWidget scrollBehavior(@Nullable M3BottomAppBarScrollBehavior behavior) {
        checkMutation();
        if (scrollBehavior != null && isMounted()) {
            scrollBehavior.detachOwner(this);
        }
        scrollBehavior = behavior;
        if (behavior != null) {
            behavior.maxOffset(HEIGHT);
            if (isMounted()) behavior.attachOwner(this);
        }
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the attached scroll behavior, if any.
    public @Nullable M3BottomAppBarScrollBehavior scrollBehavior() {
        return scrollBehavior;
    }

    /// Updates the top-level children list matching {@link #actionsRow} and optional {@link #fab}.
    private void rebuildChildren() {
        if (fab != null) children(actionsRow, fab);
        else children(actionsRow);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Computes the recommended {@link M3SnackbarHost#M3_SNACKBAR_BOTTOM_INSET} clearance above this bottom app bar.
    public static float snackbarBottomInset(Environment env, boolean hasFab) {
        float safeBottom = Math.max(0f, env.get(Environment.SAFE_INSETS).height());
        return HEIGHT + safeBottom + (hasFab ? 56f + 16f : 0f) + 16f;
    }

    /// Exposes automatic bottom snackbar inset clearance for descendants hosted alongside this bar.
    @Override
    public Environment childEnvironment() {
        return super.childEnvironment().with(
                M3SnackbarHost.M3_SNACKBAR_BOTTOM_INSET,
                snackbarBottomInset(environment(), fab != null));
    }

    @Override
    protected void onMount() {
        super.onMount();
        if (scrollBehavior != null) {
            scrollBehavior.maxOffset(HEIGHT);
            scrollBehavior.attachOwner(this);
        }
        watchPaint(() -> Material3Tokens.from(environment()).colors().surfaceContainer());
    }

    @Override
    protected void onUnmount() {
        if (scrollBehavior != null) {
            scrollBehavior.detachOwner(this);
        }
    }

    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var colors = Material3Tokens.from(environment()).colors();
        canvas.fillRect(bounds, Brush.solid(colors.surfaceContainer()));
        canvas.fillRect(new Rect(bounds.x(), bounds.y(), bounds.width(), 1f),
                Brush.solid(colors.outlineVariant()));
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : Math.max(320f, limits.minWidth());
        float h = Math.clamp(HEIGHT, limits.minHeight(), limits.maxHeight());
        float fabW = 0f;
        if (fab != null) {
            var fm = cx.layout(fab, new BoxConstraints(0f, Math.max(0f, w - PAD_END * 2f), 0f, h), false);
            fabW = fm.width();
            float fx = rtl ? PAD_END : (w - PAD_END - fabW);
            cx.place(fab, fx, (h - fm.height()) * 0.5f);
        }
        float leadPad = actions.isEmpty() ? 0f : PAD_START;
        float availActions = Math.max(0f, w - leadPad - (fab != null ? fabW + PAD_END + 12f : PAD_END));
        var am = cx.layout(actionsRow, new BoxConstraints(0f, availActions, 0f, h), false);
        float ax = rtl ? (w - leadPad - am.width()) : leadPad;
        cx.place(actionsRow, ax, (h - am.height()) * 0.5f);
        var size = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(size.width(), size.height());
    }
}
