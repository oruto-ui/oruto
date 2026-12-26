# Oruto localization

Use one UTF-8 file per BCP 47 locale, for example `studio_en.ftl` or
`studio_zh-CN.mf2`. The default locale defines method names, parameter
order and types. Translation parameters must match the default signature.
Missing messages use the base pattern unless strict mode is enabled.

The cacheable `GenerateI18nTask` in `build-logic` supplies the compiler
classpath, Java toolchain, input directory and generated source directory.
See `examples/gallery/build.gradle.kts` for a consumer. Run `:examples:gallery:generateI18n`
to inspect the generated `StudioMessages.java`. Studio follows the JVM display
locale at startup and checks it again when the window regains focus. An
unsupported language falls back to English. Choose **View → Language** to
override it or select **Automatic (System)** to resume automatic matching.

Studio ships English, Simplified Chinese, Japanese, Arabic and traditional
Mongolian (`mn-Mong`). In Mongolian, text flows top to bottom with columns
progressing left to right. Use the mouse wheel to scroll across Clip Studio.
The notes editor follows the vertical flow. Tables keep horizontal rows. Switching languages
preserves the current document. Sample notes use the startup language.

The gallery loads [Noto Sans Mongolian](https://github.com/google/fonts/tree/main/ofl/notosansmongolian)
on demand for missing Mongolian glyphs. The unmodified font and its SIL Open
Font License are packaged together in `org/glavo/oruto/example/gallery/fonts/`.

The compiler also accepts positional arguments:

```text
I18nCompilerMain <input> <output> <base-tag> <package> <class> [strict]
```

The bundle dialect supports Fluent terms, attributes, nested selectors and
formatting functions, and MF2 input declarations, single-selector matches,
escaped text and annotated placeholders. It does not implement arbitrary MF2
functions or multi-selector matching. A bare variable is a string unless a
typed use establishes another type. Use `INTEGER` or `:integer` for counts
and `select=ordinal` on a numeric MF2 input for ordinals.

The runtime implements ordinary-number rules from Unicode CLDR 48
[cardinals](https://github.com/unicode-org/cldr-json/blob/48.0.0/cldr-json/cldr-core/supplemental/plurals.json)
and [ordinals](https://github.com/unicode-org/cldr-json/blob/48.0.0/cldr-json/cldr-core/supplemental/ordinals.json).
Mongolian uses the requested single-form convention. The Unicode license
is included in the JAR under `META-INF/LICENSE-CLDR.txt`.
