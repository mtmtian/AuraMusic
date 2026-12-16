var _yt_player={};(function(g){var window=this;/*
 SYNTHETIC fixture. Invented for the TV player solver tests; not copied from any real player.
 The same toy player as player-ok.js, except that its two transforms misbehave for a value that starts with:
   loop    an endless loop
   redos   a regular expression that backtracks for longer than any test waits
   trap    an endless loop in a try, a catch and a finally
 Any other value gets the same answer as in player-ok.js, so one solver serves the bad calls and the good ones.
*/
g.U=function(a){this.p={};this.h=a};
g.U.prototype.set=function(a,b){this.p[a]=b};
g.U.prototype.get=function(a){return this.p.hasOwnProperty(a)?this.p[a]:null};
Cx=function(a){if(a.indexOf("loop")==0){for(;;){}}if(a.indexOf("redos")==0){/(a+)+b/.test("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")}if(a.indexOf("trap")==0){try{for(;;){}}catch(e){}finally{for(;;){}}}};
g.U.prototype.rw=function(){var a=this.get("n");Cx(a);a!==null&&this.set("n",a.split("").reverse().join("")+"_")};
Dc=function(a){Cx(a);a=a.split("");a.reverse();var b=a[0];a[0]=a[2];a[2]=b;a.pop();return a.join("")};
kG=function(r,z,P){z=z===void 0?"":z;P=P===void 0?"":P;r=new g.U(r);r.set("alr","yes");P&&(P=Dc(decodeURIComponent(P)),r.set(z,encodeURIComponent(P)));return r};
})(_yt_player);
