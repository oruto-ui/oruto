package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.Fluent2SurfaceKind;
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

    @Override
    protected Fluent2Card withModifiers(WidgetModifiers next) {
        return new Fluent2Card(next, child, kind, paddingInline, paddingBlock, cornerRadius, onClick);
    }

    @Override
    protected Widget createWidget() {
        var surface = Fluent2Surface.of(kind, child)
                .padding(paddingInline, paddingBlock)
                .cornerRadius(cornerRadius)
                .materialize();
        if (onClick != null) {
            surface.focusable(true);
            surface.style(s -> s
                    .cursor(CursorShape.POINTER)
                    .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BACKGROUND,
                            () -> Brush.solid(Theme.from(surface.environment()).palette().surfaceHover())))
                    .pseudo(PseudoState.PRESSED, pr -> pr.bind(StyleKey.BACKGROUND,
                            () -> Brush.solid(Theme.from(surface.environment()).palette().surfaceActive()))));
            surface.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.UP && cx.event().button() <= 1) {
                    onClick.run();
                    cx.preventDefault();
                }
            });
            surface.onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == KeyAction.DOWN
                        && (cx.event().physicalKey() == PhysicalKey.ENTER
                                || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                    onClick.run();
                    cx.preventDefault();
                }
            });
        }
        return surface;
    }
}
