package org.glavo.oruto.core.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.scroll.FixedGridLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable, re-materializable declarative description of one {@link Sliver} section.
@FunctionalInterface
@NotNullByDefault
public interface SliverSpec {
    /// Materializes a fresh {@link Sliver} descriptor for one {@link SliverViewportWidget} mount.
    Sliver materialize();

    /// Returns a copy assigning a stable section identity before attachment.
    default SliverSpec key(Object value) {
        Objects.requireNonNull(value, "value");
        return () -> materialize().key(value);
    }

    /// Creates a persistent single-widget section.
    static SliverSpec box(WidgetSpec child) {
        Objects.requireNonNull(child, "child");
        return () -> SliverBox.of(child.materialize());
    }

    /// Creates a keyed persistent single-widget section.
    static SliverSpec box(Object key, WidgetSpec child) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(child, "child");
        return () -> SliverBox.of(key, child.materialize());
    }

    /// Creates a keyed variable-extent list backed by an immutable snapshot signal.
    static <T> SliverSpec list(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            float estimatedItemExtent
    ) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(keyExtractor, "keyExtractor");
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        return () -> SliverList.of(items, keyExtractor,
                (item, index) -> itemBuilder.apply(item, index).materialize(),
                estimatedItemExtent);
    }

    /// Creates a keyed variable-extent list with a section key.
    static <T> SliverSpec list(
            Object key,
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            float estimatedItemExtent
    ) {
        return list(items, keyExtractor, itemBuilder, estimatedItemExtent).key(key);
    }

    /// Creates a keyed variable-extent list backed by an incremental {@link ListDeltaSource}.
    static <T> SliverSpec list(
            ListDeltaSource<T> source,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            float estimatedItemExtent
    ) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(keyExtractor, "keyExtractor");
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        return () -> SliverList.of(source, keyExtractor,
                (item, index) -> itemBuilder.apply(item, index).materialize(),
                estimatedItemExtent);
    }

    /// Creates a keyed variable-extent list backed by an incremental {@link ListDeltaSource} with a section key.
    static <T> SliverSpec list(
            Object key,
            ListDeltaSource<T> source,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            float estimatedItemExtent
    ) {
        return list(source, keyExtractor, itemBuilder, estimatedItemExtent).key(key);
    }

    /// Creates a keyed variable-extent list backed by an incremental {@link ListDeltaSource} with snap alignment.
    static <T> SliverSpec list(
            Object key,
            ListDeltaSource<T> source,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            float estimatedItemExtent,
            ScrollSnapAlign snapAlign
    ) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(keyExtractor, "keyExtractor");
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        Objects.requireNonNull(snapAlign, "snapAlign");
        return () -> SliverList.of(source, keyExtractor,
                (item, index) -> itemBuilder.apply(item, index).materialize(),
                estimatedItemExtent).key(key).snapAlign(snapAlign);
    }

    /// Creates a keyed fixed-pitch grid section using an explicit {@link FixedGridLayout}.
    static <T> SliverSpec grid(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            FixedGridLayout layout
    ) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(keyExtractor, "keyExtractor");
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        Objects.requireNonNull(layout, "layout");
        return () -> SliverGrid.of(items, keyExtractor,
                (item, index) -> itemBuilder.apply(item, index).materialize(),
                layout);
    }

    /// Creates a keyed fixed-pitch grid with a fixed track count.
    static <T> SliverSpec gridCount(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            int crossAxisCount,
            float mainAxisExtent
    ) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(keyExtractor, "keyExtractor");
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        return () -> SliverGrid.count(items, keyExtractor,
                (item, index) -> itemBuilder.apply(item, index).materialize(),
                crossAxisCount, mainAxisExtent);
    }

    /// Creates a keyed fixed-pitch grid adapting track count to {@code maxCrossAxisExtent}.
    static <T> SliverSpec gridExtent(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder,
            float maxCrossAxisExtent,
            float mainAxisExtent
    ) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(keyExtractor, "keyExtractor");
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        return () -> SliverGrid.extent(items, keyExtractor,
                (item, index) -> itemBuilder.apply(item, index).materialize(),
                maxCrossAxisExtent, mainAxisExtent);
    }

    /// Creates a fixed-extent sticky header section.
    static SliverSpec pinnedHeader(WidgetSpec child, float extent) {
        Objects.requireNonNull(child, "child");
        return () -> SliverHeader.pinned(child.materialize(), extent);
    }

    /// Creates a collapsible floating header section.
    static SliverSpec floatingHeader(
            WidgetSpec child,
            float minExtent,
            float maxExtent,
            boolean pinned,
            boolean snap
    ) {
        Objects.requireNonNull(child, "child");
        return () -> SliverHeader.floating(child.materialize(), minExtent, maxExtent, pinned, snap);
    }

    /// Creates a configurable header receiving its live collapse fraction signal during materialization.
    static SliverSpec header(
            @Nullable Object key,
            float minExtent,
            float maxExtent,
            boolean pinned,
            boolean floating,
            boolean snap,
            Function<ReadableFloatSignal, ? extends WidgetSpec> builder
    ) {
        Objects.requireNonNull(builder, "builder");
        return () -> {
            var header = SliverHeader.create()
                    .minExtent(minExtent)
                    .maxExtent(maxExtent)
                    .pinned(pinned)
                    .floating(floating)
                    .snap(snap);
            if (key != null) header.key(key);
            header.child(builder.apply(header.shrinkProgressSignal()).materialize());
            return header;
        };
    }

    /// Groups a header and one or more body sections under a shared sticky range.
    static SliverSpec section(SliverSpec header, SliverSpec... body) {
        Objects.requireNonNull(header, "header");
        var copiedBody = List.of(body);
        return () -> {
            var builtHeader = header.materialize();
            if (!(builtHeader instanceof SliverHeader sliverHeader)) {
                throw new IllegalArgumentException("Section header must materialize a SliverHeader");
            }
            var parts = copiedBody.stream().map(SliverSpec::materialize).toArray(Sliver[]::new);
            return SliverSection.of(sliverHeader, parts);
        };
    }

    /// Groups a header and one or more body sections under a stable section key.
    static SliverSpec section(Object key, SliverSpec header, SliverSpec... body) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(header, "header");
        var copiedBody = List.of(body);
        return () -> {
            var builtHeader = header.materialize();
            if (!(builtHeader instanceof SliverHeader sliverHeader)) {
                throw new IllegalArgumentException("Section header must materialize a SliverHeader");
            }
            var parts = copiedBody.stream().map(SliverSpec::materialize).toList();
            return SliverSection.of(key, sliverHeader, parts);
        };
    }
}
