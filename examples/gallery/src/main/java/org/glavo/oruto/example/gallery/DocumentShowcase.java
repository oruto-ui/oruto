package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.print.PageMargins;
import org.glavo.oruto.print.PageSize;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentFindBar;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.DocumentPDFExporter;
import org.glavo.oruto.widgets.document.DocumentRuler;
import org.glavo.oruto.widgets.document.FormattingToolbar;
import org.glavo.oruto.widgets.document.HeaderFooter;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.PageSetup;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.RichDocumentEditor;
import org.glavo.oruto.widgets.document.RichDocumentEditorController;
import org.glavo.oruto.widgets.document.RichDocumentViewMode;
import org.glavo.oruto.widgets.document.RulerUnit;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;

/// Self-contained Gallery showcase for Oruto's rich document editor, ruler, pagination, and vector PDF exporter.
@NotNullByDefault
final class DocumentShowcase {
    /// Utility container only.
    private DocumentShowcase() {}

    /// Builds the interactive Writer workspace with formatting toolbar, ruler, editor, zoom, and PDF export.
    static WidgetSpec build(GalleryState state) {
        var controller = new RichDocumentEditorController(createSampleDocument());
        controller.pageSetup().set(PageSetup.DEFAULT
                .withPageSize(PageSize.A4)
                .withMargins(PageMargins.all(54f))
                .withHeaderFooter(
                        HeaderFooter.ofText("Oruto Rich Writer · {title}", TextAlign.START, true),
                        HeaderFooter.pageNumberFooter(),
                        false));
        controller.viewMode().set(RichDocumentViewMode.PAGINATED);

        var exportStatus = Signal.of("");

        var modeSwitch = SegmentedControl.controlled(
                List.of(
                        SegmentOption.of(RichDocumentViewMode.PAGELESS, "Pageless"),
                        SegmentOption.of(RichDocumentViewMode.PAGINATED, "Print Layout")),
                controller.viewMode(), controller.viewMode()::set)
                .size(ControlSize.S);

        var zoomSwitch = SegmentedControl.controlled(
                List.of(
                        SegmentOption.of(0.75f, "75%"),
                        SegmentOption.of(1.0f, "100%"),
                        SegmentOption.of(1.25f, "125%")),
                Signal.computed(() -> {
                    float z = controller.zoom().get();
                    if (z < 0.88f) return 0.75f;
                    if (z > 1.12f) return 1.25f;
                    return 1.0f;
                }),
                controller::setZoom)
                .size(ControlSize.S);

        var exportBtn = ActionButton.of("Export PDF", () -> {
            var doc = controller.document().peek();
            var setup = controller.pageSetup().peek();
            var theme = state.theme.peek();
            var env = theme.environment();
            var pdf = DocumentPDFExporter.export(doc, setup, theme, env);
            int bytes = pdf.toByteArray(PDFResources.EMPTY).length;
            exportStatus.set("PDF exported (" + controller.totalPageCount().peek() + " pages, " + bytes + " B)");
        }).size(ControlSize.S).variant(ControlVariant.ACCENT);

        var statusBadge = org.glavo.oruto.core.widgets.Switch.of(exportStatus, msg -> msg.isEmpty()
                ? Badge.of(Signal.computed(() ->
                        "Page " + (controller.currentPageIndex().get() + 1) + " / " + controller.totalPageCount().get()),
                        Tone.NEUTRAL)
                : Badge.of(msg, Tone.POSITIVE));

        var viewControls = Wrap.of(
                modeSwitch, zoomSwitch,
                ActionButton.of("Find", controller::openFind).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                exportBtn, statusBadge)
                .spacing(10f).runSpacing(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var headerBar = Box.of(viewControls).padding(10f, 6f)
                .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().surface())));

        var findSlot = org.glavo.oruto.core.widgets.Switch.of(
                Signal.computed(() -> controller.findOpen().get()),
                open -> open ? DocumentFindBar.of(controller) : Box.create().size(0f, 0f));

        return Flex.block(
                headerBar,
                FormattingToolbar.of(controller),
                findSlot,
                DocumentRuler.of(controller).unit(RulerUnit.CENTIMETERS),
                Divider.horizontal(),
                Flex.grow(1f, RichDocumentEditor.of(controller)))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Constructs a rich bilingual sample document exercising headings, marks, ruby, lists, table, quote, and breaks.
    private static RichDocument createSampleDocument() {
        var accent = TextMarkStyle.DEFAULT.withForeground(Color.srgb8(0x1E, 0x62, 0xD0, 255));
        var richPara = new DocumentBlock.ParagraphBlock(DocumentNodeId.next(), List.of(
                new InlineNode.TextRun("Oruto Rich Writer combines ", TextMarkStyle.DEFAULT),
                new InlineNode.TextRun("immutable AST transactions", TextMarkStyle.DEFAULT.withBold(true)),
                new InlineNode.TextRun(", ", TextMarkStyle.DEFAULT),
                new InlineNode.TextRun("semantic pagination", TextMarkStyle.DEFAULT.withItalic(true)),
                new InlineNode.TextRun(", ", TextMarkStyle.DEFAULT),
                new InlineNode.TextRun("vector PDF export", accent.withUnderline(true)),
                new InlineNode.TextRun(", and bilingual typography such as ", TextMarkStyle.DEFAULT),
                new InlineNode.TextRun("漢字", TextMarkStyle.DEFAULT.withRubyText("かんじ")),
                new InlineNode.TextRun(" — 中文排版与 ", TextMarkStyle.DEFAULT),
                new InlineNode.TextRun("Oruto", TextMarkStyle.DEFAULT.withLinkHref("https://oruto.dev")),
                new InlineNode.TextRun(".", TextMarkStyle.DEFAULT)),
                ParagraphStyle.DEFAULT);

        var table = new DocumentBlock.TableBlock(
                DocumentNodeId.next(),
                List.of(
                        row(true, "Capability", "Module", "Status", "Notes"),
                        row(false, "Immutable AST", "widgets-document", "Ready", "NodeId preserved"),
                        row(false, "Interactive IME", "widgets-document", "Ready", "Transient preedit"),
                        row(false, "Vector PDF 1.7", "print", "Ready", "Shared page painter")),
                List.of(1.3f, 1.3f, 0.8f, 1.4f), true, 1f, null);

        var quote = new DocumentBlock.BlockquoteBlock(
                DocumentNodeId.next(),
                List.of(DocumentBlock.ParagraphBlock.ofText(
                        "Typography is the craft of endowing human language with a durable visual form.")),
                ParagraphStyle.DEFAULT);

        return new RichDocument(0L, "Oruto Writer Demo", List.of(
                DocumentBlock.HeadingBlock.ofText(1, "Oruto Writer Showcase"),
                richPara,
                DocumentBlock.HeadingBlock.ofText(2, "Checklist & Lists"),
                DocumentBlock.ListItemBlock.ofText(DocumentBlock.ListKind.BULLET, 0, false,
                        "Incremental per-block shaping backed by a Fenwick extent index"),
                DocumentBlock.ListItemBlock.ofText(DocumentBlock.ListKind.TASK, 0, true,
                        "HTML and GFM Markdown bidirectional clipboard codecs"),
                DocumentBlock.ListItemBlock.ofText(DocumentBlock.ListKind.TASK, 0, false,
                        "Switch between Pageless stream and Print Layout sheets"),
                DocumentBlock.HeadingBlock.ofText(2, "Feature Matrix"),
                table,
                quote,
                DocumentBlock.PageBreakBlock.create(),
                DocumentBlock.HeadingBlock.ofText(1, "Page Two — Print Layout"),
                DocumentBlock.ParagraphBlock.ofText(
                        "This paragraph begins cleanly after an explicit PageBreakBlock. Use the ruler above to drag "
                                + "first-line, left, and right indents or click the track to insert custom tab stops. "
                                + "Press Up/Down across page boundaries to experience continuous multi-page editing.")));
    }

    /// Helper creating one table row from plain cell labels.
    private static DocumentBlock.TableRowNode row(boolean header, String... cells) {
        var list = new java.util.ArrayList<DocumentBlock.TableCellNode>(cells.length);
        for (String text : cells) {
            list.add(new DocumentBlock.TableCellNode(
                    DocumentNodeId.next(), 1, 1,
                    List.of(DocumentBlock.ParagraphBlock.ofText(text)),
                    null, DocumentBlock.CellVerticalAlign.TOP));
        }
        return new DocumentBlock.TableRowNode(DocumentNodeId.next(), header, list);
    }
}
