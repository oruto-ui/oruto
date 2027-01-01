# Gallery application fonts

The `SYSTEM_PREFERRED` and `BUNDLED_ONLY` distributions include these subsets and [Noto Sans Mongolian](../../../../common/src/main/resources/org/glavo/oruto/example/common/fonts) with their licenses. The `SYSTEM_REQUIRED` distribution contains no font files. Tests use the same files to simulate local font access.

These static 400-weight TrueType subsets come from [Google Fonts](https://github.com/google/fonts/tree/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl).
Distribute each subset with its SIL Open Font License 1.1 file.

| Subset | Original | License |
| --- | --- | --- |
| Gallery Sans CJK | Noto Sans SC | [NotoSansSC-OFL.txt](NotoSansSC-OFL.txt) |
| Gallery Sans Arabic | Noto Sans Arabic | [NotoSansArabic-OFL.txt](NotoSansArabic-OFL.txt) |
| Gallery Emoji | Noto Emoji | [NotoEmoji-OFL.txt](NotoEmoji-OFL.txt) |

The CJK subset uses the same face for Chinese and Japanese. Emoji are monochrome.
The subsets cover the gallery's built-in examples and translations. User input can require more glyphs.

## Regeneration

Run `python -m pip install fonttools==4.69.1`, then execute the following Python from the repository root.
Regenerate after adding characters to messages or samples.

```python
import re
from io import BytesIO
from pathlib import Path
from urllib.request import urlopen
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont

root = Path("examples/gallery/src")
out = root / "wasm/fonts"
revision = "d50d12f162efc7bde4ce60f64b03949c56c9f317"
files = [*root.glob("main/i18n/*.ftl"), *root.glob("main/java/**/*.java"), *root.glob("wasm/java/**/*.java")]
text = "\n".join(f.read_text(encoding="utf-8") for f in files)
text = re.sub(r"\\u([\da-fA-F]{4})", lambda m: chr(int(m[1], 16)), text)
text = text.encode("utf-16", "surrogatepass").decode("utf-16")
points = set(map(ord, text)) | set(range(0x600, 0x700)) | set(range(0x3000, 0x3100))

for source, axes, family in [
    ("NotoSansSC", "wght", "Gallery Sans CJK"),
    ("NotoSansArabic", "wdth,wght", "Gallery Sans Arabic"),
    ("NotoEmoji", "wght", "Gallery Emoji"),
]:
    base = f"https://raw.githubusercontent.com/google/fonts/{revision}/ofl/{source.lower()}"
    license_text = urlopen(f"{base}/OFL.txt").read().decode("utf-8")
    license_text = "".join(line.rstrip() + "\n" for line in license_text.splitlines())
    (out / f"{source}-OFL.txt").write_text(license_text, encoding="utf-8", newline="\n")
    data = urlopen(f"{base}/{source}%5B{axes}%5D.ttf").read()
    font = TTFont(BytesIO(data), recalcTimestamp=False)
    options = subset.Options()
    options.layout_features = ["*"]
    options.hinting = False
    options.name_IDs = [0, 1, 2, 3, 4, 5, 6, 13, 14]
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=points)
    subsetter.subset(font)
    limits = {a.axisTag: a.defaultValue for a in font["fvar"].axes}
    instantiateVariableFont(font, dict(limits, wght=400), inplace=True)
    postscript = family.replace(" ", "") + "-Regular"
    for name_id, name in {1: family, 2: "Regular", 3: postscript, 4: family + " Regular",
                          6: postscript, 16: family, 17: "Regular"}.items():
        font["name"].setName(name, name_id, 3, 1, 0x409)
    font.save(out / f"{postscript}.ttf")
```
