package org.glavo.oruto.arch;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.classfile.attribute.InnerClassInfo;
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
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
                "org.glavo.oruto.image", "org.glavo.oruto.image.png", "org.glavo.oruto.image.qoi", "org.glavo.oruto.image.jpeg", "org.glavo.oruto.image.bmp", "org.glavo.oruto.image.gif", "org.glavo.oruto.image.ico", "org.glavo.oruto.image.hdr", "org.glavo.oruto.scene", "org.glavo.oruto.svg", "org.glavo.oruto.shader", "org.glavo.oruto.print", "org.glavo.oruto.render.cpu", "org.glavo.oruto.render.cpu.simd", "org.glavo.oruto.core",
                "org.glavo.oruto.theme", "org.glavo.oruto.render.gpu", "org.glavo.oruto.widgets", "org.glavo.oruto.widgets.svg", "org.glavo.oruto.widgets.collection", "org.glavo.oruto.widgets.editor", "org.glavo.oruto.widgets.osk", "org.glavo.oruto.widgets.docking", "org.glavo.oruto.widgets.document", "org.glavo.oruto.widgets.filechooser",
                "org.glavo.oruto.charts", "org.glavo.oruto.charts.scene3d", "org.glavo.oruto.scene3d", "org.glavo.oruto.canvas", "org.glavo.oruto.particles", "org.glavo.oruto.devtools", "org.glavo.oruto.audio", "org.glavo.oruto.audio.wasm", "org.glavo.oruto.media", "org.glavo.oruto.media.ffmpeg", "org.glavo.oruto.webview", "org.glavo.oruto.i18n", "org.glavo.oruto.test",
                "org.glavo.oruto.app", "org.glavo.oruto.app.wasm", "org.glavo.oruto.android.entry", "org.glavo.oruto.tui", "org.glavo.oruto.tui.widgets",
                "org.glavo.oruto.terminal", "org.glavo.oruto.theme.spectrum2", "org.glavo.oruto.theme.material3",
                "org.glavo.oruto.theme.fluent2",
                "org.glavo.oruto.platform.web", "org.glavo.oruto.platform.wasm", "org.glavo.oruto.gpu.web", "org.glavo.oruto.nativeinput", "org.glavo.oruto.example.gallery",
                "org.glavo.oruto.example.common", "org.glavo.oruto.example.chat", "org.glavo.oruto.example.launcher", "org.glavo.oruto.example.android",
                "org.glavo.oruto.example.tui", "org.glavo.oruto.example.benchmark"), modules);
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    /// Enforces Slice 91B JPMS boundaries for theme, app, charts, and core tui.
    @Test
    void checksThemeAndWidgetDecoupling() throws IOException {
        var descriptors = new HashMap<String, ModuleDescriptor>();
        for (String directory : System.getProperty("oruto.classes").split(File.pathSeparator)) {
            var root = Path.of(directory);
            try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                var descriptor = ModuleDescriptor.read(input);
                descriptors.put(descriptor.name(), descriptor);
            }
        }
        var theme = descriptors.get("org.glavo.oruto.theme");
        assertNotNull(theme);
        var themeDeps = theme.requires().stream()
                .filter(r -> !r.modifiers().contains(ModuleDescriptor.Requires.Modifier.STATIC))
                .map(ModuleDescriptor.Requires::name)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("java.base", "org.glavo.oruto.core"), themeDeps);
        for (String moduleName : List.of("org.glavo.oruto.app", "org.glavo.oruto.charts", "org.glavo.oruto.tui")) {
            var descriptor = descriptors.get(moduleName);
            assertNotNull(descriptor, moduleName);
            assertFalse(descriptor.requires().stream().anyMatch(r -> r.name().equals("org.glavo.oruto.widgets")),
                    moduleName + " must not require org.glavo.oruto.widgets");
        }
        var tui = descriptors.get("org.glavo.oruto.tui");
        assertNotNull(tui);
        assertFalse(tui.requires().stream().anyMatch(r -> r.name().equals("org.glavo.oruto.render.cpu")),
                "org.glavo.oruto.tui must not require org.glavo.oruto.render.cpu");
        var widgets = descriptors.get("org.glavo.oruto.widgets");
        assertNotNull(widgets);
        assertFalse(widgets.requires().stream().anyMatch(r -> r.name().equals("org.glavo.oruto.svg")),
                "org.glavo.oruto.widgets must not require org.glavo.oruto.svg");
        var forbiddenThemeExtensions = Set.of(
                "org.glavo.oruto.widgets.editor",
                "org.glavo.oruto.widgets.collection",
                "org.glavo.oruto.widgets.docking",
                "org.glavo.oruto.widgets.document",
                "org.glavo.oruto.widgets.filechooser",
                "org.glavo.oruto.widgets.osk",
                "org.glavo.oruto.widgets.svg"
        );
        for (String themeModule : List.of("org.glavo.oruto.theme.material3",
                "org.glavo.oruto.theme.fluent2", "org.glavo.oruto.theme.spectrum2")) {
            var themeDesc = descriptors.get(themeModule);
            assertNotNull(themeDesc, themeModule);
            assertFalse(themeDesc.requires().stream().anyMatch(r -> forbiddenThemeExtensions.contains(r.name())),
                    themeModule + " must not require optional widget extension modules");
        }
        var charts = descriptors.get("org.glavo.oruto.charts");
        assertNotNull(charts);
        assertFalse(charts.requires().stream().anyMatch(r -> r.name().equals("org.glavo.oruto.scene3d")),
                "org.glavo.oruto.charts must not require org.glavo.oruto.scene3d");
    }

    /// Core must remain free of a hard compile-time dependency on the CPU rasterizer.
    @Test
    void coreDoesNotRequireCPURenderer() throws IOException {
        for (String directory : System.getProperty("oruto.classes").split(File.pathSeparator)) {
            var root = Path.of(directory);
            try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                var descriptor = ModuleDescriptor.read(input);
                if (descriptor.name().equals("org.glavo.oruto.core")) {
                    assertFalse(descriptor.requires().stream()
                                    .anyMatch(r -> r.name().equals("org.glavo.oruto.render.cpu")),
                            "org.glavo.oruto.core must not require org.glavo.oruto.render.cpu");
                    return;
                }
            }
        }
        fail("org.glavo.oruto.core descriptor not found");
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
        assertEquals(Set.of("org.glavo.oruto.platform.swing", "org.glavo.oruto.app.swing"), modules);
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
        assertEquals(Set.of("org.glavo.oruto.platform.macos", "org.glavo.oruto.platform.xdg", "org.glavo.oruto.platform.sdl3",
                "org.glavo.oruto.platform.kms", "org.glavo.oruto.platform.win32", "org.glavo.oruto.platform.android", "org.glavo.oruto.gpu.d3d11",
                "org.glavo.oruto.gpu.vulkan", "org.glavo.oruto.gpu.metal", "org.glavo.oruto.gpu.gl",
                "org.glavo.oruto.output.spout", "org.glavo.oruto.webview.system", "org.glavo.oruto.media.mpv",
                "org.glavo.oruto.media.system", "org.glavo.oruto.audio.system", "org.glavo.oruto.image.system",
                "org.glavo.oruto.terminal.pty", "org.glavo.oruto.tui.nativeio"), modules);
    }

    /// Calling-convention helpers may reference FFM descriptors/options but must perform zero restricted calls.
    @Test
    void checksABIHelpers() throws IOException {
        var modules = new HashSet<String>();
        var restricted = new TreeSet<String>();
        var cf = java.lang.classfile.ClassFile.of();
        for (String path : System.getProperty("oruto.abi").split(File.pathSeparator)) {
            var root = Path.of(path);
            try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                assertTrue(modules.add(ModuleDescriptor.read(input).name()), path);
            }
            checkBackend(root, "FFM: ");
            try (var files = Files.walk(root)) {
                for (var cls : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                    var model = cf.parse(Files.readAllBytes(cls));
                    for (var entry : model.constantPool()) {
                        if (entry instanceof java.lang.classfile.constantpool.MemberRefEntry ref) {
                            String owner = ref.owner().asInternalName();
                            String name = ref.name().stringValue();
                            if (isRestrictedFFMCall(owner, name)) {
                                restricted.add(model.thisClass().asInternalName() + " -> " + owner + "." + name);
                            }
                        }
                    }
                }
            }
        }
        assertEquals(Set.of("org.glavo.oruto.win32.abi", "org.glavo.oruto.nativeabi", "org.glavo.oruto.macos.objc"), modules);
        assertTrue(restricted.isEmpty(), () -> "Restricted FFM calls in ABI helper modules:\n" + String.join("\n", restricted));
    }

    /// Returns whether {@code owner.name} is a restricted native-access or library-loading call.
    static boolean isRestrictedFFMCall(String owner, String name) {
        return (owner.equals("java/lang/foreign/Linker")
                && (name.equals("nativeLinker") || name.equals("downcallHandle") || name.equals("upcallStub")))
                || (owner.equals("java/lang/foreign/SymbolLookup")
                && (name.equals("libraryLookup") || name.equals("loaderLookup")))
                || (owner.equals("java/lang/foreign/MemorySegment") && name.equals("reinterpret"))
                || (owner.equals("java/lang/System") && (name.equals("load") || name.equals("loadLibrary")));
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
                    || type.startsWith("javax/imageio/") || type.startsWith("java/applet/")
                    || type.startsWith("java/beans/") || type.startsWith("javax/sound/")
                    || type.startsWith("java/print/") || type.startsWith("javax/accessibility/")) {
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

    /// Every type exposed in an unqualified exported API must belong to java.base, an unqualified
    /// export of the declaring module, a compile-only annotation package, or a transitively required module.
    @Test
    void checksTransitiveExports() throws IOException {
        var descriptors = new LinkedHashMap<String, ModuleDescriptor>();
        var moduleDirs = new LinkedHashMap<String, Path>();
        for (String property : List.of("oruto.classes", "oruto.desktopBridges", "oruto.backends", "oruto.abi")) {
            for (String entry : System.getProperty(property).split(File.pathSeparator)) {
                var root = Path.of(entry);
                try (var input = Files.newInputStream(root.resolve("module-info.class"))) {
                    var descriptor = ModuleDescriptor.read(input);
                    assertNull(descriptors.put(descriptor.name(), descriptor), "Duplicate module " + descriptor.name());
                    moduleDirs.put(descriptor.name(), root);
                }
            }
        }

        var allDescriptors = new HashMap<String, ModuleDescriptor>(descriptors);
        var packageToModule = new HashMap<String, String>();
        var unqualifiedExports = new HashMap<String, Set<String>>();
        for (var module : ModuleLayer.boot().modules()) {
            var descriptor = module.getDescriptor();
            allDescriptors.putIfAbsent(descriptor.name(), descriptor);
            for (String pkg : descriptor.packages()) {
                packageToModule.putIfAbsent(pkg, descriptor.name());
            }
            var exports = new HashSet<String>();
            for (var export : descriptor.exports()) {
                if (!export.isQualified()) exports.add(export.source());
            }
            unqualifiedExports.put(descriptor.name(), exports);
        }

        for (var entry : descriptors.entrySet()) {
            String moduleName = entry.getKey();
            var descriptor = entry.getValue();
            var exports = new HashSet<String>();
            for (var export : descriptor.exports()) {
                if (!export.isQualified()) exports.add(export.source());
                packageToModule.put(export.source(), moduleName);
            }
            unqualifiedExports.put(moduleName, exports);
            var root = moduleDirs.get(moduleName);
            try (var files = Files.walk(root)) {
                for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                    String name = path.getFileName().toString();
                    if (name.equals("module-info.class")) continue;
                    String rel = root.relativize(path).toString().replace(File.separatorChar, '/');
                    int slash = rel.lastIndexOf('/');
                    if (slash > 0) {
                        packageToModule.put(rel.substring(0, slash).replace('/', '.'), moduleName);
                    }
                }
            }
        }

        var transitiveDeps = new HashMap<String, Set<String>>();
        for (String moduleName : descriptors.keySet()) {
            var reachable = new HashSet<String>();
            reachable.add(moduleName);
            reachable.add("java.base");
            var queue = new ArrayDeque<String>();
            queue.add(moduleName);
            while (!queue.isEmpty()) {
                @SuppressWarnings("null")
                var current = allDescriptors.get(queue.poll());
                if (current == null) continue;
                for (var req : current.requires()) {
                    if (req.modifiers().contains(ModuleDescriptor.Requires.Modifier.TRANSITIVE)
                            && reachable.add(req.name())) {
                        queue.add(req.name());
                    }
                }
            }
            transitiveDeps.put(moduleName, reachable);
        }

        var failures = new TreeSet<String>();
        for (var entry : descriptors.entrySet()) {
            String moduleName = entry.getKey();
            var exportedPkgs = unqualifiedExports.getOrDefault(moduleName, Set.of());
            var root = moduleDirs.get(moduleName);
            var models = new HashMap<String, ClassModel>();
            var innerInfo = new HashMap<String, InnerClassInfo>();
            try (var files = Files.walk(root)) {
                for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                    String fileName = path.getFileName().toString();
                    if (fileName.equals("module-info.class") || fileName.equals("package-info.class")) continue;
                    var model = ClassFile.of().parse(Files.readAllBytes(path));
                    String internalName = model.thisClass().asInternalName();
                    models.put(internalName, model);
                    model.findAttribute(Attributes.innerClasses()).ifPresent(attr -> {
                        for (var info : attr.classes()) {
                            if (info.innerClass().asInternalName().equals(internalName)) {
                                innerInfo.put(internalName, info);
                            }
                        }
                    });
                }
            }

            var deps = transitiveDeps.get(moduleName);
            for (var model : models.values()) {
                String internalName = model.thisClass().asInternalName();
                String pkg = packageOf(internalName);
                if (!exportedPkgs.contains(pkg)) continue;
                if (!isAPIVisible(internalName, models, innerInfo)) continue;

                var classRefs = new TreeSet<String>();
                model.superclass().ifPresent(s -> classRefs.add(s.asInternalName()));
                for (var iface : model.interfaces()) classRefs.add(iface.asInternalName());
                model.findAttribute(Attributes.signature()).ifPresent(attr -> {
                    ClassSignature sig = attr.asClassSignature();
                    for (var param : sig.typeParameters()) collectTypeParamTypes(param, classRefs);
                    collectSignatureTypes(sig.superclassSignature(), classRefs);
                    for (var iface : sig.superinterfaceSignatures()) collectSignatureTypes(iface, classRefs);
                });
                checkExportedRefs(moduleName, internalName, classRefs, exportedPkgs, deps,
                        packageToModule, unqualifiedExports, failures);

                for (FieldModel field : model.fields()) {
                    int flags = field.flags().flagsMask();
                    if ((flags & ClassFile.ACC_SYNTHETIC) != 0
                            || (flags & (ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED)) == 0) continue;
                    var refs = new TreeSet<String>();
                    collectDescriptorTypes(field.fieldType().stringValue(), refs);
                    field.findAttribute(Attributes.signature()).ifPresent(attr ->
                            collectSignatureTypes(attr.asTypeSignature(), refs));
                    checkExportedRefs(moduleName, internalName + "." + field.fieldName().stringValue(), refs,
                            exportedPkgs, deps, packageToModule, unqualifiedExports, failures);
                }

                for (MethodModel method : model.methods()) {
                    int flags = method.flags().flagsMask();
                    if ((flags & (ClassFile.ACC_SYNTHETIC | ClassFile.ACC_BRIDGE)) != 0
                            || (flags & (ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED)) == 0) continue;
                    var refs = new TreeSet<String>();
                    collectDescriptorTypes(method.methodType().stringValue(), refs);
                    method.findAttribute(Attributes.exceptions()).ifPresent(attr -> {
                        for (var ex : attr.exceptions()) refs.add(ex.asInternalName());
                    });
                    method.findAttribute(Attributes.signature()).ifPresent(attr -> {
                        MethodSignature sig = attr.asMethodSignature();
                        for (var param : sig.typeParameters()) collectTypeParamTypes(param, refs);
                        for (var arg : sig.arguments()) collectSignatureTypes(arg, refs);
                        collectSignatureTypes(sig.result(), refs);
                        for (var ex : sig.throwableSignatures()) collectSignatureTypes(ex, refs);
                    });
                    checkExportedRefs(moduleName, internalName + "." + method.methodName().stringValue(), refs,
                            exportedPkgs, deps, packageToModule, unqualifiedExports, failures);
                }
            }
        }
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    /// Recursively checks whether a top-level or nested class is visible in the exported API.
    private static boolean isAPIVisible(String internalName, Map<String, ClassModel> models,
                                        Map<String, InnerClassInfo> innerInfo) {
        var model = models.get(internalName);
        if (model == null) return false;
        var info = innerInfo.get(internalName);
        if (info == null) {
            return (model.flags().flagsMask() & ClassFile.ACC_PUBLIC) != 0;
        }
        if (info.innerName().isEmpty()) return false;
        if ((info.flagsMask() & (ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED)) == 0) return false;
        var outer = info.outerClass();
        return outer.isEmpty() || isAPIVisible(outer.get().asInternalName(), models, innerInfo);
    }

    /// Extracts all object internal names referenced inside a JVM field or method descriptor.
    private static void collectDescriptorTypes(String descriptor, Set<String> out) {
        var matcher = OBJECT_TYPE.matcher(descriptor);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
    }

    /// Collects binary class references declared in generic type parameter bounds.
    private static void collectTypeParamTypes(Signature.TypeParam param, Set<String> out) {
        param.classBound().ifPresent(bound -> collectSignatureTypes(bound, out));
        for (var bound : param.interfaceBounds()) collectSignatureTypes(bound, out);
    }

    /// Recursively collects binary class references from a generic signature tree.
    private static void collectSignatureTypes(Signature sig, Set<String> out) {
        switch (sig) {
            case Signature.ClassTypeSig classSig -> {
                out.add(internalName(classSig));
                classSig.outerType().ifPresent(outer -> collectSignatureTypes(outer, out));
                for (var arg : classSig.typeArgs()) {
                    if (arg instanceof Signature.TypeArg.Bounded bounded) {
                        collectSignatureTypes(bounded.boundType(), out);
                    }
                }
            }
            case Signature.ArrayTypeSig arraySig -> collectSignatureTypes(arraySig.componentSignature(), out);
            default -> {}
        }
    }

    /// Reconstructs the JVM internal class name for a possibly nested class signature.
    private static String internalName(Signature.ClassTypeSig sig) {
        var outer = sig.outerType();
        if (outer.isPresent()) {
            return internalName(outer.get()) + "$" + sig.className();
        }
        return sig.className();
    }

    /// Extracts the dot-separated package name from a JVM internal class name.
    private static String packageOf(String internalName) {
        int slash = internalName.lastIndexOf('/');
        return slash < 0 ? "" : internalName.substring(0, slash).replace('/', '.');
    }

    /// Validates that each referenced API type is transitively readable and unqualifiedly exported.
    private static void checkExportedRefs(String moduleName, String member, Set<String> refs,
                                          Set<String> exportedPkgs, Set<String> deps,
                                          Map<String, String> packageToModule,
                                          Map<String, Set<String>> unqualifiedExports,
                                          Set<String> failures) {
        for (String internal : refs) {
            String pkg = packageOf(internal);
            if (pkg.isEmpty() || pkg.equals("org.jetbrains.annotations") || pkg.startsWith("org.graalvm.")) continue;
            String targetMod = packageToModule.get(pkg);
            if (targetMod == null) {
                failures.add(moduleName + " :: " + member + " -> unresolved package " + pkg + " (" + internal + ")");
            } else if ("java.base".equals(targetMod)) {
                continue;
            } else if (targetMod.equals(moduleName)) {
                if (!exportedPkgs.contains(pkg)) {
                    failures.add(moduleName + " :: " + member + " -> non-exported internal type " + internal);
                }
            } else if (!deps.contains(targetMod)
                    || !unqualifiedExports.getOrDefault(targetMod, Set.of()).contains(pkg)) {
                failures.add(moduleName + " :: " + member + " -> " + internal
                        + " (from " + targetMod + ", package " + pkg + ")");
            }
        }
    }
}
