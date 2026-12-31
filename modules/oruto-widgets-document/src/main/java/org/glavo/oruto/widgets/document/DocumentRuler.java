package org.glavo.oruto.widgets.document;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link DocumentRulerWidget}.
@NotNullByDefault
public final class DocumentRuler extends AbstractWidgetSpec<DocumentRuler> {
    /// Bound editor controller.
    private final RichDocumentEditorController controller;
    /// Active measurement unit.
    private final RulerUnit unit;

    /// Full immutable constructor.
    private DocumentRuler(WidgetModifiers modifiers, RichDocumentEditorController controller, RulerUnit unit) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
        this.unit = Objects.requireNonNull(unit, "unit");
    }

    /// Creates a horizontal ruler bound to {@code controller} using centimeters by default.
    public static DocumentRuler of(RichDocumentEditorController controller) {
        return new DocumentRuler(WidgetModifiers.EMPTY, controller, RulerUnit.CENTIMETERS);
    }

    @Override protected DocumentRuler withModifiers(WidgetModifiers next) {
        return new DocumentRuler(next, controller, unit);
    }

    /// Returns a copy displaying ticks in {@code nextUnit}.
    public DocumentRuler unit(RulerUnit nextUnit) {
        return new DocumentRuler(modifiers, controller, nextUnit);
    }

    @Override protected Widget createWidget() {
        return new DocumentRulerWidget(controller).unit(unit);
    }
}
