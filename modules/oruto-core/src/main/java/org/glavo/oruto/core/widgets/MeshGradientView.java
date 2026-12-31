package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.Prop;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.scene.MeshGradient;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link MeshGradientWidget}.
@NotNullByDefault
public final class MeshGradientView extends AbstractWidgetSpec<MeshGradientView> {
    /// Static or reactive mesh gradient slot.
    private final Prop<MeshGradient> gradient;

    /// Constructs a mesh gradient spec.
    private MeshGradientView(WidgetModifiers modifiers, Prop<MeshGradient> gradient) {
        super(modifiers);
        this.gradient = gradient;
    }

    /// Creates a static mesh gradient specification.
    public static MeshGradientView of(MeshGradient gradient) {
        return new MeshGradientView(WidgetModifiers.EMPTY, Prop.of(Objects.requireNonNull(gradient, "gradient")));
    }

    /// Creates a reactive mesh gradient specification.
    public static MeshGradientView of(ReadableSignal<MeshGradient> signal) {
        return new MeshGradientView(WidgetModifiers.EMPTY, Prop.bind(signal));
    }

    /// Returns a copy replacing the static mesh gradient.
    public MeshGradientView gradient(MeshGradient next) {
        return new MeshGradientView(modifiers, Prop.of(Objects.requireNonNull(next, "gradient")));
    }

    /// Returns a copy binding a reactive mesh gradient signal.
    public MeshGradientView gradient(ReadableSignal<MeshGradient> signal) {
        return new MeshGradientView(modifiers, Prop.bind(Objects.requireNonNull(signal, "signal")));
    }

    @Override
    protected MeshGradientView withModifiers(WidgetModifiers next) {
        return new MeshGradientView(next, gradient);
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
