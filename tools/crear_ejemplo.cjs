// Reproduce the original, silent 36 s sample in tools/ejemplo.
// This optional build uses @napi-rs/canvas. The browser and the local
// server do not need Node or FFmpeg to show the included video.
// node tools/crear_ejemplo.cjs | ffmpeg -f rawvideo -pix_fmt rgba -video_size 900x720 -framerate 24 -i pipe:0 -an -vf format=yuv420p -filter_threads 1 -c:v libx264 -preset medium -crf 21 -threads 1 -movflags +faststart tools/ejemplo/lago.mp4
// ffmpeg -i tools/ejemplo/lago.mp4 -frames:v 1 -q:v 2 tools/ejemplo/portada.jpg
if (process.stdout.isTTY) throw Error('Redirige la salida de vídeo a FFmpeg.');
const {createCanvas}=require('@napi-rs/canvas'), {once}=require('events');
const W=900,H=720,Y=382, fps=24, period=36,TAU=Math.PI*2;
let seed=420124;
function rand(){ seed=(Math.imul(seed,1664525)+1013904223)>>>0;return seed/4294967296; }
let pic=createCanvas(W,H),c=pic.getContext("2d");
function buffer(w,h,draw) {const canvas=createCanvas(w,h),before=c;c=canvas.getContext("2d");draw();c=before;return canvas}
function path(points,col,stroke=false,lw=1){
 c.beginPath();c.moveTo(...points[0]);for(let i=1;i<points.length;i++)c.lineTo(...points[i]);
 if(stroke){c.lineCap='round';c.lineJoin='round';c.strokeStyle=col;c.lineWidth=lw;c.stroke()}else{c.closePath();c.fillStyle=col;c.fill()}
}
function grad(y0,y1,stops){
 const g=c.createLinearGradient(0,y0,0,y1);for (let [s,v] of stops)g.addColorStop(s,v);return g
}
function rect(x,y,w,h,col){c.fillStyle=col;c.fillRect(x,y,w,h)}
function disk(x,y,r,col){c.fillStyle=col;c.beginPath();c.arc(x,y,r,0,TAU);c.fill()}
function glow(x,y,r,col,a){
 const g=c.createRadialGradient(x,y,0,x,y,r);
 g.addColorStop(0,col);g.addColorStop(1,col+'00');
 c.save();c.globalAlpha=a;rect(x-r,y-r,r*2,r*2,g);c.restore()
}
function ridge(nodes,amp,spikiness=.55){
 const result=[];
 function insert(a,b,scale){
  if(b[0]-a[0]<1.5) {result.push(a);return}
  let m=[(a[0]+b[0])*.5,(a[1]+b[1])*.5+(rand()-.5)*scale];
  insert(a,m,scale*spikiness);insert(m,b,scale*spikiness)
 }
 for(let i=0;i<nodes.length-1;i++)insert(nodes[i],nodes[i+1],Math.min(amp,(nodes[i+1][0]-nodes[i][0])*.37));
 result.push(nodes.at(-1));return result
}
function pine(x,y,h,col,slope=0){
 const w=h*(.105+rand()*.082);
 c.save();c.translate(x,y);c.rotate(slope);
 path([[-w*.067,0],[0,-h],[w*.067,0]],col);
 const vertices=[[0,-h]],branches=h>95?21:10;
 for(let d of [-1,1]){
  let arm=[];
  for(let i=1;i<=branches;i++){
    const p=(i/(branches+1))**1.22, yy=h*(-.98+.94*p);
    let xx=d*w*(.03+.97*p)*(.65+rand()*.5);
    arm.push([xx*.32,yy-h*.09],[xx,yy+rand()*h*.035],[xx*.55,yy+h*.007]);
    if(h>90)arm.push([xx*.76,yy+h*.016],[xx*.29,yy-h*.008])
  }
  vertices.push(...(d===-1?arm:arm.reverse()))
 }
 path(vertices,col);c.restore()
}
const sky=buffer(W,Y,()=>{
 rect(0,0,W,Y,grad(0,Y,[[0,'#09162f'],[.32,'#143862'],[.66,'#4584a2'],[.9,'#faa675'],[1,'#ffe1a2']]));
 glow(586,318,420,'#ffc68d',.38);glow(180,180,255,'#1e97ac',.22);
 for(let n=0;n<500;n++){
   let x=rand()*W,y=rand()*Y*.79;
   c.globalAlpha=(.19+rand()*.73)*(1-y/(Y*.81));
   disk(x,y,.42+rand()*.82,'#e0fff9')
 }
 c.globalAlpha=1;
 for(let i=0;i<34;i++){
   let y=130+rand()*158, x=rand()*915-50,d=25+rand()*140;
   path([[x-d*.43,y],[x,y-2-rand()*4],[x+d*.2,y-1],[x+d*.45,y],[x,y+1]],rand()>.5?'#ffe8cb28':'#7597c440')
 }
})
const moon=buffer(176,176,()=>{
 glow(88,88,88,'#fff4c1',.27);glow(88,88,58,'#fff8c3',.66);
 disk(88,88,42,'#fff7db');
 c.save();c.clip();
 for(let i=0;i<35;i++){let a=rand()*TAU,r=Math.sqrt(rand())*39;
   disk(88+Math.cos(a)*r,88+Math.sin(a)*r,2+rand()*4.5,'#e8c8a12d')
 }
 c.restore();
})
const mountains=buffer(W,Y+1,()=>{
 const far=ridge([[0,196],[100,182],[260,282],[380,254],[414,269],[465,249],[534,271],[645,235],[714,251],[771,201],[900,174]],32,.69)
 path([...far,[W,Y],[0,Y]],grad(160,Y,[[0,'#6884aa'],[.65,'#ad99a2'],[1,'#febc90']]));
 let mountainBase=[[0,153],[65,167],[137,127],[176,173],[203,154],[257,213],[294,194],[342,243],[372,227],[443,278],[524,308],[572,289],[616,298],[686,234],[720,242],[790,173],[840,207],[900,163]];
 let peaks=ridge(mountainBase,22,.68);
 path([...peaks,[W,Y],[0,Y]],grad(140,Y,[[0,'#334e80'],[.5,'#526e95'],[1,'#9996a6']]));
 for(let n=2;n<mountainBase.length-2;n++){
  let [x,y]=mountainBase[n];if(y>225||mountainBase[n-1][1]<y)continue;
  const side=mountainBase[n+1][0]-x;
  let top=peaks.filter(p=>p[0]>=x&&p[0]<x+side);
  path([...top,[x+side*.6+12,y+102],[x+20,y+47],[x+14,y+57]],'#294570ab');
  let snow=peaks.filter(p=>p[0]>=x-33&&p[0]<x+side*.74);
  let bottom=snow.map(([sx,sy])=>[sx,sy+Math.max(0,1-Math.abs(sx-x)/36)*(14+rand()*8)]);
  path([...snow,...bottom.reverse()],'#e1dce085');
  path([[x-23,y+26],[x,y],[x-12,y+38],[x-14,y+22],[x-35,y+46]],'#fce6cda3')
 }
 const r=ridge([[0,205],[86,215],[190,269],[275,290],[416,324],[507,346],[603,320],[742,270],[900,249]],20,.6)
 path([...r,[W,Y],[0,Y]],grad(225,375,[[0,'#203f67'],[1,'#51829a']]));
 const front=ridge([[0,289],[117,276],[190,310],[307,324],[385,349],[512,364],[638,335],[748,319],[870,277],[900,258]],12);
 path([...front,[W,Y],[0,Y]],'#1c4560');
 front.forEach(([x,y])=>{if(rand()<.57)pine(x,y+4,5+rand()*16,'#1c4560')});
 rect(0,302,900,80,grad(300,380,[[0,'#76a9bc00'],[1,'#a3c8cb80']]));
 let near=ridge([[0,291],[90,299],[138,322],[240,333],[319,348],[367,368],[437,374],[573,377],[684,357],[751,339],[840,307],[900,287]],12);
 path([...near,[W,Y],[0,Y]],'#112b45');
 for (let [x,y] of near)if(rand()<.59){
  const h=.12+Math.min(1,Math.abs(479-x)/410);
  pine(x,y+5,(20+rand()*46)*h,'#112b45');
 }
 rect(0,Y-5,W,6,'#183a4a');
 // A small timber cabin and a short pier on the far shore.
 rect(703,338,82,33,'#142736');path([[697,341],[714,316],[766,316],[789,341]],'#111e32');
 path([[707,341],[726,314],[747,341]],'#072034');path([[711,338],[726,320],[741,338]],'#273646');
 rect(759,312,7,20,'#112034');rect(717,346,17,25,'#0e1a2c');
 for(let x of [717,748,769]){
   rect(x,347,12,12,'#ffa965');rect(x+5,347,2,12,'#88573d');rect(x,352,12,2,'#88573d');
   glow(x+6,352,18,'#ff9845',.35)
 }
 path([[680,370],[793,370]],'#081f2d',true,4);
 for(let i=0;i<10;i++)rect(680+12*i,371,2,10,'#0b2536');
 for(let i=0;i<14;i++){let x=60+rand()*590;disk(x,Y-9-rand()*5,1.25,'#ffe0aa');}
})
const near=buffer(W,H,()=>{
 for(const dir of [1,-1]){
  c.save(); if(dir===-1){c.translate(W,0);c.scale(-1,1)}
  let plan=dir===1?[[0,370],[74,410],[116,506],[159,560],[186,615],[292,663],[396,720]]:[[0,329],[55,450],[75,516],[139,628],[234,692],[320,720]];
  let land=ridge(plan,18,.62);
  path([...land,[0,H]],'#081a29');
  for(let j=0;j<land.length;j+=4){
   let [x,y]=land[j];
   let size=(dir===1?360:296)*Math.exp(-x/83)*(.56+rand()*.83);
   pine(x,y+12,size,'#0d2735',rand()*.07-.035)
  }
  for(let j=0;j<land.length;j+=6){
   let [x,y]=land[j];
   pine(x,y+22,(285+rand()*153)*Math.exp(-x/77),'#061723',rand()*.08-.04)
  }
  pine(27,413,dir===1?310:229,'#071829',dir===1?.06:-.06);
  if(dir===1)pine(96,496,221,'#071727',.085);
  c.restore()
 }
 rect(0,525,W,195,grad(525,720,[[0,'#04121e00'],[1,'#041321b0']]));
});
const stars=Array.from({length:165},()=>({x:rand()*W,y:rand()*186,phase:rand()*TAU,f:1+Math.floor(rand()*7),r:.5+rand()*1.26}));
const ripples=Array.from({length:630},()=>({x:rand()*W,p:rand()**1.75,w:3+rand()*20,phase:rand()*TAU,white:rand()>.5,f:4+Math.floor(rand()*9)}));
const fireflies=Array.from({length:18},()=>({x:rand()*155,y:rand()*212+439,k:rand()*TAU,dir:rand()<.52?1:-1}));
const light=Array.from({length:140},()=>({d:rand()**1.6,x:rand()-.5,size:2+rand()*10,k:rand()*TAU,speed:2+Math.floor(rand()*10)}));
const layer=createCanvas(W,Y+1), ctx=layer.getContext('2d');
function boat(x,y,t,scale,reflection=false){
 c.save();c.translate(x,y);c.scale(scale,scale*(reflection?-1:1));c.rotate(.023*Math.sin(t*2.31));
 if(reflection)c.globalAlpha=.45;
 path([[-56,-3],[42,0],[58,-7],[43,7],[-42,5]],'#081829');
 path([[-46,-1],[45,0],[51,-3]],'#f3a866',true,1.5);
 path([[1,0],[1,-81]],'#15263b',true,2);
 let sail=grad(-80,-3,[[0,'#ffe6b9'],[1,'#f19862']])
 c.beginPath();c.moveTo(-2,-76);c.bezierCurveTo(-13,-42,-31,-34,-40,-10);
 c.lineTo(-2,-6);c.closePath();c.fillStyle=sail;c.fill();
 path([[4,-67],[35,-10],[5,-6]],'#ffd696');
 path([[-9,-33],[-5,-72],[-3,-13]],'#c564463d');
 path([[0,-82],[-23,-81+Math.sin(t*5)*2],[-2,-75]],'#ef694b');
 disk(33,-5,2.4,'#fff1a6');glow(33,-5,14,'#ffac41',.58);
 c.restore()
}
function frame(i){
 let t=i/fps, a=t*TAU/period, mx=631-58*t/period, my=144-42*t/period;
 c=ctx;c.globalAlpha=1;c.drawImage(sky,0,0);
 glow(mx,my,270,'#92ffdc',.15);
 for(let p of stars){
   let power=(.5+.5*Math.cos(a*p.f+p.phase));
   c.globalAlpha=.26+power*.7;disk(p.x,p.y,p.r,'#eaffff')
   if(p.r>1.56&&power>.55){
    path([[p.x-3*power,p.y],[p.x+3*power,p.y]],'#edfaff',true,.85)
    path([[p.x,p.y-4*power],[p.x,p.y+4*power]],'#edfaff',true,.85)
   }
 }
 c.globalAlpha=1;c.drawImage(moon,mx-88,my-88);
 for(let j=0;j<4;j++){
  let wave=t*1.25+j*.68
  path([[W+25,128+j*9],[W-12-4*t,129+j*9],[W-110-4*t+Math.sin(wave)*8,132+j*9],[W,127+j*9]],'#d2e9ee14')
 }
 c.drawImage(mountains,0,0);
 for(let j=1;j<=5;j++){
  let tt=t-j*.98;
  let x=-75+tt*39-Math.abs(3-j)*10,y=129+Math.cos(tt*.30)*21+(j%2?15:-4)*j/2,
   k=Math.sin(tt*5.2+j)*7.4;
  c.beginPath();c.moveTo(x-11,y-3-k);c.quadraticCurveTo(x-2,y-2-k*.72,x,y);c.quadraticCurveTo(x+2,y-3-k*.73,x+10,y-5-k);
  c.strokeStyle='#1a3348';c.lineWidth=2.5;c.stroke();
 }
 c=pic.getContext('2d');c.globalAlpha=1;c.drawImage(layer,0,0);
 rect(0,Y,W,H-Y,grad(Y,H,[[0,'#8eafb8'],[.2,'#386886'],[.7,'#11384b'],[1,'#061a31']]));
 c.globalAlpha=.67;c.imageSmoothingEnabled=true;
 for(let y=0;y<H-Y;y+=2){
    let p=y/(H-Y), k=y*.68-t*2.9, q=(Math.sin(y*1.7-t*2.31)+Math.cos(y*.41+t*2.09)+Math.sin(k*.3))*(1+p*8);
    let src=Math.max(0,Math.min(Y-2,Y-y*.96+p*14*Math.cos(k*.6)+q*.6));
    c.drawImage(layer,0,Math.floor(src),W,2,q*1.42-5*Math.cos(k),Y+y,W,2)
 }
 c.globalAlpha=1;
 rect(0,Y,W,H-Y,grad(Y,H,[[0,'#2b638230'],[.64,'#0638596c'],[1,'#06182caa']]));
 for(let pt of ripples){
  let d=pt.p;
  let x=pt.x+Math.cos(pt.phase+pt.f*a*.48)*(1+12*d), y=Y+2+d*(H-Y);
  let f=.4+.6*Math.sin(pt.phase+a*pt.f);
  c.globalAlpha=.05+f*.15;
  rect(x,y,pt.w*(.26+d),.66+d*1.9,pt.white?'#a1eeff':'#061f36')
 }
 c.globalAlpha=1;
 for(let p of light){
  let d=p.d,v=p.k+p.speed*a;
  const x=mx+p.x*(d*215+21)+Math.sin(v)*d*21;
  c.globalAlpha=Math.max(0,.24+.18*Math.sin(v*2+.4))*Math.max(.22,d);
  rect(x,Y+d*330,p.size*(.4+d),.52+d*2.85,'#ffe7bd')
  c.globalAlpha=(.4+.4*Math.sin(v*1.5+.54))*(1-d);
  rect(750+p.x*63+Math.sin(v)*6,Y+2+d*106,p.size*.65,.93,'#ffc58f')
 }
 c.globalAlpha=1;
 let x=173+542*t/period,y=471+10*Math.sin(a*.5)+1*Math.cos(t*1.8);
 let scale=.89+.2*Math.sin(a*.5);
 for(let j=0;j<48;j++){
  let dx=((t*22+j*3)%144);
  c.globalAlpha=.52*(1-dx/144);
  rect(x-dx-32,y+7+dx*.18+1.1*Math.cos(dx*.2),4+dx*.069,.93,'#bbecf4');
  rect(x-dx-32,y+6-dx*.09+Math.cos(dx*.2),6+dx*.07,.97,'#73c9d8')
 }
 c.globalAlpha=1;
 boat(x,y+12,t,scale,true);boat(x,y,t,scale);
 for(let j=0;j<32;j++){
  let dx=j*2.4;
  let v=.5+.5*Math.cos(j*1.1+t*2.3);
  rect(x-31+Math.cos(dx*.4+t)*7,y+17+dx,42+v*17,v*2.5+.8,'#0d355570');
 }
 c.drawImage(near,0,0);
 for(let f of fireflies){
  let xx=f.x+19*Math.sin(a*2+f.k), yy=f.y+10*Math.cos(a*4+f.k*.41), power=.45+.42*Math.cos(a*10+f.k);
  if(f.dir<0)xx=W-xx;
  glow(xx,yy,7,'#ffe78a',power*.48);
  c.globalAlpha=power;disk(xx,yy,1.7,'#ffec88')
 }
 c.globalAlpha=1;
}
(async () => {
  for (let i = 0; i < period * fps; i++) {
    frame(i);
    if (!process.stdout.write(pic.data())) await once(process.stdout,'drain');
    if (i % 120 === 0) console.error(i+' / '+period*fps);
  }
})().catch(e => {console.error(e);process.exitCode = 1});
