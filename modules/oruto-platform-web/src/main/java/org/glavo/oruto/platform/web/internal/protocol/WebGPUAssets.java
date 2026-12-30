package org.glavo.oruto.platform.web.internal.protocol;

import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import org.glavo.oruto.spi.gpu.GPUPipelineKind;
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
import java.util.Map;

/// Generates browser GPU resources on the build JVM.
@NotNullByDefault
public final class WebGPUAssets {
    /// No instances.
    private WebGPUAssets() {}

    /// Shares the pipeline order across streamed and local clients.
    public static @Unmodifiable List<String> entryNames() {
        var entries = OrutoUIShaders.compileBundle().entries();
        var names = new ArrayList<String>();
        for (var kind : GPUPipelineKind.values()) {
            if (kind == GPUPipelineKind.GLYPH_LCD) continue;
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

    /// ESSL 300 sources for the requested UI pipelines.
    public static @Unmodifiable Map<String, String> essl(List<String> names) {
        var sources = new LinkedHashMap<String, String>();
        for (var name : names) sources.put(name, OrutoUIShaders.essl300Source(name));
        return java.util.Collections.unmodifiableMap(sources);
    }

    /// ESSL 300 sources for depth-tested meshes.
    public static @Unmodifiable Map<String, String> essl3D() {
        var sources = new LinkedHashMap<String, String>();
        for (var name : List.of(Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT,
                Oruto3DShaders.VS_UNLIT, Oruto3DShaders.FS_UNLIT)) {
            sources.put(name, Oruto3DShaders.essl300Source(name));
        }
        return java.util.Collections.unmodifiableMap(sources);
    }

    /// Writes each interpreter and its separately loadable shader bundle.
    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected one output directory");
        var output = Files.createDirectories(Path.of(args[0]));
        for (var file : List.of("webgpu.js", "webgl2.js")) {
            try (var js = WebGPUAssets.class.getResourceAsStream("/org/glavo/oruto/platform/web/client/" + file)) {
                if (js == null) throw new IOException("Missing browser renderer " + file);
                Files.copy(js, output.resolve(file), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        var names = entryNames();
        var init = new LinkedHashMap<String, Object>();
        init.put("wgsl", OrutoUIShaders.wgslSource());
        init.put("wgsl3d", Oruto3DShaders.wgslSource());
        init.put("entryNames", names);
        Files.writeString(output.resolve("oruto-shaders.json"), JSONCodec.stringify(init));
        var gl = new LinkedHashMap<String, Object>();
        gl.put("essl", essl(names));
        gl.put("essl3d", essl3D());
        gl.put("entryNames", names);
        Files.writeString(output.resolve("oruto-webgl2-shaders.json"), JSONCodec.stringify(gl));
    }
}
