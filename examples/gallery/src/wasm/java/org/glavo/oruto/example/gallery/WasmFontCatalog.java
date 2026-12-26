package org.glavo.oruto.example.gallery;

import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmFontPolicy;
import org.glavo.oruto.platform.wasm.WasmLocalFonts;
import org.glavo.oruto.platform.wasm.WasmResources;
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
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/// Browser and application faces shared by startup, layout and the font picker.
@NotNullByDefault
final class WasmFontCatalog {
    /// Limits speculative reads when the system has no recognizable UI font.
    private static final int EXTRA_CANDIDATES = 4;
    /// Primary application font with Latin and Mongolian coverage.
    private static final Source PRIMARY = new Source("Noto Sans Mongolian", "NotoSansMongolian-Regular", null);
    /// Optional last-resort faces for the gallery's translated content and examples.
    private static final @Unmodifiable List<Source> BUNDLED = List.of(PRIMARY,
            new Source("Gallery Sans CJK", "GallerySansCJK-Regular", null),
            new Source("Gallery Sans Arabic", "GallerySansArabic-Regular", null),
            new Source("Gallery Emoji", "GalleryEmoji-Regular", null));

    /// A local handle or a file in the application's fonts directory.
    @NotNullByDefault
    record Source(String family, String postScriptName, WasmLocalFonts.@Nullable Face local) {
        /// Reads only when the family is needed for rendering or explicitly selected.
        void load(Consumer<byte[]> ready, Runnable unavailable) {
            if (local != null) local.load(ready, unavailable);
            else WasmResources.fetch("fonts/" + postScriptName + ".ttf", ready, _ -> unavailable.run());
        }
    }

    /// Controls which sources may be opened.
    final WasmFontPolicy policy;
    /// Preferred upright source per normalized family.
    private final Map<String, Source> faces = new LinkedHashMap<>();
    /// All authorized names including duplicate styles, without opening their files.
    private @Unmodifiable List<String> localFamilies = List.of();
    /// Families already read for automatic matching, including unusable candidates.
    final Set<String> attempted = new HashSet<>();
    /// Successfully registered families.
    final Set<String> loaded = new HashSet<>();

    /// Makes application families discoverable before any bytes are read.
    WasmFontCatalog(WasmFontPolicy policy) {
        this.policy = policy;
        if (policy.allowsBundledFonts()) {
            for (var source : BUNDLED) faces.put(DemoFonts.familyKey(source.family()), source);
        }
    }

    /// Adds an authorized snapshot, preferring local designs over packaged names.
    void install(@Unmodifiable List<WasmLocalFonts.Face> entries) {
        if (!policy.allowsSystemFonts()) throw new IllegalStateException("System fonts disabled");
        localFamilies = entries.stream().map(WasmLocalFonts.Face::family).toList();
        for (var face : entries) {
            String family = face.family().strip();
            var source = new Source(family, face.postScriptName(), face);
            faces.merge(DemoFonts.familyKey(family), source, (a, b) ->
                    a.local() != null && rank(a.local()) <= rank(face) ? a : b);
        }
    }

    /// Whether a picker can offer to enable system fonts without blocking startup.
    boolean canRequestAccess() {
        return policy == WasmFontPolicy.SYSTEM_PREFERRED && localFamilies.isEmpty() && WasmLocalFonts.isSupported();
    }

    /// Publishes the available names without eagerly registering every file.
    void publish(DemoFonts fonts) {
        if (policy.allowsBundledFonts()) fonts.installBundledFamilies(BUNDLED.stream().map(Source::family).toList());
        fonts.installLocalFamilies(localFamilies);
    }

    /// Prefers a regular upright face even when the browser lists bold or italic first.
    private static int rank(WasmLocalFonts.Face face) {
        return switch (face.style().strip().toLowerCase(Locale.ROOT)) {
            case "regular", "normal", "roman" -> 0;
            case "book", "medium", "standard" -> 1;
            default -> face.postScriptName().toLowerCase(Locale.ROOT).endsWith("-regular") ? 0 : 2;
        };
    }

    /// Looks up a system or bundled family by normalized key.
    @Nullable Source face(String key) {
        return faces.get(key);
    }

    /// Tries locale defaults first. Bound the last-resort search on machines with unfamiliar families.
    void loadPrimary(Locale locale, BiConsumer<String, FontFace> ready, Runnable unavailable) {
        var candidates = new LinkedHashSet<Source>();
        if (!localFamilies.isEmpty()) {
            var defaults = new LinkedHashSet<>(SystemFontCatalog.genericFamilies("system-ui", locale));
            defaults.addAll(List.of("Roboto", "Ubuntu", "Open Sans", "Helvetica", "Tahoma", "Verdana"));
            for (var family : defaults) {
                @Nullable var source = face(DemoFonts.familyKey(family));
                if (source != null && source.local() != null) candidates.add(source);
            }
            int additional = 0;
            for (var entry : faces.entrySet()) {
                var key = entry.getKey();
                if (entry.getValue().local() == null || key.isBlank() || key.replace(" ", "").equals("lastresort")
                        || key.contains("emoji") || DemoFonts.isSymbolFont(key)) continue;
                if (candidates.add(entry.getValue()) && ++additional == EXTRA_CANDIDATES) break;
            }
        }
        if (policy.allowsBundledFonts()) candidates.add(PRIMARY);
        loadNext(candidates.iterator(), ready, unavailable);
    }

    /// Opens one file at a time and stops as soon as basic UI labels can be rendered.
    private void loadNext(Iterator<Source> candidates, BiConsumer<String, FontFace> ready, Runnable unavailable) {
        if (!candidates.hasNext()) {
            unavailable.run();
            return;
        }
        var source = candidates.next();
        String key = DemoFonts.familyKey(source.family());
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
