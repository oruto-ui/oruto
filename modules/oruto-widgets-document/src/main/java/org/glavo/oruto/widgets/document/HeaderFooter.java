package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.text.TextAlign;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Running page header or footer block template supporting dynamic {@link InlineNode.InlineField} evaluation.
@NotNullByDefault
public record HeaderFooter(@Unmodifiable List<DocumentBlock> blocks, float reservedHeight, boolean showRule) {
    /// Empty header/footer taking no vertical space.
    public static final HeaderFooter EMPTY = new HeaderFooter(List.of(), 0f, false);

    /// Validates non-negative height and copies blocks defensively.
    public HeaderFooter {
        blocks = List.copyOf(Objects.requireNonNull(blocks, "blocks"));
        if (!(reservedHeight >= 0f) || !Float.isFinite(reservedHeight)) {
            throw new IllegalArgumentException("reservedHeight must be finite and non-negative: " + reservedHeight);
        }
    }

    /// Creates a simple text header/footer substituting `{page}` and `{count}` tokens with dynamic fields.
    public static HeaderFooter ofText(@Nullable String text, TextAlign alignment, boolean showRule) {
        if (text == null || text.isEmpty()) return EMPTY;
        var inlines = parseFieldTemplate(text);
        var style = ParagraphStyle.DEFAULT.withAlignment(alignment).withSpacing(0f, 0f);
        var block = new DocumentBlock.ParagraphBlock(DocumentNodeId.next(), inlines, style);
        return new HeaderFooter(List.of(block), 28f, showRule);
    }

    /// Convenience factory for a centered `"Page {page} of {count}"` footer with a top divider rule.
    public static HeaderFooter pageNumberFooter() {
        return ofText("Page {page} of {count}", TextAlign.CENTER, true);
    }

    /// Expands `{page}`, `{count}`, `{title}`, and `{date}` tokens into {@link InlineNode.InlineField}s.
    private static List<InlineNode> parseFieldTemplate(String template) {
        var out = new ArrayList<InlineNode>();
        int pos = 0;
        while (pos < template.length()) {
            int open = template.indexOf('{', pos);
            if (open < 0) {
                out.add(new InlineNode.TextRun(template.substring(pos), TextMarkStyle.DEFAULT));
                break;
            }
            if (open > pos) {
                out.add(new InlineNode.TextRun(template.substring(pos, open), TextMarkStyle.DEFAULT));
            }
            int close = template.indexOf('}', open + 1);
            if (close < 0) {
                out.add(new InlineNode.TextRun(template.substring(open), TextMarkStyle.DEFAULT));
                break;
            }
            String token = template.substring(open + 1, close);
            @Nullable var kind = switch (token) {
                case "page" -> InlineNode.FieldKind.PAGE_NUMBER;
                case "count" -> InlineNode.FieldKind.PAGE_COUNT;
                case "title" -> InlineNode.FieldKind.DOCUMENT_TITLE;
                case "date" -> InlineNode.FieldKind.CURRENT_DATE;
                default -> null;
            };
            if (kind != null) {
                out.add(new InlineNode.InlineField(kind, TextMarkStyle.DEFAULT));
            } else {
                out.add(new InlineNode.TextRun(template.substring(open, close + 1), TextMarkStyle.DEFAULT));
            }
            pos = close + 1;
        }
        return InlineNode.normalize(out);
    }
}
