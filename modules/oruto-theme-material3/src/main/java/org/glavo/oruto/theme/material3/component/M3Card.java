package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 surface card spec backed by {@link M3CardWidget}.
@NotNullByDefault
public final class M3Card extends AbstractWidgetSpec<M3Card> {
    /// Card visual style.
    private final M3CardVariant variant;
    /// Optional content spec placed inside card padding.
    private final @Nullable WidgetSpec content;
    /// Optional click handler.
    private final @Nullable Runnable onClick;
    /// Optional horizontal/vertical padding override.
    private final @Nullable Float paddingX;
    /// Optional vertical padding override.
    private final @Nullable Float paddingY;
    /// Optional corner radius override.
    private final @Nullable Float cornerRadius;

    private M3Card(WidgetModifiers modifiers, M3CardVariant variant, @Nullable WidgetSpec content,
                   @Nullable Runnable onClick, @Nullable Float paddingX, @Nullable Float paddingY,
                   @Nullable Float cornerRadius) {
        super(modifiers);
        this.variant = Objects.requireNonNull(variant, "variant");
        this.content = content;
        this.onClick = onClick;
        this.paddingX = paddingX;
        this.paddingY = paddingY;
        this.cornerRadius = cornerRadius;
    }

    /// Creates an elevated Material 3 card spec.
    public static M3Card elevated(WidgetSpec content) {
        return new M3Card(WidgetModifiers.EMPTY, M3CardVariant.ELEVATED,
                Objects.requireNonNull(content, "content"), null, null, null, null);
    }

    /// Creates a filled Material 3 card spec.
    public static M3Card filled(WidgetSpec content) {
        return new M3Card(WidgetModifiers.EMPTY, M3CardVariant.FILLED,
                Objects.requireNonNull(content, "content"), null, null, null, null);
    }

    /// Creates an outlined Material 3 card spec.
    public static M3Card outlined(WidgetSpec content) {
        return new M3Card(WidgetModifiers.EMPTY, M3CardVariant.OUTLINED,
                Objects.requireNonNull(content, "content"), null, null, null, null);
    }

    /// Creates a Material 3 card spec with explicit {@link M3CardVariant}.
    public static M3Card of(M3CardVariant variant, WidgetSpec content) {
        return new M3Card(WidgetModifiers.EMPTY, variant,
                Objects.requireNonNull(content, "content"), null, null, null, null);
    }

    /// Returns a copy registering an activation handler.
    public M3Card onClick(@Nullable Runnable action) {
        return new M3Card(modifiers, variant, content, action, paddingX, paddingY, cornerRadius);
    }

    /// Returns a copy setting inner padding.
    public M3Card padding(float horizontal, float vertical) {
        return new M3Card(modifiers, variant, content, onClick, horizontal, vertical, cornerRadius);
    }

    /// Returns a copy overriding the card corner radius.
    public M3Card cornerRadius(float radius) {
        return new M3Card(modifiers, variant, content, onClick, paddingX, paddingY, radius);
    }

    @Override
    protected M3Card withModifiers(WidgetModifiers next) {
        return new M3Card(next, variant, content, onClick, paddingX, paddingY, cornerRadius);
    }

    @Override
    protected Widget createWidget() {
        var neutralVariant = switch (variant) {
            case ELEVATED -> org.glavo.oruto.widgets.CardVariant.ELEVATED;
            case FILLED -> org.glavo.oruto.widgets.CardVariant.FILLED;
            case OUTLINED -> org.glavo.oruto.widgets.CardVariant.OUTLINED;
        };
        var body = content == null ? org.glavo.oruto.core.widgets.BoxWidget.create() : content.materialize();
        var card = org.glavo.oruto.widgets.CardWidget.of(body, neutralVariant, onClick);
        if (paddingX != null && paddingY != null) card.padding(paddingX, paddingY);
        if (cornerRadius != null) card.cornerRadius(cornerRadius);
        return card;
    }
}
