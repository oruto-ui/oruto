package org.glavo.oruto.print;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.LineCap;
import org.glavo.oruto.scene.LineJoin;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.Inflater;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies PDF 1.7 binary structure, xref integrity, vector primitives, font subset round-trip, images, and tiling.
@NotNullByDefault
class PDFExportTest {
    /// Parses a minimal PDF stream object payload indexed by indirect object number.
    private record PDFObject(int id, String dict, byte[] rawStream, boolean flate) {
        byte[] decodedStream() {
            if (!flate) return rawStream;
            var inflater = new Inflater();
            inflater.setInput(rawStream);
            var out = new ByteArrayOutputStream(rawStream.length * 2);
            byte[] buf = new byte[4096];
            try {
                while (!inflater.finished() && !inflater.needsInput()) {
                    int n = inflater.inflate(buf);
                    if (n == 0) break;
                    out.write(buf, 0, n);
                }
            } catch (Exception ex) {
                throw new AssertionError("Failed to inflate stream of object " + id, ex);
            } finally {
                inflater.end();
            }
            return out.toByteArray();
        }
    }

    /// Strict test-side verifier validating header, EOF, startxref, and every xref table byte offset.
    private static List<PDFObject> parseAndVerify(byte[] pdf) {
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(text.startsWith("%PDF-1.7\n"), "Missing PDF-1.7 header");
        assertTrue((pdf[10] & 0xff) >= 128 && (pdf[11] & 0xff) >= 128, "Missing binary header comment bytes");
        assertTrue(text.endsWith("%%EOF\n"), "Missing %%EOF trailer");

        int startxrefIdx = text.lastIndexOf("startxref\n");
        assertTrue(startxrefIdx > 0, "Missing startxref");
        int eofIdx = text.indexOf("\n%%EOF", startxrefIdx);
        long xrefOffset = Long.parseLong(text.substring(startxrefIdx + "startxref\n".length(), eofIdx).trim());
        assertEquals("xref\n", text.substring((int) xrefOffset, (int) xrefOffset + 5), "startxref offset mismatch");

        int countLineStart = (int) xrefOffset + 5;
        int countLineEnd = text.indexOf('\n', countLineStart);
        String[] range = text.substring(countLineStart, countLineEnd).trim().split(" ");
        int count = Integer.parseInt(range[1]);

        var objects = new ArrayList<PDFObject>(count);
        int entryPos = countLineEnd + 1;
        for (int i = 0; i < count; i++) {
            String entry = text.substring(entryPos, entryPos + 20);
            entryPos += 20;
            if (i == 0) {
                assertTrue(entry.startsWith("0000000000 65535 f"), "Entry 0 must be free head");
                continue;
            }
            int objOff = Integer.parseInt(entry.substring(0, 10));
            String expectedHeader = i + " 0 obj\n";
            assertEquals(expectedHeader, text.substring(objOff, objOff + expectedHeader.length()),
                    "xref offset mismatch for object " + i);

            int bodyStart = objOff + expectedHeader.length();
            int endObj = text.indexOf("\nendobj\n", bodyStart);
            assertTrue(endObj > bodyStart, "Missing endobj for object " + i);
            String body = text.substring(bodyStart, endObj);

            int streamMarker = body.indexOf("\nstream\n");
            if (streamMarker >= 0 && body.startsWith("<<")) {
                String dict = body.substring(0, streamMarker);
                int dataStart = bodyStart + streamMarker + "\nstream\n".length();
                int endStream = text.indexOf("\nendstream\nendobj\n", dataStart);
                assertTrue(endStream >= dataStart, "Missing endstream for object " + i);
                byte[] streamBytes = Arrays.copyOfRange(pdf, dataStart, endStream);
                objects.add(new PDFObject(i, dict, streamBytes, dict.contains("/FlateDecode")));
            } else {
                objects.add(new PDFObject(i, body, new byte[0], false));
            }
        }
        return objects;
    }

    /// Asserts that no NaN/Infinity tokens exist and that q/Q and BT/ET scopes are strictly balanced.
    private static void verifyContentStreamBalance(String stream) {
        assertFalse(stream.contains("NaN"), "Content stream contains NaN");
        assertFalse(stream.contains("Infinity"), "Content stream contains Infinity");
        var tokens = stream.trim().split("\\s+");
        int qDepth = 0;
        boolean inText = false;
        for (String tok : tokens) {
            if ("q".equals(tok)) qDepth++;
            else if ("Q".equals(tok)) {
                qDepth--;
                assertTrue(qDepth >= 0, "Unbalanced Q in content stream");
            } else if ("BT".equals(tok)) {
                assertFalse(inText, "Nested BT in content stream");
                inText = true;
            } else if ("ET".equals(tok)) {
                assertTrue(inText, "Unmatched ET in content stream");
                inText = false;
            }
        }
        assertEquals(0, qDepth, "Unclosed q in content stream");
        assertFalse(inText, "Unclosed BT in content stream");
    }

    /// Builds a valid minimal TrueType font containing printable ASCII glyphs and an OS/2 table allowing subsetting.
    private static FontFace buildTestTrueTypeFont() {
        return buildTestTrueTypeFont(null);
    }

    /// Exercises both the subset and vector branches with a single embedded SVG path.
    @Test void svgGlyphPath() {
        var svg = "<svg><path id='glyph65' fill='#ff0000' d='M0 0 L100 -400 L200 0 Z'/></svg>";
        var face = buildTestTrueTypeFont(svg.getBytes(StandardCharsets.UTF_8));
        var run = GlyphRun.of(new FontResourceId(15), 20, GlyphOrientation.HORIZONTAL_0,
                new int[]{65,66}, new float[]{0,20}, new float[2], new Rect(0,-20,40,24));
        var resources = new PDFResources(id -> face, PDFImageResolver.EMPTY, PDFExternalSurfaceResolver.EMPTY,
                (id, gid, size, color) -> {
                    var doc = java.util.Objects.requireNonNull(face.findSVGGlyph(gid));
                    var glyph = org.glavo.oruto.svg.SVGDocument.parseOpenTypeGlyph(doc.xmlUTF8(), gid);
                    return java.util.Objects.requireNonNull(glyph).toGlyphDisplayList(size / face.unitsPerEm(),
                            org.glavo.oruto.svg.SVGRenderOptions.DEFAULT);
                });
        var pdf = PDFDocument.create().addPage(PageSize.A4, Color.WHITE,
                canvas -> canvas.drawGlyphRun(run, 40, 80, Brush.solid(Color.BLACK))).toByteArray(resources);
        boolean found = false;
        for (var obj : parseAndVerify(pdf)) {
            assertFalse(obj.dict.contains("/Subtype /Image"));
            var content = new String(obj.decodedStream(), StandardCharsets.ISO_8859_1);
            if (content.contains("100 -400 l")) {
                verifyContentStreamBalance(content);
                assertTrue(content.contains("1 0 0 rg"));
                found = true;
            }
        }
        assertTrue(found);
    }

    /// Adds optional SVG artwork for the first uppercase letter.
    private static FontFace buildTestTrueTypeFont(byte @Nullable [] svg) {
        int glyphCount = 128;
        var tables = new TreeMap<String, byte[]>();
        if (svg != null) tables.put("SVG ", ByteBuffer.allocate(24 + svg.length).putShort((short) 0)
                .putInt(10).putInt(0).putShort((short) 1).putShort((short) 65).putShort((short) 65)
                .putInt(14).putInt(svg.length).put(svg).array());
        tables.put("head", ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0)
                .putInt(0x5f0f3cf5).putShort((short) 0).putShort((short) 1000)
                .position(36).putShort((short) 0).putShort((short) 0).putShort((short) 500)
                .putShort((short) 700).putShort((short) 0).putShort((short) 8).putShort((short) 2).array());
        tables.put("maxp", ByteBuffer.allocate(32).putInt(0x10000).putShort((short) glyphCount).array());
        tables.put("post", ByteBuffer.allocate(32).putInt(0x30000).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(0x10000).putShort((short) 800)
                .putShort((short) -200).putShort((short) 0).putShort((short) 600).putShort(34, (short) 1).array());
        tables.put("hmtx", ByteBuffer.allocate(2 * (1 + glyphCount)).putShort((short) 600).array());
        var os2 = ByteBuffer.allocate(96);
        os2.putShort(0, (short) 2);
        os2.putShort(4, (short) 400);
        os2.putShort(6, (short) 5);
        os2.putShort(8, (short) 0); // fsType = 0 (installable, subsetting allowed)
        os2.putShort(68, (short) 800);
        os2.putShort(70, (short) -200);
        os2.putShort(86, (short) 500);
        os2.putShort(88, (short) 700);
        tables.put("OS/2", os2.array());

        byte[] nameText = "OrutoTestSans".getBytes(StandardCharsets.UTF_16BE);
        var nameBuf = ByteBuffer.allocate(6 + 24 + nameText.length);
        nameBuf.putShort((short) 0).putShort((short) 2).putShort((short) 30);
        // nameID 1 (family)
        nameBuf.putShort((short) 3).putShort((short) 1).putShort((short) 0x409)
                .putShort((short) 1).putShort((short) nameText.length).putShort((short) 0);
        // nameID 6 (PostScript name)
        nameBuf.putShort((short) 3).putShort((short) 1).putShort((short) 0x409)
                .putShort((short) 6).putShort((short) nameText.length).putShort((short) 0);
        nameBuf.put(nameText);
        tables.put("name", nameBuf.array());

        var rect = ByteBuffer.allocate(26);
        rect.putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 500).putShort((short) 700)
                .putShort((short) 3).putShort((short) 0)
                .put(new byte[]{49, 33, 17, 33})
                .putShort((short) 500).putShort((short) -500).putShort((short) 700);
        byte[] glyphBytes = rect.array();
        var glyf = ByteBuffer.allocate(glyphCount * glyphBytes.length);
        var loca = ByteBuffer.allocate((glyphCount + 1) * 2);
        for (int i = 0; i < glyphCount; i++) {
            loca.putShort((short) (glyf.position() / 2));
            if (i != ' ') glyf.put(glyphBytes);
        }
        loca.putShort((short) (glyf.position() / 2));
        tables.put("loca", loca.array());
        tables.put("glyf", Arrays.copyOf(glyf.array(), glyf.position()));

        // Format 4 cmap mapping ASCII 32..126 -> glyphId 32..126.
        var cmap = ByteBuffer.allocate(12 + 32);
        cmap.putShort((short) 0).putShort((short) 1)
                .putShort((short) 3).putShort((short) 1).putInt(12)
                .putShort((short) 4).putShort((short) 32).putShort((short) 0).putShort((short) 4)
                .putShort((short) 4).putShort((short) 1).putShort((short) 0)
                .putShort((short) 126).putShort((short) 65535).putShort((short) 0)
                .putShort((short) 32).putShort((short) 65535)
                .putShort((short) 0).putShort((short) 1).putShort((short) 0).putShort((short) 0);
        tables.put("cmap", cmap.array());

        int n = tables.size(), power = Integer.highestOneBit(n);
        int offset = 12 + n * 16;
        int total = offset;
        for (var b : tables.values()) total += (b.length + 3) & ~3;
        var sfnt = ByteBuffer.allocate(total);
        sfnt.putInt(0x10000).putShort((short) n).putShort((short) (power * 16))
                .putShort((short) Integer.numberOfTrailingZeros(power)).putShort((short) ((n - power) * 16));
        int headOff = 0;
        for (var e : tables.entrySet()) {
            if ("head".equals(e.getKey())) headOff = offset;
            byte[] b = e.getValue();
            sfnt.put(offset, b);
            int sum = 0;
            int aligned = (b.length + 3) & ~3;
            for (int p = 0; p < aligned; p += 4) sum += sfnt.getInt(offset + p);
            sfnt.putInt(TableTag.of(e.getKey()).value()).putInt(sum).putInt(offset).putInt(b.length);
            offset += aligned;
        }
        int wholeSum = 0;
        for (int p = 0; p < total; p += 4) wholeSum += sfnt.getInt(p);
        sfnt.putInt(headOff + 8, 0xb1b0afba - wholeSum);
        return FontFace.parse(MemorySegment.ofArray(sfnt.array()));
    }

    /// Verifies PDF 1.7 vector primitives, clips, layers, blend modes, gradients, shadows, and optical glass.
    @Test void vectorPrimitivesGradientsAndLayers() {
        var doc = PDFDocument.create()
                .addPage(PageSize.A4, Color.WHITE, canvas -> {
                    canvas.fillRect(new Rect(20, 20, 120, 60), Brush.solid(Color.argb8(0xff2563eb)));
                    canvas.fillRoundedRect(RoundedRect.of(160, 20, 140, 60, 12f),
                            Brush.solid(Color.argb8(0xcc10b981)));
                    canvas.strokeRoundedRect(RoundedRect.of(320, 20, 120, 60, 10f), 2.5f,
                            Brush.solid(Color.argb8(0xff111827)));

                    var path = Path.builder();
                    path.moveTo(20, 120);
                    path.lineTo(100, 120);
                    path.quadTo(140, 160, 100, 200);
                    path.cubicTo(60, 220, 40, 180, 20, 160);
                    path.closePath();
                    canvas.fillPath(path.build(), FillRule.NON_ZERO, Brush.solid(Color.argb8(0xffef4444)));
                    canvas.strokePath(path.build(), Stroke.width(2f).cap(LineCap.ROUND).join(LineJoin.ROUND).dashed(6f, 3f),
                            Brush.solid(Color.BLACK));

                    canvas.withClip(RoundedRect.of(160, 110, 140, 90, 16f), inner -> {
                        inner.fillRect(new Rect(150, 100, 160, 110),
                                new LinearGradient(new Point(160, 110), new Point(300, 200),
                                        List.of(new ColorStop(0f, Color.argb8(0xffff0000)),
                                                new ColorStop(1f, Color.argb8(0xff0000ff))),
                                        GradientSpread.CLAMP, GradientInterpolation.SRGB));
                    });

                    var oklab = new LinearGradient(new Point(20, 230), new Point(220, 230),
                            List.of(new ColorStop(0f, Color.argb8(0xffff5500)),
                                    new ColorStop(0.5f, Color.argb8(0xff22cc88)),
                                    new ColorStop(1f, Color.argb8(0xff3344ff))),
                            GradientSpread.CLAMP, GradientInterpolation.OKLAB);
                    canvas.fillRect(new Rect(20, 230, 200, 40), oklab);

                    var radial = new RadialGradient(new Point(320, 260), 48f,
                            List.of(new ColorStop(0f, Color.WHITE), new ColorStop(1f, Color.argb8(0xff000088))),
                            GradientSpread.CLAMP, GradientInterpolation.SRGB);
                    canvas.fillCircle(320, 260, 48f, radial);

                    canvas.withLayer(LayerSpec.of(0.55f, BlendMode.MULTIPLY), inner ->
                            inner.fillRect(new Rect(400, 120, 80, 80), Brush.solid(Color.argb8(0xfff59e0b))));

                    canvas.drawShadow(RoundedRect.of(20, 320, 140, 60, 10f),
                            new Shadow(0, 6, 12, 0, Color.argb8(0x55000000), false));
                    canvas.drawOpticalGlass(RoundedRect.of(200, 320, 160, 60, 16f),
                            OpticalGlassSpec.liquid(4f, 18f, 3f, 0.9f, Color.argb8(0x33ffffff)));
                    canvas.withClip(path.build(), FillRule.EVEN_ODD, inner ->
                            inner.fillRect(new Rect(0, 0, 200, 250), Brush.solid(Color.argb8(0x22000000))));
                });

        byte[] pdf = doc.toByteArray(PDFResources.EMPTY);
        var objects = parseAndVerify(pdf);
        String whole = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(whole.contains("/ShadingType 2"), "Missing axial gradient shading");
        assertTrue(whole.contains("/ShadingType 3"), "Missing radial gradient shading");
        assertTrue(whole.contains("/FunctionType 3"), "Missing stitching function for multi-stop OKLab gradient");
        assertTrue(whole.contains("/BM /Multiply"), "Missing Multiply blend mode");
        assertTrue(whole.contains("/ca 0.55"), "Missing layer opacity ExtGState");

        boolean checkedStream = false;
        for (var obj : objects) {
            if (obj.rawStream.length > 0 && !obj.dict.contains("/Image") && !obj.dict.contains("/Length1")) {
                String content = new String(obj.decodedStream(), StandardCharsets.ISO_8859_1);
                verifyContentStreamBalance(content);
                if (content.contains("W* n")) checkedStream = true;
            }
        }
        assertTrue(checkedStream, "Expected EVEN_ODD path clip W* n operator");
    }

    /// Verifies subset font embedding, round-trip FontFace.parse, ToUnicode CMap, and outline fallback paths.
    @Test void fontSubsettingRoundTripAndFallback() {
        FontFace face = buildTestTrueTypeFont();
        var fontId = new FontResourceId(7);
        String text = "Hello!";
        int[] gids = text.chars().toArray();
        float[] xs = new float[gids.length];
        float[] ys = new float[gids.length];
        for (int i = 0; i < gids.length; i++) xs[i] = i * 10f;
        var run = GlyphRun.of(fontId, 16f, GlyphOrientation.HORIZONTAL_0, gids, xs, ys, new Rect(0, -16, 60, 20));

        var resources = new PDFResources(id -> id.equals(fontId) ? face : null, PDFImageResolver.EMPTY,
                PDFExternalSurfaceResolver.EMPTY);
        var doc = PDFDocument.create().addPage(PageSize.A4, Color.WHITE,
                canvas -> canvas.drawGlyphRun(run, 40f, 80f, Brush.solid(Color.BLACK)));

        byte[] pdf = doc.toByteArray(resources);
        var objects = parseAndVerify(pdf);

        @Nullable PDFObject fontFileObj = null;
        @Nullable PDFObject toUnicodeObj = null;
        for (var obj : objects) {
            if (obj.dict.contains("/Length1")) fontFileObj = obj;
            else if (obj.rawStream.length > 0 && new String(obj.decodedStream(), StandardCharsets.ISO_8859_1).contains("begincmap")) {
                toUnicodeObj = obj;
            }
        }
        assertNotNull(fontFileObj, "Expected embedded /FontFile2 stream");
        assertNotNull(toUnicodeObj, "Expected /ToUnicode CMap stream");

        byte[] embeddedSfnt = fontFileObj.decodedStream();
        FontFace reloaded = FontFace.parse(MemorySegment.ofArray(embeddedSfnt));
        assertTrue(reloaded.glyphCount() < face.glyphCount(), "Subset font must contain fewer glyphs than source");
        assertTrue(reloaded.glyphCount() >= 5, "Subset font must retain used glyphs plus .notdef");

        String cmap = new String(toUnicodeObj.decodedStream(), StandardCharsets.ISO_8859_1);
        assertTrue(cmap.contains("beginbfchar"));
        assertTrue(cmap.contains("<0048>"), "Missing 'H' mapping in ToUnicode CMap");
        assertTrue(cmap.contains("<0021>"), "Missing '!' mapping in ToUnicode CMap");

        // Verify outline fallback when embedSubsetFonts=false and syntheticBold=true.
        var boldRun = GlyphRun.of(fontId, 16f, GlyphOrientation.HORIZONTAL_0, gids, xs, ys,
                new Rect(0, -16, 60, 20), VariationCoordinates.DEFAULT, true, 0.2f);
        byte[] fallbackPdf = PDFDocument.create(PDFMetadata.EMPTY, new PDFExportOptions(true, false, false))
                .addPage(PageSize.A4, Color.WHITE, canvas -> canvas.drawGlyphRun(boldRun, 40f, 80f, Brush.solid(Color.BLACK)))
                .toByteArray(resources);
        var fallbackObjects = parseAndVerify(fallbackPdf);
        assertTrue(fallbackObjects.stream().noneMatch(o -> o.dict.contains("/Length1")),
                "Fallback outline export must not embed FontFile2");
    }

    /// Verifies image deduplication, premultiplied alpha un-premultiplication, SMask, and upright row ordering.
    @Test void imagesDeduplicationAndSoftMask() {
        var opaqueId = new ImageResourceId(1);
        var alphaId = new ImageResourceId(2);
        // 2x2 opaque RGBA: top-left red, top-right green, bottom-left blue, bottom-right white.
        byte[] opaqueBytes = {
                (byte) 255, 0, 0, (byte) 255, 0, (byte) 255, 0, (byte) 255,
                0, 0, (byte) 255, (byte) 255, (byte) 255, (byte) 255, (byte) 255, (byte) 255
        };
        // 1x1 premultiplied 50% alpha red: (128, 0, 0, 128) -> un-premultiplied (255, 0, 0).
        byte[] alphaBytes = {(byte) 128, 0, 0, (byte) 128};

        var opaqueData = new PDFImageData(MemorySegment.ofArray(opaqueBytes), 2, 2, 8, PDFPixelFormat.RGBA8_UNORM, false);
        var alphaData = new PDFImageData(MemorySegment.ofArray(alphaBytes), 1, 1, 4, PDFPixelFormat.RGBA8_UNORM, true);
        var resources = new PDFResources(PDFFontResolver.EMPTY, id -> id.equals(opaqueId) ? opaqueData
                : id.equals(alphaId) ? alphaData : null, PDFExternalSurfaceResolver.EMPTY);

        byte[] pdf = PDFDocument.create().addPage(PageSize.A4, Color.WHITE, canvas -> {
            canvas.drawImage(opaqueId, new Rect(10, 10, 40, 40));
            canvas.drawImage(opaqueId, new Rect(60, 10, 40, 40));
            canvas.drawImage(alphaId, new Rect(10, 60, 40, 40), null, ImageSampling.LINEAR, 0.9f);
        }).toByteArray(resources);

        var objects = parseAndVerify(pdf);
        var rgbImages = objects.stream().filter(o -> o.dict.contains("/Subtype /Image") && o.dict.contains("/DeviceRGB")).toList();
        var masks = objects.stream().filter(o -> o.dict.contains("/Subtype /Image") && o.dict.contains("/DeviceGray")).toList();
        assertEquals(2, rgbImages.size(), "Identical image drawn twice must be deduplicated");
        assertEquals(1, masks.size(), "Transparent image must emit one SMask");

        // Verify upright row order: row 0 pixel 0 is red, row 1 pixel 0 is blue.
        byte[] decodedOpaque = rgbImages.getFirst().decodedStream();
        assertEquals(255, decodedOpaque[0] & 0xff);
        assertEquals(0, decodedOpaque[1] & 0xff);
        assertEquals(0, decodedOpaque[6] & 0xff);
        assertEquals(255, decodedOpaque[8] & 0xff);

        // Verify un-premultiplied RGB for 50% red pixel.
        byte[] decodedAlphaRgb = rgbImages.get(1).decodedStream();
        assertEquals(255, decodedAlphaRgb[0] & 0xff);
        assertEquals(0, decodedAlphaRgb[1] & 0xff);
        assertEquals(0, decodedAlphaRgb[2] & 0xff);
    }

    /// Verifies multi-page auto-tiling and UTF-16BE BOM encoding for international document metadata.
    @Test void tiledPaginationAndUnicodeMetadata() {
        var dl = DisplayList.record(c -> {
            for (int y = 0; y < 2400; y += 200) {
                c.fillRect(new Rect(20, y, 760, 120), Brush.solid(Color.argb8(0xff3b82f6)));
            }
        });
        var scene = Scene.of(1, new Size(800, 2400), 1f, Color.WHITE, new DisplayListNode(1, Point.ZERO, dl));
        var meta = PDFMetadata.EMPTY
                .withTitle("Oruto 文档 日本語 العربية ᠮᠣᠩᠭᠣᠯ")
                .withAuthor("Oruto Team")
                .withCreationDate(Instant.parse("2026-12-25T12:00:00Z"));

        var doc = PDFDocument.create(meta).addTiledPages(scene, PageSize.A4, PageMargins.STANDARD);
        assertTrue(doc.pageCount() >= 2, "Tall 800x2400 scene must tile across multiple A4 pages");

        byte[] pdf = doc.toByteArray(PDFResources.EMPTY);
        var objects = parseAndVerify(pdf);
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("/Count " + doc.pageCount()));
        assertTrue(text.contains("/Title <FEFF"), "Non-ASCII title must use UTF-16BE BOM hex string");
        assertTrue(text.contains("/CreationDate (D:20261225120000Z)"));
        assertTrue(objects.stream().anyMatch(o -> o.dict.contains("/Type /Catalog")));
    }

    /// Verifies inset shadow ring, scroll viewport offset, nested blend reset, negative dash normalization,
    /// gradient stop padding, and per-run font eligibility when sharing a font resource ID.
    @Test void pdfEmissionRegressions() {
        FontFace face = buildTestTrueTypeFont();
        var fontId = new FontResourceId(9);
        int[] gids = {'A', 'B'};
        float[] xs = {0f, 10f}, ys = {0f, 0f};
        var normalRun = GlyphRun.of(fontId, 14f, GlyphOrientation.HORIZONTAL_0, gids, xs, ys, new Rect(0, -14, 20, 16));
        var boldRun = GlyphRun.of(fontId, 14f, GlyphOrientation.HORIZONTAL_0, gids, xs, ys,
                new Rect(0, -14, 20, 16), VariationCoordinates.DEFAULT, true, 0f);
        var resources = new PDFResources(id -> id.equals(fontId) ? face : null, PDFImageResolver.EMPTY,
                PDFExternalSurfaceResolver.EMPTY);

        var dl = DisplayList.record(c -> {
            c.drawShadow(RoundedRect.of(10, 10, 100, 50, 6f),
                    new Shadow(2, 2, 0, 4, Color.argb8(0x66000000), true));
            c.strokePath(Path.builder().addRect(new Rect(10, 80, 60, 20)).build(),
                    Stroke.width(2f).dashed(6f, 4f).dashOffset(-3f), Brush.solid(Color.BLACK));
            c.fillRect(new Rect(10, 120, 100, 20),
                    new LinearGradient(new Point(10, 120), new Point(110, 120),
                            List.of(new ColorStop(0.25f, Color.argb8(0xffff0000)),
                                    new ColorStop(0.75f, Color.argb8(0xff0000ff))),
                            GradientSpread.CLAMP, GradientInterpolation.LINEAR_SRGB));
            c.withLayer(LayerSpec.of(0.5f, BlendMode.MULTIPLY), outer ->
                    outer.withLayer(LayerSpec.of(0.5f, BlendMode.SRC_OVER), inner ->
                            inner.fillRect(new Rect(120, 10, 40, 40), Brush.solid(Color.BLACK))));
            c.drawGlyphRun(normalRun, 10, 170, Brush.solid(Color.BLACK));
            c.drawGlyphRun(boldRun, 10, 195, Brush.solid(Color.BLACK));
        });
        var scrolled = new org.glavo.oruto.scene.tree.ScrollNode(2, new Rect(50, 40, 200, 220), 10, 5,
                new DisplayListNode(1, Point.ZERO, dl));
        byte[] pdf = PDFDocument.create().addPage(Scene.of(1, new Size(300, 300), 1f, Color.WHITE, scrolled))
                .toByteArray(resources);
        var objects = parseAndVerify(pdf);
        String whole = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(whole.contains("/BM /Normal"), "Nested SRC_OVER inside MULTIPLY must emit /BM /Normal");
        assertTrue(whole.contains("/ca 0.25"), "Nested 0.5x0.5 layer opacity must compose to 0.25");
        assertTrue(whole.contains("/FunctionType 3"), "Unpadded linear-sRGB gradient must stitch padded [0, 1] stops");

        String content = objects.stream()
                .filter(o -> o.rawStream.length > 0 && !o.dict.contains("/Image") && !o.dict.contains("/Length1")
                        && !new String(o.decodedStream(), StandardCharsets.ISO_8859_1).contains("begincmap"))
                .map(o -> new String(o.decodedStream(), StandardCharsets.ISO_8859_1))
                .findFirst().orElseThrow();
        verifyContentStreamBalance(content);
        assertTrue(content.contains("1 0 0 1 40 35 cm"), "ScrollNode must offset by viewport origin minus scroll");
        assertTrue(content.contains("f*\n"), "Inset shadow must use even-odd ring fill");
        assertTrue(content.contains("[6 4] 7 d\n"), "Negative dash offset -3 over period 10 must normalize to 7");
        assertEquals(1, content.split("BT\n", -1).length - 1,
                "Synthetic bold run sharing fontId must fall back to outlines instead of embedded BT/ET");
    }

    /// Verifies Display P3 brushes and images emit a shared /CalRGB resource while pure sRGB keeps /DeviceRGB.
    @Test void displayP3CalRGBAndSRGBDeviceRGB() {
        byte[] srgbPdf = PDFDocument.create().addPage(PageSize.A4, Color.WHITE,
                canvas -> canvas.fillRect(new Rect(10, 10, 50, 50), Brush.solid(Color.srgb(1f, 0f, 0f))))
                .toByteArray(PDFResources.EMPTY);
        String srgbText = new String(srgbPdf, StandardCharsets.ISO_8859_1);
        assertFalse(srgbText.contains("/CalRGB"));
        assertFalse(srgbText.contains("/ColorSpace <<"));

        var p3ImageId = new ImageResourceId(42);
        var p3Data = new PDFImageData(MemorySegment.ofArray(new byte[]{(byte) 255, 0, 0, (byte) 255}),
                1, 1, 4, PDFPixelFormat.RGBA8_UNORM, false, org.glavo.oruto.base.color.ColorSpace.DISPLAY_P3);
        var resources = new PDFResources(PDFFontResolver.EMPTY, id -> id.equals(p3ImageId) ? p3Data : null,
                PDFExternalSurfaceResolver.EMPTY);
        byte[] p3Pdf = PDFDocument.create().addPage(PageSize.A4, Color.WHITE, canvas -> {
            canvas.fillRect(new Rect(10, 10, 50, 50),
                    Brush.solid(Color.of(org.glavo.oruto.base.color.ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f)));
            canvas.drawImage(p3ImageId, new Rect(70, 10, 40, 40));
            canvas.fillRect(new Rect(10, 70, 100, 20),
                    new LinearGradient(new Point(10, 70), new Point(110, 70),
                            List.of(new ColorStop(0f, Color.of(org.glavo.oruto.base.color.ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f)),
                                    new ColorStop(1f, Color.of(org.glavo.oruto.base.color.ColorSpace.DISPLAY_P3, 0f, 1f, 0f, 1f))),
                            GradientSpread.CLAMP, GradientInterpolation.SRGB));
            canvas.fillRect(new Rect(10, 100, 40, 20),
                    Brush.solid(Color.of(org.glavo.oruto.base.color.ColorSpace.REC2100_PQ, 0.58f, 0.58f, 0.58f, 1f)));
        }).toByteArray(resources);
        var objects = parseAndVerify(p3Pdf);
        String p3Text = new String(p3Pdf, StandardCharsets.ISO_8859_1);
        assertEquals(1, p3Text.split("\\[/CalRGB ", -1).length - 1, "Display P3 /CalRGB array must be shared once");
        assertTrue(p3Text.contains("/ColorSpace << /CSP3 "));
        String stream = objects.stream()
                .filter(o -> o.rawStream.length > 0 && !o.dict.contains("/Image") && !o.dict.contains("/Length1"))
                .map(o -> new String(o.decodedStream(), StandardCharsets.ISO_8859_1))
                .findFirst().orElseThrow();
        verifyContentStreamBalance(stream);
        assertTrue(stream.contains("/CSP3 cs 1 0 0 scn"));
    }
}
