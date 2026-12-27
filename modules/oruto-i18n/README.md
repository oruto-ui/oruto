# Oruto Localization (`oruto-i18n`)

`oruto-i18n` compiles Fluent (`.ftl`) and MessageFormat 2 (`.mf2`) message catalogs into statically typed Java message bundles at build time, with zero runtime reflection.

## Catalog Files

Place one UTF-8 file per BCP 47 locale in a bundle directory (for example, `studio_en.ftl` or `studio_zh-CN.mf2`). The base locale defines generated method names, parameter order, and parameter types; sibling locales must match those signatures. Missing keys fall back to the base locale unless strict mode is enabled.

## Gradle Integration and CLI

Use the cacheable `GenerateI18nTask` in `build-logic` to wire code generation into a Gradle source set (see `examples/gallery/build.gradle.kts` or the `oruto.example-app` convention plugin). Run `./gradlew :examples:gallery:generateI18n` to inspect the generated `StudioMessages.java` used by Oruto Gallery (which ships English, Simplified Chinese, Japanese, Arabic, and Traditional Mongolian `mn-Mong`).

You can also invoke the compiler directly:

```text
I18nCompilerMain <input> <output> <base-tag> <package> <class> [strict]
```

## Supported Dialect and Plurals

- **Fluent & MF2 subset**: Supports Fluent terms, attributes, nested selectors, and formatting functions, as well as MF2 input declarations, single-selector matches, escaped text, and annotated placeholders. Arbitrary MF2 functions and multi-selector matching are not implemented.
- **Parameter typing**: A bare variable defaults to `String` unless a typed use establishes another type. Use `INTEGER` or `:integer` for counts, and `select=ordinal` on a numeric MF2 input for ordinals.
- **Plural rules**: Implements ordinary-number [cardinals](https://github.com/unicode-org/cldr-json/blob/48.0.0/cldr-json/cldr-core/supplemental/plurals.json) and [ordinals](https://github.com/unicode-org/cldr-json/blob/48.0.0/cldr-json/cldr-core/supplemental/ordinals.json) from Unicode CLDR 48 (Mongolian uses a single form). The Unicode license is packaged in `META-INF/LICENSE-CLDR.txt`.
