import assert from 'node:assert/strict';

// Each packaged HTML file has exactly one fixed inline script. Check that
// convention explicitly. The HTML is local test input, never user content.
export function inlineScript(html) {
  const start = html.indexOf('<script>');
  const end = html.indexOf('</script>');
  assert.ok(start >= 0 && end > start + 8, 'missing inline script');
  assert.equal(html.lastIndexOf('<script>'), start, 'unexpected additional script');
  assert.equal(html.lastIndexOf('</script>'), end, 'unexpected script terminator');
  return html.slice(start + '<script>'.length, end);
}
