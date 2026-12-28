# Light hinting comparison

The same glyphs and physical origins were measured against FreeType LIGHT before and after moving alignment from flattened line segments to font outlines. MSE uses 8-bit grayscale samples. Higher PSNR indicates less error. Reproduce the current measurements with `./gradlew :oruto-font-conformance:runFontConformanceReport --configuration-cache`.

| Face | px | Line MSE | Outline MSE | Line PSNR (dB) | Outline PSNR (dB) |
|---|---:|---:|---:|---:|---:|
| GallerySansCJK | 12 | 877.347 | 570.530 | 18.70 | 20.57 |
| GallerySansCJK | 14 | 810.493 | 538.001 | 19.04 | 20.82 |
| GallerySansCJK | 16 | 809.098 | 444.236 | 19.05 | 21.65 |
| GallerySansArabic | 12 | 950.302 | 793.358 | 18.35 | 19.14 |
| GallerySansArabic | 14 | 883.684 | 742.415 | 18.67 | 19.42 |
| GallerySansArabic | 16 | 1112.417 | 1095.644 | 17.67 | 17.73 |
| GalleryEmoji | 12 | 242.584 | 52.168 | 24.28 | 30.96 |
| GalleryEmoji | 14 | 631.797 | 60.474 | 20.13 | 30.32 |
| GalleryEmoji | 16 | 578.705 | 88.644 | 20.51 | 28.65 |
| triplets.ttf | 12 | 39.638 | 10.825 | 32.15 | 37.79 |
| triplets.ttf | 14 | 184.372 | 20.736 | 25.47 | 34.96 |
| triplets.ttf | 16 | 223.773 | 2.335 | 24.63 | 44.45 |
| NotoSansMongolian | 12 | 715.430 | 440.369 | 19.59 | 21.69 |
| NotoSansMongolian | 14 | 720.815 | 412.978 | 19.55 | 21.97 |
| NotoSansMongolian | 16 | 619.669 | 391.285 | 20.21 | 22.21 |

All 15 face and size combinations improve over line fitting. GalleryEmoji has 13 Latin and 13 default-profile mappings. With no unique dominant script, unencoded glyphs use the default profile regardless of map iteration order.

Aligning the shared Mongolian joining stroke reduced outline MSE from 837.798 to 440.369 at 12 px and from 758.028 to 391.285 at 16 px. At 14 px it stayed at 412.978. These measurements are diagnostics. Native TrueType checks use a separate point tolerance.
