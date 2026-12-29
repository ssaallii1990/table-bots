const {chromium}=require('playwright'),http=require('http'),fs=require('fs'),path=require('path');const S=path.dirname(__dirname);
const [k,n,only]=[+process.argv[2],+process.argv[3],process.argv[4]];
(async()=>{const srv=http.createServer((q,r)=>{const u=decodeURI(q.url);const f=u==='/three.js'?path.join(__dirname,'three.min.js') /* three@0.160.0 */:path.join(S,u);if(!fs.existsSync(f)){r.statusCode=404;return r.end()}r.end(fs.readFileSync(f))}).listen(0);
const b=await chromium.launch({args:['--enable-unsafe-swiftshader']});const p=await b.newPage();p.on('pageerror',e=>console.log('ERR',e.message));await p.goto(`http://localhost:${srv.address().port}/studio/studio.html`);
const info=await p.evaluate(()=>ready);if(k===0)fs.writeFileSync(S+'/info.json',JSON.stringify(info));
const list=only?only.split(',').map(Number):[...Array(info.total).keys()].filter(i=>i%n===k);const out=S+(only?'/test':'/frames');fs.mkdirSync(out,{recursive:true});const t0=Date.now();let c=0;
for(const i of list){const f=`${out}/${String(i).padStart(4,'0')}.jpg`;if(!only&&fs.existsSync(f))continue;const d=await p.evaluate(i=>draw(i),i);fs.writeFileSync(f+'.t',Buffer.from(d.split(',')[1],'base64'));fs.renameSync(f+'.t',f);c++}
console.log(k,'frames',c,'of',info.total,((Date.now()-t0)/c|0)+'ms each');process.exit()})()
