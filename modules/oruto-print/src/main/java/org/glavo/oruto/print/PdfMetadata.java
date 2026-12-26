package org.glavo.oruto.print;

import java.time.Instant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional document information dictionary entries embedded in the PDF trailer.
@SuppressWarnings("exports")
@NotNullByDefault
public record PdfMetadata(@Nullable String title, @Nullable String author, @Nullable String subject,
                          @Nullable String creator, @Nullable String keywords, @Nullable Instant creationDate) {
    /// Default empty metadata identifying Oruto Print as creator.
    public static final PdfMetadata EMPTY = new PdfMetadata(null, null, null, "Oruto Print", null, null);

    /// Returns a copy with the specified title.
    public PdfMetadata withTitle(@Nullable String value) {
        return new PdfMetadata(value, author, subject, creator, keywords, creationDate);
    }

    /// Returns a copy with the specified author.
    public PdfMetadata withAuthor(@Nullable String value) {
        return new PdfMetadata(title, value, subject, creator, keywords, creationDate);
    }

    /// Returns a copy with the specified subject.
    public PdfMetadata withSubject(@Nullable String value) {
        return new PdfMetadata(title, author, value, creator, keywords, creationDate);
    }

    /// Returns a copy with the specified creator application name.
    public PdfMetadata withCreator(@Nullable String value) {
        return new PdfMetadata(title, author, subject, value, keywords, creationDate);
    }

    /// Returns a copy with the specified keywords string.
    public PdfMetadata withKeywords(@Nullable String value) {
        return new PdfMetadata(title, author, subject, creator, value, creationDate);
    }

    /// Returns a copy with the specified creation timestamp.
    public PdfMetadata withCreationDate(@Nullable Instant value) {
        return new PdfMetadata(title, author, subject, creator, keywords, value);
    }
}
