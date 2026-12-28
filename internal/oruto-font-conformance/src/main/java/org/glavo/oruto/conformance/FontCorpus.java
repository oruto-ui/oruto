package org.glavo.oruto.conformance;

import java.io.IOException;
import org.glavo.oruto.font.*;
import java.nio.file.*;
import java.util.*;
import org.jetbrains.annotations.*;

/// Bundled resources and optional local font directories.
@NotNullByDefault
public final class FontCorpus {
    /// Names retained for reproducible diagnostics.
    public static final @Unmodifiable List<String> BUNDLED = List.of("slice.ttf", "triplets.ttf",
            "slice.woff", "slice.woff2", "collection.woff2", "GallerySansCJK-Regular.ttf",
            "GallerySansArabic-Regular.ttf", "GalleryEmoji-Regular.ttf", "NotoSansMongolian-Regular.ttf");

    /// No instances.
    private FontCorpus() {}

    /// Reads a resource name or an absolute corpus path.
    public static byte[] read(String name) throws IOException {
        if (Path.of(name).isAbsolute()) return Files.readAllBytes(Path.of(name));
        try (var stream = FontCorpus.class.getResourceAsStream("/fonts/" + name)) {
            if (stream == null) throw new NoSuchFileException(name);
            return stream.readAllBytes();
        }
    }

    /// Additional paths in stable order, without following directory symlinks.
    public static @Unmodifiable List<String> external() throws IOException {
        return FontCorpusDiscovery.discover();
    }

    /// Axis endpoints and the first non-default named design, deduplicated in axis order.
    public static @Unmodifiable List<@Unmodifiable List<VariationSetting>> probes(FontFace face) {
        var axes = face.variationAxes();
        var probes = new LinkedHashSet<List<VariationSetting>>();
        for (var axis : axes) {
            float end = axis.defaultValue() == axis.maxValue() ? axis.minValue() : axis.maxValue();
            probes.add(List.of(new VariationSetting(axis.tag(), end)));
        }
        for (var instance : face.namedInstances()) {
            var settings = new ArrayList<VariationSetting>();
            var coordinates = instance.coordinates();
            for (int i = 0; i < axes.size(); i++) {
                var axis = axes.get(i);
                if (coordinates[i] != axis.defaultValue()) settings.add(new VariationSetting(axis.tag(), coordinates[i]));
            }
            if (!settings.isEmpty() && probes.add(List.copyOf(settings))) break;
        }
        return List.copyOf(probes);
    }
}
