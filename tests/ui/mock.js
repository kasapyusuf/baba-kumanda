Object.defineProperty(document,"hidden",{value:false});
window.errors=[];
addEventListener('error',e=>errors.push(e.message+'@'+e.lineno));
addEventListener('unhandledrejection',e=>errors.push(String(e.reason)));
window.msgs=[];
window.mockIP='10.20.30.8';
const icons=['News 24','Urban TV','Kids HD','Sky Channel','CinePlus','Food TV','Family','Sports','Nature','Comedy','Theater 9','Explorer','<script>hello'];
window.testChannels=Object.fromEntries(icons.map((name,i)=>[String(16+i),{preset:i+1,name}]));
testChannels['300']={type:'radio',preset:72,name:'City FM'};
window.SalonPhone={request(id,raw){
 const m=JSON.parse(raw);msgs.push(m);
 const values={config:{ip:window.testSaved?mockIP:''},connect:window.testOffline?{ok:false,code:'offline'}:{ip:m.ip,softwareversion:'JOINT 0'},discover:{devices:[mockIP,'invalid <svg>']},read:{data:({
 'system/softwareversion':{softwareversion:'JOINT 0'},'audio/volume':{muted:false,current:13},
 'channels':window.empty?{}:testChannels,
 'channellists':{'2':{name:'Satellite favourites',source:'satellite'},'9':{name:'Favorites',source:'tv'}},'channellists/2':['2_17'],'channellists/9':['9_19','9_16','9_18'],
 'sources/current':{id:window.srcChoice||'tv'},'channels/current':{id:'9_19'}
 })[m.path]},youtube:{state:'running'},web:{id:'a',address:'phone'},listen:{address:'phone'}};
 queueMicrotask(()=>window.replyToPhone(id,JSON.stringify({ok:true,...values[m.action]})));
}};
window.el=id=>document.getElementById(id);
window.select=q=>document.querySelector(q);
window.pick=q=>select(q).click();
window.tap=id=>el(id).click();
window.langTo=x=>{el('language').value=x;el('language').onchange();};
