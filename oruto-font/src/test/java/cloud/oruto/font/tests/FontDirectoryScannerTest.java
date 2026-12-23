package cloud.oruto.font.tests;

import static cloud.oruto.font.TableTag.*;
import static cloud.oruto.font.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.core.host.DirectorySystemFontProvider;
import cloud.oruto.font.*;
import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.io.TempDir;

/// Temporary SFNT and TTC indexes retain no operating system handles.
@NotNullByDefault
class FontDirectoryScannerTest {
    /// Optional integration with installed Windows collections.
    @Test void installedFonts() {
        @Nullable String root = System.getenv("SystemRoot");
        Assumptions.assumeTrue(root != null && Files.isDirectory(Path.of(root,"Fonts")));
        var provider = new DirectorySystemFontProvider(Path.of(root, "Fonts"));
        assertFalse(provider.availableFonts().isEmpty());
        assertFalse(provider.defaultFallbackChain(Locale.US).isEmpty());
    }

    /// Installs a deterministic family name and style.
    private static TestFontBuilder font(String name, int weight, boolean italic) {
        var b = new TestFontBuilder();
        var text = name.getBytes(StandardCharsets.UTF_16BE);
        b.put(NAME, cat(words(0,1,18,3,1,0x409,1,text.length,0), text));
        ByteBuffer.wrap(b.table(OS2)).putShort(4, (short) weight).putShort(62, (short) (italic ? 1 : 0));
        return b;
    }

    /// Exercises regular, bold, italic and regional family preferences.
    @Test void scan(@TempDir Path dir) throws IOException {
        var latin = font("Segoe UI", 400, false);
        Files.write(dir.resolve("a.ttf"), latin.build().toArray(ValueLayout.JAVA_BYTE));
        var bold = font("Segoe UI", 700, true);
        bold.version = 0x4f54544f;
        Files.write(dir.resolve("b.OTF"), bold.build().toArray(ValueLayout.JAVA_BYTE));
        var cjk = TestFontBuilder.collection(false, font("Microsoft YaHei", 400, false), font("Meiryo", 400, false));
        Files.write(dir.resolve("c.ttc"), cjk.toArray(ValueLayout.JAVA_BYTE));
        Files.write(dir.resolve("bad.ttf"), bytes(0));
        assertEquals(4, FontDirectoryScanner.scan(dir).size());
        var provider = new DirectorySystemFontProvider(dir);
        assertEquals(700, provider.match(" seGOe UI ", 650, true).weight());
        assertEquals(400, provider.match("Segoe UI", 650, false).weight());
        assertNull(provider.match("Unknown", 400, false));
        assertEquals("Microsoft YaHei", provider.defaultFallbackChain(Locale.SIMPLIFIED_CHINESE).getFirst().familyName());
        assertEquals("Meiryo", provider.defaultFallbackChain(Locale.JAPAN).getFirst().familyName());
        assertEquals("Segoe UI", provider.defaultFallbackChain(Locale.US).getFirst().familyName());
        Files.delete(dir.resolve("c.ttc"));
        assertEquals(1, provider.match("Meiryo", 400, false).faceIndex());
    }
}
