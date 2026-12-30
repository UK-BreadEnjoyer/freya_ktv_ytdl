import fs from 'fs';
const s=fs.readFileSync(new URL('../android/app/src/main/assets/index.html',import.meta.url),'utf8');
const a=s.indexOf('function centreFreqWeight'), b=s.indexOf('function stopCentreNodes');
const code=s.slice(a,b)+'\nreturn splitCentre;';
const splitCentre=new Function(code)();
const sr=44100, n=sr*8; const L=new Float32Array(n),R=new Float32Array(n);
let seed=1; const rnd=()=>{seed=(seed*1664525+1013904223)>>>0; return seed/2**32-0.5};
for(let i=0;i<n;i++){const t=i/sr;
 const voice=0.3*Math.sin(2*Math.PI*(440+60*Math.sin(t*5))*t)+0.15*Math.sin(2*Math.PI*1320*t);
 const bass=0.3*Math.sin(2*Math.PI*70*t);
 const gtrL=0.25*Math.sin(2*Math.PI*660*t+1), gtrR=0.25*Math.sin(2*Math.PI*990*t+2);
 L[i]=voice+bass+gtrL; R[i]=voice+bass+gtrR;}
const t0=Date.now();
const {VL,VR}=await splitCentre(L,R,sr);
console.log('ms',Date.now()-t0);
const rms=(x,a,b)=>{let q=0;for(let i=a;i<b;i++)q+=x[i]*x[i];return Math.sqrt(q/(b-a))};
// music = X - V ; measure after settling (1s..7s)
const IL=L.map((v,i)=>v-VL[i]);
const A=sr,B=7*sr;
// energy of voice components in I: project with sin/cos at freq
const comp=(x,f)=>{let c=0,sn=0;for(let i=A;i<B;i++){c+=x[i]*Math.cos(2*Math.PI*f*i/sr);sn+=x[i]*Math.sin(2*Math.PI*f*i/sr)}return 2*Math.hypot(c,sn)/(B-A)};
console.log('orig 1320 L',comp(L,1320).toFixed(3),'-> music',comp(IL,1320).toFixed(3));
console.log('orig 70 bass',comp(L,70).toFixed(3),'-> music',comp(IL,70).toFixed(3));
console.log('orig 660 gtrL',comp(L,660).toFixed(3),'-> music',comp(IL,660).toFixed(3));
console.log('orig 990 gtrR(L ch)',comp(L,990).toFixed(3),'-> music',comp(IL,990).toFixed(3));
let err=0;for(let i=A;i<B;i++){err=Math.max(err,Math.abs(VL[i]+IL[i]-L[i]))}console.log('recon err',err);
console.log('overall rms orig',rms(L,A,B).toFixed(3),'music',rms(IL,A,B).toFixed(3));

import assert from 'assert';
assert.ok(comp(IL,1320) < 0.02, 'voice removed from music stem');
assert.ok(comp(IL,70) > 0.28, 'bass kept');
assert.ok(comp(IL,660) > 0.15, 'wide instrument kept');
assert.ok(err < 1e-5, 'music + voice = original');
console.log('centre split tests ok');
