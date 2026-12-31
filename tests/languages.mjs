// Run with Node 20+. No Android runtime, browser, device or network required.
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';
const page = name => readFileSync(new URL('../app/src/main/assets/' + name, import.meta.url), 'utf8');
const main = page('Kumanda.html');
const receiver = page('Receiver.html');
for (const html of [main,receiver]) {
  for (const script of html.matchAll(/<script[^>]*>([\s\S]*?)<\/script>/gi)) {
    new vm.Script(script[1]); // syntax check only
  }
}
const source = main.match(/const strings\s*=\s*(\{[\s\S]*?\n\});/);
assert.ok(source, 'translation table');
const dictionary = vm.runInNewContext('(' + source[1] + ')', {}, {timeout: 500});
const labels = Object.entries(dictionary);
assert.ok(labels.length > 40);
for (const [key, values] of labels) {
  assert.ok(Array.isArray(values) && values.length === 3,key);
  for (const msg of values) {
    assert.ok(typeof msg === 'string' && msg.trim(),key);
    assert.equal((msg.match(/\{\d+\}/g)||[]).sort().join(),(values[0].match(/\{\d+\}/g)||[]).sort().join(),key);
  }
}
for (const [,key] of main.matchAll(/\bt\(\s*['"]([\w.-]+)['"]/g)) {
  assert.ok(Object.hasOwn(dictionary,key), 'missing translation for ' + key);
}
for (const lang of ['tr','en','zh']) {
  assert.ok(receiver.includes(lang + ':'), 'receiver ' + lang);
}
console.log(labels.length + ' labels checked in Turkish, English and Simplified Chinese');
