"""Summarize local headless results without copying test output or error payloads."""
import hashlib
import json
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2]
prefix = root / 'artifacts/phase1/integration-20261210'
exit_code = int(Path(str(prefix) + '-whole.exit.txt').read_text(encoding='utf-8-sig').strip())
suites = []
for file in sorted((root / 'app/build/test-results/testDebugUnitTest').glob('TEST-*.xml')):
    suite = ET.parse(file).getroot()
    suites.append(dict(suite=suite.attrib['name'], tests=int(suite.attrib['tests']),
                       failures=int(suite.attrib['failures']), errors=int(suite.attrib['errors']),
                       skipped=int(suite.attrib['skipped']),
                       failingCases=[c.attrib['name'] for c in suite.findall('testcase')
                                     if c.find('failure') is not None or c.find('error') is not None]))
manifest = json.loads(Path(str(prefix) + '-source-before-full.json').read_text(encoding='utf-8-sig'))
changed = [row['path'] for row in manifest
           if hashlib.sha256((root / row['path']).read_bytes()).hexdigest() != row['sha256']]
preserved = json.loads(Path(str(prefix) + '-preserved-ios.json').read_text(encoding='utf-8-sig'))
ios_changed = [row['path'] for row in preserved
               if hashlib.sha256((root / row['path']).read_bytes()).hexdigest() != row['sha256']]
result = dict(kind='WHOLE_ANDROID_HEADLESS', phase='PREMERGE', exit=exit_code, suites=len(suites),
              tests=sum(s['tests'] for s in suites), failures=sum(s['failures'] for s in suites),
              errors=sum(s['errors'] for s in suites), skipped=sum(s['skipped'] for s in suites),
              sourceFiles=len(manifest), sourceChangesAfterRun=changed, preservedIosChanges=ios_changed,
              device='NOT RUN', liveBackend='NOT RUN', suiteResults=suites)
result['verdict'] = 'PASS' if exit_code == 0 and not any((result['failures'], result['errors'], result['skipped'], changed, ios_changed)) else 'NEEDS_REVIEW'
Path(str(prefix) + '-whole-summary.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf-8')
print(json.dumps({k: v for k, v in result.items() if k != 'suiteResults'}))
