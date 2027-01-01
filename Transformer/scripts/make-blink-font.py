#!/usr/bin/env python3
"""Makes Widgets/Blink.ttf: a font in which even digits are a full square and everything else is empty.
The seconds of a running clock, written with it, are there for a second and gone for a second. The record player uses that as a mask."""
import os
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

def square():
    pen = TTGlyphPen(None)
    pen.moveTo((0, -250)); pen.lineTo((0, 850)); pen.lineTo((1000, 850)); pen.lineTo((1000, -250)); pen.closePath()
    return pen.glyph()

digits = {start + n: "full" if n % 2 == 0 else "empty" for start in (0x30, 0x660, 0x6F0, 0x966, 0x9E6) for n in range(10)}
signs = {ord(c): "empty" for c in " :.,-\u2212\u00a0\u202f"}
font = FontBuilder(1000, isTTF=True)
font.setupGlyphOrder([".notdef", "empty", "full"])
font.setupCharacterMap({**digits, **signs})
font.setupGlyf({".notdef": TTGlyphPen(None).glyph(), "empty": TTGlyphPen(None).glyph(), "full": square()})
font.setupHorizontalMetrics({name: (1000, 0) for name in (".notdef", "empty", "full")})
font.setupHorizontalHeader(ascent=800, descent=-200, lineGap=0)
font.setupNameTable({"familyName": "Transformer Blink", "styleName": "Regular", "psName": "TransformerBlink-Regular", "fullName": "Transformer Blink", "uniqueFontIdentifier": "TransformerBlink-Regular", "version": "Version 1.0"})
font.setupOS2(sTypoAscender=800, sTypoDescender=-200, sTypoLineGap=0, usWinAscent=850, usWinDescent=250)
font.setupPost()
font.save(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "Widgets", "Blink.ttf"))
