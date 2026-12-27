package org.glavo.oruto.spi.tests;

import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Validation and immutability tests for path-independent file transfer contracts.
@NotNullByDefault
final class FileTransferSpiTest {
    /// Payloads clone input and output arrays, expose a read-only segment, and reject invalid metadata.
    @Test void payloadValidationAndImmutability() {
        byte[] source = {1, 2, 3, 4};
        var payload = new FileTransferPayload("notes.json", "application/json", source);
        source[0] = 99;
        assertEquals("notes.json", payload.fileName());
        assertEquals("application/json", payload.mimeType());
        assertEquals(4, payload.byteLength());
        assertArrayEquals(new byte[]{1, 2, 3, 4}, payload.copyBytes());

        byte[] copy = payload.copyBytes();
        copy[1] = 88;
        assertArrayEquals(new byte[]{1, 2, 3, 4}, payload.copyBytes());

        var segment = payload.asReadOnlySegment();
        assertTrue(segment.isReadOnly());
        assertEquals(4L, segment.byteSize());
        assertArrayEquals(new byte[]{1, 2, 3, 4}, segment.toArray(ValueLayout.JAVA_BYTE));

        var equal = new FileTransferPayload("notes.json", "application/json", new byte[]{1, 2, 3, 4});
        assertEquals(equal, payload);
        assertEquals(equal.hashCode(), payload.hashCode());
        assertTrue(payload.toString().contains("notes.json"));

        assertThrows(IllegalArgumentException.class, () -> new FileTransferPayload(" ", "text/plain", source));
        assertThrows(IllegalArgumentException.class, () -> new FileTransferPayload("a\0b", "text/plain", source));
        assertThrows(IllegalArgumentException.class, () -> new FileTransferPayload("a.txt", " ", source));
        assertThrows(IllegalArgumentException.class, () -> new FileTransferPayload("a.txt", "text\0plain", source));
    }

    /// Open requests normalize immutable collections and reject unsafe titles, limits, and MIME strings.
    @Test void openRequestValidation() {
        var filter = new FileFilter("Images", List.of("png", "jpg"));
        var request = FileOpenRequest.of("Open", filter)
                .withMimeTypes("image/png", "image/jpeg")
                .withMaxBytes(1024);
        assertEquals(FileOpenRequest.DEFAULT_MAX_BYTES, FileOpenRequest.of("Open").maxBytes());
        assertEquals(1024, request.maxBytes());
        assertEquals(List.of(filter), request.filters());
        assertEquals(List.of("image/png", "image/jpeg"), request.mimeTypes());
        assertThrows(UnsupportedOperationException.class, () -> request.filters().clear());
        assertThrows(UnsupportedOperationException.class, () -> request.mimeTypes().clear());

        var mutableFilters = new ArrayList<>(List.of(filter));
        var mutableMimes = new ArrayList<>(List.of("image/png"));
        var snapshot = new FileOpenRequest("Open", mutableFilters, mutableMimes, 16);
        mutableFilters.clear();
        mutableMimes.clear();
        assertEquals(1, snapshot.filters().size());
        assertEquals(1, snapshot.mimeTypes().size());

        assertThrows(IllegalArgumentException.class, () -> FileOpenRequest.of("Bad\0Title"));
        assertThrows(IllegalArgumentException.class, () -> FileOpenRequest.of("Open").withMaxBytes(0));
        assertThrows(IllegalArgumentException.class, () -> FileOpenRequest.of("Open").withMaxBytes(-5));
        for (String invalid : List.of(" ", "image/png,image/jpeg", "image\0png", "image\rpng", "image\npng")) {
            assertThrows(IllegalArgumentException.class, () -> FileOpenRequest.of("Open").withMimeTypes(invalid),
                    "Should reject MIME type: " + invalid);
        }
    }

    /// Save requests snapshot filters and reject blank or null-byte-containing text fields.
    @Test void saveRequestValidation() {
        var filter = new FileFilter("PDF", List.of("pdf"));
        var request = FileSaveRequest.of("Save PDF", "chart.pdf", "application/pdf", filter);
        assertEquals("Save PDF", request.title());
        assertEquals("chart.pdf", request.suggestedFileName());
        assertEquals("application/pdf", request.mimeType());
        assertEquals(List.of(filter), request.filters());
        assertThrows(UnsupportedOperationException.class, () -> request.filters().clear());

        assertThrows(IllegalArgumentException.class,
                () -> FileSaveRequest.of("Bad\0Title", "a.pdf", "application/pdf"));
        assertThrows(IllegalArgumentException.class,
                () -> FileSaveRequest.of("Save", " ", "application/pdf"));
        assertThrows(IllegalArgumentException.class,
                () -> FileSaveRequest.of("Save", "a\0b.pdf", "application/pdf"));
        assertThrows(IllegalArgumentException.class,
                () -> FileSaveRequest.of("Save", "a.pdf", " "));
        assertThrows(IllegalArgumentException.class,
                () -> FileSaveRequest.of("Save", "a.pdf", "application\0pdf"));
    }
}
