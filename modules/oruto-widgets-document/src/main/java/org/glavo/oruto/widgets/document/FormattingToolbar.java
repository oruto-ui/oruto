package org.glavo.oruto.widgets.document;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.Divider;
import org.jetbrains.annotations.NotNullByDefault;

/// Composable reactive formatting toolbar bound to a {@link RichDocumentEditorController}.
///
/// Reflects active block type, inline marks, alignment, list mode, and undo/redo availability,
/// returning keyboard focus to the editor after every command invocation.
@NotNullByDefault
public final class FormattingToolbar extends AbstractWidgetSpec<FormattingToolbar> {
    /// Block style dropdown entries.
    private enum BlockStyleOption {
        /// Standard body paragraph.
        NORMAL("Normal"),
        /// Heading level 1.
        H1("Heading 1"),
        /// Heading level 2.
        H2("Heading 2"),
        /// Heading level 3.
        H3("Heading 3"),
        /// Heading level 4.
        H4("Heading 4"),
        /// Blockquote container.
        QUOTE("Quote"),
        /// Literal code block.
        CODE("Code");

        /// Display label.
        final String label;

        /// Creates an option.
        BlockStyleOption(String label) { this.label = label; }
    }

    /// Preset font sizes in logical px.
    private static final List<Float> FONT_SIZES = List.of(12f, 14f, 16f, 18f, 22f, 28f, 36f);

    /// Bound editor controller.
    private final RichDocumentEditorController controller;

    /// Full immutable constructor.
    private FormattingToolbar(WidgetModifiers modifiers, RichDocumentEditorController controller) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    /// Creates a formatting toolbar bound to {@code controller}.
    public static FormattingToolbar of(RichDocumentEditorController controller) {
        return new FormattingToolbar(WidgetModifiers.EMPTY, controller);
    }

    @Override protected FormattingToolbar withModifiers(WidgetModifiers next) {
        return new FormattingToolbar(next, controller);
    }

    @Override protected Widget createWidget() {
        var session = controller.session();
        var undo = controller.undoStack();

        var blockStyleSelected = Signal.computed(() -> switch (controller.activeBlock().get()) {
            case DocumentBlock.HeadingBlock h -> switch (h.level()) {
                case 1 -> BlockStyleOption.H1;
                case 2 -> BlockStyleOption.H2;
                case 3 -> BlockStyleOption.H3;
                default -> BlockStyleOption.H4;
            };
            case DocumentBlock.BlockquoteBlock _ -> BlockStyleOption.QUOTE;
            case DocumentBlock.CodeBlock _ -> BlockStyleOption.CODE;
            default -> BlockStyleOption.NORMAL;
        });

        var stylePicker = ComboBox.controlled(
                List.of(BlockStyleOption.values()), opt -> opt.label, blockStyleSelected, opt -> {
                    switch (opt) {
                        case NORMAL -> session.apply(DocumentTransaction::setParagraph);
                        case H1 -> session.apply(tx -> tx.setHeading(1));
                        case H2 -> session.apply(tx -> tx.setHeading(2));
                        case H3 -> session.apply(tx -> tx.setHeading(3));
                        case H4 -> session.apply(tx -> tx.setHeading(4));
                        case QUOTE -> session.apply(DocumentTransaction::toggleBlockquote);
                        case CODE -> session.apply(tx -> tx.toggleCodeBlock(""));
                    }
                    controller.focus();
                });

        var sizeSelected = Signal.computed(() -> {
            Float explicit = controller.activeMarks().get().fontSize();
            return explicit != null ? explicit : 14f;
        });
        var sizePicker = ComboBox.controlled(
                FONT_SIZES, s -> Math.round(s) + "px", sizeSelected, sz -> {
                    session.apply(tx -> tx.applyMark(m -> m.withFontSize(sz), "Font Size"));
                    controller.focus();
                });

        var boldBtn = toggleMarkButton("B", "Bold", () -> controller.activeMarks().get().bold(),
                () -> session.toggleBold());
        var italicBtn = toggleMarkButton("I", "Italic", () -> controller.activeMarks().get().italic(),
                () -> session.toggleItalic());
        var underlineBtn = toggleMarkButton("U", "Underline", () -> controller.activeMarks().get().underline(),
                () -> session.toggleUnderline());
        var strikeBtn = toggleMarkButton("S", "Strikethrough", () -> controller.activeMarks().get().strikethrough(),
                () -> session.toggleStrikethrough());
        var codeBtn = toggleMarkButton("</>", "Code", () -> controller.activeMarks().get().code(),
                () -> session.toggleCode());

        var alignStart = alignButton("L", "Align Start", TextAlign.START);
        var alignCenter = alignButton("C", "Align Center", TextAlign.CENTER);
        var alignEnd = alignButton("R", "Align End", TextAlign.END);
        var alignJustify = alignButton("J", "Justify", TextAlign.JUSTIFY);

        var bulletBtn = actionButton("• List", () -> session.apply(tx -> tx.setListKind(DocumentBlock.ListKind.BULLET)));
        var orderedBtn = actionButton("1. List", () -> session.apply(tx -> tx.setListKind(DocumentBlock.ListKind.ORDERED)));
        var taskBtn = actionButton("☑ Task", () -> session.apply(tx -> tx.setListKind(DocumentBlock.ListKind.TASK)));
        var indentBtn = actionButton("→|", () -> session.apply(DocumentTransaction::indentList));
        var outdentBtn = actionButton("|←", () -> session.apply(DocumentTransaction::outdentList));

        var tableBtn = actionButton("Table", () -> controller.insertTable(3, 3));
        var ruleBtn = actionButton("Rule", () -> session.apply(DocumentTransaction::insertHorizontalRule));
        var pageBreakBtn = actionButton("Break", () -> session.apply(DocumentTransaction::insertPageBreak));
        var clearBtn = actionButton("Clear", controller::clearFormatting);

        var undoBtn = ActionButton.of("Undo", () -> {
            undo.undo();
            controller.focus();
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET)
                .disabled(Signal.computedBoolean(() -> !undo.canUndoSignal().get()));
        var redoBtn = ActionButton.of("Redo", () -> {
            undo.redo();
            controller.focus();
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET)
                .disabled(Signal.computedBoolean(() -> !undo.canRedoSignal().get()));

        var row = Wrap.of(
                undoBtn, redoBtn, Divider.vertical(),
                stylePicker, sizePicker, Divider.vertical(),
                boldBtn, italicBtn, underlineBtn, strikeBtn, codeBtn, Divider.vertical(),
                alignStart, alignCenter, alignEnd, alignJustify, Divider.vertical(),
                bulletBtn, orderedBtn, taskBtn, outdentBtn, indentBtn, Divider.vertical(),
                tableBtn, ruleBtn, pageBreakBtn, clearBtn)
                .spacing(4f).runSpacing(4f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var box = Box.of(row).padding(10f, 6f).materialize();
        box.style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(box.environment()).palette().surface())));
        return box;
    }

    /// Creates a reactive toggle button reflecting an inline mark state.
    private org.glavo.oruto.core.component.WidgetSpec toggleMarkButton(
            String label, String tag,
            java.util.function.BooleanSupplier active, Runnable action) {
        String testTag = "doc.toolbar." + tag.toLowerCase(java.util.Locale.ROOT);
        var state = Signal.computed(active::getAsBoolean);
        return org.glavo.oruto.core.widgets.Switch.of(state, on -> ActionButton.of(label, () -> {
            action.run();
            controller.focus();
        }).size(ControlSize.S)
                .controlStyle(on ? ControlStyle.FILL : ControlStyle.QUIET)
                .variant(on ? ControlVariant.ACCENT : ControlVariant.PRIMARY)
                .testTag(testTag));
    }

    /// Creates a paragraph alignment button.
    private ActionButton alignButton(String label, String name, TextAlign align) {
        return ActionButton.of(label, () -> {
            controller.session().updateParagraphStyle(s -> s.withAlignment(align));
            controller.focus();
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET)
                .testTag("doc.toolbar." + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'));
    }

    /// Creates a standard toolbar command button that returns focus to the editor.
    private ActionButton actionButton(String label, Runnable action) {
        return ActionButton.of(label, () -> {
            action.run();
            controller.focus();
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
    }
}
