var _yt_player={};(function(g){var window=this;/*
 SYNTHETIC fixture. Invented for the TV player solver tests; not copied from any real player.
 The toy player of player-slow.js (player-ok.js without its decoys), with a loop at the end that keeps
 the evaluation busy for 1.5 s of wall clock time, so that a test can watch an evaluation that is still running.
*/
g.U=function(a){this.p={};this.h=a};
g.U.prototype.set=function(a,b){this.p[a]=b};
g.U.prototype.get=function(a){return this.p.hasOwnProperty(a)?this.p[a]:null};
g.U.prototype.rw=function(){var a=this.get("n");a!==null&&this.set("n",a.split("").reverse().join("")+"_")};
Dc=function(a){a=a.split("");a.reverse();var b=a[0];a[0]=a[2];a[2]=b;a.pop();return a.join("")};
kG=function(r,z,P){z=z===void 0?"":z;P=P===void 0?"":P;r=new g.U(r);r.set("alr","yes");P&&(P=Dc(decodeURIComponent(P)),r.set(z,encodeURIComponent(P)));return r};
var t0=Date.now();while(Date.now()-t0<1500){}
})(_yt_player);
