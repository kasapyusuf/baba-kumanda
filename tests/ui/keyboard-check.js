// Synthetic keydown events have no native click. Assert that native actions
// are left untouched and that navigation never emits a TV command.
(async()=>{
 const check=(value,message)=>{if(!value)throw Error(message);};
 const settle=async()=>{for(let i=0;i<150;i++)await Promise.resolve();};
 const key=(target,name,options={})=>{
  const event=new KeyboardEvent('keydown',{key:name,bubbles:true,cancelable:true,...options});
  target.dispatchEvent(event);
  return event.defaultPrevented;
 };
 await settle();
 const ip=el('ip');
 ip.value=mockIP;ip.oninput();tap('connect');await settle();
 check(el('setup').hidden,'initial setup');
 const tabs=Array.from(el('tabs').children);
 check(tabs.length===4,'four tabs');
 for(const locale of ['tr','en','zh']){
  langTo(locale);
  const expected={tr:'Kumanda bölümleri',en:'Remote sections',zh:'遥控器功能区'};
  check(el('tabs').getAttribute('aria-label')===expected[locale],'navigation label '+locale);
 }
 for(const tab of tabs){
  const panel=el(tab.getAttribute('aria-controls'));
  check(panel.getAttribute('role')==='tabpanel'&&panel.getAttribute('aria-labelledby')===tab.id,'panel');
 }
 const [remote,channels,numbers,send]=tabs;
 numbers.focus();numbers.click();
 check(tabs.filter(t=>t.tabIndex===0).length===1&&numbers.tabIndex===0,'active tab stop');
 check(key(numbers,'ArrowRight')&&document.activeElement===send,'arrow right');
 check(!el('numbers').hidden&&el('send').hidden,'arrows should not activate');
 check(key(send,'ArrowRight')&&document.activeElement===remote,'wrap forward');
 check(key(remote,'ArrowLeft')&&document.activeElement===send,'wrap back');
 check(key(send,'Home')&&document.activeElement===remote,'Home');
 check(key(remote,'End')&&document.activeElement===send,'End');
 check(!key(send,'ArrowLeft',{altKey:true}),'modified keys belong to the system');
 check(key(send,'7')&&el('digits').textContent==='7','hardware digit');
 check(document.activeElement===el('digitDisplay'),'readout takes focus after typing');
 // Enter on a tab, a digit button or Power should not send the pending number.
 for(const control of [channels,select('[data-digit="3"]'),el('power')]){
  control.focus();
  check(!key(control,'Enter'),'native Enter was intercepted');
 }
 await settle();
 check(el('digits').textContent==='7'&&!msgs.some(m=>m.action==='key'),'unintended tune');
 const settings=el('connection');
 settings.focus();settings.click();
 check(document.activeElement===el('close'),'dialog focus');
 const last=el('sheetBody').lastElementChild;
 check(key(el('close'),'Tab',{shiftKey:true})&&document.activeElement===last,'wrap backward');
 check(key(last,'Tab')&&document.activeElement===el('close'),'wrap forward');
 last.click();
 check(!el('more').hidden,'nested confirmation');
 check(key(el('close'),'Escape')&&el('more').hidden,'close confirmation');
 check(document.activeElement===settings,'return to original opener');
 check(key(settings,'Backspace')&&el('digits').textContent==='—','hardware delete');
 check(!msgs.some(m=>['key','forget','web','listen'].includes(m.action)),'unexpected device action');
 window.done='ok';
})().catch(error=>window.errors.push(String(error)));
