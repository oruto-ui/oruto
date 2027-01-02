package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.function.*;

/// Filtered rows shared by the command launcher and completion popup.
@NotNullByDefault
final class PickerResults<T> {
    /// Display metadata for a ranked item.
    @NotNullByDefault
    record Row<T>(T value, String label, @Nullable String description, @Nullable String group,
                  @Nullable StandardIcon icon, @Nullable String shortcut, boolean disabled,
                  boolean checked, FuzzyMatcher.Match match) {}

    /// Builds a stable, descending ranking while preserving source order on ties.
    static <T> @Unmodifiable List<Row<T>> rank(List<T> items, Function<T, @Nullable Row<T>> map, boolean sort) {
        var result = new ArrayList<Row<T>>();
        for (T item : items) {
            @Nullable var row = map.apply(item);
            if (row != null) result.add(row);
        }
        if (sort) result.sort(Comparator.comparingInt((Row<T> row) -> row.match().score()).reversed());
        return List.copyOf(result);
    }

    /// Current immutable ranking.
    private final @Unmodifiable List<Row<T>> rows;
    /// Invoked only for enabled items.
    private final Consumer<T> choose;
    /// Highlight index, excluding headings.
    private final IntSignal active;
    /// Row offsets including preceding headers.
    private final float[] offsets;
    /// Cached row height from the active {@link PickerPopupSkin}.
    private final float rowHeight;
    /// Current scrolling surface.
    private final ScrollViewWidget scroll;
    /// Bounded list view.
    final Widget view;

    /// Creates one list per filter result, leaving the editor mounted.
    PickerResults(@Unmodifiable List<Row<T>> rows, Consumer<T> choose, Environment env, String empty,
                  float limit, @Nullable Function<T, Widget> custom) {
        this.rows = rows;
        this.choose = choose;
        var initialTheme = Theme.from(env);
        var initialSkin = PickerPopupSkin.resolve(initialTheme);
        this.rowHeight = initialSkin.rowHeight(initialTheme);
        float headerHeight = initialSkin.groupHeaderHeight(initialTheme);
        offsets = new float[rows.size()];
        int initial = 0;
        while (initial < rows.size() && rows.get(initial).disabled()) initial++;
        active = Signal.ofInt(initial == rows.size() ? -1 : initial);
        var children = new ArrayList<Widget>();
        @Nullable String group = null;
        float y = 0;
        for (int i = 0; i < rows.size(); i++) {
            var item = rows.get(i);
            if (item.group() != null && !item.group().equals(group)) {
                var heading = FormFieldWidget.caption(env, item::group);
                heading.style(s -> s
                        .bind(StyleKey.FONT_SIZE, () -> {
                            var t = Theme.from(heading.environment());
                            return PickerPopupSkin.resolve(t).groupHeaderFontSize(t);
                        })
                        .bind(StyleKey.FONT_WEIGHT, () -> {
                            var t = Theme.from(heading.environment());
                            return PickerPopupSkin.resolve(t).groupHeaderFontWeight(t);
                        })
                        .bind(StyleKey.FOREGROUND, () -> {
                            var t = Theme.from(heading.environment());
                            return PickerPopupSkin.resolve(t).groupHeaderColor(t);
                        }));
                children.add(BoxWidget.create().height(headerHeight)
                        .style(s -> s.paddingInline(initialSkin.rowHorizontalPadding(initialTheme))).child(heading));
                y += headerHeight;
            }
            group = item.group();
            offsets[i] = y;
            var body = custom == null ? label(env, item) : custom.apply(item.value());
            children.add(new Entry<>(this, i, body, rowHeight));
            y += rowHeight;
        }
        if (children.isEmpty()) {
            children.add(BoxWidget.create().height(rowHeight)
                    .style(s -> s.paddingInline(initialSkin.rowHorizontalPadding(initialTheme)))
                    .child(FormFieldWidget.caption(env, () -> empty)));
            y = rowHeight;
        }
        var column = FlexWidget.create(FlexDirection.COLUMN).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(children.toArray(Widget[]::new));
        scroll = ScrollViewWidget.of(column).fitWidth(true);
        view = BoxWidget.create().height(Math.min(limit, y)).child(scroll);
    }

    /// Moves among enabled rows while keeping keyboard focus in the input.
    void move(int delta) {
        if (active.peek() < 0) return;
        int index = active.peek();
        for (int step = 0; step < Math.abs(delta); step++) {
            do index = Math.floorMod(index + Integer.signum(delta), rows.size());
            while (rows.get(index).disabled());
        }
        active.set(index);
        float top = offsets[index];
        double bottom = top + rowHeight - scroll.viewportHeight();
        scroll.scrollTo(0, Math.max(0, Math.min(top, Math.max(scroll.scrollY(), bottom))));
    }

    /// Commits the current enabled row.
    void accept() {
        if (active.peek() >= 0) choose.accept(rows.get(active.peek()).value());
    }

    /// Applies navigation and execution keys.
    boolean key(PhysicalKey key) {
        switch (key) {
            case DOWN -> move(1);
            case UP -> move(-1);
            case PAGE_DOWN -> move(5);
            case PAGE_UP -> move(-5);
            case ENTER -> accept();
            default -> { return false; }
        }
        return true;
    }

    /// Splits a label only at Unicode scalar boundaries.
    private static @Unmodifiable List<TextSpan> highlights(Row<?> row, Theme theme) {
        var spans = new ArrayList<TextSpan>();
        String label = row.label();
        int start = 0;
        for (int index : row.match().indices()) {
            if (index > start) spans.add(TextSpan.of(label.substring(start, index)));
            start = index + Character.charCount(label.codePointAt(index));
            spans.add(TextSpan.builder(label.substring(index, start)).fontWeight(600)
                    .foreground(PickerPopupSkin.resolve(theme).accentColor(theme)).build());
        }
        if (start < label.length()) spans.add(TextSpan.of(label.substring(start)));
        return List.copyOf(spans);
    }

    /// Creates the default label, annotations and trailing affordances.
    private static Widget label(Environment env, Row<?> row) {
        var parts = new ArrayList<Widget>();
        if (row.icon() != null) parts.add(IconWidget.of(row.icon()).size(16));
        Widget text = row.match().indices().length == 0 || row.disabled()
                || !env.containsLocal(TextWidget.FONTS) && env.get(Environment.FONT_MANAGER) == null
                ? FormFieldWidget.caption(env, row::label)
                : RichTextWidget.bind(() -> highlights(row, Theme.from(env))).maxLines(1);
        if (text instanceof TextWidget label) label.maxLines(1);
        parts.add(FlexLayoutData.grow(1).applyTo(text));
        if (row.description() != null) {
            var detail = FormFieldWidget.caption(env, row::description);
            if (detail instanceof TextWidget label) label.maxLines(1);
            detail.style(s -> s.fontSize(11).bind(StyleKey.FOREGROUND,
                    () -> Theme.from(detail.environment()).palette().textSecondary()));
            parts.add(FlexLayoutData.grow(1).applyTo(detail));
        }
        if (row.shortcut() != null && !row.shortcut().isBlank()) {
            var hint = FormFieldWidget.caption(env, row::shortcut);
            hint.style(s -> s.fontSize(11));
            parts.add(BoxWidget.create().style(s -> s.rounded(4).borderWidth(1).paddingInline(5).paddingBlock(2)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(hint.environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(hint.environment()).palette().borderSubtle())).child(hint));
        }
        if (row.checked()) {
            var check = IconWidget.of(StandardIcon.CHECK).size(14);
            check.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
                var t = Theme.from(check.environment());
                return PickerPopupSkin.resolve(t).accentColor(t);
            }));
            parts.add(check);
        }
        return FlexWidget.create(FlexDirection.INLINE).gap(6).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(parts.toArray(Widget[]::new));
    }

    /// Rows intercept pointer activation before custom content can steal input focus.
    @NotNullByDefault
    private static final class Entry<T> extends Component {
        /// Row content.
        private final Widget child;

        /// Creates a non-tab-stop result.
        Entry(PickerResults<T> list, int index, Widget content, float rowHeight) {
            var item = list.rows.get(index);
            semanticName(item.label());
            child = BoxWidget.create().height(rowHeight).clipContent(true).child(content)
                    .style(s -> s
                            .bind(StyleKey.PADDING_INLINE, () -> {
                                var t = Theme.from(environment());
                                return PickerPopupSkin.resolve(t).rowHorizontalPadding(t);
                            })
                            .bind(StyleKey.CORNER_RADII, () -> {
                                var t = Theme.from(environment());
                                return PickerPopupSkin.resolve(t).rowCornerRadii(t);
                            })
                            .bind(StyleKey.FOREGROUND, () -> {
                                var t = Theme.from(environment());
                                boolean isActive = list.active.get() == index;
                                return PickerPopupSkin.resolve(t).rowForeground(t, isActive, item.checked(), item.disabled());
                            })
                            .bind(StyleKey.BACKGROUND, () -> {
                                var t = Theme.from(environment());
                                var skin = PickerPopupSkin.resolve(t);
                                boolean isActive = list.active.get() == index;
                                if (isActive) return Brush.solid(skin.activeRowBackground(t));
                                if (item.checked()) return Brush.solid(skin.selectedRowBackground(t));
                                return Brush.solid(org.glavo.oruto.base.color.Color.TRANSPARENT);
                            }));
            Consumer<RoutedEventContext<PointerEvent>> activate = cx -> {
                var event = cx.event();
                if (event.action() == PointerAction.MOVE && !item.disabled()) list.active.set(index);
                if (event.action() == PointerAction.DOWN && event.button() <= 1) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    if (!item.disabled()) list.choose.accept(item.value());
                }
            };
            onPointer(EventPhase.CAPTURING, activate);
            onPointer(EventPhase.AT_TARGET, activate);
        }

        /// Exposes the result label.
        @Override public org.glavo.oruto.core.semantics.SemanticRole semanticRole() {
            return org.glavo.oruto.core.semantics.SemanticRole.LIST_ITEM;
        }
        /// Mounts the row content.
        @Override protected Widget build(BuildContext cx) { return child; }
    }
}
