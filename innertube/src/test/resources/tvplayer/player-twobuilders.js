var _yt_player={};(function(g){var window=this;/*
 SYNTHETIC fixture. Invented for the TV player solver tests; not copied from any real player.
 The same toy player as player-ok.js plus a second function (qB) that marks its URL the same way,
 so two different functions qualify as the builder.
*/
g.U=function(a){this.p={};this.h=a};
g.U.prototype.set=function(a,b){this.p[a]=b};
g.U.prototype.get=function(a){return this.p.hasOwnProperty(a)?this.p[a]:null};
g.U.prototype.rw=function(){var a=this.get("n");a!==null&&this.set("n",a.split("").reverse().join("")+"_")};
Dc=function(a){a=a.split("");a.reverse();var b=a[0];a[0]=a[2];a[2]=b;a.pop();return a.join("")};
kG=function(r,z,P){z=z===void 0?"":z;P=P===void 0?"":P;r=new g.U(r);r.set("alr","yes");P&&(P=Dc(decodeURIComponent(P)),r.set(z,encodeURIComponent(P)));return r};
qB=function(a,b,c){a=new g.U(a);a.set("alr","yes");c&&a.set(b,c);return a};
})(_yt_player);
