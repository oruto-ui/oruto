package org.glavo.oruto.widgets.document;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.print.PageMargins;
import org.glavo.oruto.print.PageSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable physical page setup shared by {@link DocumentPaginator}, {@link DocumentRuler},
/// {@link RichDocumentEditorWidget}, and {@link DocumentPDFExporter}.
@NotNullByDefault
public record PageSetup(
        PageSize pageSize,
        PageMargins margins,
        int columnCount,
        float columnGap,
        boolean columnRule,
        @Nullable HeaderFooter header,
        @Nullable HeaderFooter footer,
        boolean differentFirstPage,
        Color paperColor
) {
    /// Conversion factor from PDF points (72 DPI) to Oruto logical pixels (96 DPI).
    public static final float PT_TO_PX = 4f / 3f;

    /// Standard A4 single-column page with 72pt (1 inch) margins and white paper background.
    public static final PageSetup DEFAULT = new PageSetup(
            PageSize.A4,
            PageMargins.all(72f),
            1,
            24f,
            false,
            null,
            null,
            false,
            Color.WHITE);

    /// Validates positive dimensions, column count in {@code 1..4}, and non-negative gap.
    public PageSetup {
        Objects.requireNonNull(pageSize, "pageSize");
        Objects.requireNonNull(margins, "margins");
        Objects.requireNonNull(paperColor, "paperColor");
        if (columnCount < 1 || columnCount > 4) {
            throw new IllegalArgumentException("columnCount must be in 1..4: " + columnCount);
        }
        if (!(columnGap >= 0f) || !Float.isFinite(columnGap)) {
            throw new IllegalArgumentException("columnGap must be finite and non-negative: " + columnGap);
        }
    }

    /// Physical page width in 96 DPI logical pixels.
    public float pageWidthPx() { return pageSize.widthPt() * PT_TO_PX; }

    /// Physical page height in 96 DPI logical pixels.
    public float pageHeightPx() { return pageSize.heightPt() * PT_TO_PX; }

    /// Left margin in logical pixels.
    public float marginLeftPx() { return margins.leftPt() * PT_TO_PX; }

    /// Right margin in logical pixels.
    public float marginRightPx() { return margins.rightPt() * PT_TO_PX; }

    /// Top margin in logical pixels.
    public float marginTopPx() { return margins.topPt() * PT_TO_PX; }

    /// Bottom margin in logical pixels.
    public float marginBottomPx() { return margins.bottomPt() * PT_TO_PX; }

    /// Printable body rectangle inside page margins (excluding reserved header/footer bands).
    public Rect contentRectPx() {
        float x = marginLeftPx();
        float y = marginTopPx();
        float w = Math.max(40f, pageWidthPx() - marginLeftPx() - marginRightPx());
        float h = Math.max(40f, pageHeightPx() - marginTopPx() - marginBottomPx());
        return new Rect(x, y, w, h);
    }

    /// Printable rectangle for a specific zero-based page index, accounting for {@link #differentFirstPage()}.
    public Rect bodyRectPx(int pageIndex) {
        var outer = contentRectPx();
        boolean suppressHF = differentFirstPage && pageIndex == 0;
        float topReserve = (!suppressHF && header != null) ? header.reservedHeight() : 0f;
        float botReserve = (!suppressHF && footer != null) ? footer.reservedHeight() : 0f;
        float h = Math.max(40f, outer.height() - topReserve - botReserve);
        return new Rect(outer.x(), outer.y() + topReserve, outer.width(), h);
    }

    /// Column rectangle for {@code colIndex} inside {@code bodyRect}.
    public Rect columnRectPx(Rect bodyRect, int colIndex) {
        float totalGaps = (columnCount - 1) * columnGap;
        float colW = Math.max(24f, (bodyRect.width() - totalGaps) / columnCount);
        float x = bodyRect.x() + colIndex * (colW + columnGap);
        return new Rect(x, bodyRect.y(), colW, bodyRect.height());
    }

    /// Returns a copy with updated {@code nextPageSize}.
    public PageSetup withPageSize(PageSize nextPageSize) {
        return new PageSetup(nextPageSize, margins, columnCount, columnGap, columnRule, header, footer, differentFirstPage, paperColor);
    }

    /// Returns a copy with updated {@code nextMargins}.
    public PageSetup withMargins(PageMargins nextMargins) {
        return new PageSetup(pageSize, nextMargins, columnCount, columnGap, columnRule, header, footer, differentFirstPage, paperColor);
    }

    /// Returns a copy with updated column configuration.
    public PageSetup withColumns(int count, float gap, boolean rule) {
        return new PageSetup(pageSize, margins, count, gap, rule, header, footer, differentFirstPage, paperColor);
    }

    /// Returns a copy with updated header and footer templates.
    public PageSetup withHeaderFooter(@Nullable HeaderFooter nextHeader, @Nullable HeaderFooter nextFooter, boolean suppressFirstPage) {
        return new PageSetup(pageSize, margins, columnCount, columnGap, columnRule, nextHeader, nextFooter, suppressFirstPage, paperColor);
    }
}
