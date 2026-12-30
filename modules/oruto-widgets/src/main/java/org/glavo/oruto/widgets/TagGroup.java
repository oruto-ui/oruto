package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link TagGroupWidget}.
@NotNullByDefault
public final class TagGroup extends AbstractWidgetSpec<TagGroup> {
    /// Ordered tag descriptions.
    private final @Unmodifiable List<Tag> tags;
    /// Optional inter-tag gap.
    private final @Nullable Float gap;
    /// Optional line wrapping flag.
    private final @Nullable Boolean wrap;

    /// Full immutable constructor.
    private TagGroup(WidgetModifiers modifiers, List<Tag> tags, @Nullable Float gap, @Nullable Boolean wrap) {
        super(modifiers);
        this.tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
        this.gap = gap;
        this.wrap = wrap;
    }

    /// Creates a tag group containing {@code tags}.
    public static TagGroup of(List<Tag> tags) {
        return new TagGroup(WidgetModifiers.EMPTY, tags, null, null);
    }

    /// Creates a tag group containing varargs {@code tags}.
    public static TagGroup of(Tag... tags) {
        return of(List.of(tags));
    }

    @Override
    protected TagGroup withModifiers(WidgetModifiers next) {
        return new TagGroup(next, tags, gap, wrap);
    }

    /// Returns a copy setting inter-tag spacing.
    public TagGroup gap(float spacing) {
        return new TagGroup(modifiers, tags, spacing, wrap);
    }

    /// Returns a copy toggling wrapping across lines.
    public TagGroup wrap(boolean enabled) {
        return new TagGroup(modifiers, tags, gap, enabled);
    }

    @Override
    protected Widget createWidget() {
        var realized = tags.stream().map(tag -> (TagWidget) tag.materialize()).toList();
        var group = TagGroupWidget.of(realized);
        if (gap != null) group.gap(gap);
        if (wrap != null) group.wrap(wrap);
        return group;
    }
}
