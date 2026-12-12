# TV lyric fonts

`TvFonts.kt` selects the bundled CJK lyric face with `UseSerifLyrics`. The default is the Serif trial. The Sans face is smaller and has more uniform strokes at projection distance. Both faces supply real 700 outlines to lyrics. The rest of the TV UI uses the selected UI family and Android fallbacks. Latin lyric runs use the existing Manrope at its 700 axis setting, or the Android bold sans family on Android 6 and 7.

The CJK OTFs are in [TV font resources](res/font/). Their unmodified upstream OFL 1.1 notices ship with the TV app in [font-licenses](assets/font-licenses/). The subset families are renamed to Projector Lyric Serif and Projector Lyric Sans to respect Adobe's reserved font name. These inputs are in the `tv` source set.

| Face | Adobe release commit | Upstream OTF git blob | OFL git blob |
| --- | --- | --- | --- |
| [Source Han Serif SC Bold 2.003](https://github.com/adobe-fonts/source-han-serif/tree/7889f11bf31170b5d092a083b357c8c8130f89e0) | `7889f11bf31170b5d092a083b357c8c8130f89e0` | `d5b31b1d3b9b32b2f2232dd51cf303688303b000` | `07235a78b936958799812313565ba0d03e7cd7dd` |
| [Source Han Sans SC Bold 2.005](https://github.com/adobe-fonts/source-han-sans/tree/a4f7cf94edfb9d7ffbdfc4841de276358bd7e0f2) | `a4f7cf94edfb9d7ffbdfc4841de276358bd7e0f2` | `3b33e77fce75424e20c90eb2feaa489e38ebe9d7` | `3ff0ccaba06857bf292ade9a50f16a0f02b3b8d4` |

From those commits use `OTF/SimplifiedChinese/SourceHanSerifSC-Bold.otf`, `OTF/SimplifiedChinese/SourceHanSansSC-Bold.otf` and each repository's `LICENSE.txt`. Check each input with `git hash-object` and compare with the table before running the subset command. The only tool dependency is FontTools 4.60.1.

```sh
python3 app/src/tv/subset_lyric_font.py Serif SourceHanSerifSC-Bold.otf app/src/tv/res/font/tv_lyric_serif_bold.otf
python3 app/src/tv/subset_lyric_font.py Sans SourceHanSansSC-Bold.otf app/src/tv/res/font/tv_lyric_sans_bold.otf
```

The script keeps the GB 2312 Han repertoire (double-byte B0A1–F7FE), Big5 Level 1 (A440–C67E), CJK punctuation, kana, bopomofo, CJK strokes and fullwidth forms where present. The resulting cmaps have 9,421 and 9,428 code points. OpenType regional substitutions are kept and use the Android text locale. Uncovered Han, including supplementary-plane Han, and ordinary Hangul fall through to the Android font chain. The app also uses that chain for scripts and symbols missing from Manrope. OEM fallback glyphs and weights can vary.

The aapt2 probe measured 5,970,673 compressed bytes for the Serif OTF, 4,277,481 for Sans, and 3,947 total for both notices. Against a 34,176,809-byte ARM32 reference APK, a resource-shrunk build with one selected face is expected to add about 17.5% or 12.5% respectively. A build that keeps both faces adds about 30.0%. Check the final APK before release.
