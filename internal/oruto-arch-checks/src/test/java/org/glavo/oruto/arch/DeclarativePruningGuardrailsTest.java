package org.glavo.oruto.arch;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Bytecode constant-pool guardrails proving Oruto's Flutter-style declarative widgets stay
/// independently prunable for Shadow JAR {@code minimize()} and GraalVM {@code native-image}.
@NotNullByDefault
final class DeclarativePruningGuardrailsTest {
    /// Umbrella facade class names forbidden across all published modules.
    private static final Set<String> FORBIDDEN_FACADES = Set.of(
            "UI", "CoreUI", "CollectionUI", "EditorUI", "SVGUI", "DockingUI", "CanvasUI"
    );

    /// Maps compiled internal class names (e.g. {@code org/glavo/oruto/core/widgets/Text}) to class file paths.
    private static Map<String, Path> indexClasses() throws IOException {
        var index = new HashMap<String, Path>();
        for (String property : new String[]{"oruto.classes", "oruto.desktopBridges", "oruto.backends", "oruto.abi"}) {
            String raw = System.getProperty(property);
            if (raw == null || raw.isBlank()) continue;
            for (String entry : raw.split(File.pathSeparator)) {
                var root = Path.of(entry);
                if (!Files.isDirectory(root)) continue;
                try (var stream = Files.walk(root)) {
                    for (var path : stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                        var rel = root.relativize(path).toString().replace(File.separatorChar, '/');
                        index.put(rel.substring(0, rel.length() - 6), path);
                    }
                }
            }
        }
        return index;
    }

    /// Extracts all {@link ClassEntry} internal names referenced by {@code classFile}'s constant pool.
    private static Set<String> constantPoolClassRefs(Path classFile) throws IOException {
        var model = ClassFile.of().parse(Files.readAllBytes(classFile));
        var refs = new HashSet<String>();
        for (var entry : model.constantPool()) {
            if (entry instanceof ClassEntry ce) {
                refs.add(ce.asInternalName());
            }
        }
        return refs;
    }

    /// Asserts that {@code internalName} exists and its constant pool excludes every forbidden class or prefix.
    private static void assertIsolated(
            Map<String, Path> index,
            String internalName,
            List<String> forbiddenExact,
            List<String> forbiddenPrefixes
    ) throws IOException {
        var path = index.get(internalName);
        assertNotNull(path, "Missing compiled class: " + internalName);
        var refs = constantPoolClassRefs(path);
        for (String bad : forbiddenExact) {
            assertFalse(refs.contains(bad),
                    internalName + " must not reference sibling class " + bad + " in its constant pool");
        }
        for (String prefix : forbiddenPrefixes) {
            for (String ref : refs) {
                assertFalse(ref.startsWith(prefix),
                        internalName + " must not reference " + ref + " (forbidden prefix " + prefix + ")");
            }
        }
    }

    /// Verifies that zero monolithic {@code *UI} facade classes remain anywhere in compiled modules.
    @Test
    void noMonolithicUIFacadesExist() throws IOException {
        var index = indexClasses();
        for (String internalName : index.keySet()) {
            int slash = internalName.lastIndexOf('/');
            String simple = slash < 0 ? internalName : internalName.substring(slash + 1);
            assertFalse(FORBIDDEN_FACADES.contains(simple),
                    "Forbidden monolithic facade class found: " + internalName);
        }
    }

    /// Proves representative declarative widgets do not fan out into unrelated sibling controls.
    @Test
    void declarativeWidgetsHaveZeroSiblingFanOut() throws IOException {
        var index = indexClasses();
        assertIsolated(index, "org/glavo/oruto/core/widgets/Text", List.of(
                "org/glavo/oruto/core/widgets/Grid",
                "org/glavo/oruto/core/widgets/FlowTable",
                "org/glavo/oruto/core/widgets/ExclusionFlow",
                "org/glavo/oruto/core/widgets/TextFlow",
                "org/glavo/oruto/core/widgets/ScrollView",
                "org/glavo/oruto/core/widgets/VirtualList",
                "org/glavo/oruto/core/widgets/Image",
                "org/glavo/oruto/core/widgets/MeshGradientView"
        ), List.of("org/glavo/oruto/widgets/"));

        assertIsolated(index, "org/glavo/oruto/core/widgets/Box", List.of(
                "org/glavo/oruto/core/widgets/Text",
                "org/glavo/oruto/core/widgets/Grid",
                "org/glavo/oruto/core/widgets/FlowTable",
                "org/glavo/oruto/core/widgets/ScrollView",
                "org/glavo/oruto/core/widgets/VirtualList",
                "org/glavo/oruto/core/widgets/Flex"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/ActionButton", List.of(
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/DialogWidget",
                "org/glavo/oruto/widgets/TextField",
                "org/glavo/oruto/widgets/TextFieldWidget",
                "org/glavo/oruto/widgets/ComboBox",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/SplitPane",
                "org/glavo/oruto/widgets/Sheet",
                "org/glavo/oruto/widgets/Popover",
                "org/glavo/oruto/widgets/Calendar",
                "org/glavo/oruto/widgets/ColorPicker"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/TextField", List.of(
                "org/glavo/oruto/widgets/ActionButton",
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/ComboBox",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/SplitPane",
                "org/glavo/oruto/widgets/Sheet",
                "org/glavo/oruto/widgets/Popover"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/Badge", List.of(
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/TextField",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/ComboBox"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/collection/VirtualTable", List.of(
                "org/glavo/oruto/widgets/collection/VirtualGrid",
                "org/glavo/oruto/widgets/collection/VirtualTree",
                "org/glavo/oruto/widgets/collection/VirtualGridWidget",
                "org/glavo/oruto/widgets/collection/VirtualTreeWidget"
        ), List.of());
    }
}
