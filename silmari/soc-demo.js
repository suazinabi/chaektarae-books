/* 체험 모드: 초대 코드 칸에 BUKSIL-DEMO를 넣으면 켜짐(한 번 더 넣으면 꺼짐).
   구글 로그인 없이 '같이 읽는 사람들' 기능을 만져 보는 용도(구글 심사관 등). 서버에 아무것도 보내지 않고 이 폰에만 둔다. */
(()=>{const FL='buksil.demo',DB='buksil.demo.db';let on=false;try{on=localStorage.getItem(FL)==='1'}catch(e){}if(!on)return;
const now=Date.now(),H=36e5,seed=()=>({me:null,prof:null,n:1,users:{d1:{name:'민들레 (예시)',handle:'demo_dandelion',bio:'체험용 예시 이용자',color:'#7a9a5b',bk:{dongbaek:100,unsu:42},fr:50},d2:{name:'책갈피 (예시)',handle:'demo_bookmark',bio:'체험용 예시 이용자',color:'#8a6fae',bk:{alice:63},fr:0}},
posts:[{id:'dp2',uid:'d2',x:'앨리스 읽는 중인데 토끼 굴 떨어지는 데만 세 번 읽음',ts:now-2*H,r:'',pu:'',q:null,z:null,b:'alice',lk:['d1'],rp:[]},{id:'dp1',uid:'d1',x:'동백꽃 다 읽었다 점순이 감자 왜 안 받아 주는데',ts:now-5*H,r:'',pu:'',q:null,z:null,b:'dongbaek',lk:['d2'],rp:[]}]});
let D;try{D=JSON.parse(localStorage.getItem(DB)||'null')}catch(e){}if(!D||!D.posts)D=seed();
const L=new Set(),me=()=>D.me?{uid:'demo-me',email:''}:null,sv=()=>{try{localStorage.setItem(DB,JSON.stringify(D))}catch(e){}},emit=()=>L.forEach(f=>{try{f(me(),D.prof)}catch(e){}}),cp=x=>JSON.parse(JSON.stringify(x));
const users=()=>{const o={};for(const k in D.users)o[k]=Object.assign({uid:k},cp(D.users[k]));if(D.prof)o['demo-me']=Object.assign({uid:'demo-me'},cp(D.prof));return o};
const pk=f=>({ok:true,me:'demo-me',posts:cp(D.posts.filter(f).sort((a,b)=>b.ts-a.ts)),users:users()}),no={ok:false,err:'login'};
window.SOC={on:true,demo:true,get me(){return me()},get prof(){return D.prof},sub(f){L.add(f);return()=>L.delete(f)},
async login(){D.me=1;sv();emit();return{ok:true,fresh:!D.prof}},
async setup(p){if(!D.me)return no;const h=String(p.handle||'').toLowerCase();if(!/^[a-z0-9_]{2,16}$/.test(h))return{ok:false,err:'handle'};if(p.age14!==true)return{ok:false,err:'age'};D.prof=Object.assign({},D.prof||{},{name:String(p.name||h).slice(0,20),handle:h,bio:String(p.bio||'').slice(0,160),color:p.color||'#a89a88',age14:true});sv();emit();return{ok:true}},
async logout(){D.me=null;sv();emit()},
async wipe(){D=seed();sv();emit();return{ok:true}},
async publish(p){if(!D.me||!D.prof)return no;const x=String(p.x||'').trim().slice(0,500);if(!x&&!p.z)return{ok:false,err:'empty'};const ts=Date.now(),id='dm'+(D.n++)+'x'+ts;D.posts.push({id,uid:'demo-me',x,ts,r:p.r||'',pu:p.pu||'',q:p.q||null,z:p.z||null,b:p.b||'',lk:[],rp:[]});
/* 답글·알림도 볼 수 있게 예시 이용자가 한 마디 */
D.posts.push({id:id+'r',uid:p.pu&&D.users[p.pu]?p.pu:'d1',x:'(예시 답글) 오 나도 그 생각 했는데',ts:ts+1,r:id,pu:'demo-me',q:null,z:null,b:'',lk:[],rp:[]});sv();return{ok:true,id,ts}},
async remove(id){D.posts=D.posts.filter(p=>p.id!==id||p.uid!=='demo-me');sv();return{ok:true}},
async like(id,v){const p=D.posts.find(p=>p.id===id);if(p){p.lk=p.lk.filter(u=>u!=='demo-me');if(v)p.lk.push('demo-me');sv()}return{ok:true}},
async report(id){const p=D.posts.find(p=>p.id===id);if(p&&!p.rp.includes('demo-me')){p.rp.push('demo-me');sv()}return{ok:true}},
async pull(){return D.me&&D.prof?pk(()=>true):no},async thread(id){return D.me&&D.prof?pk(p=>p.r===id):no},async byUser(u){return D.me&&D.prof?pk(p=>p.uid===u):no},
async badges(p){if(D.prof){D.prof.bk=p.bk||{};D.prof.fr=p.fr||0;sv()}return{ok:true}},async deco(d){if(D.prof){D.prof.dc=d||{};sv()}return{ok:true}}};
window.dispatchEvent(new Event('soc'))})();
