package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Fluent2ListItemWidget}.
@NotNullByDefault
public final class Fluent2ListItem extends AbstractWidgetSpec<Fluent2ListItem> {
    private final String label;
    private final @Nullable WidgetSpec content;
    private final @Nullable StandardIcon icon;
    private final boolean selectedStatic;
    private final @Nullable ReadableBooleanSignal selectedSignal;
    private final @Nullable Runnable onClick;
    private final int depth;

    private Fluent2ListItem(
            WidgetModifiers modifiers,
            String label,
            @Nullable WidgetSpec content,
            @Nullable StandardIcon icon,
            boolean selectedStatic,
            @Nullable ReadableBooleanSignal selectedSignal,
            @Nullable Runnable onClick,
            int depth
    ) {
        super(modifiers);
        this.label = label;
        this.content = content;
        this.icon = icon;
        this.selectedStatic = selectedStatic;
        this.selectedSignal = selectedSignal;
        this.onClick = onClick;
        this.depth = depth;
    }

    /// Creates a Fluent 2 list row spec with {@code label}.
    public static Fluent2ListItem of(String label) {
        return new Fluent2ListItem(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"),
                null, null, false, null, null, 0);
    }

    /// Creates a Fluent 2 list row spec wrapping custom content.
    public static Fluent2ListItem of(String accessibleName, WidgetSpec content) {
        return new Fluent2ListItem(WidgetModifiers.EMPTY, Objects.requireNonNull(accessibleName, "accessibleName"),
                Objects.requireNonNull(content, "content"), null, false, null, null, 0);
    }

    @Override
    protected Fluent2ListItem withModifiers(WidgetModifiers next) {
        return new Fluent2ListItem(next, label, content, icon, selectedStatic, selectedSignal, onClick, depth);
    }

    /// Returns a copy setting an optional leading icon.
    public Fluent2ListItem icon(@Nullable StandardIcon value) {
        return new Fluent2ListItem(modifiers, label, content, value, selectedStatic, selectedSignal, onClick, depth);
    }

    /// Returns a copy setting static selection state.
    public Fluent2ListItem selected(boolean value) {
        return new Fluent2ListItem(modifiers, label, content, icon, value, null, onClick, depth);
    }

    /// Returns a copy binding a reactive selection signal.
    public Fluent2ListItem selected(ReadableBooleanSignal signal) {
        return new Fluent2ListItem(modifiers, label, content, icon, false,
                Objects.requireNonNull(signal, "signal"), onClick, depth);
    }

    /// Returns a copy attaching an activation callback.
    public Fluent2ListItem onClick(@Nullable Runnable action) {
        return new Fluent2ListItem(modifiers, label, content, icon, selectedStatic, selectedSignal, action, depth);
    }

    /// Returns a copy setting indentation depth for tree rows.
    public Fluent2ListItem depth(int value) {
        return new Fluent2ListItem(modifiers, label, content, icon, selectedStatic, selectedSignal, onClick, value);
    }

    @Override
    protected Widget createWidget() {
        if (content == null && depth == 0) {
            var sel = selectedSignal != null ? selectedSignal : org.glavo.oruto.base.reactive.Signal.ofBoolean(selectedStatic);
            var spec = org.glavo.oruto.widgets.ListItem.of(label).dense(true).selected(sel);
            if (icon != null) spec = spec.leading(() -> org.glavo.oruto.widgets.icon.IconWidget.of(icon).size(16f));
            if (onClick != null) spec = spec.onClick(onClick);
            return spec.materialize();
        }
        var row = Fluent2ListItemWidget.of(label).icon(icon).depth(depth).onClick(onClick);
        if (content != null) row.content(content.materialize());
        if (selectedSignal != null) row.selected(selectedSignal);
        else row.selected(selectedStatic);
        return row;
    }
}
