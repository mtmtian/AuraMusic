// SYNTHETIC fixture. Invented for the offline R8/Rhino repro; not copied from any real player.
// It has the shapes NewPipeExtractor 0.26.5 looks for (regex names are NewPipe's constants):
//   line "synthCfg": the signature timestamp, STS_REGEX.
//   line "Q": the global string array, SIG_DEOBF_GLOBAL_ARRAY_REGEX.
//   line "Hx": the helper object, located through the first helper call in the signature function.
//   line "Zq": the signature function. Toy transform: reverse, swap [0] with [3], drop 2 chars.
//   lines "Nu" and "Nt": the throttling function and the one-element array that names it.
//   line "synthUse": the two call sites that give NewPipe the names Zq (FUNCTION_REGEXES[1])
//                    and Nt[0] (DEOBFUSCATION_FUNCTION_NAME_REGEXES, last pattern).
// Keep code-like text out of these comments: NewPipe's regexes scan the whole file.
// Expected values are in cases.properties.
var synthCfg={signatureTimestamp:12345};
var Q="reverse;splice;length;rv;sw;cut".split(";");
var Hx={rv:function(a){a[Q[0]]()},sw:function(a,b){var c=a[0];a[0]=a[b%a[Q[2]]];a[b%a[Q[2]]]=c},cut:function(a,b){a[Q[1]](0,b)}};
Zq=function(a){a=a.split("");Hx[Q[3]](a,0);Hx[Q[4]](a,3);Hx[Q[5]](a,2);return a.join("")};
Nu=function(a){var b=a.split("");b.reverse();return b.join("")};
var Nt=[Nu];
var synthUse=function(c,u){var b;c&&(c=Zq(decodeURIComponent(c)));(b=u.get("n"))&&(b=Nt[0](b),u.set("n",b));return c};
