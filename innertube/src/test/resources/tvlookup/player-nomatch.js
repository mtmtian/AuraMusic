// SYNTHETIC fixture. Invented for the offline R8/Rhino repro; not copied from any real player.
// Same toy player as player-ok.js, except that the signature function and its call site are
// written in a shape that none of NewPipeExtractor 0.26.5's six FUNCTION_REGEXES matches:
// the parameter is named sig and the call site does not use decodeURIComponent.
// Expected: a ParsingException before any JavaScript engine use. The timestamp still parses.
// Keep code-like text out of these comments: NewPipe's regexes scan the whole file.
var synthCfg={signatureTimestamp:12345};
var Q="reverse;splice;length;rv;sw;cut".split(";");
var Hx={rv:function(a){a[Q[0]]()},sw:function(a,b){var c=a[0];a[0]=a[b%a[Q[2]]];a[b%a[Q[2]]]=c},cut:function(a,b){a[Q[1]](0,b)}};
Zq=function(sig){var parts=sig.split("");Hx[Q[3]](parts,0);Hx[Q[4]](parts,3);Hx[Q[5]](parts,2);return parts.join("")};
var synthUse=function(c){return c?Zq(unescape(c)):c};
