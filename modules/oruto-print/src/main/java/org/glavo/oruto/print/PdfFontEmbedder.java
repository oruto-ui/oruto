package org.glavo.oruto.print;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.FontSubsetter;
import org.glavo.oruto.font.SubsetOptions;
import org.glavo.oruto.font.SubsetResult;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Collects glyph usage across pages, subsets eligible TrueType faces, and embeds PDF Type 0 fonts.
@NotNullByDefault
final class PdfFontEmbedder {
    /// Embedded subset font metadata referenced while emitting page content streams.
    @NotNullByDefault
    static final class EmbeddedFont {
        /// PDF resource name (e.g., {@code F1}).
        final String resourceName;
        /// Indirect object ID of the Type 0 font dictionary.
        final int objectId;
        /// Mapping from original font glyph ID to dense subset CID/GID.
        final Map<Integer, Integer> oldToNew;

        /// Stores embedded font metadata.
        EmbeddedFont(String resourceName, int objectId, Map<Integer, Integer> oldToNew) {
            this.resourceName = resourceName;
            this.objectId = objectId;
            this.oldToNew = oldToNew;
        }
    }

    /// Pending glyph collection for one font resource ID.
    @NotNullByDefault
    private static final class PendingFont {
        final FontFace face;
        final Set<Integer> glyphIds = new TreeSet<>();

        PendingFont(FontFace face) {
            this.face = face;
        }
    }

    /// Font resolver supplied by the caller.
    private final PdfFontResolver resolver;
    /// Export options controlling subset embedding and license override.
    private final PdfExportOptions options;
    /// Collected glyph IDs per eligible font resource ID.
    private final Map<FontResourceId, PendingFont> pending = new LinkedHashMap<>();
    /// Completed embedded fonts keyed by resource ID.
    private final Map<FontResourceId, EmbeddedFont> embedded = new LinkedHashMap<>();

    /// Optional vector artwork supplied by the application.
    final org.glavo.oruto.scene.GlyphColorResolver glyphs;

    /// Creates a collector/embedder using the caller's font resolver and options.
    PdfFontEmbedder(PdfResources resources, PdfExportOptions options) {
        this.resolver = resources.fonts();
        glyphs = resources.glyphs();
        this.options = options;
    }

    /// Checks whether a glyph run may use an embedded subset TrueType font.
    boolean isRunEligible(GlyphRun run, @Nullable FontFace face) {
        if (!options.embedSubsetFonts() || face == null) return false;
        if (!run.variations().isDefault() || run.syntheticBold()) return false;
        if (!face.hasTrueTypeOutlines()) return false;
        var license = face.embeddingLicense();
        if (!license.isSubsettingAllowed() || license.isBitmapOnly()) return false;
        return !license.isRestrictedLicense() || options.allowRestrictedLicenseForPreview();
    }

    /// Checks whether an individual glyph requires color artwork/bitmap fallback instead of monochrome Type 0 text.
    boolean isColorGlyph(FontFace face, int glyphId, float fontSize) {
        if (face.hasColorGlyph(glyphId)) return true;
        if (glyphs != org.glavo.oruto.scene.GlyphColorResolver.EMPTY && face.hasSvgGlyph(glyphId)) return true;
        return face.hasBitmapStrikes() && face.findBitmapGlyph(glyphId, fontSize) != null;
    }

    /// Records all eligible monochrome glyphs from a glyph run during Pass 1.
    void recordRun(GlyphRun run) {
        @Nullable FontFace face = resolver.resolve(run.fontId());
        if (!isRunEligible(run, face)) return;
        FontFace nonNullFace = face;
        var entry = pending.computeIfAbsent(run.fontId(), id -> new PendingFont(nonNullFace));
        for (int i = 0; i < run.glyphCount(); i++) {
            int gid = run.glyphId(i);
            if (gid >= 0 && gid < nonNullFace.glyphCount() && !isColorGlyph(nonNullFace, gid, run.fontSize())) {
                entry.glyphIds.add(gid);
            }
        }
    }

    /// Subsets every collected font face and writes its PDF Type 0, CIDFontType2, descriptor, stream, and ToUnicode objects.
    void embedAll(PdfObjectWriter writer) throws IOException {
        int index = 0;
        for (var entry : pending.entrySet()) {
            var pf = entry.getValue();
            if (pf.glyphIds.isEmpty()) continue;
            var gidToCp = pf.face.unicodeMappingsForGlyphs(pf.glyphIds);
            var cpToGid = new HashMap<Integer, Integer>();
            for (var mapping : gidToCp.entrySet()) {
                cpToGid.putIfAbsent(mapping.getValue(), mapping.getKey());
            }
            var subsetOpts = new SubsetOptions(true, true, false, options.allowRestrictedLicenseForPreview());
            SubsetResult subset;
            try {
                subset = FontSubsetter.subsetGlyphIds(pf.face, pf.glyphIds, cpToGid, subsetOpts);
            } catch (RuntimeException ex) {
                // Unsupported or malformed font tables gracefully fall back to vector outlines during Pass 2.
                continue;
            }
            index++;
            String resourceName = "F" + index;
            String tag = subsetTag(index);
            @Nullable String rawName = pf.face.postScriptName();
            if (rawName == null || rawName.isBlank()) rawName = pf.face.familyName();
            String baseFont = tag + "+" + PdfObjectWriter.sanitizeName(rawName == null ? "OrutoFont" : rawName);

            byte[] sfnt = subset.sfntBytes();
            int fontFileId = writer.addStream("/Length1 " + sfnt.length, sfnt);

            var m = pf.face.metrics();
            float scale = 1000f / m.unitsPerEm();
            var bbox = m.boundingBox();
            int flags = 4 | (pf.face.style().italic() ? 64 : 0) | (pf.face.style().monospace() ? 1 : 0);
            int capHeight = m.capHeight() > 0 ? Math.round(m.capHeight() * scale) : Math.round(m.ascent() * 0.72f * scale);
            int stemV = pf.face.style().weightClass() >= 600 ? 120 : 80;
            int italicAngle = pf.face.style().italic() ? -12 : 0;

            String descriptor = "<< /Type /FontDescriptor /FontName /" + baseFont
                    + " /Flags " + flags
                    + " /FontBBox [" + PdfObjectWriter.num(bbox.x() * scale) + " "
                    + PdfObjectWriter.num(bbox.y() * scale) + " "
                    + PdfObjectWriter.num(bbox.maxX() * scale) + " "
                    + PdfObjectWriter.num(bbox.maxY() * scale) + "]"
                    + " /ItalicAngle " + italicAngle
                    + " /Ascent " + Math.round(m.ascent() * scale)
                    + " /Descent " + Math.round(m.descent() * scale)
                    + " /CapHeight " + capHeight
                    + " /StemV " + stemV
                    + " /FontFile2 " + PdfObjectWriter.ref(fontFileId) + " >>";
            int descriptorId = writer.addObject(descriptor);

            String widths = buildWidthsArray(pf.face, subset.oldToNewGlyphId(), scale);
            String cidFont = "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /" + baseFont
                    + " /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >>"
                    + " /FontDescriptor " + PdfObjectWriter.ref(descriptorId)
                    + " /CIDToGIDMap /Identity"
                    + " /DW 1000"
                    + (widths.isEmpty() ? "" : " /W [" + widths + "]")
                    + " >>";
            int cidFontId = writer.addObject(cidFont);

            byte[] cmapBytes = buildToUnicodeCmap(subset.oldToNewGlyphId(), gidToCp);
            int toUnicodeId = writer.addStream("", cmapBytes);

            String type0 = "<< /Type /Font /Subtype /Type0 /BaseFont /" + baseFont
                    + " /Encoding /Identity-H"
                    + " /DescendantFonts [" + PdfObjectWriter.ref(cidFontId) + "]"
                    + " /ToUnicode " + PdfObjectWriter.ref(toUnicodeId) + " >>";
            int type0Id = writer.addObject(type0);

            embedded.put(entry.getKey(), new EmbeddedFont(resourceName, type0Id, subset.oldToNewGlyphId()));
        }
    }

    /// Looks up the embedded Type 0 font metadata for a resource ID, or null if falling back to outlines.
    @Nullable EmbeddedFont find(FontResourceId id) {
        return embedded.get(id);
    }

    /// Resolves a font face for outline or color fallback rendering.
    @Nullable FontFace resolveFace(FontResourceId id) {
        return resolver.resolve(id);
    }

    /// Formats the CIDFont {@code /W} array using per-glyph scaled advances.
    private static String buildWidthsArray(FontFace face, Map<Integer, Integer> oldToNew, float scale) {
        var byNew = new TreeMap<Integer, Integer>();
        for (var entry : oldToNew.entrySet()) {
            int width = Math.round(face.horizontalAdvance(entry.getKey()) * scale);
            byNew.put(entry.getValue(), width);
        }
        var sb = new StringBuilder();
        var iter = byNew.entrySet().iterator();
        while (iter.hasNext()) {
            var e = iter.next();
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(e.getKey()).append(" [").append(e.getValue()).append(']');
        }
        return sb.toString();
    }

    /// Builds an Adobe ToUnicode CMap stream mapping subset CIDs back to UTF-16BE Unicode scalars.
    private static byte[] buildToUnicodeCmap(Map<Integer, Integer> oldToNew, Map<Integer, Integer> oldToCp) {
        var mappings = new TreeMap<Integer, Integer>();
        for (var entry : oldToNew.entrySet()) {
            @Nullable Integer cp = oldToCp.get(entry.getKey());
            if (cp != null && cp >= 0) {
                mappings.put(entry.getValue(), cp);
            }
        }
        var sb = new StringBuilder(256 + mappings.size() * 20);
        sb.append("/CIDInit /ProcSet findresource begin\n");
        sb.append("12 dict begin\n");
        sb.append("begincmap\n");
        sb.append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n");
        sb.append("/CMapName /Adobe-Identity-UCS def\n");
        sb.append("/CMapType 2 def\n");
        sb.append("1 begincodespacerange\n");
        sb.append("<0000> <FFFF>\n");
        sb.append("endcodespacerange\n");

        List<Map.Entry<Integer, Integer>> entries = new ArrayList<>(mappings.entrySet());
        for (int start = 0; start < entries.size(); start += 100) {
            int end = Math.min(start + 100, entries.size());
            sb.append(end - start).append(" beginbfchar\n");
            for (int i = start; i < end; i++) {
                var e = entries.get(i);
                sb.append(String.format(Locale.ROOT, "<%04X> <", e.getKey() & 0xffff));
                appendUtf16Hex(sb, e.getValue());
                sb.append(">\n");
            }
            sb.append("endbfchar\n");
        }
        sb.append("endcmap\n");
        sb.append("CMapName currentdict /CMap defineresource pop\n");
        sb.append("end\n");
        sb.append("end\n");
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    /// Encodes a Unicode scalar value as 4 hex digits (BMP) or an 8-digit UTF-16BE surrogate pair.
    private static void appendUtf16Hex(StringBuilder sb, int codepoint) {
        if (codepoint <= 0xffff) {
            sb.append(String.format(Locale.ROOT, "%04X", codepoint));
        } else {
            int u = codepoint - 0x10000;
            int high = 0xd800 + (u >>> 10);
            int low = 0xdc00 + (u & 0x3ff);
            sb.append(String.format(Locale.ROOT, "%04X%04X", high, low));
        }
    }

    /// Generates a deterministic 6-uppercase-letter PDF subset prefix tag.
    private static String subsetTag(int index) {
        char[] chars = new char[6];
        int n = Math.max(0, index - 1);
        for (int i = 5; i >= 0; i--) {
            chars[i] = (char) ('A' + (n % 26));
            n /= 26;
        }
        return new String(chars);
    }
}
