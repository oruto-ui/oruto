package org.glavo.oruto.print;

import java.time.Instant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional document information dictionary entries embedded in the PDF trailer.
@NotNullByDefault
public record PDFMetadata(@Nullable String title, @Nullable String author, @Nullable String subject,
                          @Nullable String creator, @Nullable String keywords, @Nullable Instant creationDate) {
    /// Default empty metadata identifying Oruto Print as creator.
    public static final PDFMetadata EMPTY = new PDFMetadata(null, null, null, "Oruto Print", null, null);

    /// Returns a copy with the specified title.
    public PDFMetadata withTitle(@Nullable String value) {
        return new PDFMetadata(value, author, subject, creator, keywords, creationDate);
    }

    /// Returns a copy with the specified author.
    public PDFMetadata withAuthor(@Nullable String value) {
        return new PDFMetadata(title, value, subject, creator, keywords, creationDate);
    }

    /// Returns a copy with the specified subject.
    public PDFMetadata withSubject(@Nullable String value) {
        return new PDFMetadata(title, author, value, creator, keywords, creationDate);
    }

    /// Returns a copy with the specified creator application name.
    public PDFMetadata withCreator(@Nullable String value) {
        return new PDFMetadata(title, author, subject, value, keywords, creationDate);
    }

    /// Returns a copy with the specified keywords string.
    public PDFMetadata withKeywords(@Nullable String value) {
        return new PDFMetadata(title, author, subject, creator, value, creationDate);
    }

    /// Returns a copy with the specified creation timestamp.
    public PDFMetadata withCreationDate(@Nullable Instant value) {
        return new PDFMetadata(title, author, subject, creator, keywords, value);
    }
}
