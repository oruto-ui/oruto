package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 top app bar (`SMALL`, `CENTER_ALIGNED`, `MEDIUM`, `LARGE`) with scroll-linked tonal tint.
@NotNullByDefault
public final class M3TopAppBarWidget extends Component {
    /// Bar title text.
    private final String title;
    /// Optional subtitle text displayed beneath the title.
    private @Nullable String subtitle;
    /// Scroll-triggered surface tint.
    private final SpringDriver tint = Material3MotionScheme.springDriver();
    /// Layout style.
    private M3TopAppBarStyle style = M3TopAppBarStyle.SMALL;
    /// Optional leading navigation icon widget.
    private @Nullable Widget navigationIcon;
    /// Trailing action widgets.
    private final List<Widget> actions = new ArrayList<>();
    /// Optional bound scroll controller driving tonal tint and height collapse.
    private @Nullable ScrollController scrollController;
    /// Optional nested scroll behavior superseding {@link #scrollController} when installed.
    private @Nullable M3TopAppBarScrollBehavior scrollBehavior;

    /// Constructs a top app bar with the required [title].
    public M3TopAppBarWidget(String title) {
        this.title = Objects.requireNonNull(title);
        semanticName(title);
        style(s -> s.bind(StyleKey.BACKGROUND, () -> {
            float triggerFraction;
            if (scrollBehavior != null) {
                var st = scrollBehavior.state();
                triggerFraction = Math.max(st.overlappedFraction(), st.collapsedFraction());
            } else {
                if (scrollController != null && scrollController.isAttached()) {
                    scrollController.metricsSignal().get();
                }
                triggerFraction = scrolledFraction();
            }
            var colors = Material3Tokens.from(environment()).colors();
            float t = tint.bind(this, triggerFraction > .5f / 64f ? 1f : 0f,
                    Material3Tokens.from(environment()).motion().defaultEffects());
            return Brush.solid(t <= 0f ? colors.surface() : colors.surface().lerpOklab(colors.surfaceContainer(), t));
        }));
    }

    /// Creates a small MD3 top app bar.
    public static M3TopAppBarWidget of(String title) { return new M3TopAppBarWidget(title); }

    /// Selects the top app bar style.
    public M3TopAppBarWidget style(M3TopAppBarStyle value) {
        checkBeforeMount();
        style = Objects.requireNonNull(value);
        syncBehaviorLimit();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an optional subtitle rendered beneath the title in `bodyMedium`.
    public M3TopAppBarWidget subtitle(@Nullable String text) {
        checkBeforeMount();
        subtitle = text;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an optional leading navigation button slot.
    public M3TopAppBarWidget navigationIcon(@Nullable Widget icon) {
        checkBeforeMount();
        navigationIcon = icon;
        return this;
    }

    /// Adds trailing action widgets.
    public M3TopAppBarWidget actions(Widget... widgets) {
        checkBeforeMount();
        actions.addAll(List.of(widgets));
        return this;
    }

    /// Binds a `ScrollController` to animate tonal elevation (`surface -> surfaceContainer`) when scrolled.
    public M3TopAppBarWidget scrollController(@Nullable ScrollController controller) {
        checkBeforeMount();
        scrollController = controller;
        markDirty(DirtyDomain.STYLE);
        return this;
    }

    /// Binds a nested scroll behavior driving height collapse and tonal elevation tint.
    public M3TopAppBarWidget scrollBehavior(@Nullable M3TopAppBarScrollBehavior behavior) {
        checkBeforeMount();
        scrollBehavior = behavior;
        syncBehaviorLimit();
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Synchronizes the collapse limit on any attached {@link #scrollBehavior}.
    private void syncBehaviorLimit() {
        if (scrollBehavior != null) {
            scrollBehavior.state().heightOffsetLimit(
                    (style == M3TopAppBarStyle.MEDIUM || style == M3TopAppBarStyle.LARGE)
                            ? -(style.height - 64f)
                            : 0f);
        }
    }

    /// Returns the active nested scroll behavior, if any.
    public @Nullable M3TopAppBarScrollBehavior scrollBehavior() {
        return scrollBehavior;
    }

    /// Current scroll-driven elevation or collapse fraction (`0.0` at rest, `1.0` collapsed or scrolled past `64dp`).
    public float scrolledFraction() {
        if (scrollBehavior != null) {
            var st = scrollBehavior.state();
            return (style == M3TopAppBarStyle.MEDIUM || style == M3TopAppBarStyle.LARGE)
                    ? st.collapsedFraction()
                    : st.overlappedFraction();
        }
        if (scrollController == null || !scrollController.isAttached()) return 0f;
        return (float) Math.clamp(scrollController.offset() / 64.0, 0.0, 1.0);
    }

    /// Exposes `TOOLBAR` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TOOLBAR; }

    /// Opts into scroll-tinted surface painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds either the single-row or collapsible two-row bar structure.
    @Override
    protected Widget build(BuildContext cx) {
        var behavior = scrollBehavior;
        if (behavior != null) {
            behavior.attachOwner(this);
            cx.scope().onDispose(() -> behavior.detachOwner(this));
            cx.postEffect(() -> {
                behavior.state().heightOffsetSignal().get();
                behavior.state().contentOffsetSignal().get();
                markDirty(DirtyDomain.PAINT);
            });
        } else if (scrollController != null) {
            var controller = scrollController;
            cx.postEffect(() -> {
                controller.metricsSignal().get();
                markDirty(DirtyDomain.PAINT);
            });
        }
        var tokens = Material3Tokens.from(environment());
        boolean expressive = tokens.motion().expressive();
        if (navigationIcon != null) {
            navigationIcon.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().onSurface()));
        }
        var actionsRow = RowWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        if (!actions.isEmpty()) {
            for (var action : actions) {
                action.style(s -> s.bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            }
            actionsRow.children(actions.toArray(Widget[]::new));
        }

        var smallTitle = titleBlock(title, subtitle, Material3TypeScale::titleLarge, 1,
                style == M3TopAppBarStyle.CENTER_ALIGNED);
        if (style == M3TopAppBarStyle.MEDIUM || style == M3TopAppBarStyle.LARGE) {
            smallTitle.style(s -> s.bind(StyleKey.OPACITY, () -> {
                if (scrollController != null && scrollController.isAttached()) {
                    scrollController.metricsSignal().get();
                }
                return Math.clamp((scrolledFraction() - 0.5f) / 0.5f, 0f, 1f);
            }));
        }

        Widget topRow;
        float leadPad = navigationIcon != null ? 4f : 16f;
        float trailPad = 4f;
        if (style == M3TopAppBarStyle.CENTER_ALIGNED) {
            topRow = new CenteredTopRow(navigationIcon, smallTitle, actions.isEmpty() ? null : actionsRow,
                    leadPad, trailPad);
        } else {
            var row = RowWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER);
            var slots = new ArrayList<Widget>();
            if (navigationIcon != null) slots.add(navigationIcon);
            FlexLayoutData.grow(1f).applyTo(smallTitle);
            slots.add(smallTitle);
            if (!actions.isEmpty()) slots.add(actionsRow);
            row.children(slots.toArray(Widget[]::new));
            topRow = BoxWidget.create().height(64f)
                    .style(s -> s.set(StyleKey.PADDING_INLINE, 0f))
                    .child(new AsymmetricInlinePadding(row, leadPad, trailPad));
        }

        if (style == M3TopAppBarStyle.MEDIUM || style == M3TopAppBarStyle.LARGE) {
            java.util.function.Function<Material3TypeScale, Material3TypeScale.TypeRole> bigRole =
                    style == M3TopAppBarStyle.LARGE ? Material3TypeScale::headlineMedium : Material3TypeScale::headlineSmall;
            var bigTitle = titleBlock(title, subtitle, bigRole, 2, false);
            bigTitle.style(s -> s.bind(StyleKey.OPACITY, () -> {
                if (scrollController != null && scrollController.isAttached()) {
                    scrollController.metricsSignal().get();
                }
                return Math.clamp(1f - scrolledFraction() * 2f, 0f, 1f);
            }));
            float bottomPad = expressive ? 12f : (style == M3TopAppBarStyle.LARGE ? 28f : 24f);
            var paddedBig = new AsymmetricPadding(bigTitle, 16f, 16f, 0f, bottomPad);
            var col = ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(topRow, paddedBig);
            var collapsing = new CollapsingFrame();
            collapsing.children(col);
            return collapsing;
        }
        return topRow;
    }

    /// Builds a title text node paired with an optional `bodyMedium` subtitle.
    private static Widget titleBlock(String title, @Nullable String subtitle,
                                     java.util.function.Function<Material3TypeScale, Material3TypeScale.TypeRole> role,
                                     int maxLines, boolean centered) {
        var titleText = TextWidget.of(title).maxLines(maxLines);
        M3Typography.apply(titleText, role);
        titleText.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(titleText.environment()).colors().onSurface()));
        if (subtitle == null || subtitle.isEmpty()) {
            return titleText;
        }
        var subText = TextWidget.of(subtitle).maxLines(1);
        M3Typography.apply(subText, Material3TypeScale::bodyMedium);
        subText.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(subText.environment()).colors().onSurfaceVariant()));
        return ColumnWidget.create().gap(0f)
                .crossAxisAlignment(centered ? CrossAxisAlignment.CENTER : CrossAxisAlignment.START)
                .children(titleText, subText);
    }

    /// Geometrically centers the title across the full bar width while clamping between leading/trailing slots.
    @NotNullByDefault
    private static final class CenteredTopRow extends ContainerWidget {
        /// Optional leading navigation icon.
        private final @Nullable Widget leading;
        /// Centered title widget.
        private final Widget title;
        /// Optional trailing actions row.
        private final @Nullable Widget trailing;
        /// Leading inline padding.
        private final float leadPad;
        /// Trailing inline padding.
        private final float trailPad;

        /// Stores row slots and edge padding.
        CenteredTopRow(@Nullable Widget leading, Widget title, @Nullable Widget trailing,
                       float leadPad, float trailPad) {
            this.leading = leading;
            this.title = title;
            this.trailing = trailing;
            this.leadPad = leadPad;
            this.trailPad = trailPad;
            var list = new ArrayList<Widget>();
            if (leading != null) list.add(leading);
            list.add(title);
            if (trailing != null) list.add(trailing);
            children(list.toArray(Widget[]::new));
        }

        /// Lays out leading/trailing slots and clamps the centered title between them (RTL aware).
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            float h = Math.clamp(64f, limits.minHeight(), limits.maxHeight());
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float leadW = 0f;
            float trailW = 0f;
            if (leading != null) {
                var m = cx.layout(leading, new BoxConstraints(0f, w, 0f, h), false);
                leadW = m.width();
                float lx = rtl ? w - leadPad - leadW : leadPad;
                cx.place(leading, lx, (h - m.height()) / 2f);
            }
            if (trailing != null) {
                var m = cx.layout(trailing, new BoxConstraints(0f, w, 0f, h), false);
                trailW = m.width();
                float tx = rtl ? trailPad : w - trailPad - trailW;
                cx.place(trailing, tx, (h - m.height()) / 2f);
            }
            float minX = (rtl ? trailPad + trailW : leadPad + leadW) + 4f;
            float maxX = w - (rtl ? leadPad + leadW : trailPad + trailW) - 4f;
            float avail = Math.max(0f, maxX - minX);
            var tm = cx.layout(title, new BoxConstraints(0f, avail, 0f, h), false);
            float centeredX = (w - tm.width()) / 2f;
            float x = Math.clamp(centeredX, minX, Math.max(minX, maxX - tm.width()));
            cx.place(title, x, (h - tm.height()) / 2f);
            return LayoutMetrics.of(w, h);
        }
    }

    /// Applies asymmetric inline padding mirroring automatically in RTL.
    @NotNullByDefault
    private static final class AsymmetricInlinePadding extends ContainerWidget {
        /// Wrapped child widget.
        private final Widget child;
        /// Leading inline padding.
        private final float start;
        /// Trailing inline padding.
        private final float end;

        /// Wraps `child` with start/end inline padding.
        AsymmetricInlinePadding(Widget child, float start, float end) {
            this.child = child;
            this.start = start;
            this.end = end;
            children(child);
        }

        /// Measures and places `child` within asymmetric inline padding.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float left = rtl ? end : start;
            float right = rtl ? start : end;
            var m = cx.layout(child, limits.deflate(left + right, 0f), false);
            float w = Math.clamp(m.width() + left + right, limits.minWidth(), limits.maxWidth());
            float h = Math.clamp(m.height(), limits.minHeight(), limits.maxHeight());
            cx.place(child, left, (h - m.height()) / 2f);
            return LayoutMetrics.of(w, h);
        }
    }

    /// Applies asymmetric four-side padding mirroring inline edges in RTL.
    @NotNullByDefault
    private static final class AsymmetricPadding extends ContainerWidget {
        /// Wrapped child widget.
        private final Widget child;
        /// Leading inline padding.
        private final float start;
        /// Trailing inline padding.
        private final float end;
        /// Top padding.
        private final float top;
        /// Bottom padding.
        private final float bottom;

        /// Wraps `child` with explicit four-side padding.
        AsymmetricPadding(Widget child, float start, float end, float top, float bottom) {
            this.child = child;
            this.start = start;
            this.end = end;
            this.top = top;
            this.bottom = bottom;
            children(child);
        }

        /// Measures and places `child` within the padding frame.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float left = rtl ? end : start;
            float right = rtl ? start : end;
            var m = cx.layout(child, limits.deflate(left + right, top + bottom), false);
            cx.place(child, left, top);
            var size = limits.constrain(new Size(m.width() + left + right, m.height() + top + bottom));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Constrains expanded `MEDIUM`/`LARGE` bar height toward `64dp` as scroll offset increases.
    @NotNullByDefault
    private final class CollapsingFrame extends ContainerWidget {
        /// Tracks bound scroll metrics or nested scroll behavior state to relayout collapsing bars smoothly.
        @Override
        protected void onMount() {
            super.onMount();
            if (scrollBehavior != null) {
                var behavior = scrollBehavior;
                watchLayout(() -> behavior.state().heightOffsetSignal().get());
            } else if (scrollController != null) {
                var controller = scrollController;
                watchLayout(() -> controller.metricsSignal().get());
            }
        }

        /// Measures the bar at its interpolated collapsed height.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float targetH = style.height - (style.height - 64f) * scrolledFraction();
            float h = Math.clamp(targetH, limits.minHeight(), limits.maxHeight());
            var child = children().getFirst();
            var m = cx.layout(child, new BoxConstraints(limits.minWidth(), limits.maxWidth(), h, h), false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new Size(m.width(), h));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
