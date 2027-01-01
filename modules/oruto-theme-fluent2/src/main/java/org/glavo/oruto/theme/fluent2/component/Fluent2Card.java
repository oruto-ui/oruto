package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Fluent 2 `8dp` rounded card backed by {@link Fluent2Surface} with optional click interaction.
@NotNullByDefault
public final class Fluent2Card extends AbstractWidgetSpec<Fluent2Card> {
    /// Content materialized inside the card.
    private final WidgetSpec child;
    /// Surface kind (defaults to {@link Fluent2SurfaceKind#CARD}).
    private final Fluent2SurfaceKind kind;
    /// Inline padding in logical units.
    private final float paddingInline;
    /// Block padding in logical units.
    private final float paddingBlock;
    /// Corner radius in logical units.
    private final float cornerRadius;
    /// Optional click handler enabling hover/press styling and keyboard activation.
    private final @Nullable Runnable onClick;

    private Fluent2Card(WidgetModifiers modifiers, WidgetSpec child, Fluent2SurfaceKind kind,
                        float paddingInline, float paddingBlock, float cornerRadius, @Nullable Runnable onClick) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.paddingInline = paddingInline;
        this.paddingBlock = paddingBlock;
        this.cornerRadius = cornerRadius;
        this.onClick = onClick;
    }

    /// Creates a standard Fluent 2 card wrapping {@code child} with `16dp` padding and `8dp` corners.
    public static Fluent2Card of(WidgetSpec child) {
        return new Fluent2Card(WidgetModifiers.EMPTY, child, Fluent2SurfaceKind.CARD, 16f, 16f, 8f, null);
    }

    /// Returns a copy backed by the requested {@link Fluent2SurfaceKind}.
    public Fluent2Card surface(Fluent2SurfaceKind value) {
        return new Fluent2Card(modifiers, child, value, paddingInline, paddingBlock, cornerRadius, onClick);
    }

    /// Returns a copy with uniform padding.
    public Fluent2Card padding(float all) {
        return padding(all, all);
    }

    /// Returns a copy with explicit inline and block padding.
    public Fluent2Card padding(float inline, float block) {
        return new Fluent2Card(modifiers, child, kind, inline, block, cornerRadius, onClick);
    }

    /// Returns a copy with explicit corner radius.
    public Fluent2Card cornerRadius(float value) {
        return new Fluent2Card(modifiers, child, kind, paddingInline, paddingBlock, value, onClick);
    }

    /// Returns a copy making the card clickable via pointer and Space/Enter keys.
    public Fluent2Card interactive(Runnable action) {
        return new Fluent2Card(modifiers, child, kind, paddingInline, paddingBlock, cornerRadius,
                Objects.requireNonNull(action, "action"));
    }

    /// Alias matching {@link org.glavo.oruto.widgets.Card} and {@link Fluent2SettingsCard#onClick(Runnable)}.
    public Fluent2Card onClick(Runnable action) {
        return interactive(action);
    }

    @Override
    protected Fluent2Card withModifiers(WidgetModifiers next) {
        return new Fluent2Card(next, child, kind, paddingInline, paddingBlock, cornerRadius, onClick);
    }

    @Override
    protected Widget createWidget() {
        if (kind == Fluent2SurfaceKind.CARD) {
            var body = child.materialize();
            var card = org.glavo.oruto.widgets.CardWidget.of(
                    body, org.glavo.oruto.widgets.CardVariant.OUTLINED, onClick);
            card.padding(paddingInline, paddingBlock).cornerRadius(cornerRadius);
            return card;
        }
        var surface = Fluent2Surface.of(kind, child)
                .padding(paddingInline, paddingBlock)
                .cornerRadius(cornerRadius)
                .materialize();
        if (onClick != null) {
            var source = MutableInteractionSource.create();
            surface.style(s -> s.cursor(CursorShape.POINTER));
            WidgetDirectives.clickable(source, Signal.ofBoolean(true), SemanticRole.BUTTON, null, onClick).attach(surface);
            WidgetDirectives.indication(source, null, null, () -> CornerRadii.all(cornerRadius)).attach(surface);
        }
        return surface;
    }
}
