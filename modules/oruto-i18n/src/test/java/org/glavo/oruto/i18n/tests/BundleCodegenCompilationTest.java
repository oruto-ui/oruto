package org.glavo.oruto.i18n.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.i18n.compiler.*;
import java.io.File;
import java.nio.file.*;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Compiles the generated API and invokes it directly in an isolated JVM.
@NotNullByDefault
final class BundleCodegenCompilationTest {
    /// Exercises both front ends and verifies deterministic output.
    @Test void roundTrip(@TempDir Path work) throws Exception {
        Path input = Files.createDirectory(work.resolve("input"));
        Files.writeString(input.resolve("test_en.ftl"), """
                -brand = Oruto
                fallback = { -brand } Studio
                welcome = Hello { $name }
                    .tooltip = Open
                count = { $n -> [0] none [one] one *[other] { INTEGER($n) } clips }
                amount = { NUMBER($value, minimumFractionDigits: 2) }
                ratio = { $r -> [0.0] zero *[other] other }
                mode = { $action -> [edit] { $n -> [one] single *[other] several } *[other] view }
                """);
        Files.writeString(input.resolve("test_zh-CN.mf2"), """
                welcome = 你好 {$name}
                count = .input {$n :integer}
                    .match $n 0 {{无}} * {{{$n} 项}}
                """);
        Files.writeString(input.resolve("test_ru.ftl"), """
                count = { $n -> [one] один [few] несколько *[other] много }
                """);
        Files.writeString(input.resolve("test_ar.mf2"), "welcome = مرحبا {$name}");
        var file = I18nCompilerMain.compile(input, work, Locale.ENGLISH, "example", "Messages", MissingKeyPolicy.FALLBACK_TO_BASE);
        String contents = Files.readString(file);
        assertFalse(contents.contains("\r"));
        assertFalse(contents.contains("ResourceBundle"));
        assertFalse(contents.contains("java.lang.reflect"));
        assertEquals(contents, Files.readString(I18nCompilerMain.compile(input, work, Locale.ENGLISH, "example", "Messages",
                MissingKeyPolicy.FALLBACK_TO_BASE)));
        var runner = Files.writeString(work.resolve("Runner.java"), """
                import example.Messages;
                import java.util.Locale;
                import org.jetbrains.annotations.NotNullByDefault;
                /// Direct invocation of generated methods.
                @NotNullByDefault
                public class Runner {
                    /// Verifies resolved bundles and formatting.
                    public static void main(String[] args) {
                        var en = Messages.forLocale(Locale.UK);
                        assert en == Messages.forLocale(Locale.ENGLISH);
                        assert en.welcomeTooltip().equals("Open");
                        assert en.count(0).equals("none");
                        assert en.count(1).equals("one");
                        assert en.count(4).equals("4 clips");
                        assert en.amount(2.0).equals("2.00");
                        assert en.ratio(Double.NaN).equals("other");
                        assert en.mode("edit", 2).equals("several");
                        var zh = Messages.forLocale(Locale.CHINA);
                        assert zh.count(3).equals("3 项");
                        assert zh.fallback().equals("Oruto Studio");
                        assert Messages.forLocale(Locale.forLanguageTag("ru")).count(23).equals("несколько");
                        var ar = Messages.forLocale(Locale.forLanguageTag("ar"));
                        assert ar.isRightToLeft();
                        assert ar.welcome("id").equals("مرحبا \\u2068id\\u2069");
                    }
                }
                """);
        String cp = System.getProperty("jdk.module.path", System.getProperty("java.class.path"));
        int result = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-encoding", "UTF-8",
                "-classpath", cp, "-d", work.toString(), runner.toString(), file.toString());
        assertEquals(0, result);
        Path log = work.resolve("run.log");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-ea", "-cp", work + File.pathSeparator + cp, "Runner").redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), Files.readString(log));
        } finally {
            process.destroyForcibly();
        }
    }
}
