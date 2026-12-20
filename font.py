#!/usr/bin/env python3
"""Makes the font of the terminal, regular and bold. Its result is in app/src/main/res/font, so the build does not need this.

    font.py Sarasa-SuperTTC.ttc FOLDER_WITH_JetBrainsMonoNLNerdFontMono    (needs: pip install fonttools)

The letters are those of JetBrains Mono, made smaller until two of them are as wide as one Chinese character: the terminal
counts on that. Chinese and all symbols are those of Sarasa Fixed SC, in which the lines are as thick.
"""
import sys
from pathlib import Path

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTCollection, TTFont

CELL = 500  # the width of a letter, in thousandths of the size
ASCENT, DESCENT, GAP = 965, 215, 70  # together the height of a line
SMALLER = 0.865
# The terminal gives these two cells, and would stretch the narrow ones of Sarasa. The phone has them in colour.
EMOJI = "⌚⌛⏩⏪⏫⏬⏰⏳◽◾⚡⚪⚫✅❌❎➰➿⬛⬜⭐⭕"
# The smaller letters stand a little higher, and symbols lower, so that they are level with each other and with Chinese.
LETTERS_UP, SYMBOLS_UP = 18, -25
COPYRIGHT = (
    "Copyright 2020 The JetBrains Mono NL Project Authors. Copyright (c) 2015-2025, Renzhi Li. "
    "Portions Copyright (c) 2014-2021 Adobe Systems Incorporated."
)


def chinese():
    """All of GB 2312, the traditional characters in common use, the Japanese syllables, and punctuation."""
    pairs = [bytes([a, b]) for a in range(0xA1, 0xF8) for b in range(0x40, 0xFF)]
    common = [pair for pair in pairs if b"\xa4\x40" <= pair <= b"\xc6\x7e"]
    text = b"".join(pairs).decode("gb2312", "ignore") + b"".join(common).decode("big5", "ignore")
    return {ord(c) for c in text if c >= "\u3000"} | {*range(0x3000, 0x3100), *range(0xFF01, 0xFF61)}


def is_drawing(code):
    """Lines and blocks, which have to meet those of the next line."""
    return 0x2500 <= code < 0x25A0


def copy(font, code, move):
    """A glyph of another font, made of nothing but its outline."""
    glyphs, pen = font.getGlyphSet(), TTGlyphPen(None)
    outline = DecomposingRecordingPen(glyphs)
    glyphs[font.getBestCmap()[code]].draw(outline)
    outline.replay(TransformPen(pen, move))
    return pen.glyph()


def braille(code):
    """Dots at equal distances, also from one cell to the next. The opening picture is made of them."""
    pen, r = TTGlyphPen(None), 71
    for bit, (x, y) in enumerate([(0, 0), (0, 1), (0, 2), (1, 0), (1, 1), (1, 2), (0, 3), (1, 3)]):
        if code >> bit & 1:
            cx, cy, k = CELL * (1 + 2 * x) / 4, 844 - 312.5 * y, r * 0.414
            pen.moveTo((cx + r, cy))
            for a, b in [(1, 0), (0, -1), (-1, 0), (0, 1)]:  # a quarter of the circle each
                first, second = (a * r + b * k, b * r - a * k), (a * k + b * r, b * k - a * r)
                pen.qCurveTo(*((cx + dx, cy + dy) for dx, dy in (first, second, (b * r, -a * r))))
            pen.closePath()
    return pen.glyph()


def keycap():
    """The frame that U+20E3 puts around the digit before it. The phone's own is in colour and lies on what follows."""
    pen = TTGlyphPen(None)
    for left, bottom, right, top in (-490, -130, -10, 870), (-30, -95, -470, 835):  # the second one is the hole
        pen.moveTo((left, bottom))
        for point in (left, top), (right, top), (right, bottom):
            pen.lineTo(point)
        pen.closePath()
    return pen.glyph()


def make(letters, sarasa, style, weight, target):
    theirs, ours = letters.getBestCmap(), sarasa.getBestCmap()
    glyphs, widths, names = {}, {}, {}

    def add(code, glyph, width):
        name = f"u{code:04X}" if code else ".notdef"
        glyphs[name], widths[name] = glyph, width
        if code:
            names[code] = name

    add(0, copy(sarasa, 0xFFFD, (1, 0, 0, 1, 0, 0)), CELL)
    for code, name in sorted(ours.items()):
        width = sarasa["hmtx"][name][0]
        if chr(code) in EMOJI:
            continue
        if 0x2800 <= code < 0x2900:
            add(code, braille(code), CELL)
        elif code < 0x2000 and code in theirs and width == CELL and chr(code) != "·":
            room = CELL - letters["hmtx"][theirs[code]][0] * SMALLER
            add(code, copy(letters, code, (SMALLER, 0, 0, SMALLER, room / 2, LETTERS_UP)), CELL)
        elif code < 0x2C00 and width <= CELL or code == 0xFFFD:
            add(code, copy(sarasa, code, (1, 0, 0, 1, 0, 0 if is_drawing(code) else SYMBOLS_UP)), width)
        elif code in CHINESE:
            add(code, copy(sarasa, code, (1, 0, 0, 1, 0, 0)), width)

    add(0x20E3, keycap(), 0)

    font = FontBuilder(1000)
    font.setupGlyphOrder(list(glyphs))
    # Some signs turn into emoji when U+FE0F follows. Those would cover the next letters, as they have only one cell.
    signs = [code for code in names if chr(code) in "#*0123456789©®" or 0x2000 <= code < 0x2C00 and not is_drawing(code)]
    font.setupCharacterMap(names, uvs=[(code, 0xFE0F, None) for code in signs])
    font.setupGlyf(glyphs)
    font.setupHorizontalMetrics({name: (width, getattr(glyphs[name], "xMin", 0)) for name, width in widths.items()})
    font.setupHorizontalHeader(ascent=ASCENT, descent=-DESCENT, lineGap=GAP)
    family = "Emptiness Mono"
    font.setupNameTable({
        "copyright": COPYRIGHT, "familyName": family, "styleName": style, "fullName": f"{family} {style}",
        "psName": f"EmptinessMono-{style}", "version": "Version 1.0",
        "licenseDescription": "SIL Open Font License, Version 1.1", "licenseInfoURL": "https://openfontlicense.org",
    })
    isBold = weight == 700
    font.setupOS2(usWeightClass=weight, fsSelection=0x20 if isBold else 0x40, usWinAscent=ASCENT, usWinDescent=DESCENT + GAP)
    font.font["head"].macStyle = int(isBold)
    font.setupPost(keepGlyphNames=False, isFixedPitch=1)
    font.save(target)
    print(f"{target}: {len(names)} characters, {target.stat().st_size / 1e6:.1f} MB")


CHINESE = chinese()
sarasa, folder = sys.argv[1:]
fonts = {font["name"].getDebugName(4): font for font in TTCollection(sarasa, lazy=True)}
for style, weight in ("Regular", 400), ("Bold", 700):
    letters = TTFont(Path(folder, f"JetBrainsMonoNLNerdFontMono-{style}.ttf"))
    same = fonts["Sarasa Fixed SC" + ("" if style == "Regular" else " " + style)]
    target = Path(__file__).parent / f"app/src/main/res/font/mono_{style.lower()}.ttf"
    make(letters, same, style, weight, target)
