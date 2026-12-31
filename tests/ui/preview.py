"""Build offline browser fixtures from the actual app. No Android bridge or live TV."""
import argparse
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--chrome', help='Optional Chrome/Chromium executable')
args = parser.parse_args()
out = ROOT/'build'/'preview'
out.mkdir(parents=True, exist_ok=True)
read = lambda f: f.read_text(encoding='utf-8')
app = read(ROOT/'app/src/main/assets/Kumanda.html')
mock = read(HERE/'mock.js')
for case in ['app-check','switch-check','keyboard-check']:
    scenario = read(HERE/(case+'.js'))
    # The test bridge captures messages in memory. Final status is machine-readable.
    scenario += """
setTimeout(() => {
  document.body.dataset.outcome = (window.done === 'ok' && !window.errors.length) ? 'ok' : 'failed';
  if (window.errors.length) document.body.dataset.failures = window.errors.join(' ');
}, 1800);
"""
    page = app.replace('<script>', '<script>'+mock+'</script><script>', 1)
    page = page.replace('</body>', '<script>'+scenario+'</script></body>')
    path = out/(case+'.html')
    path.write_text(page, encoding='utf-8')
    if not args.chrome:
        print(path.relative_to(ROOT))
        continue
    with tempfile.TemporaryDirectory() as profile:
        res = subprocess.run([
            args.chrome, '--headless', '--disable-background-networking',
            '--disable-extensions', '--disable-sync', '--no-first-run',
            '--user-data-dir='+profile, '--window-size=390,810',
            '--virtual-time-budget=2500', '--dump-dom', path.as_uri()
        ], check=True, text=True, capture_output=True, timeout=30)
        if 'data-outcome="ok"' not in res.stdout:
            body = res.stdout.partition('<body')[2].partition('>')[0]
            raise SystemExit(case+' failed '+body[:240])
        print(case+' OK')
