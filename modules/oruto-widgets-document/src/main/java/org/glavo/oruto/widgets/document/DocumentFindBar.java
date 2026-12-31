package org.glavo.oruto.widgets.document;

import java.util.Objects;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.SearchField;
import org.glavo.oruto.widgets.TextField;
import org.jetbrains.annotations.NotNullByDefault;

/// Compact inline Find & Replace bar synchronized with a {@link RichDocumentEditorController}.
@NotNullByDefault
public final class DocumentFindBar extends AbstractWidgetSpec<DocumentFindBar> {
    /// Bound editor controller.
    private final RichDocumentEditorController controller;

    /// Full immutable constructor.
    private DocumentFindBar(WidgetModifiers modifiers, RichDocumentEditorController controller) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    /// Creates a find bar bound to {@code controller}.
    public static DocumentFindBar of(RichDocumentEditorController controller) {
        return new DocumentFindBar(WidgetModifiers.EMPTY, controller);
    }

    @Override protected DocumentFindBar withModifiers(WidgetModifiers next) {
        return new DocumentFindBar(next, controller);
    }

    @Override protected Widget createWidget() {
        var replaceText = Signal.of("");
        var queryField = SearchField.controlled(controller.searchQuery(), q -> {
            controller.searchQuery().set(q);
            var matches = controller.searchMatches().peek();
            if (!matches.isEmpty()) controller.nextMatch();
        }).placeholder("Find...").size(ControlSize.S).testTag("doc.find.query");

        var counter = Text.of(Signal.computed(() -> {
            var matches = controller.searchMatches().get();
            if (matches.isEmpty()) return "0 / 0";
            int idx = Math.max(0, controller.activeSearchMatchIndex().get());
            return (idx + 1) + " / " + matches.size();
        })).fontSize(12f);

        var caseBtn = ActionButton.of("Aa", () -> {
            var cur = controller.searchOptions().peek();
            controller.searchOptions().set(new DocumentSearch.SearchOptions(!cur.caseSensitive(), cur.wholeWord(), cur.regex()));
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        var wordBtn = ActionButton.of("W", () -> {
            var cur = controller.searchOptions().peek();
            controller.searchOptions().set(new DocumentSearch.SearchOptions(cur.caseSensitive(), !cur.wholeWord(), cur.regex()));
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        var regexBtn = ActionButton.of(".*", () -> {
            var cur = controller.searchOptions().peek();
            controller.searchOptions().set(new DocumentSearch.SearchOptions(cur.caseSensitive(), cur.wholeWord(), !cur.regex()));
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        var prevBtn = ActionButton.of("↑", controller::previousMatch).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        var nextBtn = ActionButton.of("↓", controller::nextMatch).size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        var replaceField = TextField.controlled(replaceText, replaceText::set)
                .placeholder("Replace...").size(ControlSize.S);
        var replaceBtn = ActionButton.of("Replace", () -> controller.replaceCurrent(replaceText.peek()))
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
        var replaceAllBtn = ActionButton.of("All", () -> controller.replaceAll(replaceText.peek()))
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
        var closeBtn = ActionButton.of("✕", controller::closeFind).size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        var bar = Wrap.of(
                Flex.inline(queryField, counter, caseBtn, wordBtn, regexBtn, prevBtn, nextBtn)
                        .gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER),
                Flex.inline(replaceField, replaceBtn, replaceAllBtn, closeBtn)
                        .gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER))
                .spacing(10f).runSpacing(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var box = Box.of(bar).padding(10f, 6f).materialize();
        box.style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(box.environment()).palette().surfaceSubtle())));
        return box;
    }
}
