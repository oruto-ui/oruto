package org.glavo.oruto.widgets;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.widgets.icon.IconWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Centered placeholder surface communicating empty results, onboarding prompts, or recoverable states.
@NotNullByDefault
public final class EmptyStateWidget extends Component {
    /// Heading summarizing the empty condition.
    private final String title;
    /// Optional supporting explanation wrapped to a readable measure.
    private @Nullable String description;
    /// Optional standard icon displayed inside a subtle circular badge.
    private @Nullable StandardIcon icon;
    /// Optional custom graphic overriding `icon`.
    private @Nullable Widget graphic;
    /// Optional primary call-to-action widget.
    private @Nullable Widget primaryAction;
    /// Optional secondary call-to-action widget.
    private @Nullable Widget secondaryAction;
    /// Reduces padding and scale for compact panels and sidebars.
    private boolean compact;

    /// Initializes the empty state title and optional description.
    private EmptyStateWidget(String title, @Nullable String description) {
        this.title = Objects.requireNonNull(title);
        this.description = description;
    }

    /// Creates an empty state with a title.
    public static EmptyStateWidget of(String title) {
        return new EmptyStateWidget(title, null);
    }

    /// Creates an empty state with a title and supporting description.
    public static EmptyStateWidget of(String title, String description) {
        return new EmptyStateWidget(title, Objects.requireNonNull(description));
    }

    /// Displays a standard icon inside a subtle rounded badge above the title.
    public EmptyStateWidget icon(StandardIcon icon) {
        checkMutation();
        this.icon = Objects.requireNonNull(icon);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Displays a custom graphic widget above the title, overriding any configured `icon`.
    public EmptyStateWidget graphic(Widget customGraphic) {
        checkMutation();
        this.graphic = Objects.requireNonNull(customGraphic);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets or clears the supporting description text.
    public EmptyStateWidget description(@Nullable String description) {
        checkMutation();
        this.description = description;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Attaches an optional primary action button.
    public EmptyStateWidget primaryAction(@Nullable Widget action) {
        checkMutation();
        this.primaryAction = action;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Attaches an optional secondary action button.
    public EmptyStateWidget secondaryAction(@Nullable Widget action) {
        checkMutation();
        this.secondaryAction = action;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Enables or disables compact spacing for sidebars and tight cards.
    public EmptyStateWidget compact(boolean enabled) {
        checkMutation();
        compact = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Builds the centered empty state stack.
    @Override protected Widget build(BuildContext cx) {
        var items = new ArrayList<Widget>(4);
        if (graphic != null) {
            items.add(new ContentSlotWidget(graphic));
        } else if (icon != null) {
            float badgeEdge = compact ? 36f : 44f;
            float iconEdge = compact ? 18f : 22f;
            var glyph = IconWidget.of(icon).size(iconEdge);
            glyph.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textSecondary()));
            var badge = BoxWidget.create().size(badgeEdge, badgeEdge);
            badge.style(s -> s.rounded(badgeEdge * 0.5f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle())
                    .borderWidth(1f));
            badge.child(FlexWidget.create(FlexDirection.INLINE)
                    .mainAxisAlignment(MainAxisAlignment.CENTER)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(glyph));
            items.add(badge);
        }

        var heading = FormFieldWidget.caption(cx.environment(), () -> title);
        if (heading instanceof TextWidget text) text.textAlign(TextAlign.CENTER);
        heading.style(s -> s.fontSize(compact ? 14f : 16f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textPrimary()));
        items.add(heading);

        if (description != null && !description.isEmpty()) {
            String desc = description;
            var body = FormFieldWidget.caption(cx.environment(), () -> desc);
            if (body instanceof TextWidget text) text.textAlign(TextAlign.CENTER);
            body.style(s -> s.fontSize(compact ? 12f : 13f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textSecondary()));
            items.add(new MaxWidthBox(compact ? 260f : 360f, body));
        }

        if (primaryAction != null || secondaryAction != null) {
            var buttons = new ArrayList<Widget>(2);
            if (secondaryAction != null) buttons.add(new ContentSlotWidget(secondaryAction));
            if (primaryAction != null) buttons.add(new ContentSlotWidget(primaryAction));
            items.add(BoxWidget.create().style(s -> s.paddingBlock(compact ? 2f : 4f))
                    .child(FlexWidget.create(FlexDirection.INLINE).gap(8f)
                            .mainAxisAlignment(MainAxisAlignment.CENTER)
                            .crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .children(buttons.toArray(Widget[]::new))));
        }

        float padInline = compact ? 16f : 28f;
        float padBlock = compact ? 18f : 32f;
        var col = FlexWidget.create(FlexDirection.BLOCK).gap(compact ? 6f : 10f)
                .mainAxisAlignment(MainAxisAlignment.CENTER)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(items.toArray(Widget[]::new));
        return BoxWidget.create().style(s -> s.paddingInline(padInline).paddingBlock(padBlock)).child(col);
    }

    /// Constrains only maximum inline width so description text wraps cleanly without forcing expansion.
    @NotNullByDefault
    private static final class MaxWidthBox extends org.glavo.oruto.core.component.ContainerWidget {
        /// Maximum logical width.
        private final float maxWidth;
        /// Wrapped child widget.
        private final Widget child;

        /// Wraps `child` with a soft inline width cap.
        MaxWidthBox(float maxWidth, Widget child) {
            this.maxWidth = maxWidth;
            this.child = child;
            children(child);
        }

        /// Measures `child` within the capped inline extent.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var mode = cx.writingMode();
            float cap = Math.min(limits.maxInline(mode), maxWidth);
            var m = cx.layout(child, BoxConstraints.fromLogical(mode, 0f, cap, 0f, limits.maxBlock(mode)));
            cx.place(child, 0f, 0f);
            return m;
        }

        /// Delegates intrinsic sizing to the wrapped content.
        @Override public float computeIntrinsic(org.glavo.oruto.core.layout.IntrinsicContext cx,
                                                org.glavo.oruto.core.layout.IntrinsicKind kind, float crossExtent) {
            return cx.intrinsic(child);
        }
    }
}
