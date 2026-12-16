// SYNTHETIC fixture. Invented for the offline R8/Rhino repro; not copied from any real service.
// Stand-in for the "iframe API" resource. NewPipeExtractor 0.26.5 only reads the 8-character
// player hash from it, with the regex  player\\/([a-z0-9]{8})\\/  (backslash-escaped slashes).
var scriptUrl = 'https:\/\/player.invalid\/s\/player\/synth001\/widget.vflset\/widget.js';
