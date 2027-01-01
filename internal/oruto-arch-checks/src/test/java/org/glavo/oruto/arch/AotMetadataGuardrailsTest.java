package org.glavo.oruto.arch;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.module.ModuleDescriptor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Fast, zero-dependency static guardrails ensuring GraalVM 25 AOT readiness on standard OpenJDK 25.
@NotNullByDefault
class AotMetadataGuardrailsTest {
    /// Allowed GraalVM 25 unified reachability metadata top-level schema keys.
    private static final @Unmodifiable Set<String> VALID_TOP_KEYS = Set.of(
            "foreign", "resources", "reflection", "jni", "bundles", "serialization", "proxies");

    /// Canonical C ABI type tokens permitted in foreign downcall/upcall descriptors.
    private static final @Unmodifiable Set<String> VALID_ABI_TYPES = Set.of(
            "void", "char", "short", "int", "long", "long long", "float", "double", "void*");

    /// Resource lookup method names scanned in bytecode.
    private static final @Unmodifiable Set<String> RESOURCE_LOOKUPS = Set.of(
            "getResource", "getResourceAsStream");

    /// Root repository directory supplied by Gradle.
    private static Path repoRoot() {
        return Path.of(System.getProperty("oruto.root", "."));
    }

    /// GraalVM 25 expects the C layout for a single byte, including inside structures.
    @Test
    void usesCharForByteLayouts() {
        assertTrue(isValidABIType("char"));
        assertFalse(isValidABIType("byte"));
        assertFalse(isValidABIType("struct(int,byte)"));
    }

    /// Validates JSON syntax, canonical paths, ABI tokens, and duplicate-free foreign descriptors across all modules.
    @Test
    void validatesAllReachabilityMetadataFiles() throws IOException {
        Path root = repoRoot();
        var metadataFiles = findMetadataFiles(root);
        assertFalse(metadataFiles.isEmpty(), "Expected reachability-metadata.json files in repository");

        for (Path file : metadataFiles) {
            Path rel = root.relativize(file);
            String norm = rel.toString().replace('\\', '/');
            String moduleName = moduleDirNameFromRelative(norm);
            assertNotNull(moduleName, "Unexpected metadata path: " + norm);
            String expectedSuffix = "/src/main/resources/META-INF/native-image/org.glavo.oruto/"
                    + moduleName + "/reachability-metadata.json";
            assertTrue(norm.endsWith(expectedSuffix), "Non-canonical metadata path: " + norm);

            String text = Files.readString(file, StandardCharsets.UTF_8);
            Object parsed = new JSONParser(text).parseRoot();
            assertInstanceOf(Map.class, parsed, "Root must be a JSON object: " + norm);
            @SuppressWarnings("unchecked")
            Map<String, Object> obj = (Map<String, Object>) parsed;

            for (String key : obj.keySet()) {
                assertTrue(VALID_TOP_KEYS.contains(key), "Invalid top-level key '" + key + "' in " + norm);
            }
            if (obj.containsKey("foreign")) {
                @SuppressWarnings("unchecked")
                Map<String, Object> foreign = (Map<String, Object>) obj.get("foreign");
                validateForeignList(norm, foreign, "downcalls");
                validateForeignList(norm, foreign, "upcalls");
            }
            if (obj.containsKey("resources")) {
                assertInstanceOf(List.class, obj.get("resources"), "'resources' must be an array in " + norm);
                @SuppressWarnings("unchecked")
                List<Object> resources = (List<Object>) obj.get("resources");
                for (Object item : resources) {
                    assertInstanceOf(Map.class, item, "Each resource entry must be an object in " + norm);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> entry = (Map<String, Object>) item;
                    assertInstanceOf(String.class, entry.get("glob"), "Resource entry missing string 'glob' in " + norm);
                }
            }
        }
    }

    /// Every native FFM backend module must provide a valid metadata file with non-empty foreign downcalls.
    @Test
    void everyNativeBackendDeclaresForeignMetadata() throws IOException {
        Path root = repoRoot();
        String[] dirs = System.getProperty("oruto.backends").split(File.pathSeparator);
        int expected = Integer.parseInt(System.getProperty("oruto.backendCount", "0"));
        assertTrue(expected > 0, "Missing -Doruto.backendCount property");
        assertEquals(expected, dirs.length, "Expected " + expected + " native backend modules");
        for (String dir : dirs) {
            Path classesDir = Path.of(dir);
            String moduleName = readModuleName(classesDir);
            String moduleRel = moduleDirForJpms(moduleName);
            String leafName = Path.of(moduleRel).getFileName().toString();
            Path meta = root.resolve(moduleRel)
                    .resolve("src/main/resources/META-INF/native-image/org.glavo.oruto")
                    .resolve(leafName)
                    .resolve("reachability-metadata.json");
            assertTrue(Files.isRegularFile(meta), "Missing reachability-metadata.json for " + moduleName + " at " + meta);
            @SuppressWarnings("unchecked")
            Map<String, Object> obj = (Map<String, Object>) new JSONParser(Files.readString(meta, StandardCharsets.UTF_8)).parseRoot();
            assertTrue(obj.containsKey("foreign"), "Missing 'foreign' section in " + meta);
            @SuppressWarnings("unchecked")
            Map<String, Object> foreign = (Map<String, Object>) obj.get("foreign");
            @SuppressWarnings("unchecked")
            List<Object> downcalls = (List<Object>) foreign.get("downcalls");
            assertNotNull(downcalls, "Missing 'downcalls' in " + meta);
            assertFalse(downcalls.isEmpty(), "Empty 'downcalls' in " + meta);
        }
    }

    /// ABI helper modules stay zero-restricted and therefore require no native-image foreign metadata.
    @Test
    void abiHelpersRequireNoForeignMetadata() throws IOException {
        String[] dirs = System.getProperty("oruto.abi").split(File.pathSeparator);
        assertTrue(dirs.length > 0, "Missing -Doruto.abi property");
        var cf = java.lang.classfile.ClassFile.of();
        for (String dir : dirs) {
            Path classesDir = Path.of(dir);
            try (var files = Files.walk(classesDir)) {
                for (Path cls : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                    var model = cf.parse(Files.readAllBytes(cls));
                    for (var entry : model.constantPool()) {
                        if (entry instanceof java.lang.classfile.constantpool.MemberRefEntry ref) {
                            String owner = ref.owner().asInternalName();
                            String name = ref.name().stringValue();
                            boolean restricted = ArchitectureGuardrailsTest.isRestrictedFFMCall(owner, name);
                            assertFalse(restricted, () -> model.thisClass().asInternalName() + " calls " + owner + "." + name);
                        }
                    }
                }
            }
        }
    }

    /// Modules invoking getResource/getResourceAsStream must declare resource globs covering every runtime asset,
    /// including processed resources generated into build/resources/main.
    @Test
    void classpathResourcesAreCoveredByMetadata() throws IOException {
        Path root = repoRoot();
        var allDirs = new ArrayList<String>();
        allDirs.addAll(List.of(System.getProperty("oruto.classes").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.desktopBridges").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.backends").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.abi").split(File.pathSeparator)));

        for (String dir : allDirs) {
            Path classesDir = Path.of(dir);
            if (!usesResourceLookup(classesDir)) continue;
            String moduleName = readModuleName(classesDir);
            String moduleRel = moduleDirForJpms(moduleName);
            String moduleLeaf = Path.of(moduleRel).getFileName().toString();
            Path srcResRoot = root.resolve(moduleRel).resolve("src/main/resources");
            Path builtResRoot = root.resolve(moduleRel).resolve("build/resources/main");

            var runtimeFiles = new TreeSet<String>();
            for (Path resRoot : List.of(srcResRoot, builtResRoot)) {
                if (!Files.isDirectory(resRoot)) continue;
                try (var stream = Files.walk(resRoot)) {
                    for (Path p : stream.filter(Files::isRegularFile).toList()) {
                        String rel = resRoot.relativize(p).toString().replace('\\', '/');
                        if (rel.startsWith("META-INF/")) continue;
                        if (rel.endsWith("OFL.txt") || rel.endsWith("LICENSE.txt") || rel.contains("LICENSE-")) continue;
                        runtimeFiles.add(rel);
                    }
                }
            }
            if (runtimeFiles.isEmpty()) continue;

            Path meta = srcResRoot.resolve("META-INF/native-image/org.glavo.oruto")
                    .resolve(moduleLeaf)
                    .resolve("reachability-metadata.json");
            assertTrue(Files.isRegularFile(meta),
                    "Module " + moduleName + " loads resources " + runtimeFiles + " but lacks " + meta);
            @SuppressWarnings("unchecked")
            Map<String, Object> obj = (Map<String, Object>) new JSONParser(Files.readString(meta, StandardCharsets.UTF_8)).parseRoot();
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> entries = (List<Map<String, Object>>) obj.get("resources");
            assertNotNull(entries, "Missing 'resources' section in " + meta);

            var patterns = entries.stream()
                    .map(e -> globToPattern((String) e.get("glob")))
                    .toList();
            for (String rf : runtimeFiles) {
                boolean matched = patterns.stream().anyMatch(p -> p.matcher(rf).matches());
                assertTrue(matched, "Runtime resource '" + rf + "' in " + moduleName + " is not covered by " + meta);
            }
        }
    }

    /// Verifies 100% parity between every module-info.class provides entry and META-INF/services/<spi>.
    @Test
    void jpmsProvidesMatchServiceFiles() throws IOException {
        Path root = repoRoot();
        var violations = new TreeSet<String>();
        var allDirs = new ArrayList<String>();
        allDirs.addAll(List.of(System.getProperty("oruto.classes").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.backends").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.desktopBridges").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.abi").split(File.pathSeparator)));

        for (String dir : allDirs) {
            Path classesDir = Path.of(dir);
            Path moduleInfo = classesDir.resolve("module-info.class");
            if (!Files.isRegularFile(moduleInfo)) continue;
            ModuleDescriptor descriptor;
            try (var in = Files.newInputStream(moduleInfo)) {
                descriptor = ModuleDescriptor.read(in);
            }
            String moduleRel = moduleDirForJpms(descriptor.name());
            Path servicesDir = root.resolve(moduleRel).resolve("src/main/resources/META-INF/services");

            var declared = new LinkedHashMap<String, Set<String>>();
            for (var provides : descriptor.provides()) {
                declared.put(provides.service(), new TreeSet<>(provides.providers()));
            }
            var listed = new LinkedHashMap<String, Set<String>>();
            if (Files.isDirectory(servicesDir)) {
                try (var stream = Files.list(servicesDir)) {
                    for (Path file : stream.filter(Files::isRegularFile).toList()) {
                        var providers = new TreeSet<String>();
                        for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                            int comment = raw.indexOf('#');
                            String p = (comment >= 0 ? raw.substring(0, comment) : raw).trim();
                            if (!p.isEmpty()) providers.add(p);
                        }
                        listed.put(file.getFileName().toString(), providers);
                    }
                }
            }
            var allServices = new TreeSet<String>(declared.keySet());
            allServices.addAll(listed.keySet());
            for (String spi : allServices) {
                var jpmsSet = declared.getOrDefault(spi, Set.of());
                var svcSet = listed.getOrDefault(spi, Set.of());
                if (!jpmsSet.equals(svcSet)) {
                    violations.add(descriptor.name() + " :: " + spi
                            + " (module-info=" + jpmsSet + ", META-INF/services=" + svcSet + ")");
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "JPMS provides / META-INF/services mismatch:\n"
                + String.join("\n", violations));
    }

    /// Verifies ServiceLoader.load uses constant Class literals and every service provider has a public no-arg constructor.
    @Test
    void serviceLoaderCallsAndProvidersAreAotSafe() throws IOException {
        Path root = repoRoot();
        var classBytesByName = new HashMap<String, byte[]>();
        var violations = new TreeSet<String>();
        var allDirs = new ArrayList<String>();
        allDirs.addAll(List.of(System.getProperty("oruto.classes").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.backends").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.desktopBridges").split(File.pathSeparator)));
        allDirs.addAll(List.of(System.getProperty("oruto.abi").split(File.pathSeparator)));

        for (String dir : allDirs) {
            Path classesDir = Path.of(dir);
            try (var files = Files.walk(classesDir)) {
                for (Path p : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                    byte[] bytes = Files.readAllBytes(p);
                    var model = ClassFile.of().parse(bytes);
                    String binaryName = model.thisClass().asInternalName().replace('/', '.');
                    classBytesByName.put(binaryName, bytes);
                    for (var method : model.methods()) {
                        method.code().ifPresent(code -> {
                            var instructions = new ArrayList<Instruction>();
                            for (CodeElement el : code) {
                                if (el instanceof Instruction inst) {
                                    instructions.add(inst);
                                }
                            }
                            for (int i = 0; i < instructions.size(); i++) {
                                if (instructions.get(i) instanceof InvokeInstruction inv
                                        && inv.owner().asInternalName().equals("java/util/ServiceLoader")
                                        && (inv.name().equalsString("load") || inv.name().equalsString("loadInstalled"))) {
                                    String desc = inv.type().stringValue();
                                    boolean literal = isConstantClassLoad(instructions, i, desc);
                                    if (!literal) {
                                        violations.add(binaryName + "." + method.methodName().stringValue()
                                                + " calls ServiceLoader.load" + desc + " without a constant Class literal");
                                    }
                                }
                            }
                        });
                    }
                }
            }
        }

        for (Path svcFile : findServiceFiles(root)) {
            for (String raw : Files.readAllLines(svcFile, StandardCharsets.UTF_8)) {
                int comment = raw.indexOf('#');
                String provider = (comment >= 0 ? raw.substring(0, comment) : raw).trim();
                if (provider.isEmpty()) continue;
                byte[] bytes = classBytesByName.get(provider);
                if (bytes == null) {
                    violations.add("Service provider not found in compiled classes: " + provider + " (" + svcFile + ")");
                    continue;
                }
                var model = ClassFile.of().parse(bytes);
                boolean hasPublicNoArg = model.methods().stream().anyMatch(m ->
                        m.methodName().equalsString("<init>")
                                && m.methodType().equalsString("()V")
                                && (m.flags().flagsMask() & ClassFile.ACC_PUBLIC) != 0);
                if (!hasPublicNoArg) {
                    violations.add("Service provider lacks public no-arg constructor: " + provider);
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
    }

    /// Validates a downcalls or upcalls list for ABI tokens and uniqueness.
    @SuppressWarnings("unchecked")
    private static void validateForeignList(String file, Map<String, Object> foreign, String listName) {
        if (!foreign.containsKey(listName)) return;
        assertInstanceOf(List.class, foreign.get(listName), listName + " must be an array in " + file);
        var seen = new HashSet<String>();
        for (Object item : (List<Object>) foreign.get(listName)) {
            assertInstanceOf(Map.class, item, "Foreign entry must be an object in " + file);
            var entry = (Map<String, Object>) item;
            Object retObj = entry.get("returnType");
            Object paramsObj = entry.get("parameterTypes");
            assertInstanceOf(String.class, retObj, "Missing returnType in " + file);
            assertInstanceOf(List.class, paramsObj, "Missing parameterTypes in " + file);
            String ret = (String) retObj;
            assertTrue(isValidABIType(ret), "Invalid returnType '" + ret + "' in " + file);
            var params = new ArrayList<String>();
            for (Object p : (List<Object>) paramsObj) {
                assertInstanceOf(String.class, p, "Parameter type must be string in " + file);
                String pt = (String) p;
                assertTrue(isValidABIType(pt), "Invalid parameterType '" + pt + "' in " + file);
                params.add(pt);
            }
            String optionsKey = entry.containsKey("options") ? String.valueOf(entry.get("options")) : "";
            String sig = ret + "(" + String.join(",", params) + ")" + optionsKey;
            assertTrue(seen.add(sig), "Duplicate " + listName + " signature '" + sig + "' in " + file);
        }
    }

    /// Accepts canonical C ABI scalars, pointers, and GraalVM 25 by-value {@code struct(...)} descriptors.
    private static boolean isValidABIType(String type) {
        if (VALID_ABI_TYPES.contains(type)) return true;
        if (type.startsWith("struct(") && type.endsWith(")")) {
            String inner = type.substring("struct(".length(), type.length() - 1).trim();
            if (inner.isEmpty()) return false;
            int depth = 0;
            int start = 0;
            for (int i = 0; i <= inner.length(); i++) {
                char c = i < inner.length() ? inner.charAt(i) : ',';
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ',' && depth == 0) {
                    if (!isValidABIType(inner.substring(start, i).trim())) return false;
                    start = i + 1;
                }
            }
            return depth == 0;
        }
        return false;
    }

    /// Checks whether any class inside {@code classesDir} invokes {@code getResource} or {@code getResourceAsStream}.
    private static boolean usesResourceLookup(Path classesDir) throws IOException {
        try (var files = Files.walk(classesDir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                var model = ClassFile.of().parse(Files.readAllBytes(p));
                for (var method : model.methods()) {
                    var codeOpt = method.code();
                    if (codeOpt.isEmpty()) continue;
                    for (CodeElement el : codeOpt.get()) {
                        if (el instanceof InvokeInstruction inv && RESOURCE_LOOKUPS.contains(inv.name().stringValue())) {
                            String owner = inv.owner().asInternalName();
                            if (owner.equals("java/lang/Class") || owner.equals("java/lang/ClassLoader")
                                    || owner.equals("java/lang/Module")) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    /// Reads the JPMS module name from a compiled classes directory.
    private static String readModuleName(Path classesDir) throws IOException {
        try (var in = Files.newInputStream(classesDir.resolve("module-info.class"))) {
            return ModuleDescriptor.read(in).name();
        }
    }

    /// Maps a JPMS module name to its repository-relative directory and validates it exists on disk.
    private static String moduleDirForJpms(String jpms) {
        String rel = switch (jpms) {
            case "org.glavo.oruto.example.android" -> "examples/android-demo";
            case "org.glavo.oruto.example.tui" -> "examples/tui-demo";
            case "org.glavo.oruto.scene3d" -> "modules/oruto-3d";
            case "org.glavo.oruto.charts.scene3d" -> "modules/oruto-charts-3d";
            case "org.glavo.oruto.nativeabi" -> "modules/oruto-native-abi";
            case "org.glavo.oruto.nativeinput" -> "modules/oruto-native-input";
            case "org.glavo.oruto.tui.nativeio" -> "modules/oruto-tui-native";
            default -> {
                if (jpms.startsWith("org.glavo.oruto.example.")) {
                    yield "examples/" + jpms.substring("org.glavo.oruto.example.".length());
                }
                yield "modules/oruto-" + jpms.substring("org.glavo.oruto.".length()).replace('.', '-');
            }
        };
        assertTrue(Files.isDirectory(repoRoot().resolve(rel)),
                "Resolved module directory does not exist for " + jpms + ": " + rel);
        return rel;
    }

    /// Extracts module directory leaf name from a normalized relative metadata path.
    private static @Nullable String moduleDirNameFromRelative(String norm) {
        int idx = norm.indexOf("/src/main/resources/");
        if (idx <= 0) return null;
        return Path.of(norm.substring(0, idx)).getFileName().toString();
    }

    /// Finds all main reachability-metadata.json files across repository modules.
    private static List<Path> findMetadataFiles(Path root) throws IOException {
        var result = new ArrayList<Path>();
        for (Path base : moduleResourceRoots(root)) {
            Path metaRoot = base.resolve("META-INF/native-image");
            if (!Files.isDirectory(metaRoot)) continue;
            try (var stream = Files.walk(metaRoot)) {
                stream.filter(p -> p.getFileName().toString().equals("reachability-metadata.json"))
                        .forEach(result::add);
            }
        }
        return result;
    }

    /// Finds all main META-INF/services files across repository modules.
    private static List<Path> findServiceFiles(Path root) throws IOException {
        var result = new ArrayList<Path>();
        for (Path base : moduleResourceRoots(root)) {
            Path svcRoot = base.resolve("META-INF/services");
            if (!Files.isDirectory(svcRoot)) continue;
            try (var stream = Files.list(svcRoot)) {
                stream.filter(Files::isRegularFile).forEach(result::add);
            }
        }
        return result;
    }

    /// Lists resource roots for published modules and examples.
    private static List<Path> moduleResourceRoots(Path root) throws IOException {
        var roots = new ArrayList<Path>();
        for (String group : List.of("modules", "examples")) {
            try (var children = Files.list(root.resolve(group))) {
                children.filter(Files::isDirectory)
                        .filter(p -> group.equals("examples") || p.getFileName().toString().startsWith("oruto-"))
                        .map(p -> p.resolve("src/main/resources"))
                        .filter(Files::isDirectory)
                        .forEach(roots::add);
            }
        }
        return roots;
    }

    /// Converts a GraalVM resource glob (`*`, `**`) into a regex pattern.
    private static Pattern globToPattern(String glob) {
        var sb = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                    sb.append(".*");
                    i++;
                } else {
                    sb.append("[^/]*");
                }
            } else if ("\\.^$|?+()[]{}".indexOf(c) >= 0) {
                sb.append('\\').append(c);
            } else {
                sb.append(c);
            }
        }
        sb.append('$');
        return Pattern.compile(sb.toString());
    }

    /// Minimal strict recursive-descent JSON parser for zero-dependency guardrail checks.
    @NotNullByDefault
    private static final class JSONParser {
        /// Source JSON text.
        private final String src;
        /// Current cursor offset.
        private int pos;

        /// Constructs a parser over {@code src}.
        JSONParser(String src) {
            this.src = src;
        }

        /// Parses one JSON value and rejects trailing non-whitespace tokens.
        Object parseRoot() {
            skipWs();
            Object v = parseValue();
            skipWs();
            if (pos != src.length()) throw new IllegalArgumentException("Trailing JSON content at " + pos);
            return v;
        }

        /// Parses an object, array, string, boolean, null, or number value.
        private Object parseValue() {
            skipWs();
            if (pos >= src.length()) throw new IllegalArgumentException("Unexpected end of JSON");
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> expectLiteral("true", Boolean.TRUE);
                case 'f' -> expectLiteral("false", Boolean.FALSE);
                case 'n' -> expectLiteral("null", "");
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) yield parseNumber();
                    throw new IllegalArgumentException("Unexpected JSON char '" + c + "' at " + pos);
                }
            };
        }

        /// Parses a JSON number token.
        private Number parseNumber() {
            int start = pos;
            if (peek('-')) pos++;
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            boolean isFloat = false;
            if (peek('.')) {
                isFloat = true;
                pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            if (peek('e') || peek('E')) {
                isFloat = true;
                pos++;
                if (peek('+') || peek('-')) pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            String token = src.substring(start, pos);
            return isFloat ? Double.parseDouble(token) : Long.parseLong(token);
        }

        /// Parses a JSON object into insertion-ordered map.
        private Map<String, Object> parseObject() {
            pos++;
            var map = new LinkedHashMap<String, Object>();
            skipWs();
            if (peek('}')) { pos++; return map; }
            while (true) {
                skipWs();
                String key = parseString();
                skipWs();
                expect(':');
                Object val = parseValue();
                if (map.put(key, val) != null) {
                    throw new IllegalArgumentException("Duplicate JSON key '" + key + "'");
                }
                skipWs();
                if (peek(',')) { pos++; continue; }
                expect('}');
                return map;
            }
        }

        /// Parses a JSON array.
        private List<Object> parseArray() {
            pos++;
            var list = new ArrayList<Object>();
            skipWs();
            if (peek(']')) { pos++; return list; }
            while (true) {
                list.add(parseValue());
                skipWs();
                if (peek(',')) { pos++; continue; }
                expect(']');
                return list;
            }
        }

        /// Parses a JSON double-quoted string.
        private String parseString() {
            expect('"');
            var sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= src.length()) throw new IllegalArgumentException("Unterminated escape");
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        default -> throw new IllegalArgumentException("Unsupported escape \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        /// Matches a literal keyword.
        private Object expectLiteral(String lit, Object value) {
            if (!src.startsWith(lit, pos)) throw new IllegalArgumentException("Expected " + lit + " at " + pos);
            pos += lit.length();
            return value;
        }

        /// Checks next character without consuming.
        private boolean peek(char c) {
            return pos < src.length() && src.charAt(pos) == c;
        }

        /// Consumes expected character or throws.
        private void expect(char c) {
            if (!peek(c)) throw new IllegalArgumentException("Expected '" + c + "' at " + pos);
            pos++;
        }

        /// Advances past whitespace.
        private void skipWs() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) pos++;
        }
    }

    /// Walks backwards from a {@code ServiceLoader.load*} call accounting for multi-instruction
    /// {@code ClassLoader} argument expressions to verify the {@code Class<?>} argument is a constant literal.
    private static boolean isConstantClassLoad(List<Instruction> instructions, int invokeIndex, String desc) {
        int needed = desc.equals("(Ljava/lang/Class;Ljava/lang/ClassLoader;)Ljava/util/ServiceLoader;") ? 2 : 1;
        int depth = needed;
        for (int j = invokeIndex - 1; j >= 0; j--) {
            var inst = instructions.get(j);
            if (depth == 1
                    && inst instanceof ConstantInstruction.LoadConstantInstruction ldc
                    && ldc.constantValue() instanceof java.lang.constant.ClassDesc) {
                return true;
            }
            int delta = stackDelta(inst);
            if (delta == Integer.MIN_VALUE) {
                return false;
            }
            // Walking backwards inverts each instruction's net stack effect.
            depth -= delta;
            if (depth <= 0) {
                return false;
            }
        }
        return false;
    }

    /// Computes the net operand-stack slot delta for instructions that commonly compute a {@code ClassLoader} argument.
    private static int stackDelta(Instruction inst) {
        return switch (inst) {
            case ConstantInstruction.LoadConstantInstruction ldc -> ldc.typeKind().slotSize();
            case ConstantInstruction.IntrinsicConstantInstruction _ -> 1;
            case ConstantInstruction.ArgumentConstantInstruction _ -> 1;
            case LoadInstruction load -> load.typeKind().slotSize();
            case FieldInstruction fi -> switch (fi.opcode()) {
                case GETSTATIC -> fi.typeSymbol().descriptorString().equals("J")
                        || fi.typeSymbol().descriptorString().equals("D") ? 2 : 1;
                case GETFIELD -> (fi.typeSymbol().descriptorString().equals("J")
                        || fi.typeSymbol().descriptorString().equals("D") ? 2 : 1) - 1;
                default -> Integer.MIN_VALUE;
            };
            case InvokeInstruction inv -> {
                var mtd = inv.typeSymbol();
                int pops = 0;
                for (int k = 0; k < mtd.parameterCount(); k++) {
                    var p = mtd.parameterType(k).descriptorString();
                    pops += p.equals("J") || p.equals("D") ? 2 : 1;
                }
                if (inv.opcode() != Opcode.INVOKESTATIC) pops += 1;
                var ret = mtd.returnType().descriptorString();
                int pushes = ret.equals("V") ? 0 : (ret.equals("J") || ret.equals("D") ? 2 : 1);
                yield pushes - pops;
            }
            case TypeCheckInstruction _ -> 0;
            default -> Integer.MIN_VALUE;
        };
    }
}
