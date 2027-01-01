package org.glavo.oruto.arch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Verifies {@code modules/oruto-bom} lists every published module under {@code modules/}.
@NotNullByDefault
final class BOMCompletenessTest {
    /// Extracts module suffixes from {@code api(project(":oruto-$module"))} string literals in {@code oruto-bom}.
    private static final Pattern BOM_ENTRY = Pattern.compile("\"([a-z0-9-]+)\"");

    /// Ensures zero drift between directories under {@code modules/} and BOM constraints.
    @Test
    void bomMatchesAllPublishedModules() throws IOException {
        Path root = Path.of(System.getProperty("oruto.root", "."));
        Path modulesDir = root.resolve("modules");
        var actualModules = new TreeSet<String>();
        try (var stream = Files.list(modulesDir)) {
            for (Path entry : stream.toList()) {
                String name = entry.getFileName().toString();
                if (Files.isDirectory(entry) && name.startsWith("oruto-") && !name.equals("oruto-bom")) {
                    actualModules.add(name);
                }
            }
        }
        String bomText = Files.readString(modulesDir.resolve("oruto-bom/build.gradle.kts"), StandardCharsets.UTF_8);
        int start = bomText.indexOf("listOf(");
        int end = bomText.indexOf("))", start);
        assertTrue(start >= 0 && end > start, "Could not locate module list in modules/oruto-bom/build.gradle.kts");
        var bomModules = new TreeSet<String>();
        var matcher = BOM_ENTRY.matcher(bomText.substring(start, end));
        while (matcher.find()) {
            bomModules.add("oruto-" + matcher.group(1));
        }
        assertEquals(actualModules, bomModules, "modules/oruto-bom must list every non-BOM module under modules/");
    }
}
