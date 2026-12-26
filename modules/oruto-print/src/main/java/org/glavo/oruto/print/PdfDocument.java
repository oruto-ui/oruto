package org.glavo.oruto.print;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.RectClip;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Multi-page pure-Java PDF 1.7 document builder emitting vector primitives, images, and subsetted TrueType fonts.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PdfDocument {
    /// Single page entry combining its scene snapshot, physical options, and optional vertical tile offset.
    @NotNullByDefault
    record Page(Scene scene, PageOptions options, float contentOffsetY) {}

    /// Document information dictionary entries.
    private PdfMetadata metadata;
    /// Compression and font embedding options.
    private PdfExportOptions options;
    /// Ordered pages awaiting serialization.
    private final List<Page> pages = new ArrayList<>();

    /// Initializes an empty document.
    private PdfDocument(PdfMetadata metadata, PdfExportOptions options) {
        this.metadata = Objects.requireNonNull(metadata);
        this.options = Objects.requireNonNull(options);
    }

    /// Creates an empty document with default metadata and export options.
    public static PdfDocument create() {
        return new PdfDocument(PdfMetadata.EMPTY, PdfExportOptions.DEFAULT);
    }

    /// Creates an empty document with the supplied metadata and default export options.
    public static PdfDocument create(PdfMetadata metadata) {
        return new PdfDocument(metadata, PdfExportOptions.DEFAULT);
    }

    /// Creates an empty document with the supplied metadata and export options.
    public static PdfDocument create(PdfMetadata metadata, PdfExportOptions options) {
        return new PdfDocument(metadata, options);
    }

    /// Replaces the document metadata.
    public PdfDocument metadata(PdfMetadata value) {
        this.metadata = Objects.requireNonNull(value);
        return this;
    }

    /// Replaces the export options.
    public PdfDocument options(PdfExportOptions value) {
        this.options = Objects.requireNonNull(value);
        return this;
    }

    /// Appends one page using explicit page options.
    public PdfDocument addPage(Scene scene, PageOptions pageOptions) {
        pages.add(new Page(Objects.requireNonNull(scene), Objects.requireNonNull(pageOptions), 0f));
        return this;
    }

    /// Appends one borderless page sized to match the scene's logical viewport at 96 DPI.
    public PdfDocument addPage(Scene scene) {
        Objects.requireNonNull(scene);
        return addPage(scene, PageOptions.exactViewport(scene.viewportSize()));
    }

    /// Appends a single page recorded directly via Oruto's {@link Canvas} API at standard 96 DPI logical scale.
    public PdfDocument addPage(PageSize pageSize, Color background, Consumer<Canvas> drawer) {
        Objects.requireNonNull(pageSize);
        Objects.requireNonNull(background);
        Objects.requireNonNull(drawer);
        Size logical = new Size(pageSize.widthPt() * (4f / 3f), pageSize.heightPt() * (4f / 3f));
        DisplayList list = DisplayList.record(drawer);
        Scene scene = Scene.of(0, logical, 1f, background, new DisplayListNode(1, Point.ZERO, list));
        return addPage(scene, new PageOptions(pageSize, PageMargins.ZERO, PageFitMode.ACTUAL_SIZE, true));
    }

    /// Splits a tall scene across multiple pages scaled to fit the printable width inside {@code margins}.
    public PdfDocument addTiledPages(Scene scene, PageSize pageSize, PageMargins margins) {
        Objects.requireNonNull(scene);
        var opts = new PageOptions(pageSize, margins, PageFitMode.FIT_WIDTH, true);
        float printableW = pageSize.widthPt() - margins.leftPt() - margins.rightPt();
        float printableH = pageSize.heightPt() - margins.topPt() - margins.bottomPt();
        float sceneW = scene.viewportSize().width();
        float sceneH = scene.viewportSize().height();
        if (sceneW <= 0f || sceneH <= 0f) {
            return addPage(scene, opts);
        }
        float scale = printableW / sceneW;
        float scaledH = sceneH * scale;
        int count = Math.max(1, (int) Math.ceil(scaledH / printableH - 1e-4f));
        float sliceLogicalH = printableH / scale;
        for (int i = 0; i < count; i++) {
            float offsetY = i * sliceLogicalH;
            var clipped = new ClipNode(scene.root().nodeId(),
                    new RectClip(new Rect(0, offsetY, sceneW, sliceLogicalH)),
                    scene.root());
            var sliceScene = Scene.of(scene.commitVersion(), scene.viewportSize(), scene.scaleFactor(),
                    scene.backgroundColor(), clipped);
            pages.add(new Page(sliceScene, opts, offsetY));
        }
        return this;
    }

    /// Number of pages currently added to this document.
    public int pageCount() {
        return pages.size();
    }

    /// Encodes this document into an in-memory PDF 1.7 byte array.
    public byte[] toByteArray(PdfResources resources) {
        var out = new ByteArrayOutputStream(8192);
        try {
            writeTo(out, resources);
        } catch (IOException ex) {
            throw new IllegalStateException("Unexpected in-memory write failure", ex);
        }
        return out.toByteArray();
    }

    /// Encodes this document to the supplied output stream.
    public void writeTo(OutputStream out, PdfResources resources) throws IOException {
        Objects.requireNonNull(out);
        Objects.requireNonNull(resources);
        PdfWriter.write(pages, metadata, options, resources, out);
    }

    /// Encodes this document directly to a filesystem path.
    public void writeTo(Path path, PdfResources resources) throws IOException {
        Objects.requireNonNull(path);
        Objects.requireNonNull(resources);
        try (var out = Files.newOutputStream(path)) {
            writeTo(out, resources);
        }
    }
}
