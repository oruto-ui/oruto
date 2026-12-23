# Oruto development guidelines

## Java and build

- Use Java 25 and the Gradle 9 wrapper. Every published module must declare a JPMS descriptor in `module-info.java`.
- Use LF line endings for text files. Write code, comments, documentation, and commit messages in English.
- Run `./gradlew check --configuration-cache` before submitting changes.

## Nullability and immutability

- Annotate every new class and package with JetBrains `@NotNullByDefault`.
- Mark every nullable type use with `@Nullable`, including fields, parameters, return types, locals, array components, and type arguments.
- Mark immutable arrays and collections with `@Unmodifiable` (for example, `String @Unmodifiable []`). Use `@UnmodifiableView` for read-only views whose backing data may change.

## Documentation

Document every class, field, and method with `///` Markdown Javadoc. Describe observable behavior and constraints concisely. Add short inline comments for non-obvious logic.

## Architectural guardrails

- Keep core modules and SPI contracts independent of `java.desktop`.
- Safe `MemorySegment` operations are permitted. Never reference `Linker`, `SymbolLookup`, `FunctionDescriptor`, `AddressLayout`, or `MemorySegment.reinterpret` in core modules or SPI contracts. Never require `--enable-native-access` there.
- Avoid all runtime reflection to preserve Tier 2 AOT compatibility with `native-image`. Use standard `ServiceLoader` for service discovery.
