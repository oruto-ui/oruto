package org.glavo.oruto.print;

import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Coordinates the two-pass PDF 1.7 export pipeline: resource collection, font subsetting, page emission, and xref.
@NotNullByDefault
final class PdfWriter {
    /// Utility container only.
    private PdfWriter() {}

    /// Writes a complete PDF 1.7 document to {@code out}.
    static void write(List<PdfDocument.Page> pages, PdfMetadata metadata, PdfExportOptions options,
                      PdfResources resources, OutputStream out) throws IOException {
        var writer = new PdfObjectWriter(out, options.compressStreams());
        var fonts = new PdfFontEmbedder(resources, options);
        var images = new PdfImageEncoder(resources);

        // Pass 1: collect all eligible glyph IDs across all pages so each font is subsetted once.
        var collector = new GlyphCollector(fonts);
        for (var page : pages) {
            collector.visit(page.scene().root());
        }
        fonts.embedAll(writer);

        // Reserve parent /Pages object ID before emitting individual /Page objects.
        int pagesId = writer.allocateObject();
        var pageIds = new ArrayList<Integer>(pages.size());
        var shared = new PdfPageEmitter.SharedState(writer, fonts, images);

        try {
            for (var page : pages) {
                var emitter = new PdfPageEmitter(shared);
                byte[] streamBytes = emitter.emit(page);
                int contentId = writer.addStream("", streamBytes);
                String resourcesDict = buildResourcesDict(emitter);
                var size = page.options().size();
                String pageDict = "<< /Type /Page /Parent " + PdfObjectWriter.ref(pagesId)
                        + " /MediaBox [0 0 " + PdfObjectWriter.num(size.widthPt()) + " "
                        + PdfObjectWriter.num(size.heightPt()) + "]"
                        + " /Resources " + resourcesDict
                        + " /Contents " + PdfObjectWriter.ref(contentId) + " >>";
                pageIds.add(writer.addObject(pageDict));
            }
        } catch (UncheckedIOException ex) {
            throw ex.getCause();
        }

        var kids = new StringBuilder();
        for (int i = 0; i < pageIds.size(); i++) {
            if (i > 0) kids.append(' ');
            kids.append(PdfObjectWriter.ref(pageIds.get(i)));
        }
        writer.writeObject(pagesId, "<< /Type /Pages /Kids [" + kids + "] /Count " + pageIds.size() + " >>");

        int catalogId = writer.addObject("<< /Type /Catalog /Pages " + PdfObjectWriter.ref(pagesId) + " >>");
        @Nullable Integer infoId = writeInfo(writer, metadata);
        writer.finish(catalogId, infoId);
    }

    /// Formats the page {@code /Resources} dictionary containing only referenced entries.
    private static String buildResourcesDict(PdfPageEmitter emitter) {
        var sb = new StringBuilder("<< /ProcSet [/PDF /Text /ImageC]");
        appendSubDict(sb, "/Font", emitter.pageFonts);
        appendSubDict(sb, "/XObject", emitter.pageImages);
        appendSubDict(sb, "/ExtGState", emitter.pageExtGStates);
        appendSubDict(sb, "/Shading", emitter.pageShadings);
        appendSubDict(sb, "/ColorSpace", emitter.pageColorSpaces);
        sb.append(" >>");
        return sb.toString();
    }

    /// Appends a named resource sub-dictionary when non-empty.
    private static void appendSubDict(StringBuilder sb, String key, Map<String, Integer> entries) {
        if (entries.isEmpty()) return;
        sb.append(' ').append(key).append(" <<");
        for (var e : entries.entrySet()) {
            sb.append(" /").append(e.getKey()).append(' ').append(PdfObjectWriter.ref(e.getValue()));
        }
        sb.append(" >>");
    }

    /// Writes the optional trailer {@code /Info} dictionary when at least one metadata field is set.
    private static @Nullable Integer writeInfo(PdfObjectWriter writer, PdfMetadata meta) throws IOException {
        var sb = new StringBuilder();
        appendMeta(sb, "/Title", meta.title());
        appendMeta(sb, "/Author", meta.author());
        appendMeta(sb, "/Subject", meta.subject());
        appendMeta(sb, "/Creator", meta.creator());
        appendMeta(sb, "/Keywords", meta.keywords());
        if (meta.creationDate() != null) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append("/CreationDate ").append(PdfObjectWriter.pdfDate(meta.creationDate()));
        }
        if (sb.isEmpty()) return null;
        return writer.addObject("<< " + sb + " >>");
    }

    /// Appends a single encoded metadata string entry when non-null.
    private static void appendMeta(StringBuilder sb, String key, @Nullable String value) {
        if (value == null) return;
        if (!sb.isEmpty()) sb.append(' ');
        sb.append(key).append(' ').append(PdfObjectWriter.pdfString(value));
    }

    /// Pass-1 display-list collector registering used glyph IDs per font resource.
    @NotNullByDefault
    private static final class GlyphCollector implements DisplayListSink {
        private final PdfFontEmbedder fonts;

        GlyphCollector(PdfFontEmbedder fonts) {
            this.fonts = fonts;
        }

        void visit(SceneNode node) {
            switch (node) {
                case GroupNode group -> {
                    var children = group.children();
                    for (int i = 0; i < children.size(); i++) visit(children.get(i));
                }
                case TransformNode t -> visit(t.child());
                case ClipNode c -> visit(c.child());
                case LayerNode l -> visit(l.child());
                case ScrollNode s -> visit(s.child());
                case DisplayListNode leaf -> leaf.displayList().replayFlattened(this);
            }
        }

        @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
            if (brush instanceof org.glavo.oruto.scene.SolidBrush) fonts.recordRun(run);
        }

        @Override public void drawDisplayList(DisplayList child) { child.replayFlattened(this); }
        @Override public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {}
        @Override public void popTransform() {}
        @Override public void pushRectClip(float x, float y, float width, float height) {}
        @Override public void pushRoundedRectClip(float x, float y, float width, float height, float tl, float tr, float br, float bl) {}
        @Override public void pushPathClip(Path path, FillRule fillRule) {}
        @Override public void popClip() {}
        @Override public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds, float bx, float by, float bw, float bh, float backdropBlurRadius) {}
        @Override public void popLayer() {}
        @Override public void fillRect(float x, float y, float width, float height, Brush brush) {}
        @Override public void fillRoundedRect(float x, float y, float width, float height, float tl, float tr, float br, float bl, Brush brush) {}
        @Override public void strokeRoundedRect(float x, float y, float width, float height, float tl, float tr, float br, float bl, float strokeWidth, Brush brush) {}
        @Override public void drawTriangleMesh(TriangleMesh mesh) {}
        @Override public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) {}
        @Override public void drawShadow(float x, float y, float width, float height, float tl, float tr, float br, float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius, org.glavo.oruto.base.color.Color color, boolean inset) {}
        @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {}
        @Override public void strokePath(Path path, Stroke stroke, Brush brush) {}
        @Override public void drawImage(org.glavo.oruto.base.resource.ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH, boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH, ImageSampling sampling, float opacity) {}
        @Override public void drawExternalSurface(org.glavo.oruto.base.resource.ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect destination, ImageSampling sampling, float opacity) {}
    }
}
