# Light hinting comparison

The bundled comparison measures the same glyphs and physical origins against FreeType LIGHT. The line columns show the original flattened-segment fitter. The outline columns show the current font-aware fitter. MSE uses 8-bit grayscale samples. Higher PSNR indicates less error. Reproduce the current measurements with `./gradlew :oruto-font-conformance:runFontConformanceReport --configuration-cache`.

| Face | px | Line MSE | Outline MSE | Line PSNR (dB) | Outline PSNR (dB) |
|---|---:|---:|---:|---:|---:|
| GallerySansCJK | 12 | 877.347 | 570.530 | 18.70 | 20.57 |
| GallerySansCJK | 14 | 810.493 | 512.521 | 19.04 | 21.03 |
| GallerySansCJK | 16 | 809.098 | 444.236 | 19.05 | 21.65 |
| GallerySansArabic | 12 | 950.302 | 656.171 | 18.35 | 19.96 |
| GallerySansArabic | 14 | 883.684 | 742.415 | 18.67 | 19.42 |
| GallerySansArabic | 16 | 1112.417 | 888.886 | 17.67 | 18.64 |
| GalleryEmoji | 12 | 242.584 | 52.168 | 24.28 | 30.96 |
| GalleryEmoji | 14 | 631.797 | 60.474 | 20.13 | 30.32 |
| GalleryEmoji | 16 | 578.705 | 88.644 | 20.51 | 28.65 |
| triplets.ttf | 12 | 39.638 | 10.825 | 32.15 | 37.79 |
| triplets.ttf | 14 | 184.372 | 20.736 | 25.47 | 34.96 |
| triplets.ttf | 16 | 223.773 | 2.335 | 24.63 | 44.45 |
| NotoSansMongolian | 12 | 715.430 | 382.824 | 19.59 | 22.30 |
| NotoSansMongolian | 14 | 720.815 | 412.978 | 19.55 | 21.97 |
| NotoSansMongolian | 16 | 619.669 | 328.988 | 20.21 | 22.96 |

All 15 face and size combinations improve over line fitting. GalleryEmoji has 13 Latin and 13 default-profile mappings. With no unique dominant script, unencoded glyphs use the default profile regardless of map iteration order.

The Mongolian profile translates joining strokes together. Unencoded contextual forms in mixed Latin and Mongolian faces keep their original scale.

## Windows corpus

The [corpus run](corpus-baseline.md) compares 12, 14 and 16 px grayscale masks with FreeType LIGHT at the same pen origins. Each row below gives equal weight to every face and size combination. Previous measurements use commit `38272400`. The comparison uses visible ink edges on both sides. Earlier edge diagnostics included transparent padding on the FreeType side. The pixel error calculation is unchanged.

| Outlines | Face and size pairs | Glyph samples | Previous MSE | Current MSE | Improved | Unchanged | Worse |
|---|---:|---:|---:|---:|---:|---:|---:|
| CFF | 51 | 3,025,188 | 1979.292 | 0.000 | 51 | 0 | 0 |
| TrueType | 156 | 1,641,219 | 723.057 | 615.313 | 52 | 104 | 0 |

Explicit `AUTO_LIGHT` requests and light rendering share native CFF fitting. All 3,025,188 CFF light outlines matched FreeType point for point, including cubic controls, curve tags and contour endpoints. Their grayscale masks matched byte for byte. Synthetic tests also cover glyphs without stem declarations.

TrueType uses automatic vertical fitting. A measured Latin lowercase top can adjust the vertical scale when the cap or lowercase alignment row changes. The horizontal scale and advances stay unchanged. TrueType LIGHT remains diagnostic, with residual coverage differences even where both engines agree on the alignment rows.
