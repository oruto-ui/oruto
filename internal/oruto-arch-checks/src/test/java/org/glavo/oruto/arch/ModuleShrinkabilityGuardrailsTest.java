package org.glavo.oruto.arch;

import java.io.File;
import java.io.IOException;
import java.lang.module.ModuleDescriptor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Enforces transitive JPMS deployment-profile shrinkability closures across all core modules.
@NotNullByDefault
final class ModuleShrinkabilityGuardrailsTest {
    /// Reads compiled module descriptors and computes exact non-static transitive requires closures.
    private static Map<String, Set<String>> closures() throws IOException {
        var descriptors = new HashMap<String, ModuleDescriptor>();
        for (String property : new String[]{"oruto.classes", "oruto.desktopBridges", "oruto.backends", "oruto.abi"}) {
            for (String entry : System.getProperty(property).split(File.pathSeparator)) {
                var root = Path.of(entry);
                try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                    var descriptor = ModuleDescriptor.read(input);
                    descriptors.put(descriptor.name(), descriptor);
                }
            }
        }
        var result = new HashMap<String, Set<String>>();
        for (String name : descriptors.keySet()) {
            var visited = new HashSet<String>();
            var queue = new ArrayDeque<String>();
            queue.add(name);
            while (!queue.isEmpty()) {
                String current = queue.poll();
                if (!visited.add(current)) continue;
                var desc = descriptors.get(current);
                if (desc == null) continue;
                for (var req : desc.requires()) {
                    if (!req.modifiers().contains(ModuleDescriptor.Requires.Modifier.STATIC)) {
                        queue.add(req.name());
                    }
                }
            }
            result.put(name, visited);
        }
        return result;
    }

    /// Asserts that {@code moduleName}'s transitive runtime/API closure excludes every forbidden module.
    private static void assertExcludes(Map<String, Set<String>> closures, String moduleName, String... forbidden) {
        var closure = closures.get(moduleName);
        assertNotNull(closure, "Missing module descriptor for " + moduleName);
        for (String disallowed : forbidden) {
            assertFalse(closure.contains(disallowed),
                    moduleName + " must not transitively require " + disallowed + " (closure: " + closure + ")");
        }
    }

    /// Reads a single compiled module descriptor by JPMS module name.
    private static @org.jetbrains.annotations.Nullable ModuleDescriptor descriptorOf(String moduleName) throws IOException {
        for (String property : new String[]{"oruto.classes", "oruto.desktopBridges", "oruto.backends", "oruto.abi"}) {
            for (String entry : System.getProperty(property).split(File.pathSeparator)) {
                var root = Path.of(entry);
                try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                    var descriptor = ModuleDescriptor.read(input);
                    if (descriptor.name().equals(moduleName)) return descriptor;
                }
            }
        }
        return null;
    }

    /// Verifies deployment-profile shrinkability invariants across core, theme, widget, extension, and TUI modules.
    @Test
    void enforcesDeploymentProfileClosures() throws IOException {
        var closures = closures();
        assertExcludes(closures, "org.glavo.oruto.image",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        assertExcludes(closures, "org.glavo.oruto.core",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.gpu",
                "org.glavo.oruto.widgets", "org.glavo.oruto.widgets.osk", "org.glavo.oruto.widgets.docking", "org.glavo.oruto.widgets.document", "org.glavo.oruto.widgets.filechooser", "org.glavo.oruto.canvas", "org.glavo.oruto.particles", "org.glavo.oruto.svg",
                "org.glavo.oruto.shader", "org.glavo.oruto.scene3d", "org.glavo.oruto.audio", "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        assertExcludes(closures, "org.glavo.oruto.theme",
                "org.glavo.oruto.widgets", "org.glavo.oruto.widgets.osk", "org.glavo.oruto.widgets.docking", "org.glavo.oruto.widgets.document", "org.glavo.oruto.widgets.filechooser", "org.glavo.oruto.canvas", "org.glavo.oruto.particles", "org.glavo.oruto.svg",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.gpu", "org.glavo.oruto.audio", "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        assertExcludes(closures, "org.glavo.oruto.render.cpu",
                "org.glavo.oruto.render.cpu.simd", "jdk.incubator.vector");
        assertExcludes(closures, "org.glavo.oruto.app",
                "org.glavo.oruto.widgets", "org.glavo.oruto.widgets.osk", "org.glavo.oruto.widgets.docking", "org.glavo.oruto.widgets.document", "org.glavo.oruto.widgets.filechooser", "org.glavo.oruto.canvas", "org.glavo.oruto.particles", "org.glavo.oruto.svg",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.cpu.simd", "org.glavo.oruto.render.gpu",
                "org.glavo.oruto.shader", "org.glavo.oruto.scene3d", "org.glavo.oruto.audio", "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        assertExcludes(closures, "org.glavo.oruto.widgets",
                "org.glavo.oruto.svg", "org.glavo.oruto.widgets.editor",
                "org.glavo.oruto.widgets.collection", "org.glavo.oruto.widgets.osk", "org.glavo.oruto.widgets.docking", "org.glavo.oruto.widgets.document", "org.glavo.oruto.widgets.filechooser", "org.glavo.oruto.canvas", "org.glavo.oruto.particles", "org.glavo.oruto.scene3d",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.gpu", "org.glavo.oruto.audio", "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        assertExcludes(closures, "org.glavo.oruto.canvas",
                "org.glavo.oruto.widgets", "org.glavo.oruto.svg", "org.glavo.oruto.scene3d");
        assertExcludes(closures, "org.glavo.oruto.particles",
                "org.glavo.oruto.widgets", "org.glavo.oruto.svg", "org.glavo.oruto.scene3d",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.gpu",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        // Slice 122D: oruto-widgets-osk reuses ButtonMatrixWidget via plain non-transitive requires.
        var oskDesc = descriptorOf("org.glavo.oruto.widgets.osk");
        assertNotNull(oskDesc, "Missing module descriptor for org.glavo.oruto.widgets.osk");
        var widgetsReq = oskDesc.requires().stream()
                .filter(r -> r.name().equals("org.glavo.oruto.widgets"))
                .findFirst()
                .orElseThrow();
        assertFalse(widgetsReq.modifiers().contains(ModuleDescriptor.Requires.Modifier.TRANSITIVE),
                "org.glavo.oruto.widgets.osk must NOT transitively re-export org.glavo.oruto.widgets");
        assertExcludes(closures, "org.glavo.oruto.widgets.filechooser",
                "org.glavo.oruto.svg", "org.glavo.oruto.scene3d",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.gpu",
                "org.glavo.oruto.widgets.editor", "org.glavo.oruto.widgets.docking",
                "org.glavo.oruto.widgets.document", "org.glavo.oruto.widgets.osk",
                "org.glavo.oruto.audio", "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        assertExcludes(closures, "org.glavo.oruto.audio",
                "org.glavo.oruto.core", "org.glavo.oruto.theme", "org.glavo.oruto.widgets",
                "org.glavo.oruto.svg", "org.glavo.oruto.scene3d",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.gpu",
                "org.glavo.oruto.image", "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi",
                "org.glavo.oruto.image.jpeg", "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico",
                "org.glavo.oruto.image.hdr", "org.glavo.oruto.image.system",
                "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg", "org.glavo.oruto.audio.system");
        assertExcludes(closures, "org.glavo.oruto.charts",
                "org.glavo.oruto.scene3d", "org.glavo.oruto.widgets", "org.glavo.oruto.svg");
        assertExcludes(closures, "org.glavo.oruto.tui",
                "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.gpu",
                "org.glavo.oruto.widgets", "org.glavo.oruto.widgets.filechooser", "org.glavo.oruto.svg", "org.glavo.oruto.scene3d",
                "org.glavo.oruto.audio", "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
        assertExcludes(closures, "org.glavo.oruto.svg",
                "org.glavo.oruto.font", "org.glavo.oruto.core", "org.glavo.oruto.widgets",
                "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg",
                "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr",
                "org.glavo.oruto.image.system");
    }
}
