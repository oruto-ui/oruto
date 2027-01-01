# Windows Font Corpus Baseline

The 2026-12-29 baseline ran across 40 installed Windows font files plus bundled fixtures—69 face and variable-design combinations in total, all loading cleanly (installed font sets vary across machines).

```powershell
./gradlew :oruto-font-conformance:runFontConformanceReport "-Poruto.conformance.systemFonts=true" "-Poruto.conformance.maxFonts=40" "-Poruto.conformance.fuzzIterations=10000" "-Poruto.conformance.workers=10" --configuration-cache
```

Per-face results are written to `build/reports/conformance/scorecard.md`. Native measurements cover 10, 12, 14, 16, 20, and 24 px; a fitted outline counts as differing if its topology changes or any point or control bound differs by more than 1/32 px.

| Comparison | Samples | Differences | Fallbacks |
| :--- | ---: | ---: | ---: |
| FreeType unhinted checks | 7,438,013 | 0 | — |
| TrueType v40 samples across six sizes | 3,265,524 | 0 | 24 |
| CFF native samples across six sizes | 6,050,376 | 0 | 0 |
| Bundled HarfBuzz cases | 57 | 0 | — |
| Synthetic HarfBuzz cases | 52 | 0 | — |

## Unhinted Grayscale

All 1,555,469 mask comparisons at 32 px matched byte for byte (retaining the 26 dB per-glyph gate). Measuring visible ink edges without transparent bitmap padding eliminated all 52 earlier failures (34 Nirmala, 17 Bahnschrift, and 1 Source Han Sans SC Light), reducing the maximum absolute pixel error from 184 to 0.

## Native Coverage

All 9,315,900 samples matched FreeType's grayscale and horizontal LCD masks byte for byte at the tested origins, including all 24 fallback samples, with zero maximum pixel error across all 360 face/size rows. Fitted TrueType and CFF points, contour endpoints, and control bounds matched exactly; across all 102 CFF rows, peak point and control-bound error dropped from 0.01561 px to 0 relative to `ddf94c43`.

| Native comparison | Rows | Previous gray MSE | Current gray MSE | Previous LCD MSE | Current LCD MSE |
| :--- | ---: | ---: | ---: | ---: | ---: |
| TrueType v40 | 258 | 0.003205 | 0 | 0.003075 | 0 |
| CFF1/CFF2 | 102 | 0 | 0 | 0 | 0 |

*Table averages per-row MSE with equal weight (including fallbacks); previous values are from `9c02e845`.*

Notable edge cases:
- **TrueType program fallback**: Noto Sans Mongolian glyphs 3477 and 3493 execute a `CALL` on an empty stack; their standalone masks fall back to unhinted device coordinates, while composite parents 3618 and 3620 retain their own placement after discarding the failed component edits. Those four glyphs across six sizes remain excluded from fitted-point comparisons.
- **Overlap sampling**: Overlap oversampling applies only to identical contours that can enclose ink (not retraced two-point segments); under standard FreeType flags, Noto Serif CJK SC Medium glyph 61784 at 10 px matches in both modes.
- **CFF smooth fitting**: Stem edges stay ordered while preserving original interpolation slope after the second alignment pass; cubic controls and endpoints share the rasterizer's 26.6 grid, closure is decided before quantization, and layout advances remain unchanged.

See [Light Hinting Comparison](light-hinting.md) for separate native CFF and automatic TrueType light measurements.

## Shaping and Consistency

Shaping comparisons require identical glyph IDs and clusters within a 1-design-unit position tolerance (run without an external HarfBuzz test tree). Seed `810025` completed 10,000 valid-input iterations and 195,540 glyph comparisons on unchanged bundled fonts for consistency verification.
