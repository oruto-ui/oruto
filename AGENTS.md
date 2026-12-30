# Oruto development guidelines

## Java and build

- Use Java 25 and the Gradle 9 wrapper. Every published module must declare a JPMS descriptor in `module-info.java`.
- Use LF line endings for text files. Write code, comments, documentation, and commit messages in English.
- Run `./gradlew check --configuration-cache` before submitting changes.

## Nullability and immutability

- Annotate every new class and package with JetBrains `@NotNullByDefault`.
- Mark every nullable type use with `@Nullable`, including fields, parameters, return types, locals, array components, and type arguments.
- Mark immutable arrays and collections with `@Unmodifiable` (for example, `String @Unmodifiable []`). Use `@UnmodifiableView` for read-only views whose backing data may change.

## Naming and acronym casing

- Write standard acronyms in uppercase in type names and mid/trailing identifier segments (for example, `SVG`, `GPU`, `CPU`, `PDF`, `PNG`, `HDR`, `SDR`, `SRGB`, `RGB`, `RGBA`, `3D`, `2D`, `UI`, `IME`, `TUI`, `PTY`, `KMS`, `GBM`, `XDG`, `XCB`, `XDND`, `SDL3`, `PWA`, `ABI`, `API`, `SPI`, `GL`, `GLES`, `WGL`, `EGL`, `VK`, `DXGI`, `GLSL`, `SPIRV`, `WGSL`, `MSL`, `HLSL`, `CFF`, `SFNT`, `WOFF2`, `COLR`, `XML`, `CSS`, `HTML`, `JSON`, `URI`, `URL`, `UTF`, `OSR`, `MPV`, `AVF`, `UIA`, `DPI`, `HID`, `DIB`, `COM`).
- Preserve mixed-case brand, proper-noun, and numeronym forms: `Wasm`, `Id`, `MacOS`, `WebGPU`, `OpenGL`, `WebView`, `WebView2`, `OpenType`, `TrueType`, `FreeType`, `HarfBuzz`, `Wayland`, `Vulkan`, `Metal`, `Direct3D`, `Win32`, `ConPTY`, `A11y`, and `I18n`.
- Keep the leading acronym all-lowercase in methods, fields, parameters, and locals (for example, `svg()`, `gpuBackend()`, `cpuRenderer()`, `uiRuntime()`, `dpiScale()`, `utf8Bytes()`, `uri()`, `url()`). Keep constants and enum constants in `UPPER_SNAKE_CASE`.
- Avoid stacked multi-acronym walls by using clearer wording or package-scoped names (for example, `GPUBackend` instead of `GPUHAL`, `OpenGLBackend` instead of `GLGPUBackend`, and `XMLParser` / `CSSStylesheet` inside `org.glavo.oruto.svg`).
- Keep JPMS module names, Java package names, Gradle module directories/artifact IDs, provider `id()` strings, CLI flags, and option keys all-lowercase.

## Documentation

Document every class, field, and method with `///` Markdown Javadoc. Describe observable behavior and constraints concisely. Add short inline comments for non-obvious logic.

## Architectural guardrails

- Keep core modules and SPI contracts independent of `java.desktop`.
- Safe `MemorySegment` operations are permitted. Never reference `Linker`, `SymbolLookup`, `FunctionDescriptor`, `AddressLayout`, or `MemorySegment.reinterpret` in core modules or SPI contracts. Never require `--enable-native-access` there.
- Avoid all runtime reflection to preserve Tier 2 AOT compatibility with `native-image`. Use standard `ServiceLoader` for service discovery.

## Git Commit

- Only create commits when explicitly asked. Follow the existing concise imperative subject style (e.g., `Add ...`, `Prevent ...`, `Fix ...`).
- When an agent creates a commit, append a blank line followed by an `Assisted-by:` Git trailer in lowercase kebab-case (format examples only—never copy literally: `Assisted-by: codex:gpt-6.3-astra`, `Assisted-by: antigravity:gemini-4-neon`):
  1. If `HANE_ASSISTED_BY` is set in the environment, use its value verbatim.
  2. Otherwise, check whether `AGENTS.local.md` exists at the repository root (read it directly by path, as search tools may skip gitignored files) and apply any rule matching the current agent.
  3. Otherwise, if both the agent name and exact model identifier are explicitly known from runtime context or the user, use `Assisted-by: <agent>:<model>`.
  4. If the exact model identifier is still unknown, **never guess or infer from training data**—omit the model and write `Assisted-by: <agent>` (or `Assisted-by: ai` if the agent name is also unknown).