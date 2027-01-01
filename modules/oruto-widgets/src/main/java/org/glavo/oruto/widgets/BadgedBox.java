package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.Alignment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link BadgedBoxWidget}.
@NotNullByDefault
public final class BadgedBox extends AbstractWidgetSpec<BadgedBox> {
    /// Target content specification.
    private final WidgetSpec content;
    /// Anchored badge specification.
    private final WidgetSpec badge;
    /// Anchor alignment (mirrored horizontally in RTL).
    private final Alignment alignment;
    /// Logical offset from the anchored point (`x` mirrors in RTL).
    private final float offsetX;
    private final float offsetY;
    /// Optional static badge visibility override.
    private final @Nullable Boolean visibleStatic;
    /// Optional reactive badge visibility signal.
    private final @Nullable ReadableBooleanSignal visibleSignal;

    /// Full immutable constructor.
    private BadgedBox(
            WidgetModifiers modifiers,
            WidgetSpec content,
            WidgetSpec badge,
            Alignment alignment,
            float offsetX,
            float offsetY,
            @Nullable Boolean visibleStatic,
            @Nullable ReadableBooleanSignal visibleSignal
    ) {
        super(modifiers);
        this.content = Objects.requireNonNull(content, "content");
        this.badge = Objects.requireNonNull(badge, "badge");
        this.alignment = Objects.requireNonNull(alignment, "alignment");
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.visibleStatic = visibleStatic;
        this.visibleSignal = visibleSignal;
    }

    /// Anchors {@code badge} over {@code content} at the visual top-end corner.
    public static BadgedBox of(WidgetSpec content, WidgetSpec badge) {
        return new BadgedBox(WidgetModifiers.EMPTY, content, badge, Alignment.TOP_RIGHT, 0f, 0f, null, null);
    }

    @Override
    protected BadgedBox withModifiers(WidgetModifiers next) {
        return new BadgedBox(next, content, badge, alignment, offsetX, offsetY, visibleStatic, visibleSignal);
    }

    /// Returns a copy anchoring the badge at {@code alignment} (mirrored horizontally in RTL).
    public BadgedBox alignment(Alignment value) {
        return new BadgedBox(modifiers, content, badge, Objects.requireNonNull(value, "value"),
                offsetX, offsetY, visibleStatic, visibleSignal);
    }

    /// Returns a copy shifting the badge relative to its anchor point (`x` mirrors in RTL).
    public BadgedBox offset(float x, float y) {
        return new BadgedBox(modifiers, content, badge, alignment, x, y, visibleStatic, visibleSignal);
    }

    /// Returns a copy setting static badge visibility.
    public BadgedBox badgeVisible(boolean visible) {
        return new BadgedBox(modifiers, content, badge, alignment, offsetX, offsetY, visible, null);
    }

    /// Returns a copy binding badge visibility to a reactive signal.
    public BadgedBox badgeVisible(ReadableBooleanSignal visible) {
        return new BadgedBox(modifiers, content, badge, alignment, offsetX, offsetY,
                null, Objects.requireNonNull(visible, "visible"));
    }

    @Override
    protected Widget createWidget() {
        var widget = BadgedBoxWidget.of(content, badge)
                .alignment(alignment)
                .offset(offsetX, offsetY);
        if (visibleSignal != null) {
            widget.badgeVisible(visibleSignal);
        } else if (visibleStatic != null) {
            widget.badgeVisible(visibleStatic);
        }
        return widget;
    }
}
