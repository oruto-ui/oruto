package org.glavo.oruto.core.tests;

import org.glavo.oruto.core.font.FontconfigParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Portable fontconfig preferences do not require system libraries or XML services.
@NotNullByDefault
final class FontconfigParserTest {
    /// Only preferred aliases count, in document order.
    @Test void aliases() {
        var links = FontconfigParser.parse("""
                <?xml version="1.0"?>
                <!DOCTYPE fontconfig SYSTEM "fonts.dtd">
                <fontconfig>
                    <!-- <alias><family>Hidden</family><prefer><family>Missing</family></prefer></alias> -->
                    <alias binding="strong">
                        <family>sans-serif</family>
                        <prefer><family>A &amp; B</family><!-- second --><family> Example </family></prefer>
                        <accept><family>Excluded</family></accept>
                    </alias>
                    <alias><family>sans-serif</family><prefer><family>Example</family></prefer></alias>
                </fontconfig>
                """);
        assertEquals(Map.of("sans-serif", List.of("A & B", "Example")), links);
        assertThrows(UnsupportedOperationException.class, () -> links.get("sans-serif").clear());
    }

    /// Later files extend an earlier chain, ignoring non-config siblings.
    @Test void directory(@TempDir Path dir) throws IOException {
        var alias = "<alias><family>serif</family><prefer><family>%s</family></prefer></alias>";
        Files.writeString(dir.resolve("90-next.conf"), alias.formatted("Second"));
        Files.writeString(dir.resolve("10-first.conf"), alias.formatted("First"));
        Files.writeString(dir.resolve("other.txt"), alias.formatted("Ignored"));
        assertEquals(List.of("First", "Second"), FontconfigParser.parse(dir).get("serif"));
        assertTrue(FontconfigParser.parse(dir.resolve("missing")).isEmpty());
    }
}
