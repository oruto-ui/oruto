package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import java.lang.foreign.Arena;
import java.util.*;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.harfbuzz.*;
import static org.lwjgl.util.harfbuzz.HarfBuzz.*;

/// Independent OpenType shaping for one decoded face.
@NotNullByDefault
public final class HarfBuzzShapingOracle implements AutoCloseable {
    /// HarfBuzz retains the blob through the font and face.
    private final long font;

    /// Creates a native-owned copy so no Java buffer escapes its lifetime.
    public HarfBuzzShapingOracle(FontCollection fonts) {
        var data = DecodedFont.bytes(fonts);
        try (var arena = Arena.ofConfined()) {
            var direct = arena.allocate(data.byteSize()).copyFrom(data).asByteBuffer();
            long blob = hb_blob_create(direct, HB_MEMORY_MODE_DUPLICATE, 0, null);
            long face = hb_face_create(blob, 0);
            hb_blob_destroy(blob);
            font = hb_font_create(face);
            hb_face_destroy(face);
            OpenType.hb_ot_font_set_funcs(font);
        }
    }

    /// Resolves PostScript names for upstream expectations.
    public int glyphId(String name) {
        try (var stack = MemoryStack.stackPush()) {
            var id = stack.mallocInt(1);
            if (!hb_font_get_glyph_from_name(font, name, id)) throw new IllegalArgumentException(name);
            return id.get(0);
        }
    }

    /// Returns the full position tuple for each visual glyph.
    public @Unmodifiable List<ShapedGlyph> shape(ShapeCase run) {
        long buffer = hb_buffer_create();
        try (var stack = MemoryStack.stackPush()) {
            var axes = hb_variation_t.calloc(run.variations().size(), stack);
            for (var axis : run.variations()) {
                var spec = axis.tag().toAscii() + "=" + axis.value();
                if (!hb_variation_from_string(spec, axes.get())) throw new IllegalArgumentException(spec);
            }
            hb_font_set_variations(font, axes.flip());
            var features = hb_feature_t.calloc(run.features().size(), stack);
            for (var feature : run.features()) {
                var spec = feature.tag().toAscii() + "=" + feature.value();
                if (!hb_feature_from_string(spec, features.get())) throw new IllegalArgumentException(spec);
            }
            var cps = run.text().codePoints().toArray();
            if (run.removeIgnorables()) hb_buffer_set_flags(buffer, HB_BUFFER_FLAG_REMOVE_DEFAULT_IGNORABLES);
            hb_buffer_add_codepoints(buffer, stack.ints(cps), 0, cps.length);
            hb_buffer_set_direction(buffer, hb_direction_from_string(run.direction()));
            hb_buffer_set_script(buffer, hb_script_from_string(run.script()));
            hb_buffer_set_language(buffer, hb_language_from_string(run.language()));
            hb_shape(font, buffer, features.flip());
            var result = new ArrayList<ShapedGlyph>();
            if (hb_buffer_get_length(buffer) != 0) {
                var ids = Objects.requireNonNull(hb_buffer_get_glyph_infos(buffer));
                var pos = Objects.requireNonNull(hb_buffer_get_glyph_positions(buffer));
                for (int i = 0; i < ids.remaining(); i++) {
                    var info = ids.get(i);
                    var p = pos.get(i);
                    result.add(new ShapedGlyph(info.codepoint(), info.cluster(),
                            p.x_advance(), p.y_advance(), p.x_offset(), p.y_offset()));
                }
            }
            return List.copyOf(result);
        } finally {
            hb_buffer_destroy(buffer);
        }
    }

    /// Releases the font and its retained face.
    @Override public void close() { hb_font_destroy(font); }
}
