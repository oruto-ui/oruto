package org.glavo.oruto.arch;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.reflect.AccessFlag;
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
    /// Packages covered by the 100% Flutter-style naming-uniformity invariant.
    private static final Set<String> UNIFORM_PACKAGES = Set.of(
            "org/glavo/oruto/core/widgets",
            "org/glavo/oruto/widgets",
            "org/glavo/oruto/widgets/collection",
            "org/glavo/oruto/widgets/editor",
            "org/glavo/oruto/widgets/svg",
            "org/glavo/oruto/widgets/docking",
            "org/glavo/oruto/canvas",
            "org/glavo/oruto/webview",
            "org/glavo/oruto/media",
            "org/glavo/oruto/terminal",
            "org/glavo/oruto/scene3d",
            "org/glavo/oruto/charts",
            "org/glavo/oruto/charts/scene3d",
            "org/glavo/oruto/devtools/ui",
            "org/glavo/oruto/theme/material3/component",
            "org/glavo/oruto/theme/fluent2/component",
            "org/glavo/oruto/widgets/osk",
            "org/glavo/oruto/widgets/icon",
            "org/glavo/oruto/widgets/filechooser",
            "org/glavo/oruto/widgets/document",
            "org/glavo/oruto/particles"
    );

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

    /// Ensures {@code ImageCodecRegistry} contains zero constant-pool references to concrete codec plugins.
    @Test
    void imageCodecRegistryReferencesNoConcreteCodecs() throws IOException {
        var index = indexClasses();
        assertIsolated(index, "org/glavo/oruto/image/ImageCodecRegistry", List.of(), List.of(
                "org/glavo/oruto/image/internal/png/",
                "org/glavo/oruto/image/internal/qoi/",
                "org/glavo/oruto/image/png/",
                "org/glavo/oruto/image/qoi/",
                "org/glavo/oruto/image/jpeg/",
                "org/glavo/oruto/image/bmp/",
                "org/glavo/oruto/image/gif/",
                "org/glavo/oruto/image/ico/",
                "org/glavo/oruto/image/hdr/",
                "org/glavo/oruto/image/system/"
        ));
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

        assertIsolated(index, "org/glavo/oruto/widgets/ButtonMatrix", List.of(
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/TextField",
                "org/glavo/oruto/widgets/ComboBox",
                "org/glavo/oruto/widgets/ActionButton"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/DropZone", List.of(
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/TextField",
                "org/glavo/oruto/widgets/Calendar"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/AdaptiveScaffold", List.of(
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/Calendar",
                "org/glavo/oruto/widgets/ColorPicker"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/Slider", List.of(
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/TextField",
                "org/glavo/oruto/widgets/Calendar"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/Dialog", List.of(
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/Calendar",
                "org/glavo/oruto/widgets/ColorPicker"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/charts/CartesianChart", List.of(
                "org/glavo/oruto/charts/PieChart",
                "org/glavo/oruto/charts/SankeyChart",
                "org/glavo/oruto/charts/TreemapChart",
                "org/glavo/oruto/charts/PieChartWidget",
                "org/glavo/oruto/charts/SankeyChartWidget",
                "org/glavo/oruto/charts/TreemapChartWidget"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/media/Video", List.of(
                "org/glavo/oruto/media/MediaControls",
                "org/glavo/oruto/media/MediaControlsWidget",
                "org/glavo/oruto/media/MediaPlayerView",
                "org/glavo/oruto/media/MediaPlayerWidget"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/ControllerGlyph", List.of(
                "org/glavo/oruto/widgets/ActionButton",
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/TextField",
                "org/glavo/oruto/widgets/ComboBox",
                "org/glavo/oruto/widgets/Calendar",
                "org/glavo/oruto/widgets/ColorPicker"
        ), List.of());

        assertIsolated(index, "org/glavo/oruto/widgets/GamepadPromptBar", List.of(
                "org/glavo/oruto/widgets/ActionButton",
                "org/glavo/oruto/widgets/Dialog",
                "org/glavo/oruto/widgets/Tabs",
                "org/glavo/oruto/widgets/Slider",
                "org/glavo/oruto/widgets/TextField",
                "org/glavo/oruto/widgets/ComboBox",
                "org/glavo/oruto/widgets/Calendar",
                "org/glavo/oruto/widgets/ColorPicker"
        ), List.of());
    }

    /// Walks bytecode superclasses to check whether {@code internalName} extends {@code targetSuper}.
    private static boolean extendsClass(Map<String, ClassModel> models, String internalName, String targetSuper) {
        var current = internalName;
        var seen = new HashSet<String>();
        while (current != null && seen.add(current)) {
            if (current.equals(targetSuper)) return true;
            var model = models.get(current);
            if (model == null) return false;
            var sup = model.superclass();
            current = sup.map(ClassEntry::asInternalName).orElse(null);
        }
        return false;
    }

    /// Walks bytecode interfaces and superclasses to check whether {@code internalName} implements {@code targetIface}.
    private static boolean implementsInterface(Map<String, ClassModel> models, String internalName, String targetIface) {
        var current = internalName;
        var seen = new HashSet<String>();
        while (current != null && seen.add(current)) {
            var model = models.get(current);
            if (model == null) return false;
            for (var iface : model.interfaces()) {
                if (iface.asInternalName().equals(targetIface)) return true;
                if (implementsInterface(models, iface.asInternalName(), targetIface)) return true;
            }
            current = model.superclass().map(ClassEntry::asInternalName).orElse(null);
        }
        return false;
    }

    /// Enforces 100% Flutter-style naming uniformity across all core, widgets, and extension packages:
    /// every concrete public retained {@code Widget} ends with {@code Widget}, and no concrete
    /// {@code WidgetSpec} ends with {@code Spec}.
    @Test
    void namingUniformityAcrossAllWidgetPackages() throws IOException {
        var index = indexClasses();
        var models = new HashMap<String, ClassModel>();
        for (var entry : index.entrySet()) {
            models.put(entry.getKey(), ClassFile.of().parse(Files.readAllBytes(entry.getValue())));
        }
        var widgetViolations = new java.util.TreeSet<String>();
        var specViolations = new java.util.TreeSet<String>();
        for (var entry : models.entrySet()) {
            String name = entry.getKey();
            int slash = name.lastIndexOf('/');
            if (slash < 0) continue;
            String pkg = name.substring(0, slash);
            if (!UNIFORM_PACKAGES.contains(pkg)) continue;
            String simple = name.substring(slash + 1);
            if (simple.contains("$")) continue; // Skip nested helper classes.
            var model = entry.getValue();
            var flags = model.flags();
            if (!flags.has(AccessFlag.PUBLIC) || flags.has(AccessFlag.ABSTRACT) || flags.has(AccessFlag.INTERFACE)) {
                continue;
            }
            if (extendsClass(models, name, "org/glavo/oruto/core/component/Widget")
                    && !simple.endsWith("Widget")) {
                widgetViolations.add(name);
            }
            if (implementsInterface(models, name, "org/glavo/oruto/core/component/WidgetSpec")
                    && simple.endsWith("Spec")) {
                specViolations.add(name);
            }
        }
        assertTrue(widgetViolations.isEmpty(),
                "Concrete public retained Widget subclasses must end with 'Widget': " + widgetViolations);
        assertTrue(specViolations.isEmpty(),
                "Concrete public WidgetSpec classes must use short names without 'Spec' suffix: " + specViolations);
    }
}
