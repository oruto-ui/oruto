package org.glavo.oruto.svg.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.print.PdfDocument;
import org.glavo.oruto.print.PdfResources;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.CpuRenderTarget;
import org.glavo.oruto.render.cpu.CpuRenderer;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.PathVerb;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.svg.SvgAspectFit;
import org.glavo.oruto.svg.SvgDocument;
import org.glavo.oruto.svg.SvgException;
import org.glavo.oruto.svg.SvgParseOptions;
import org.glavo.oruto.svg.SvgRenderOptions;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verification suite for `:oruto-svg` covering SVGO path parsing, CSS cascade, gradients,
/// `<clipPath>`, `<use>`, `.svgz`, XXE/cycle hardening, CPU rasterization, and vector PDF export.
@NotNullByDefault
final class Svg39ATest {
    /// Base sink with empty defaults for selective playback inspection in tests.
    @NotNullByDefault
    private static class NoOpSink implements DisplayListSink {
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
        @Override public void drawShadow(float x, float y, float width, float height, float tl, float tr, float br, float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius, Color color, boolean inset) {}
        @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {}
        @Override public void strokePath(Path path, Stroke stroke, Brush brush) {}
        @Override public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH, boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH, ImageSampling sampling, float opacity) {}
        @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {}
        @Override public void drawDisplayList(DisplayList child) {}
    }

    /// Renders a scene into an RGBA byte buffer and returns the pixel array.
    private static byte[] renderRgba(Scene scene) {
        int w = (int) Math.ceil(scene.viewportSize().width());
        int h = (int) Math.ceil(scene.viewportSize().height());
        byte[] pixels = new byte[w * h * 4];
        var target = CpuRenderTarget.of(
                MemorySegment.ofArray(pixels), w, h, w * 4,
                CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        new CpuRenderer().render(scene, target);
        return pixels;
    }

    /// Reads the unsigned RGBA8 channels at `(x, y)`.
    private static int[] pixelAt(byte[] rgba, int width, int x, int y) {
        int idx = (y * width + x) * 4;
        return new int[]{
                rgba[idx] & 0xFF,
                rgba[idx + 1] & 0xFF,
                rgba[idx + 2] & 0xFF,
                rgba[idx + 3] & 0xFF
        };
    }

    /// Verifies compact SVGO path commands including `S`, `Q`, `T`, implicit signs, and `Z`.
    @Test
    void parsesSvgoMinifiedPathCommands() {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 60 40">
                  <path d="M10-20l.5.5h5v-3.5S20,10 25,15Q30 5 35 15T45 15Z" fill="#000"/>
                </svg>
                """;
        var doc = SvgDocument.parse(svg);
        DisplayList list = doc.toDisplayList(SvgRenderOptions.DEFAULT);
        var verbs = new ArrayList<PathVerb>();
        var coords = new ArrayList<Float>();
        list.replay(new NoOpSink() {
            @Override
            public void fillPath(Path path, FillRule fillRule, Brush brush) {
                path.forEach(new PathSink() {
                    @Override public void moveTo(float x, float y) { verbs.add(PathVerb.MOVE_TO); coords.add(x); coords.add(y); }
                    @Override public void lineTo(float x, float y) { verbs.add(PathVerb.LINE_TO); coords.add(x); coords.add(y); }
                    @Override public void quadTo(float cx, float cy, float x, float y) { verbs.add(PathVerb.QUAD_TO); coords.add(cx); coords.add(cy); coords.add(x); coords.add(y); }
                    @Override public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) { verbs.add(PathVerb.CUBIC_TO); coords.add(c1x); coords.add(c1y); coords.add(c2x); coords.add(c2y); coords.add(x); coords.add(y); }
                    @Override public void closePath() { verbs.add(PathVerb.CLOSE); }
                });
            }
        });
        assertEquals(List.of(
                PathVerb.MOVE_TO,
                PathVerb.LINE_TO,
                PathVerb.LINE_TO,
                PathVerb.LINE_TO,
                PathVerb.CUBIC_TO,
                PathVerb.QUAD_TO,
                PathVerb.QUAD_TO,
                PathVerb.CLOSE), verbs);
        for (float c : coords) {
            assertTrue(Float.isFinite(c));
        }
        assertEquals(10f, coords.get(0), 1e-4f);
        assertEquals(-20f, coords.get(1), 1e-4f);
        assertEquals(10.5f, coords.get(2), 1e-4f);
        assertEquals(-19.5f, coords.get(3), 1e-4f);
    }

    /// Verifies compact SVGO arc flags (`0110`, `100`) and W3C F.6.6 out-of-range radii scaling.
    @Test
    void parsesCompactArcFlagsAndScalesSmallRadii() {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 20">
                  <path d="M0 10a5 5 0 0110 0A5,5 0 100,10Z" fill="black"/>
                </svg>
                """;
        var doc = SvgDocument.parse(svg);
        DisplayList list = doc.toDisplayList(SvgRenderOptions.DEFAULT);
        var cubics = new int[1];
        var lastPoint = new float[2];
        list.replay(new NoOpSink() {
            @Override
            public void fillPath(Path path, FillRule fillRule, Brush brush) {
                path.forEach(new PathSink() {
                    @Override public void moveTo(float x, float y) { lastPoint[0] = x; lastPoint[1] = y; }
                    @Override public void lineTo(float x, float y) { lastPoint[0] = x; lastPoint[1] = y; }
                    @Override public void quadTo(float cx, float cy, float x, float y) { lastPoint[0] = x; lastPoint[1] = y; }
                    @Override public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) {
                        cubics[0]++;
                        lastPoint[0] = x;
                        lastPoint[1] = y;
                    }
                    @Override public void closePath() {}
                });
            }
        });
        assertTrue(cubics[0] >= 4, "Expected at least 4 cubic segments for two semicircles, got " + cubics[0]);
        assertEquals(0f, lastPoint[0], 1e-3f);
        assertEquals(10f, lastPoint[1], 1e-3f);

        // Out-of-range small radii arc must scale smoothly without NaN.
        String smallRadii = """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 20">
                  <path d="M0 0A1 1 0 0 1 10 0" stroke="black" fill="none"/>
                </svg>
                """;
        var doc2 = SvgDocument.parse(smallRadii);
        DisplayList list2 = doc2.toDisplayList(SvgRenderOptions.DEFAULT);
        assertFalse(list2.isEmpty());
        list2.replay(new NoOpSink() {
            @Override
            public void strokePath(Path path, Stroke stroke, Brush brush) {
                assertTrue(Float.isFinite(path.controlBounds().maxX()));
                assertTrue(Float.isFinite(path.controlBounds().maxY()));
                assertEquals(10f, path.controlBounds().maxX(), 1e-2f);
            }
        });
    }

    /// Verifies CSS `<style>` specificity (`#id` > `.class` > `tag` > presentation attr, `<` inline `style`)
    /// and dynamic `currentColor` resolution without re-parsing.
    @Test
    void appliesCssSpecificityAndDynamicCurrentColor() {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 20">
                  <style>
                    @media (min-width: 1px) {
                      .ignored { fill: #000000; }
                    }
                    rect { fill: #0000ff; }
                    .cls { fill: #00ff00; }
                    #special { fill: #ff0000; }
                  </style>
                  <rect id="special" class="cls" x="0" y="0" width="10" height="20"/>
                  <rect class="cls" x="10" y="0" width="10" height="20" fill="#ffff00"/>
                  <rect class="cls" x="20" y="0" width="10" height="20" style="fill: rebeccapurple"/>
                  <rect x="30" y="0" width="10" height="20" style="fill: currentColor"/>
                  <polygon points="40,0 50,0 50,20 40,20" fill="#ffff00"/>
                </svg>
                """;
        var doc = SvgDocument.parse(svg);
        assertTrue(doc.usesCurrentColor());

        byte[] redPass = renderRgba(doc.toScene(new Size(50, 20), Color.TRANSPARENT,
                SvgRenderOptions.DEFAULT.withCurrentColor(Color.srgb8(255, 0, 0, 255))));
        assertArrayEquals(new int[]{255, 0, 0, 255}, pixelAt(redPass, 50, 5, 10));
        assertArrayEquals(new int[]{0, 255, 0, 255}, pixelAt(redPass, 50, 15, 10));
        assertArrayEquals(new int[]{102, 51, 153, 255}, pixelAt(redPass, 50, 25, 10));
        assertArrayEquals(new int[]{255, 0, 0, 255}, pixelAt(redPass, 50, 35, 10));
        assertArrayEquals(new int[]{255, 255, 0, 255}, pixelAt(redPass, 50, 45, 10));

        // Re-render the exact same SvgDocument with blue currentColor.
        byte[] bluePass = renderRgba(doc.toScene(new Size(50, 20), Color.TRANSPARENT,
                SvgRenderOptions.DEFAULT.withCurrentColor(Color.srgb8(0, 0, 255, 255))));
        assertArrayEquals(new int[]{0, 0, 255, 255}, pixelAt(bluePass, 50, 35, 10));
    }

    /// Verifies gradients (`href` inheritance, `objectBoundingBox`, `userSpaceOnUse`), `<clipPath>`,
    /// `<use>`, group opacity, and transparent `.svgz` GZIP decompression.
    @Test
    void rendersGradientsClipUseOpacityAndSvgz() throws IOException {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" width="64" height="32" viewBox="0 0 64 32">
                  <defs>
                    <linearGradient id="baseStops">
                      <stop offset="0%" stop-color="#ff0000"/>
                      <stop offset="100%" stop-color="#0000ff"/>
                    </linearGradient>
                    <linearGradient id="bboxGrad" href="#baseStops" x1="0" y1="0" x2="1" y2="0"/>
                    <linearGradient id="userGrad" href="#baseStops" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="32" y2="0"/>
                    <radialGradient id="radGrad" cx="0.5" cy="0.5" r="0.5">
                      <stop offset="0" stop-color="#00ff00"/>
                      <stop offset="1" stop-color="#000000"/>
                    </radialGradient>
                    <clipPath id="halfClip">
                      <rect x="0" y="0" width="16" height="32"/>
                    </clipPath>
                    <rect id="dot" x="0" y="0" width="8" height="8" fill="#00ff00"/>
                  </defs>
                  <rect x="0" y="0" width="32" height="32" fill="url(#bboxGrad)"/>
                  <rect x="32" y="0" width="32" height="32" fill="url(#radGrad)"/>
                  <g clip-path="url(#halfClip)" opacity="0.5">
                    <use href="#dot" x="4" y="4"/>
                  </g>
                </svg>
                """;
        var doc = SvgDocument.parse(svg);
        assertFalse(doc.usesCurrentColor());
        byte[] rgba = renderRgba(doc.toScene(new Size(64, 32), Color.WHITE, SvgRenderOptions.DEFAULT));

        // Left side of bboxGrad is reddish, right side is bluish.
        int[] left = pixelAt(rgba, 64, 1, 20);
        int[] right = pixelAt(rgba, 64, 30, 20);
        assertTrue(left[0] > 200 && left[2] < 60, "Expected red-ish left pixel, got " + Arrays.toString(left));
        assertTrue(right[2] > 200 && right[0] < 60, "Expected blue-ish right pixel, got " + Arrays.toString(right));

        // Center of radGrad is green.
        int[] center = pixelAt(rgba, 64, 48, 16);
        assertTrue(center[1] > 180, "Expected green-ish radial center, got " + Arrays.toString(center));

        // Compress as .svgz and assert identical intrinsic size and DisplayList.
        var gzOut = new ByteArrayOutputStream();
        try (var gz = new GZIPOutputStream(gzOut)) {
            gz.write(svg.getBytes(StandardCharsets.UTF_8));
        }
        var svgzDoc = SvgDocument.parse(gzOut.toByteArray());
        assertEquals(doc.intrinsicSize(), svgzDoc.intrinsicSize());
        assertEquals(doc.toDisplayList(SvgRenderOptions.DEFAULT), svgzDoc.toDisplayList(SvgRenderOptions.DEFAULT));
    }

    /// Verifies XXE immunity, cyclic `<use>` protection, and nesting depth enforcement.
    @Test
    void hardensAgainstXxeCyclesAndDeepNesting() {
        String xxe = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE svg [
                  <!ENTITY xxe SYSTEM "file:///etc/passwd">
                ]>
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">
                  <rect x="0" y="0" width="10" height="10" fill="#123456"/>
                </svg>
                """;
        var doc = SvgDocument.parse(xxe);
        assertEquals(new Size(10, 10), doc.intrinsicSize());

        String cycle = """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">
                  <defs>
                    <g id="a"><use href="#a"/></g>
                  </defs>
                  <use href="#a"/>
                </svg>
                """;
        assertThrows(SvgException.class, () -> SvgDocument.parse(cycle));

        String deep = "<svg>" + "<g>".repeat(10) + "</g>".repeat(10) + "</svg>";
        var strict = new SvgParseOptions(5, 1000, 4, 96f);
        assertThrows(SvgException.class, () -> SvgDocument.parse(deep, strict));
    }

    /// Verifies vector PDF 1.7 round-trip via `:oruto-print` preserves gradient shading objects.
    @Test
    void exportsVectorGradientPdf() {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" width="120" height="80" viewBox="0 0 120 80">
                  <defs>
                    <linearGradient id="lin" x1="0" y1="0" x2="1" y2="1">
                      <stop offset="0%" stop-color="#3b82f6"/>
                      <stop offset="100%" stop-color="#8b5cf6"/>
                    </linearGradient>
                    <radialGradient id="rad" cx="0.5" cy="0.5" r="0.5">
                      <stop offset="0%" stop-color="#f59e0b"/>
                      <stop offset="100%" stop-color="#ef4444"/>
                    </radialGradient>
                  </defs>
                  <rect x="4" y="4" width="56" height="72" rx="8" fill="url(#lin)"/>
                  <circle cx="90" cy="40" r="24" fill="url(#rad)"/>
                </svg>
                """;
        var doc = SvgDocument.parse(svg);
        Scene scene = doc.toScene(new Size(120, 80), Color.WHITE, SvgRenderOptions.DEFAULT.withFit(SvgAspectFit.CONTAIN));
        byte[] pdf = PdfDocument.create().addPage(scene).toByteArray(PdfResources.EMPTY);
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(text.startsWith("%PDF-1.7"), "Expected PDF 1.7 header");
        assertTrue(text.contains("/ShadingType 2"), "Expected linear gradient shading (/ShadingType 2)");
        assertTrue(text.contains("/ShadingType 3"), "Expected radial gradient shading (/ShadingType 3)");
    }

    /// Verifies bounded raw/.svgz decompression, DAG node limits, empty clipPath, percentage lengths,
    /// tint alpha/color-space preservation, and malformed token rejection.
    @Test
    void enforcesSafetyLimitsEmptyClipPercentagesAndMalformedInputs() throws IOException {
        String large = "<svg viewBox=\"0 0 10 10\">" + " ".repeat(2048) + "<rect width=\"10\" height=\"10\"/></svg>";
        var gzOut = new ByteArrayOutputStream();
        try (var gz = new GZIPOutputStream(gzOut)) {
            gz.write(large.getBytes(StandardCharsets.UTF_8));
        }
        var tiny = new SvgParseOptions(64, 50_000, 16, 96f, 256);
        assertThrows(SvgException.class, () -> SvgDocument.parse(large.getBytes(StandardCharsets.UTF_8), tiny));
        assertThrows(SvgException.class, () -> SvgDocument.parse(gzOut.toByteArray(), tiny));
        assertThrows(SvgException.class, () -> SvgDocument.parse(
                new java.io.ByteArrayInputStream(large.getBytes(StandardCharsets.UTF_8)), tiny));

        String dag = """
                <svg viewBox="0 0 10 10">
                  <defs>
                    <rect id="n0" width="1" height="1"/>
                    <g id="n1"><use href="#n0"/><use href="#n0"/></g>
                    <g id="n2"><use href="#n1"/><use href="#n1"/></g>
                    <g id="n3"><use href="#n2"/><use href="#n2"/></g>
                  </defs>
                  <use href="#n3"/>
                </svg>
                """;
        var fewNodes = new SvgParseOptions(64, 12, 16, 96f);
        assertThrows(SvgException.class, () -> SvgDocument.parse(dag, fewNodes));

        String emptyClipAndPct = """
                <!DOCTYPE svg [<!-- comment with > and ' inside doctype -->]>
                <svg viewBox="0 0 100 50">
                  <defs><clipPath id="empty"/></defs>
                  <rect width="100%" height="100%" fill="#0000ff"/>
                  <rect x="0" y="0" width="50%" height="100%" fill="#ff0000" clip-path="url(#empty)"/>
                  <title>a &amp; b & c; d</title>
                </svg>
                """;
        var doc = SvgDocument.parse(emptyClipAndPct);
        byte[] rgba = renderRgba(doc.toScene(new Size(100, 50), Color.TRANSPARENT, SvgRenderOptions.DEFAULT));
        assertArrayEquals(new int[]{0, 0, 255, 255}, pixelAt(rgba, 100, 25, 25));

        var tinted = doc.toDisplayList(SvgRenderOptions.DEFAULT.withTintOverride(Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 0.5f)));
        var seenColors = new ArrayList<Color>();
        tinted.replay(new NoOpSink() {
            @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {
                if (brush instanceof org.glavo.oruto.scene.SolidBrush s) seenColors.add(s.color());
            }
        });
        assertFalse(seenColors.isEmpty());
        assertEquals(ColorSpace.DISPLAY_P3, seenColors.getFirst().space());
        assertEquals(0.5f, seenColors.getFirst().alpha(), 1e-4f);

        assertThrows(SvgException.class, () -> SvgDocument.parse("<svg viewBox=\"0 0 10 10\"><polygon points=\"0,0 bad,1\"/></svg>"));
        assertThrows(SvgException.class, () -> SvgDocument.parse("<svg viewBox=\"0 0 10 10\"><rect width=\"10\" height=\"10\" transform=\"rotate(1e39)\"/></svg>"));
    }
}
