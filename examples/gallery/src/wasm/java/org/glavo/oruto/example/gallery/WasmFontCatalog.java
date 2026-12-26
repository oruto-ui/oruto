package org.glavo.oruto.example.gallery;

import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmLocalFonts;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/// One authorized snapshot shared by startup, layout and the font picker.
@NotNullByDefault
final class WasmFontCatalog {
    /// Limits speculative reads when the system has no recognizable UI font.
    private static final int EXTRA_CANDIDATES = 4;
    /// Names for the picker, one per face.
    final @Unmodifiable List<String> families;
    /// Preferred upright face per normalized family.
    private final Map<String, WasmLocalFonts.Face> faces = new LinkedHashMap<>();
    /// Families already read for automatic matching, including unusable candidates.
    final Set<String> attempted = new HashSet<>();
    /// Successfully registered families.
    final Set<String> loaded = new HashSet<>();

    /// Collects metadata without opening any files.
    WasmFontCatalog(@Unmodifiable List<WasmLocalFonts.Face> entries) {
        families = entries.stream().map(WasmLocalFonts.Face::family).toList();
        for (var face : entries) {
            faces.merge(DemoFonts.familyKey(face.family()), face, (a, b) -> rank(a) <= rank(b) ? a : b);
        }
    }

    /// Prefers a regular upright face even when the browser lists bold or italic first.
    private static int rank(WasmLocalFonts.Face face) {
        return switch (face.style().strip().toLowerCase(Locale.ROOT)) {
            case "regular", "normal", "roman" -> 0;
            case "book", "medium", "standard" -> 1;
            default -> face.postScriptName().toLowerCase(Locale.ROOT).endsWith("-regular") ? 0 : 2;
        };
    }

    /// Looks up an authorized family by normalized key.
    @Nullable WasmLocalFonts.Face face(String key) {
        return faces.get(key);
    }

    /// Tries locale defaults first. Bound the last-resort search on machines with unfamiliar families.
    void loadPrimary(Locale locale, BiConsumer<String, FontFace> ready, Runnable unavailable) {
        var candidates = new LinkedHashSet<String>();
        for (var family : SystemFontCatalog.genericFamilies("system-ui", locale)) {
            candidates.add(DemoFonts.familyKey(family));
        }
        candidates.addAll(List.of("roboto", "ubuntu", "open sans", "helvetica", "tahoma", "verdana"));
        int additional = 0;
        for (var key : faces.keySet()) {
            if (key.isBlank() || key.replace(" ", "").equals("lastresort") || key.contains("emoji")
                    || DemoFonts.isSymbolFont(key)) continue;
            if (candidates.add(key) && ++additional == EXTRA_CANDIDATES) break;
        }
        candidates.retainAll(faces.keySet());
        loadNext(candidates.iterator(), ready, unavailable);
    }

    /// Opens one file at a time and stops as soon as basic UI labels can be rendered.
    private void loadNext(Iterator<String> candidates, BiConsumer<String, FontFace> ready, Runnable unavailable) {
        if (!candidates.hasNext()) {
            unavailable.run();
            return;
        }
        String key = candidates.next();
        var source = Objects.requireNonNull(faces.get(key));
        attempted.add(key);
        Runnable next = () -> loadNext(candidates, ready, unavailable);
        source.load(bytes -> {
            FontFace face;
            boolean readable;
            try {
                face = DemoFonts.localFace(source.postScriptName(), bytes);
                readable = "Oruto Gallery 0123456789".chars().allMatch(cp -> face.glyphId(cp) != 0);
            } catch (RuntimeException _) {
                next.run();
                return;
            }
            if (!readable) {
                next.run();
                return;
            }
            loaded.add(key);
            ready.accept(source.family().strip(), face);
        }, next);
    }
}
