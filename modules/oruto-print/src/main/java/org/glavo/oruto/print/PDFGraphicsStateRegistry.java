package org.glavo.oruto.print;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorMapping;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.scene.BlendMode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Document-scoped PDF ExtGState deduplication, blend mode mapping, color conversion, and state emission helpers.
@NotNullByDefault
final class PDFGraphicsStateRegistry {
    /// Graphics state key deduplicating opacity and blend mode combinations.
    @NotNullByDefault
    private record GsKey(int fillAlpha1000, int strokeAlpha1000, String blendMode) {}

    /// Writer owning generated ExtGState indirect objects.
    private final PDFObjectWriter writer;
    /// Image encoder providing the shared Display P3 `/CalRGB` color space object.
    private final PDFImageEncoder images;
    /// Cached ExtGState indirect object IDs keyed by quantized state.
    private final Map<GsKey, Integer> gsObjects = new LinkedHashMap<>();
    /// Cached ExtGState resource names keyed by quantized state.
    private final Map<GsKey, String> gsNames = new LinkedHashMap<>();

    /// Creates a registry backed by the document's object writer and image encoder.
    PDFGraphicsStateRegistry(PDFObjectWriter writer, PDFImageEncoder images) {
        this.writer = writer;
        this.images = images;
    }

    /// Returns a cached ExtGState resource name and registers its indirect object ID on the active page.
    String extGState(float fillAlpha, float strokeAlpha, String blendMode, Map<String, Integer> pageGs) {
        int ca = Math.clamp(Math.round(fillAlpha * 1000f), 0, 1000);
        int cap = Math.clamp(Math.round(strokeAlpha * 1000f), 0, 1000);
        var key = new GsKey(ca, cap, blendMode);
        @Nullable String name = gsNames.get(key);
        if (name == null) {
            name = "GS" + (gsNames.size() + 1);
            String body = "<< /Type /ExtGState /ca " + PDFObjectWriter.num(ca / 1000.0)
                    + " /CA " + PDFObjectWriter.num(cap / 1000.0)
                    + " /BM /" + blendMode + " >>";
            try {
                int id = writer.addObject(body);
                gsNames.put(key, name);
                gsObjects.put(key, id);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
        pageGs.put(name, gsObjects.get(key));
        return name;
    }

    /// Returns a cached Display P3 `/CalRGB` color space resource name and registers it on the active page.
    String displayP3ColorSpace(Map<String, Integer> pageColorSpaces) {
        try {
            int id = images.displayP3ColorSpace(writer);
            pageColorSpaces.put(PDFImageEncoder.DISPLAY_P3_RESOURCE_NAME, id);
            return PDFImageEncoder.DISPLAY_P3_RESOURCE_NAME;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Emits fill color (preserving Display P3 via `/CalRGB`) and optional per-brush alpha ExtGState.
    void emitSolidFillState(StringBuilder out, Color color, float extraAlpha,
                            float currentAlpha, String currentBlendMode,
                            Map<String, Integer> pageColorSpaces, Map<String, Integer> pageExtGStates) {
        if (color.space() == ColorSpace.DISPLAY_P3) {
            String cs = displayP3ColorSpace(pageColorSpaces);
            out.append('/').append(cs).append(" cs ").append(rgbTriplet(color)).append(" scn\n");
        } else {
            var srgb = toPDFColor(color, false);
            out.append(rgbTriplet(srgb)).append(" rg\n");
        }
        float a = Math.clamp(color.alpha() * extraAlpha, 0f, 1f);
        if (a < 1f) {
            String gs = extGState(currentAlpha * a, currentAlpha, currentBlendMode, pageExtGStates);
            out.append('/').append(gs).append(" gs\n");
        }
    }

    /// Emits stroke color (preserving Display P3 via `/CalRGB`), line width, and optional per-brush alpha ExtGState.
    void emitSolidStrokeState(StringBuilder out, Color color, float strokeWidth,
                              float currentAlpha, String currentBlendMode,
                              Map<String, Integer> pageColorSpaces, Map<String, Integer> pageExtGStates) {
        out.append(PDFObjectWriter.num(strokeWidth)).append(" w ");
        if (color.space() == ColorSpace.DISPLAY_P3) {
            String cs = displayP3ColorSpace(pageColorSpaces);
            out.append('/').append(cs).append(" CS ").append(rgbTriplet(color)).append(" SCN\n");
        } else {
            var srgb = toPDFColor(color, false);
            out.append(rgbTriplet(srgb)).append(" RG\n");
        }
        float a = Math.clamp(color.alpha(), 0f, 1f);
        if (a < 1f) {
            String gs = extGState(currentAlpha, currentAlpha * a, currentBlendMode, pageExtGStates);
            out.append('/').append(gs).append(" gs\n");
        }
    }

    /// Maps Oruto blend modes onto PDF 1.7 standard blend mode names.
    static String mapBlendMode(BlendMode mode) {
        return switch (mode) {
            case MULTIPLY -> "Multiply";
            case SCREEN -> "Screen";
            case OVERLAY -> "Overlay";
            case DARKEN -> "Darken";
            case LIGHTEN -> "Lighten";
            default -> "Normal";
        };
    }

    /// Converts a color to PDF sRGB or Display P3, tone-mapping HDR encodings safely instead of throwing.
    static Color toPDFColor(Color color, boolean displayP3) {
        if (displayP3) {
            if (color.space() == ColorSpace.DISPLAY_P3) return color;
            return color.toDisplayP3();
        }
        if (color.space().isHDR()) {
            Color lin = color.toExtendedLinearSRGB();
            float[] mapped = new float[3];
            ColorMapping.encodeExtendedLinearToTarget(lin.c0(), lin.c1(), lin.c2(), ColorSpace.SRGB,
                    1.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED, mapped, 0);
            return Color.srgb(mapped[0], mapped[1], mapped[2], color.alpha());
        }
        return color.toSRGB();
    }

    /// Formats a clamped RGB triplet for PDF color operators.
    static String rgbTriplet(Color rgb) {
        return PDFObjectWriter.num(Math.clamp(rgb.c0(), 0f, 1f)) + " "
                + PDFObjectWriter.num(Math.clamp(rgb.c1(), 0f, 1f)) + " "
                + PDFObjectWriter.num(Math.clamp(rgb.c2(), 0f, 1f));
    }
}
