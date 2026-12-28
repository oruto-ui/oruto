package org.glavo.oruto.arch;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.classfile.constantpool.ModuleEntry;
import java.lang.classfile.constantpool.NameAndTypeEntry;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.module.ModuleDescriptor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static java.lang.constant.ConstantDescs.*;
import static org.junit.jupiter.api.Assertions.*;

/// Enforces portable bytecode across all published modules.
@NotNullByDefault
class ArchitectureGuardrailsTest {
    /// Object types inside field, method and array descriptors.
    private static final Pattern OBJECT_TYPE = Pattern.compile("L([^;]+);");

    /// Reflective lookup operations on Class.
    private static final @Unmodifiable Set<String> LOOKUPS = Set.of(
            "forName", "getMethod", "getMethods", "getDeclaredMethod", "getDeclaredMethods",
            "getField", "getFields", "getDeclaredField", "getDeclaredFields", "getConstructor",
            "getConstructors", "getDeclaredConstructor", "getDeclaredConstructors", "newInstance");

    /// Each expected module must provide its own descriptor and compiled classes.
    @Test
    void checksAllCoreModules() throws IOException {
        var modules = new HashSet<String>();
        var failures = new TreeSet<String>();
        for (String directory : System.getProperty("oruto.classes").split(File.pathSeparator)) {
            var root = Path.of(directory);
            try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                assertTrue(modules.add(ModuleDescriptor.read(input).name()), directory);
            }
            checkPortableClasses(root, failures);
        }
        assertEquals(Set.of("org.glavo.oruto.base", "org.glavo.oruto.spi", "org.glavo.oruto.font", "org.glavo.oruto.text",
                "org.glavo.oruto.image", "org.glavo.oruto.scene", "org.glavo.oruto.svg", "org.glavo.oruto.shader", "org.glavo.oruto.print", "org.glavo.oruto.render.cpu", "org.glavo.oruto.core",
                "org.glavo.oruto.render.gpu", "org.glavo.oruto.widgets", "org.glavo.oruto.charts", "org.glavo.oruto.scene3d", "org.glavo.oruto.devtools", "org.glavo.oruto.media", "org.glavo.oruto.webview", "org.glavo.oruto.i18n", "org.glavo.oruto.test",
                "org.glavo.oruto.app", "org.glavo.oruto.app.wasm", "org.glavo.oruto.android.entry", "org.glavo.oruto.tui",
                "org.glavo.oruto.terminal", "org.glavo.oruto.theme.spectrum2",
                "org.glavo.oruto.platform.web", "org.glavo.oruto.platform.wasm", "org.glavo.oruto.gpu.web", "org.glavo.oruto.example.gallery",
                "org.glavo.oruto.example.common", "org.glavo.oruto.example.chat", "org.glavo.oruto.example.android"), modules);
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    /// The gallery's browser source set shares the main package and has no standalone descriptor.
    @Test
    void checksBrowserGallery() throws IOException {
        var failures = new TreeSet<String>();
        checkPortableClasses(Path.of(System.getProperty("oruto.browser")), failures);
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    /// Scans all classes and requires application or library bytecode in each directory.
    private static void checkPortableClasses(Path root, Set<String> failures) throws IOException {
        try (var files = Files.walk(root)) {
            var classes = files.filter(path -> path.toString().endsWith(".class")).toList();
            assertTrue(classes.stream().anyMatch(path -> !path.getFileName().toString().equals("module-info.class")),
                    "Missing implementation in " + root);
            for (var path : classes) {
                for (String violation : violations(Files.readAllBytes(path))) {
                    failures.add(path + " -> " + violation);
                }
            }
        }
    }

    /// Only opt-in desktop bridges may reference AWT. Unsafe FFM and reflection remain forbidden.
    @Test
    void checksDesktopBridges() throws IOException {
        var modules = new HashSet<String>();
        for (String path : System.getProperty("oruto.desktopBridges").split(File.pathSeparator)) {
            var root = Path.of(path);
            try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                var descriptor = ModuleDescriptor.read(input);
                assertTrue(modules.add(descriptor.name()), path);
                assertTrue(descriptor.requires().stream().anyMatch(r -> r.name().equals("java.desktop")));
                assertTrue(descriptor.provides().isEmpty());
            }
            checkBackend(root, "desktop: ");
        }
        assertEquals(Set.of("org.glavo.oruto.platform.swing"), modules);
    }

    /// Native drivers may use FFM but remain desktop-free and reflection-free.
    @Test
    void checksNativeBackends() throws IOException {
        var modules = new HashSet<String>();
        for (String path : System.getProperty("oruto.backends").split(File.pathSeparator)) {
            var root = Path.of(path);
            try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                assertTrue(modules.add(ModuleDescriptor.read(input).name()), path);
            }
            checkBackend(root, "FFM: ");
        }
        assertEquals(Set.of("org.glavo.oruto.platform.macos", "org.glavo.oruto.platform.xdg",
                "org.glavo.oruto.platform.kms", "org.glavo.oruto.platform.win32", "org.glavo.oruto.platform.android", "org.glavo.oruto.gpu.d3d11",
                "org.glavo.oruto.gpu.vulkan", "org.glavo.oruto.gpu.metal", "org.glavo.oruto.gpu.gl",
                "org.glavo.oruto.output.spout", "org.glavo.oruto.webview.system", "org.glavo.oruto.media.mpv",
                "org.glavo.oruto.media.system",
                "org.glavo.oruto.terminal.pty", "org.glavo.oruto.tui.nativeio"), modules);
    }

    /// Calling-convention helpers may reference FFM Linker types but remain desktop-free and reflection-free.
    @Test
    void checksAbiHelpers() throws IOException {
        var modules = new HashSet<String>();
        for (String path : System.getProperty("oruto.abi").split(File.pathSeparator)) {
            var root = Path.of(path);
            try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                assertTrue(modules.add(ModuleDescriptor.read(input).name()), path);
            }
            checkBackend(root, "FFM: ");
        }
        assertEquals(Set.of("org.glavo.oruto.win32.abi"), modules);
    }

    /// Checks all classes with one explicitly permitted dependency category.
    private static void checkBackend(Path root, String permitted) throws IOException {
        var failures = new TreeSet<String>();
        try (var files = Files.walk(root)) {
            var classes = files.filter(path -> path.toString().endsWith(".class")).toList();
            assertTrue(classes.size() > 1, "Missing backend implementation in " + root);
            for (var path : classes) {
                for (var violation : violations(Files.readAllBytes(path))) {
                    if (!violation.startsWith(permitted)) failures.add(path + " -> " + violation);
                }
            }
        }
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    /// Checks symbolic references without interpreting string literals as class names.
    private static Set<String> violations(byte[] bytes) {
        var model = ClassFile.of().parse(bytes);
        var errors = new TreeSet<String>();
        model.fields().forEach(field -> checkDescriptor(field.fieldType().stringValue(), errors));
        model.methods().forEach(method -> checkDescriptor(method.methodType().stringValue(), errors));
        for (var entry : model.constantPool()) {
            switch (entry) {
                case ModuleEntry module when module.name().equalsString("java.desktop") ->
                        errors.add("desktop: java.desktop");
                case ClassEntry type -> checkDescriptor(type.asSymbol().descriptorString(), errors);
                case NameAndTypeEntry member -> checkDescriptor(member.type().stringValue(), errors);
                case MethodTypeEntry method -> checkDescriptor(method.descriptor().stringValue(), errors);
                // All field, method and interface method owners also have a ClassEntry.
                case MemberRefEntry member -> {
                    String owner = member.owner().asInternalName();
                    String name = member.name().stringValue();
                    if (owner.equals("java/lang/foreign/MemorySegment") && name.equals("reinterpret")) {
                        errors.add("FFM: " + owner + "." + name);
                    }
                    if ((owner.equals("java/lang/Class") && LOOKUPS.contains(name))
                            || (owner.equals("java/lang/invoke/MethodHandles") && name.equals("privateLookupIn"))) {
                        errors.add("reflection: " + owner + "." + name);
                    }
                }
                default -> {}
            }
        }
        return errors;
    }

    /// Checks all referenced types, including array components.
    private static void checkDescriptor(String descriptor, Set<String> errors) {
        var matcher = OBJECT_TYPE.matcher(descriptor);
        while (matcher.find()) {
            String type = matcher.group(1);
            if (type.startsWith("java/awt/") || type.startsWith("javax/swing/")
                    || type.startsWith("javax/imageio/") || type.startsWith("java/applet/")) {
                errors.add("desktop: " + type);
            } else if (type.equals("java/lang/foreign/Linker") || type.startsWith("java/lang/foreign/Linker$")
                    || type.equals("java/lang/foreign/SymbolLookup")
                    || type.equals("java/lang/foreign/FunctionDescriptor")
                    || type.equals("java/lang/foreign/AddressLayout")) {
                errors.add("FFM: " + type);
            } else if (type.startsWith("java/lang/reflect/")) {
                errors.add("reflection: " + type);
            }
        }
    }

    /// Builds a probe method whose final stack value is discarded.
    private static Set<String> probe(Consumer<CodeBuilder> body) {
        byte[] bytes = ClassFile.of().build(ClassDesc.of("Probe"), builder ->
                builder.withMethodBody("probe", MethodTypeDesc.of(CD_void), ClassFile.ACC_STATIC, code -> {
                    body.accept(code);
                    code.pop().return_();
                }));
        return violations(bytes);
    }

    /// Desktop class literals must be rejected.
    @Test
    void rejectsColor() {
        assertEquals(Set.of("desktop: java/awt/Color"),
                probe(code -> code.ldc(ClassDesc.of("java.awt.Color"))));
    }

    /// Static interface calls must not provide access to the native linker.
    @Test
    void rejectsNativeLinker() {
        var linker = ClassDesc.of("java.lang.foreign.Linker");
        assertEquals(Set.of("FFM: java/lang/foreign/Linker"),
                probe(code -> code.invokestatic(linker, "nativeLinker", MethodTypeDesc.of(linker), true)));
    }

    /// Segment bounds must not be reinterpreted.
    @Test
    void rejectsReinterpret() {
        var segment = ClassDesc.of("java.lang.foreign.MemorySegment");
        assertEquals(Set.of("FFM: java/lang/foreign/MemorySegment.reinterpret"),
                probe(code -> code.aconst_null().lconst_0()
                        .invokeinterface(segment, "reinterpret", MethodTypeDesc.of(segment, CD_long))));
    }

    /// Dynamic class lookup must be rejected.
    @Test
    void rejectsForName() {
        assertEquals(Set.of("reflection: java/lang/Class.forName"),
                probe(code -> code.ldc("Example").invokestatic(CD_Class, "forName",
                        MethodTypeDesc.of(CD_Class, CD_String))));
    }

    /// Reflective metadata is forbidden even without a lookup call.
    @Test
    void rejectsReflectMethod() {
        assertEquals(Set.of("reflection: java/lang/reflect/Method"),
                probe(code -> code.ldc(ClassDesc.of("java.lang.reflect.Method"))));
    }

    /// A field descriptor alone can introduce a forbidden array component.
    @Test
    void rejectsDesktopArrayField() {
        byte[] bytes = ClassFile.of().build(ClassDesc.of("Probe"), builder ->
                builder.withField("colors", ClassDesc.of("java.awt.Color").arrayType(), 0));
        assertEquals(Set.of("desktop: java/awt/Color"), violations(bytes));
    }

    /// Standard service discovery does not require reflective lookup.
    @Test
    void permitsServiceLoader() {
        var loader = ClassDesc.of("java.util.ServiceLoader");
        assertEquals(Set.of(), probe(code -> code.ldc(ClassDesc.of("java.lang.Runnable"))
                .invokestatic(loader, "load", MethodTypeDesc.of(loader, CD_Class))));
    }

    /// Heap segments and unaligned layouts remain available.
    @Test
    void permitsSafeMemory() {
        var segment = ClassDesc.of("java.lang.foreign.MemorySegment");
        var layout = ClassDesc.of("java.lang.foreign.ValueLayout");
        assertEquals(Set.of(), probe(code -> code.aconst_null()
                .invokestatic(segment, "ofArray", MethodTypeDesc.of(segment, CD_byte.arrayType()), true)
                .pop().getstatic(layout, "JAVA_INT_UNALIGNED", layout.nested("OfInt"))));
    }
}
