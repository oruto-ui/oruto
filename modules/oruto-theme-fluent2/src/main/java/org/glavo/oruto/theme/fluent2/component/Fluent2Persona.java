package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.AvatarWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// WinUI 3 contact/user summary row composing {@link AvatarWidget}, presence status indicator,
/// size tier, and primary/secondary/tertiary metadata lines with merged accessibility semantics.
@NotNullByDefault
public final class Fluent2Persona extends AbstractWidgetSpec<Fluent2Persona> {
    private final String name;
    private final @Nullable String secondaryText;
    private final @Nullable String tertiaryText;
    private final @Nullable ImageResourceId imageId;
    private final Fluent2Presence presence;
    private final Fluent2PersonaSize size;

    private Fluent2Persona(
            WidgetModifiers modifiers,
            String name,
            @Nullable String secondaryText,
            @Nullable String tertiaryText,
            @Nullable ImageResourceId imageId,
            Fluent2Presence presence,
            Fluent2PersonaSize size
    ) {
        super(modifiers);
        this.name = name;
        this.secondaryText = secondaryText;
        this.tertiaryText = tertiaryText;
        this.imageId = imageId;
        this.presence = presence;
        this.size = size;
    }

    /// Creates a Fluent 2 persona row displaying {@code name}.
    public static Fluent2Persona of(String name) {
        return new Fluent2Persona(WidgetModifiers.EMPTY, Objects.requireNonNull(name, "name"),
                null, null, null, Fluent2Presence.NONE, Fluent2PersonaSize.SIZE_40);
    }

    @Override
    protected Fluent2Persona withModifiers(WidgetModifiers next) {
        return new Fluent2Persona(next, name, secondaryText, tertiaryText, imageId, presence, size);
    }

    /// Returns a copy setting the optional secondary metadata line (e.g., job title or email).
    public Fluent2Persona secondaryText(@Nullable String text) {
        return new Fluent2Persona(modifiers, name, text, tertiaryText, imageId, presence, size);
    }

    /// Returns a copy setting the optional tertiary metadata line (e.g., availability note).
    public Fluent2Persona tertiaryText(@Nullable String text) {
        return new Fluent2Persona(modifiers, name, secondaryText, text, imageId, presence, size);
    }

    /// Returns a copy displaying an optional avatar image resource with initials fallback.
    public Fluent2Persona image(@Nullable ImageResourceId id) {
        return new Fluent2Persona(modifiers, name, secondaryText, tertiaryText, id, presence, size);
    }

    /// Returns a copy configuring the contact presence badge.
    public Fluent2Persona presence(Fluent2Presence value) {
        return new Fluent2Persona(modifiers, name, secondaryText, tertiaryText, imageId,
                Objects.requireNonNull(value, "value"), size);
    }

    /// Returns a copy configuring the persona diameter tier.
    public Fluent2Persona size(Fluent2PersonaSize value) {
        return new Fluent2Persona(modifiers, name, secondaryText, tertiaryText, imageId, presence,
                Objects.requireNonNull(value, "value"));
    }

    @Override
    protected Widget createWidget() {
        var avatar = imageId != null
                ? AvatarWidget.image(imageId, name)
                : AvatarWidget.of(name);
        avatar.size(size.avatarDp())
                .status(presence.toAvatarStatus())
                .statusRingColor(() -> Theme.from(avatar.environment()).palette().surface());
        if (presence == Fluent2Presence.DO_NOT_DISTURB) {
            avatar.ring(true).ringColor(() -> Theme.from(avatar.environment()).palette().negative());
        }

        var row = RowWidget.create().gap(size.gapDp()).crossAxisAlignment(CrossAxisAlignment.CENTER);
        row.semanticName(buildAccessibleName());
        row.semanticMergePolicy(SemanticMergePolicy.MERGE_DESCENDANTS);

        var textSlot = new org.glavo.oruto.core.component.Component() {
            @Override
            protected Widget build(org.glavo.oruto.core.component.BuildContext cx) {
                if (!cx.environment().containsLocal(TextWidget.FONTS)
                        && cx.environment().get(Environment.FONT_MANAGER) == null) {
                    return org.glavo.oruto.core.widgets.BoxWidget.create();
                }
                Fluent2TypeScale primaryScale = switch (size) {
                    case SIZE_24, SIZE_32 -> Fluent2TypeScale.BODY;
                    case SIZE_40, SIZE_48 -> Fluent2TypeScale.BODY_STRONG;
                    case SIZE_56 -> Fluent2TypeScale.SUBTITLE;
                    case SIZE_72 -> Fluent2TypeScale.TITLE;
                };
                var lines = new ArrayList<Widget>(3);
                lines.add(Fluent2Text.of(name, primaryScale).wrap(false).materialize());
                if (secondaryText != null && !secondaryText.isEmpty()) {
                    lines.add(Fluent2Text.of(secondaryText, Fluent2TypeScale.CAPTION).muted(true).wrap(false).materialize());
                }
                if (tertiaryText != null && !tertiaryText.isEmpty()) {
                    lines.add(Fluent2Text.of(tertiaryText, Fluent2TypeScale.CAPTION).muted(true).wrap(false).materialize());
                }
                return ColumnWidget.create().gap(1f).crossAxisAlignment(CrossAxisAlignment.START)
                        .children(lines.toArray(Widget[]::new));
            }
        };
        row.children(avatar, textSlot);
        return row;
    }

    private String buildAccessibleName() {
        var sb = new StringBuilder(name);
        if (secondaryText != null && !secondaryText.isEmpty()) sb.append(", ").append(secondaryText);
        if (tertiaryText != null && !tertiaryText.isEmpty()) sb.append(", ").append(tertiaryText);
        if (presence != Fluent2Presence.NONE) {
            sb.append(", ").append(presence.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '));
        }
        return sb.toString();
    }
}
