package org.glavo.oruto.platform.web.internal.protocol;

import org.glavo.oruto.shader.ui.Oruto3dShaders;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import org.glavo.oruto.spi.gpu.GpuPipelineKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/// Generates the browser-local WebGPU resources on the build JVM.
@NotNullByDefault
public final class WebGpuAssets {
    /// No instances.
    private WebGpuAssets() {}

    /// Shares the pipeline order across streamed and local clients.
    public static @Unmodifiable List<String> entryNames() {
        var entries = OrutoUiShaders.compileBundle().entries();
        var names = new ArrayList<String>();
        for (var kind : GpuPipelineKind.values()) {
            if (kind == GpuPipelineKind.GLYPH_LCD) continue;
            // WebGpuRenderer indexes each vertex/fragment pair by the pipeline ordinal.
            if (names.size() != 2 * kind.ordinal()) {
                throw new IllegalStateException("Non-contiguous WebGPU pipeline at " + kind);
            }
            var suffix = kind.name().toLowerCase(Locale.ROOT);
            for (var prefix : List.of("vs_", "ps_")) {
                var name = prefix + suffix;
                if (!entries.containsKey(name)) throw new IllegalStateException("Missing shader entry " + name);
                names.add(name);
            }
        }
        return List.copyOf(names);
    }

    /// Writes the renderer module and its matching initialization data to one directory.
    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected one output directory");
        var output = Files.createDirectories(Path.of(args[0]));
        try (var js = WebGpuAssets.class.getResourceAsStream("/org/glavo/oruto/platform/web/client/webgpu.js")) {
            if (js == null) throw new IOException("Missing WebGPU renderer module");
            Files.copy(js, output.resolve("webgpu.js"), StandardCopyOption.REPLACE_EXISTING);
        }
        var init = new LinkedHashMap<String, Object>();
        init.put("wgsl", OrutoUiShaders.wgslSource());
        init.put("wgsl3d", Oruto3dShaders.wgslSource());
        init.put("entryNames", entryNames());
        Files.writeString(output.resolve("oruto-shaders.json"), JsonCodec.stringify(init));
    }
}
