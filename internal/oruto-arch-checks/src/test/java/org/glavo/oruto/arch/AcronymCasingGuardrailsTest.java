package org.glavo.oruto.arch;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Enforces classic JDK uppercase-acronym naming across compiled production classes.
@NotNullByDefault
final class AcronymCasingGuardrailsTest {
    /// Classpath system properties covering all published, backend, desktop-bridge, ABI, and browser modules.
    private static final String @Unmodifiable [] CLASS_PROPERTIES = {
            "oruto.classes", "oruto.backends", "oruto.desktopBridges", "oruto.abi", "oruto.browser"
    };

    /// Forbidden title-cased or inconsistent acronym tokens (excludes Wasm, Id, A11y, and I18n).
    private static final @Unmodifiable Set<String> FORBIDDEN_TOKENS = Set.of(
            "Svg", "Gpu", "Cpu", "Pdf", "Png", "Qoi", "Jpeg", "Bmp", "Gif", "Ico", "Avif", "Jxl",
            "Hdr", "Sdr", "Srgb", "Rgb", "Rgba", "Bgra", "Argb", "Hct", "Sdf",
            "Ui", "Ime", "Tui", "Pty", "Kms", "Gbm", "Xdg", "Xcb", "Xdnd", "Sdl3", "Pwa",
            "Abi", "Api", "Spi", "Hal", "Cff", "Sfnt", "Gl", "Gles", "Wgl", "Egl", "Vk", "Dxgi",
            "Glsl", "Spirv", "Wgsl", "Msl", "Hlsl", "Woff1", "Woff2", "Colr",
            "Cicp", "Cjk", "Alsa", "Wasapi", "Ndk", "Gtk", "Wav", "Ansi", "Wsi", "Dbus", "Iosurface",
            "Aabb", "Obj", "Osr", "Mpv", "Avf", "Uia", "Dpi", "Hid", "Dib", "Com",
            "Macos", "Xml", "Css", "Html", "Json", "Uri", "Url", "Utf", "3d", "2d",
            "Js", "Db", "Xkb", "D3d", "Dxbc", "Gdi", "Dwm", "Osk", "Vt", "Nbt"
    );

    /// Splits camelCase identifiers into exact word tokens while keeping digit-bearing tokens intact.
    private static final Pattern WORD_TOKEN = Pattern.compile(
            "Sdl3|Woff1|Woff2|3d|2d|[A-Z]+(?=[A-Z][a-z]|$|\\d)|[A-Z][a-z]*|\\d+|[a-z]+"
    );

    /// Matches anonymous-class numeric segments separated by '$'.
    private static final Pattern DIGITS_ONLY = Pattern.compile("\\d+");

    /// Generated i18n bundles whose public method names mirror kebab-case localization keys verbatim.
    private static final @Unmodifiable Set<String> GENERATED_I18N_BUNDLES = Set.of(
            "org/glavo/oruto/example/chat/ChatMessages",
            "org/glavo/oruto/example/gallery/StudioMessages",
            "org/glavo/oruto/example/launcher/LauncherMessages"
    );

    /// Verifies that no compiled class simple name or public method name uses forbidden acronym casing.
    @Test
    void enforcesCanonicalAcronymCasing() throws IOException {
        var violations = new TreeSet<String>();
        var cf = ClassFile.of();
        for (String property : CLASS_PROPERTIES) {
            String value = System.getProperty(property);
            if (value == null || value.isBlank()) continue;
            for (String entry : value.split(File.pathSeparator)) {
                var root = Path.of(entry);
                try (var files = Files.walk(root)) {
                    for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                        String fileName = path.getFileName().toString();
                        if (fileName.equals("module-info.class") || fileName.equals("package-info.class")) {
                            continue;
                        }
                        var model = cf.parse(Files.readAllBytes(path));
                        checkClass(model, violations);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "Acronym casing violations:\n" + String.join("\n", violations));
    }

    /// Checks a class name and its non-synthetic public method names.
    private static void checkClass(ClassModel model, Set<String> violations) {
        String internalName = model.thisClass().asInternalName();
        String simpleBinary = internalName.substring(internalName.lastIndexOf('/') + 1);
        for (String segment : simpleBinary.split("\\$")) {
            if (segment.isEmpty() || DIGITS_ONLY.matcher(segment).matches()) continue;
            var bad = forbiddenTokens(segment, 0);
            if (!bad.isEmpty()) {
                violations.add(internalName + " (class segment '" + segment + "'): " + bad);
            }
        }
        if (GENERATED_I18N_BUNDLES.contains(internalName)) return;
        for (MethodModel method : model.methods()) {
            int flags = method.flags().flagsMask();
            if ((flags & (ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED)) == 0) continue;
            if ((flags & (ClassFile.ACC_SYNTHETIC | ClassFile.ACC_BRIDGE)) != 0) continue;
            String name = method.methodName().stringValue();
            if (name.equals("<init>") || name.equals("<clinit>")) continue;
            // Leading segment in Java lowerCamelCase methods stays all-lowercase.
            var bad = forbiddenTokens(name, 1);
            if (!bad.isEmpty()) {
                violations.add(internalName + "#" + name + ": " + bad);
            }
        }
        for (FieldModel field : model.fields()) {
            int flags = field.flags().flagsMask();
            if ((flags & ClassFile.ACC_PUBLIC) == 0) continue;
            if ((flags & ClassFile.ACC_SYNTHETIC) != 0) continue;
            if ((flags & (ClassFile.ACC_STATIC | ClassFile.ACC_FINAL)) == (ClassFile.ACC_STATIC | ClassFile.ACC_FINAL)) {
                continue;
            }
            String name = field.fieldName().stringValue();
            var bad = forbiddenTokens(name, 1);
            if (!bad.isEmpty()) {
                violations.add(internalName + "." + name + ": " + bad);
            }
        }
    }

    /// Returns any forbidden tokens found at or after {@code startIndex}.
    private static List<String> forbiddenTokens(String identifier, int startIndex) {
        var found = new ArrayList<String>();
        Matcher matcher = WORD_TOKEN.matcher(identifier);
        int index = 0;
        while (matcher.find()) {
            String token = matcher.group();
            if (index >= startIndex && FORBIDDEN_TOKENS.contains(token)) {
                found.add(token);
            }
            index++;
        }
        return found;
    }
}
