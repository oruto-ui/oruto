package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 top app bar (`SMALL`, `CENTER_ALIGNED`, `MEDIUM`, `LARGE`) with scroll-linked tonal tint.
@NotNullByDefault
public final class M3TopAppBar extends Component implements OverlayPainter {
    /// Canonical MD3 top app bar layout variants.
    @NotNullByDefault
    public enum Style {
        /// Compact `64dp` start-aligned top bar.
        SMALL(64f),
        /// Compact `64dp` center-aligned top bar.
        CENTER_ALIGNED(64f),
        /// Two-row `112dp` bar collapsing toward `64dp` when scrolled.
        MEDIUM(112f),
        /// Prominent `152dp` display bar collapsing toward `64dp` when scrolled.
        LARGE(152f);

        /// Expanded logical height in dp.
        final float height;

        /// Stores expanded height for this style.
        Style(float height) { this.height = height; }
    }

    /// Bar title text.
    private final String title;
    /// Scroll-triggered surface tint.
    private final M3SpringValue tint = new M3SpringValue();
    /// Layout style.
    private Style style = Style.SMALL;
    /// Optional leading navigation icon widget.
    private @Nullable Widget navigationIcon;
    /// Trailing action widgets.
    private final List<Widget> actions = new ArrayList<>();
    /// Optional bound scroll controller driving tonal tint and height collapse.
    private @Nullable ScrollController scrollController;

    /// Constructs a top app bar with the required [title].
    public M3TopAppBar(String title) {
        this.title = Objects.requireNonNull(title);
        semanticName(title);
        style(s -> s.bind(StyleKey.BACKGROUND, () -> {
            if (scrollController != null && scrollController.isAttached()) {
                scrollController.metricsSignal().get();
            }
            var colors = Material3Tokens.from(environment()).colors();
            float t = tint.bind(this, scrolledFraction() > .5f / 64f ? 1f : 0f,
                    Material3Tokens.from(environment()).motion().defaultEffects());
            return Brush.solid(t <= 0f ? colors.surface() : colors.surface().lerpOklab(colors.surfaceContainer(), t));
        }));
    }

    /// Creates a small MD3 top app bar.
    public static M3TopAppBar of(String title) { return new M3TopAppBar(title); }

    /// Selects the top app bar style.
    public M3TopAppBar style(Style value) {
        style = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an optional leading navigation button slot.
    public M3TopAppBar navigationIcon(@Nullable Widget icon) {
        navigationIcon = icon;
        return this;
    }

    /// Adds trailing action widgets.
    public M3TopAppBar actions(Widget... widgets) {
        actions.addAll(List.of(widgets));
        return this;
    }

    /// Binds a `ScrollController` to animate tonal elevation (`surface -> surfaceContainer`) when scrolled.
    public M3TopAppBar scrollController(@Nullable ScrollController controller) {
        scrollController = controller;
        markDirty(DirtyDomain.STYLE);
        return this;
    }

    /// Current scroll-driven elevation fraction (`0.0` at top, `1.0` once scrolled past `64dp`).
    public float scrolledFraction() {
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
        if (scrollController != null) {
            var controller = scrollController;
            var guard = mountGuard();
            cx.scope().effect(() -> {
                controller.metricsSignal().get();
                if (guard.isAlive()) {
                    cx.runtime().scheduleAfterCommit(() -> {
                        if (guard.isAlive()) {
                            markDirty(DirtyDomain.PAINT);
                        }
                    });
                }
            });
        }
        var topRow = Row.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var slots = new ArrayList<Widget>();
        if (navigationIcon != null) {
            slots.add(navigationIcon);
        }
        var titleText = TextWidget.of(title).maxLines(1);
        var tokens = Material3Tokens.from(environment());
        titleText.style(s -> s.fontSize(tokens.typography().titleLarge().fontSize())
                .fontWeight(tokens.typography().titleLarge().fontWeight())
                .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface()));
        if (style == Style.SMALL) {
            FlexItem.grow(1f).applyTo(titleText);
            slots.add(titleText);
        } else if (style == Style.CENTER_ALIGNED) {
            topRow.mainAxisAlignment(MainAxisAlignment.SPACE_BETWEEN);
            slots.add(titleText);
            if (actions.isEmpty()) {
                slots.add(Box.create().size(40f, 1f));
            }
        } else {
            var spacer = Box.create();
            FlexItem.grow(1f).applyTo(spacer);
            slots.add(spacer);
        }
        slots.addAll(actions);
        topRow.children(slots.toArray(Widget[]::new));

        var container = Box.create();
        if (style == Style.MEDIUM || style == Style.LARGE) {
            var bigTitle = TextWidget.of(title).maxLines(1);
            var role = style == Style.LARGE ? tokens.typography().headlineMedium() : tokens.typography().headlineSmall();
            bigTitle.style(s -> s.fontSize(role.fontSize()).fontWeight(role.fontWeight())
                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface()));
            var col = Column.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.START)
                    .children(topRow, bigTitle);
            container.style(s -> s.paddingInline(16f).paddingBlock(8f));
            container.children(col);
            var collapsing = new CollapsingFrame();
            collapsing.children(container);
            return collapsing;
        } else {
            container.height(64f).style(s -> s.paddingInline(16f));
            container.children(topRow);
            return container;
        }
    }

    /// Paints the scroll-faded bottom hairline divider above children.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        float t = scrolledFraction();
        if (t > 0.01f) {
            var colors = Material3Tokens.from(environment()).colors();
            canvas.fillRect(new Rect(bounds.x(), bounds.maxY() - 1f, bounds.width(), 1f),
                    Brush.solid(Color.of(colors.outlineVariant().space(),
                            colors.outlineVariant().c0(), colors.outlineVariant().c1(),
                            colors.outlineVariant().c2(), t)));
        }
    }

    /// Constrains expanded `MEDIUM`/`LARGE` bar height toward `64dp` as scroll offset increases.
    @NotNullByDefault
    private final class CollapsingFrame extends ContainerWidget {
        /// Tracks bound scroll metrics to relayout collapsing bars smoothly.
        @Override
        protected void onMount() {
            super.onMount();
            if (scrollController != null) {
                var controller = scrollController;
                watchLayout(() -> {
                    controller.metricsSignal().get();
                });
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
