package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.MeshGradientWidget;
import org.glavo.oruto.scene.MeshGradient;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link MeshGradientWidget}.
@NotNullByDefault
public final class MeshGradientSpec extends AbstractWidgetSpec<MeshGradientSpec> {
    /// Static or reactive mesh gradient slot.
    private final Prop<MeshGradient> gradient;

    /// Constructs a mesh gradient spec.
    private MeshGradientSpec(WidgetModifiers modifiers, Prop<MeshGradient> gradient) {
        super(modifiers);
        this.gradient = gradient;
    }

    /// Creates a static mesh gradient specification.
    public static MeshGradientSpec of(MeshGradient gradient) {
        return new MeshGradientSpec(WidgetModifiers.EMPTY, Prop.of(Objects.requireNonNull(gradient, "gradient")));
    }

    /// Creates a reactive mesh gradient specification.
    public static MeshGradientSpec of(ReadableSignal<MeshGradient> signal) {
        return new MeshGradientSpec(WidgetModifiers.EMPTY, Prop.bind(signal));
    }

    @Override
    protected MeshGradientSpec withModifiers(WidgetModifiers next) {
        return new MeshGradientSpec(next, gradient);
    }

    @Override
    protected Widget createWidget() {
        MeshGradient initial = Objects.requireNonNull(gradient.peek(), "gradient");
        var widget = MeshGradientWidget.of(initial);
        if (gradient.isDynamic()) {
            gradient.apply(widget, next -> {
                if (next != null) widget.gradient(next);
            });
        }
        return widget;
    }
}
