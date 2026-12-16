var _yt_player={};(function(g){var window=this;/*
 SYNTHETIC fixture. Invented for the TV player solver tests; not copied from any real player.
 One statement per line below the comment:
   g.U         a URL class with set, get and one prototype method (rw) that rewrites the n value
   Dc          the signature transform: reverse, swap the first and third character, drop the last
   NkG, MkG    decoys whose names end with the builder's name, one before it and one after it
   kG          the URL builder: marks the URL, and deciphers its last argument when it gets one
 Expected values are written out in the test, from the rules above.
*/
g.U=function(a){this.p={};this.h=a};
g.U.prototype.set=function(a,b){this.p[a]=b};
g.U.prototype.get=function(a){return this.p.hasOwnProperty(a)?this.p[a]:null};
g.U.prototype.rw=function(){var a=this.get("n");a!==null&&this.set("n",a.split("").reverse().join("")+"_")};
Dc=function(a){a=a.split("");a.reverse();var b=a[0];a[0]=a[2];a[2]=b;a.pop();return a.join("")};
NkG=function(r,z,P){return"DECOY"};kG=function(r,z,P){z=z===void 0?"":z;P=P===void 0?"":P;r=new g.U(r);r.set("alr","yes");P&&(P=Dc(decodeURIComponent(P)),r.set(z,encodeURIComponent(P)));return r};MkG=function(r,z,P){return"DECOY"};
})(_yt_player);
