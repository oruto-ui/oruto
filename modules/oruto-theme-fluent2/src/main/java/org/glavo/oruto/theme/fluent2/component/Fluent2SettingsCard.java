package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItemWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Windows 11 Settings row card with optional leading icon, title/description stack, trailing accessory,
/// and optional clickable chevron action.
@NotNullByDefault
public final class Fluent2SettingsCard extends AbstractWidgetSpec<Fluent2SettingsCard> {
    /// Primary row title.
    private final String title;
    /// Optional muted subtitle description.
    private final @Nullable String description;
    /// Optional leading vector icon (`20dp`).
    private final @Nullable StandardIcon icon;
    /// Optional trailing control/widget spec.
    private final @Nullable WidgetSpec trailing;
    /// Optional click action displaying a trailing chevron when no custom accessory is set.
    private final @Nullable Runnable onClick;

    private Fluent2SettingsCard(WidgetModifiers modifiers, String title, @Nullable String description,
                                @Nullable StandardIcon icon, @Nullable WidgetSpec trailing,
                                @Nullable Runnable onClick) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.description = description;
        this.icon = icon;
        this.trailing = trailing;
        this.onClick = onClick;
    }

    /// Creates a Windows 11 Settings card with the given title.
    public static Fluent2SettingsCard of(String title) {
        return new Fluent2SettingsCard(WidgetModifiers.EMPTY, title, null, null, null, null);
    }

    /// Returns a copy setting the muted subtitle description.
    public Fluent2SettingsCard description(@Nullable String value) {
        return new Fluent2SettingsCard(modifiers, title, value, icon, trailing, onClick);
    }

    /// Returns a copy setting the leading vector icon.
    public Fluent2SettingsCard icon(@Nullable StandardIcon value) {
        return new Fluent2SettingsCard(modifiers, title, description, value, trailing, onClick);
    }

    /// Returns a copy attaching a trailing accessory control or widget spec.
    public Fluent2SettingsCard trailing(@Nullable WidgetSpec value) {
        return new Fluent2SettingsCard(modifiers, title, description, icon, value, onClick);
    }

    /// Returns a copy making the whole settings row clickable with a trailing disclosure chevron.
    public Fluent2SettingsCard onClick(Runnable action) {
        return new Fluent2SettingsCard(modifiers, title, description, icon, trailing,
                Objects.requireNonNull(action, "action"));
    }

    @Override
    protected Fluent2SettingsCard withModifiers(WidgetModifiers next) {
        return new Fluent2SettingsCard(next, title, description, icon, trailing, onClick);
    }

    @Override
    protected Widget createWidget() {
        var rowChildren = new ArrayList<Widget>();
        if (icon != null) {
            rowChildren.add(new IconGlyph(icon, 20f, false));
        }

        var textChildren = new ArrayList<Widget>();
        textChildren.add(Fluent2Text.of(title, Fluent2TypeScale.BODY).wrap(true).materialize());
        if (description != null && !description.isEmpty()) {
            textChildren.add(Fluent2Text.of(description, Fluent2TypeScale.CAPTION).muted(true).wrap(true).materialize());
        }
        var textCol = FlexWidget.create(FlexDirection.BLOCK).gap(2f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(textChildren.toArray(Widget[]::new));
        rowChildren.add(FlexItemWidget.grow(1f).applyTo(textCol));

        if (trailing != null) {
            rowChildren.add(trailing.materialize());
        } else if (onClick != null) {
            rowChildren.add(new IconGlyph(StandardIcon.CHEVRON_RIGHT, 14f, true));
        }

        var row = FlexWidget.create(FlexDirection.INLINE)
                .gap(16f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(rowChildren.toArray(Widget[]::new));

        Fluent2Card card = Fluent2Card.of(() -> row).padding(16f, 14f).cornerRadius(6f);
        if (onClick != null) {
            card = card.interactive(onClick).semanticName(title);
        }
        return card.materialize();
    }

    /// Lightweight vector icon view synced with the active Fluent 2 theme and RTL direction.
    @NotNullByDefault
    static final class IconGlyph extends Control<IconGlyph, ControlBehavior<IconGlyph>> {
        IconGlyph(StandardIcon icon, float size, boolean mirrorRtl) {
            super(new ControlBehavior<>() {}, new Skin(icon, size, mirrorRtl));
            focusable(false);
        }

        @NotNullByDefault
        private static final class Skin implements ControlSkin<IconGlyph> {
            private final StandardIcon icon;
            private final float edge;
            private final boolean mirrorRtl;

            Skin(StandardIcon icon, float edge, boolean mirrorRtl) {
                this.icon = icon;
                this.edge = edge;
                this.mirrorRtl = mirrorRtl;
            }

            @Override
            public LayoutMetrics measure(IconGlyph c, LayoutContext cx, BoxConstraints limits) {
                var size = limits.constrain(new Size(edge, edge));
                return LayoutMetrics.of(size.width(), size.height());
            }

            @Override
            public void paint(IconGlyph c, Canvas canvas, Rect box, float scale) {
                if (box.isEmpty()) return;
                var p = Theme.from(c.environment()).palette();
                StandardIcon resolved = icon;
                if (mirrorRtl && icon == StandardIcon.CHEVRON_RIGHT
                        && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL) {
                    resolved = StandardIcon.CHEVRON_LEFT;
                }
                VectorIcons.paint(canvas, resolved, box, p.textPrimary(), 1.5f);
            }
        }
    }
}
