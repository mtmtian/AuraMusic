#!/usr/bin/env python3
"""Build one TV-lyrics OTF from Adobe's SC Bold release using fonttools 4.60.1."""

import argparse
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont


def decoded_pairs(encoding, pairs):
    for pair in pairs:
        try:
            yield ord(bytes(pair).decode(encoding))
        except UnicodeDecodeError:
            continue


def lyric_repertoire():
    simplified = decoded_pairs(
        "gb2312", ((lead, trail) for lead in range(0xB0, 0xF8) for trail in range(0xA1, 0xFF))
    )
    traditional = decoded_pairs(
        "big5",
        (
            (lead, trail)
            for lead in range(0xA4, 0xC7)
            for trail in [*range(0x40, 0x7F), *range(0xA1, 0xFF)]
            if (lead, trail) <= (0xC6, 0x7E)
        ),
    )
    punctuation_and_kana = range(0x3000, 0x3130)
    bopomofo_and_strokes = range(0x31A0, 0x31F0)
    fullwidth = range(0xFF00, 0xFFF0)
    return {*simplified, *traditional, *punctuation_and_kana, *bopomofo_and_strokes, *fullwidth}


def subset_lyric_font(source, destination, face):
    font = TTFont(source, recalcTimestamp=False)
    options = subset.Options()
    options.layout_features = ["ccmp", "locl", "mark", "mkmk", "kern"]
    options.name_IDs = [0, 1, 2, 3, 4, 5, 6, 13, 14, 16, 17]
    subsetter = subset.Subsetter(options=options)
    subsetter.populate(unicodes=lyric_repertoire())
    subsetter.subset(font)

    # The modified face has its own family and PostScript names.
    family = f"Projector Lyric {face}"
    postscript = f"ProjectorLyric{face}-Bold"
    names = {1: family, 3: postscript, 4: f"{family} Bold", 6: postscript, 16: family}
    for record in font["name"].names:
        if record.nameID in names:
            record.string = names[record.nameID]
    cff = font["CFF "].cff
    cff.fontNames[0] = postscript
    top = cff.topDictIndex[0]
    top.FamilyName = family
    top.FullName = f"{family} Bold"
    font.save(destination)
    print(f"{face}: {len(font.getBestCmap())} code points, {len(font.getGlyphOrder())} glyphs")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("face", choices=["Serif", "Sans"])
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    subset_lyric_font(args.source, args.destination, args.face)
