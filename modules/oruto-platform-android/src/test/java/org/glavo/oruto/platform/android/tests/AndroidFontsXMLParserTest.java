package org.glavo.oruto.platform.android.tests;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.platform.android.internal.AndroidSystemFontProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Tests zero-reflection parsing of representative Android API 26–34 `fonts.xml` files.
@NotNullByDefault
final class AndroidFontsXMLParserTest {
    /// Representative Android `fonts.xml` with variable Roboto, aliases, CJK TTC indices, and emoji.
    private static final String SAMPLE_FONTS_XML = """
            <?xml version="1.0" encoding="utf-8"?>
            <!-- Android API 26-34 representative font configuration -->
            <familyset version="23">
                <family name="sans-serif">
                    <font weight="400" style="normal">Roboto-Regular.ttf</font>
                    <font weight="400" style="italic">Roboto-Italic.ttf</font>
                    <font weight="700" style="normal">Roboto-Bold.ttf</font>
                    <font weight="400" style="normal">RobotoFlex-Regular.ttf
                        <axis tag="wght" stylevalue="400" />
                    </font>
                </family>
                <alias name="sans-serif-bold" to="sans-serif" weight="700" />
                <alias name="sans-serif-medium" to="sans-serif" weight="500" />
                <family name="serif">
                    <font weight="400" style="normal">NotoSerif-Regular.ttf</font>
                    <font weight="700" style="italic">NotoSerif-BoldItalic.ttf</font>
                </family>
                <family name="monospace">
                    <font weight="400" style="normal">DroidSansMono.ttf</font>
                </family>
                <family lang="ja">
                    <font weight="400" style="normal" index="0">NotoSansCJK-Regular.ttc</font>
                </family>
                <family lang="ko">
                    <font weight="400" style="normal" index="1">NotoSansCJK-Regular.ttc</font>
                </family>
                <family lang="zh-Hans">
                    <font weight="400" style="normal" index="2">NotoSansCJK-Regular.ttc</font>
                </family>
                <family lang="zh-Hant,zh-HK">
                    <font weight="400" style="normal" index="3">NotoSansCJK-Regular.ttc</font>
                </family>
                <family lang="ar">
                    <font weight="400" style="normal">NotoNaskhArabic-Regular.ttf</font>
                </family>
                <family>
                    <font weight="400" style="normal">NotoColorEmoji.ttf</font>
                </family>
            </familyset>
            """;

    /// Resolves CSS generics, variable `<axis>` entries, weight aliases, monospace, and color emoji.
    @Test
    void parsesFamiliesAliasesAndVariableAxes() {
        var fontDir = Path.of("/system/fonts");
        var provider = AndroidSystemFontProvider.parseFontsXML(SAMPLE_FONTS_XML, fontDir, false);

        var ui = Objects.requireNonNull(provider.match("system-ui", 400, false));
        assertEquals(fontDir.resolve("Roboto-Regular.ttf"), ui.filePath());
        assertEquals(400, ui.weight());
        assertFalse(ui.italic());

        var roboto = Objects.requireNonNull(provider.match("Roboto", 400, false));
        assertEquals(fontDir.resolve("Roboto-Regular.ttf"), roboto.filePath());

        var bold = Objects.requireNonNull(provider.match("sans-serif-bold", 700, false));
        assertEquals(fontDir.resolve("Roboto-Bold.ttf"), bold.filePath());

        var medium = Objects.requireNonNull(provider.match("sans-serif-medium", 500, false));
        assertEquals(500, medium.weight());

        var serif = Objects.requireNonNull(provider.match("serif", 700, true));
        assertEquals(fontDir.resolve("NotoSerif-BoldItalic.ttf"), serif.filePath());
        assertTrue(serif.italic());

        var notoSerif = Objects.requireNonNull(provider.match("Noto Serif", 400, false));
        assertEquals(fontDir.resolve("NotoSerif-Regular.ttf"), notoSerif.filePath());

        var mono = Objects.requireNonNull(provider.match("monospace", 400, false));
        assertTrue(mono.monospace());
        assertEquals(fontDir.resolve("DroidSansMono.ttf"), mono.filePath());

        var droidMono = Objects.requireNonNull(provider.match("Droid Sans Mono", 400, false));
        assertEquals(fontDir.resolve("DroidSansMono.ttf"), droidMono.filePath());

        assertTrue(provider.availableFonts().stream().anyMatch(f ->
                f.filePath().getFileName().toString().equals("RobotoFlex-Regular.ttf") && f.variable()));

        var emojiByGeneric = Objects.requireNonNull(provider.match("emoji", 400, false));
        assertEquals(fontDir.resolve("NotoColorEmoji.ttf"), emojiByGeneric.filePath());
        assertTrue(emojiByGeneric.isColor());

        var emojiByName = Objects.requireNonNull(provider.match("Noto Color Emoji", 400, false));
        assertEquals(fontDir.resolve("NotoColorEmoji.ttf"), emojiByName.filePath());
        assertTrue(emojiByName.isColor());
    }

    /// Orders locale-specific CJK TTC indices ahead of other fallbacks while keeping emoji last.
    @Test
    void resolvesLocaleFallbackChains() {
        var provider = AndroidSystemFontProvider.parseFontsXML(SAMPLE_FONTS_XML, Path.of("/system/fonts"), false);

        var zhHans = provider.defaultFallbackChain(Locale.forLanguageTag("zh-CN"));
        assertEquals("Roboto-Regular.ttf", zhHans.getFirst().filePath().getFileName().toString());
        assertEquals(2, zhHans.get(1).faceIndex());
        assertEquals("NotoSansCJK-Regular.ttc", zhHans.get(1).filePath().getFileName().toString());
        assertEquals("NotoColorEmoji.ttf", zhHans.getLast().filePath().getFileName().toString());

        var zhHant = provider.defaultFallbackChain(Locale.forLanguageTag("zh-TW"));
        assertEquals(3, zhHant.get(1).faceIndex());

        var ja = provider.defaultFallbackChain(Locale.JAPANESE);
        assertEquals(0, ja.get(1).faceIndex());

        var ko = provider.defaultFallbackChain(Locale.KOREAN);
        assertEquals(1, ko.get(1).faceIndex());
    }

    /// Falls back cleanly to directory scanning when `fonts.xml` is absent.
    @Test
    void scansDirectoryFallback(@TempDir Path dir) throws Exception {
        java.nio.file.Files.write(dir.resolve("Roboto-Regular.ttf"), new byte[]{0});
        java.nio.file.Files.write(dir.resolve("RobotoMono-Bold.ttf"), new byte[]{0});
        java.nio.file.Files.write(dir.resolve("NotoColorEmoji.ttf"), new byte[]{0});

        var provider = AndroidSystemFontProvider.scanDirectory(dir);
        assertEquals(3, provider.availableFonts().size());
        assertNotNull(provider.match("sans-serif", 400, false));
        assertTrue(Objects.requireNonNull(provider.match("monospace", 700, false)).monospace());
        assertEquals("NotoColorEmoji.ttf",
                provider.defaultFallbackChain(Locale.US).getLast().filePath().getFileName().toString());
    }
}
