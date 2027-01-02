"""Validate shipped assets, permission boundaries and a built APK if supplied."""
import os
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app' / 'src' / 'main'
JAVA = APP / 'java' / 'io' / 'github' / 'babakumanda'
NS = '{http://schemas.android.com/apk/res/android}'


def require(check, what):
    if not check:
        raise SystemExit('Failed check: ' + what)


manifest = ET.parse(APP / 'AndroidManifest.xml').getroot()
app = manifest.find('application')
require(app.get(NS + 'allowBackup') == 'false', 'disable backup of TV preferences')
require(app.get(NS + 'fullBackupContent') == 'false', 'disable legacy full backup')
require(app.get(NS + 'dataExtractionRules') == '@xml/data_extraction_rules', 'device transfer rules')
rules = ET.parse(APP / 'res/xml/data_extraction_rules.xml').getroot()
for section in ('cloud-backup', 'device-transfer'):
    rule = rules.find(section)
    require(rule is not None and not rule.findall('include'), section + ' exclusions only')
    domains = {item.get('domain') for item in rule.findall('exclude') if item.get('path') == '.'}
    require(domains == {'root', 'file', 'database', 'sharedpref', 'external',
                        'device_root', 'device_file', 'device_database', 'device_sharedpref'}, section)
required = {'android.permission.' + p for p in ('INTERNET', 'ACCESS_NETWORK_STATE')}
require({p.get(NS+'name') for p in manifest.findall('uses-permission')} == required, 'permission set')
require(not any(manifest.findall('uses-permission-sdk-23')), 'unexpected permissions')
require([node.tag for node in app if node.get(NS + 'exported') == 'true'] == ['activity'], 'exported components')
require(app.get(NS + 'debuggable') != 'true', 'non-debuggable application')
require(manifest.get('package') == 'io.github.babakumanda', 'application ID')
version = manifest.get(NS + 'versionName')
remote = (APP / 'assets' / 'Kumanda.html').read_text(encoding='utf-8')
require(version and ('Baba Kumanda · ' + version + r'\n') in remote,
        'settings and manifest version must match')
require({f.name for f in (APP / 'assets').iterdir()} == {'Kumanda.html', 'Receiver.html'}, 'packaged pages')
for filename in APP.rglob('*'):
    if not filename.is_file():
        continue
    s = filename.read_text(encoding='utf-8')
    require(not re.search(r'(?:/Users/|/home/)[^/\s]+/', s), 'no personal paths in ' + filename.name)
    require(not re.search(r'(?i)(?:-----BEGIN .*PRIVATE KEY|github_pat_|gh[pousr]_[a-z\d]{32,})', s),
            'no credentials in ' + filename.name)
    if filename.suffix in {'.java', '.html'}:
        require(not re.search(r'(?<![\w.])(?:192\.168|10\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01]))\.\d{1,3}\.\d{1,3}(?![\w.])', s),
                'no baked-in private address in ' + filename.name)
    if filename.suffix == '.html':
        require(not re.search(r'(?i)<(?:iframe|object|embed)\b|<(?:script|img)[^>]*?\bsrc\s*=\s*["\x27]https?://', s),
                'no remote assets in ' + filename.name)
        require('data:image/' not in s, 'no embedded logos in ' + filename.name)
        require(not re.search(r'\b(?:eval|Function)\s*\(',s), 'no dynamic compilation in ' + filename.name)
for a in ['values','values-tr','values-zh']:
    require(ET.parse(APP/'res'/a/'strings.xml').find("string[@name='app_name']") is not None, a)
if len(sys.argv) == 2:
    with ZipFile(sys.argv[1]) as z:
        require(z.testzip() is None, 'APK CRC')
        for f in (APP / 'assets').iterdir():
            require(f.read_bytes() == z.read('assets/' + f.name), 'APK includes reviewed ' + f.name)
        names = z.namelist()
        require(len(names) == len(set(names)), 'no duplicate entries')
        require('classes.dex' in names, 'dex present')
        require('res/xml/data_extraction_rules.xml' in names, 'device transfer rules packaged')
        require(not any(n.endswith(('.key','.p12','.jks','.pem','.json','.log','.zip')) for n in names),
                'no extra private files in APK')
print('Project, assets and permissions OK' + (' (APK checked)' if len(sys.argv) == 2 else ''))
