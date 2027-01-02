// Exercise the old browser page with a fake, in-memory XHR transport.
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { inlineScript } from './inline-script.mjs';
import assert from 'node:assert/strict';
const file = new URL('../app/src/main/assets/Receiver.html', import.meta.url);
const template = inlineScript(readFileSync(file, 'utf8'));
function preview(lang, response) {
  const calls = [], nodes = {};
  const element = name => nodes[name] ||= {style:{},focus(){this.focused=true;}};
  class Mock {
    constructor(){calls.push(this);}
    open(method,path){this.method=method;this.path=path;}
    setRequestHeader(k,v){this.header=[k,v];}
    send(){
      this.status=200; this.readyState=4;
      this.responseText=JSON.stringify(response);
      this.onreadystatechange();
    }
  }
  const document = {
    getElementById:element,
    createElement(name) {
      assert.equal(name,'a');
      return {set href(s){this.host=new URL(s).host;}};
    }
  };
  const js=template.replaceAll('__LANG__',lang).replaceAll('__TICKET__','test-ticket');
  vm.runInNewContext(js, {
    document, XMLHttpRequest:Mock, setTimeout:()=>1,clearTimeout:()=>{}
  }, {timeout:500});
  assert.equal(calls.length,1);
  assert.equal(calls[0].method,'GET');
  assert.equal(calls[0].path,'/poll');
  assert.deepEqual(calls[0].header,['X-Remote-Ticket','test-ticket']);
  return nodes;
}
for (const [lang,button] of [['en','Open'],['tr','Aç'],['zh','打开']]) {
  const candidate={host:'example.org',url:'https://example.org/film'};
  const result=preview(lang,candidate);
  assert.equal(result.open.textContent,button);
  assert.equal(result.open.href,candidate.url);
  assert.equal(result.open.focused,true);
  assert.equal(result.host.textContent,candidate.host);
  for (const invalid of [
    {},{...candidate,host:'other.example.org'},{...candidate,url:'file:///invalid'}
  ]) {
    assert.equal(preview(lang,invalid).open.href,undefined);
  }
}
console.log('Receiver confirmation and language checks passed');
