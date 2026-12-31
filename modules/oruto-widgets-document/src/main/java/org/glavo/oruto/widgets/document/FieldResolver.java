package org.glavo.oruto.widgets.document;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Runtime context used to resolve {@link InlineNode.InlineField} placeholders during layout and pagination.
@NotNullByDefault
public record FieldResolver(int pageNumber, int pageCount, @Nullable String documentTitle, LocalDate date) {
    /// Placeholder resolver used in continuous pageless mode where page numbers are not yet assigned.
    public static final FieldResolver PAGELESS = new FieldResolver(0, 0, null, LocalDate.now());

    /// Validates non-null date.
    public FieldResolver {
        Objects.requireNonNull(date, "date");
    }

    /// Resolves {@code kind} to its display string for the current page context.
    public String resolve(InlineNode.FieldKind kind) {
        return switch (kind) {
            case PAGE_NUMBER -> pageNumber > 0 ? Integer.toString(pageNumber) : "#";
            case PAGE_COUNT -> pageCount > 0 ? Integer.toString(pageCount) : "#";
            case DOCUMENT_TITLE -> documentTitle != null && !documentTitle.isEmpty() ? documentTitle : "Untitled";
            case CURRENT_DATE -> DateTimeFormatter.ISO_LOCAL_DATE.format(date);
        };
    }
}
