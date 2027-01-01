package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// WinUI 3 `NavigationViewItem` row (`36dp` height) with leading `3dp × 16dp` vertical rounded Accent selection pill.
@NotNullByDefault
public final class Fluent2NavItem extends AbstractWidgetSpec<Fluent2NavItem> {
    private final String label;
    private final @Nullable StandardIcon icon;
    private final @Nullable ReadableBooleanSignal selectedSignal;
    private final boolean selectedStatic;
    private final @Nullable WidgetSpec trailingBadge;
    private final @Nullable Runnable onClick;

    private Fluent2NavItem(WidgetModifiers modifiers, String label, @Nullable StandardIcon icon,
                           @Nullable ReadableBooleanSignal selectedSignal, boolean selectedStatic,
                           @Nullable WidgetSpec trailingBadge, @Nullable Runnable onClick) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.icon = icon;
        this.selectedSignal = selectedSignal;
        this.selectedStatic = selectedStatic;
        this.trailingBadge = trailingBadge;
        this.onClick = onClick;
    }

    /// Creates a Fluent 2 navigation item.
    public static Fluent2NavItem of(String label) {
        return new Fluent2NavItem(WidgetModifiers.EMPTY, label, null, null, false, null, null);
    }

    /// Returns a copy setting the leading vector icon.
    public Fluent2NavItem icon(@Nullable StandardIcon value) {
        return new Fluent2NavItem(modifiers, label, value, selectedSignal, selectedStatic, trailingBadge, onClick);
    }

    /// Returns a copy setting a static selection state.
    public Fluent2NavItem selected(boolean value) {
        return new Fluent2NavItem(modifiers, label, icon, null, value, trailingBadge, onClick);
    }

    /// Returns a copy binding a reactive selection signal.
    public Fluent2NavItem selected(ReadableBooleanSignal source) {
        return new Fluent2NavItem(modifiers, label, icon, Objects.requireNonNull(source, "source"),
                false, trailingBadge, onClick);
    }

    /// Returns a copy attaching a trailing badge spec.
    public Fluent2NavItem badge(@Nullable WidgetSpec value) {
        return new Fluent2NavItem(modifiers, label, icon, selectedSignal, selectedStatic, value, onClick);
    }

    /// Returns a copy attaching a click callback.
    public Fluent2NavItem onClick(Runnable action) {
        return new Fluent2NavItem(modifiers, label, icon, selectedSignal, selectedStatic, trailingBadge,
                Objects.requireNonNull(action, "action"));
    }

    @Override
    protected Fluent2NavItem withModifiers(WidgetModifiers next) {
        return new Fluent2NavItem(next, label, icon, selectedSignal, selectedStatic, trailingBadge, onClick);
    }

    @Override
    protected Widget createWidget() {
        ReadableBooleanSignal active = selectedSignal != null ? selectedSignal : Signal.ofBoolean(selectedStatic);
        var item = Fluent2NavRow.standalone(label, icon, active, onClick);
        if (trailingBadge == null) return item;
        return org.glavo.oruto.core.widgets.FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.INLINE)
                .gap(6f)
                .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.CENTER)
                .children(
                        org.glavo.oruto.core.widgets.FlexLayoutData.grow(1f).applyTo(item),
                        trailingBadge.materialize());
    }
}
