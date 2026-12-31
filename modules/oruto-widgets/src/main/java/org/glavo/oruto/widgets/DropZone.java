package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragEffect;
import org.glavo.oruto.core.dnd.DragEvent;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link DropZoneWidget}.
@NotNullByDefault
public final class DropZone<T> extends AbstractWidgetSpec<DropZone<T>> {
    /// Wrapped child widget description.
    private final WidgetSpec child;
    /// Optional accepted payload data key (null when {@link #matcher} is used).
    private final @Nullable DragDataKey<T> key;
    /// Optional payload matcher used by {@link #matching}.
    private final @Nullable Predicate<DragPayload> matcher;
    /// Optional typed drop listener receiving payload and event.
    private final @Nullable BiConsumer<T, DragEvent> dropListener;
    /// Optional dynamic accept filter.
    private final @Nullable Predicate<DragEvent> acceptFilter;
    /// Optional custom drag effect resolver.
    private final @Nullable Function<DragEvent, DragEffect> effectResolver;
    /// Optional dynamic insertion indicator resolver.
    private final @Nullable Function<DragEvent, DropIndicator> indicatorResolver;
    /// Optional indicator axis orientation.
    private final @Nullable FlexDirection orientation;
    /// Optional highlight corner radius.
    private final @Nullable Float cornerRadius;
    /// Optional hover highlight toggle.
    private final @Nullable Boolean highlightWhileOver;

    /// Full immutable constructor.
    private DropZone(
            WidgetModifiers modifiers,
            WidgetSpec child,
            @Nullable DragDataKey<T> key,
            @Nullable Predicate<DragPayload> matcher,
            @Nullable BiConsumer<T, DragEvent> dropListener,
            @Nullable Predicate<DragEvent> acceptFilter,
            @Nullable Function<DragEvent, DragEffect> effectResolver,
            @Nullable Function<DragEvent, DropIndicator> indicatorResolver,
            @Nullable FlexDirection orientation,
            @Nullable Float cornerRadius,
            @Nullable Boolean highlightWhileOver
    ) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.key = key;
        this.matcher = matcher;
        this.dropListener = dropListener;
        this.acceptFilter = acceptFilter;
        this.effectResolver = effectResolver;
        this.indicatorResolver = indicatorResolver;
        this.orientation = orientation;
        this.cornerRadius = cornerRadius;
        this.highlightWhileOver = highlightWhileOver;
    }

    /// Creates a drop zone accepting payloads keyed by {@code key}.
    public static <T> DropZone<T> of(WidgetSpec child, DragDataKey<T> key) {
        return new DropZone<>(WidgetModifiers.EMPTY, child, Objects.requireNonNull(key, "key"),
                null, null, null, null, null, null, null, null);
    }

    /// Creates a drop zone accepting drags matched by {@code matcher}.
    public static DropZone<DragPayload> matching(WidgetSpec child, Predicate<DragPayload> matcher) {
        return new DropZone<>(WidgetModifiers.EMPTY, child, null, Objects.requireNonNull(matcher, "matcher"),
                null, null, null, null, null, null, null);
    }

    @Override
    protected DropZone<T> withModifiers(WidgetModifiers next) {
        return new DropZone<>(next, child, key, matcher, dropListener, acceptFilter,
                effectResolver, indicatorResolver, orientation, cornerRadius, highlightWhileOver);
    }

    /// Returns a copy registering a typed drop listener receiving the extracted value.
    public DropZone<T> onDrop(Consumer<T> listener) {
        Objects.requireNonNull(listener, "listener");
        return onDrop((value, event) -> listener.accept(value));
    }

    /// Returns a copy registering a typed drop listener receiving both payload value and drag event.
    public DropZone<T> onDrop(BiConsumer<T, DragEvent> listener) {
        return new DropZone<>(modifiers, child, key, matcher, Objects.requireNonNull(listener, "listener"),
                acceptFilter, effectResolver, indicatorResolver, orientation, cornerRadius, highlightWhileOver);
    }

    /// Returns a copy adding a dynamic accept veto predicate evaluated during hover.
    public DropZone<T> accept(Predicate<DragEvent> filter) {
        return new DropZone<>(modifiers, child, key, matcher, dropListener,
                Objects.requireNonNull(filter, "filter"), effectResolver, indicatorResolver,
                orientation, cornerRadius, highlightWhileOver);
    }

    /// Returns a copy overriding negotiated {@link DragEffect} selection.
    public DropZone<T> effectResolver(Function<DragEvent, DragEffect> resolver) {
        return new DropZone<>(modifiers, child, key, matcher, dropListener, acceptFilter,
                Objects.requireNonNull(resolver, "resolver"), indicatorResolver,
                orientation, cornerRadius, highlightWhileOver);
    }

    /// Returns a copy setting a static insertion indicator shown while hovering.
    public DropZone<T> indicator(DropIndicator indicator) {
        Objects.requireNonNull(indicator, "indicator");
        return indicatorResolver(event -> indicator);
    }

    /// Returns a copy computing a dynamic insertion indicator during hover.
    public DropZone<T> indicatorResolver(Function<DragEvent, DropIndicator> resolver) {
        return new DropZone<>(modifiers, child, key, matcher, dropListener, acceptFilter,
                effectResolver, Objects.requireNonNull(resolver, "resolver"),
                orientation, cornerRadius, highlightWhileOver);
    }

    /// Returns a copy setting the axis used to orient insertion indicator bars.
    public DropZone<T> orientation(FlexDirection orientation) {
        return new DropZone<>(modifiers, child, key, matcher, dropListener, acceptFilter,
                effectResolver, indicatorResolver, Objects.requireNonNull(orientation, "orientation"),
                cornerRadius, highlightWhileOver);
    }

    /// Returns a copy setting the highlight border corner radius.
    public DropZone<T> cornerRadius(float radius) {
        return new DropZone<>(modifiers, child, key, matcher, dropListener, acceptFilter,
                effectResolver, indicatorResolver, orientation, radius, highlightWhileOver);
    }

    /// Returns a copy toggling automatic themed highlight styling while hovering.
    public DropZone<T> highlightWhileOver(boolean enabled) {
        return new DropZone<>(modifiers, child, key, matcher, dropListener, acceptFilter,
                effectResolver, indicatorResolver, orientation, cornerRadius, enabled);
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Widget createWidget() {
        DropZoneWidget<T> zone = key != null
                ? DropZoneWidget.of(child.materialize(), key)
                : (DropZoneWidget<T>) DropZoneWidget.matching(child.materialize(), Objects.requireNonNull(matcher));
        if (dropListener != null) zone.onDrop(dropListener);
        if (acceptFilter != null) zone.accept(acceptFilter);
        if (effectResolver != null) zone.effectResolver(effectResolver);
        if (indicatorResolver != null) zone.indicatorResolver(indicatorResolver);
        if (orientation != null) zone.orientation(orientation);
        if (cornerRadius != null) zone.cornerRadius(cornerRadius);
        if (highlightWhileOver != null) zone.highlightWhileOver(highlightWhileOver);
        return zone;
    }
}
