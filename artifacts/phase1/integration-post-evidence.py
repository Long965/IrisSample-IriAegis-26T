"""Collect completed postmerge headless/build evidence; no device or live API calls."""
import hashlib
import json
import shutil
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
EVIDENCE = ROOT / 'artifacts/phase1'


def read_json(name):
    return json.loads((EVIDENCE / name).read_text(encoding='utf-8-sig'))


def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT, text=True).strip()


exit_code = int((EVIDENCE / 'integration-20261210-post.exit.txt').read_text(encoding='utf-8-sig').strip())
assert exit_code == 0, 'Postmerge Gradle run failed'
expected = {
    'com.iritech.irissample.NavigationStateRobolectricTest',
    'com.iritech.irissample.ScheduleSyncRobolectricTest',
    'com.iritech.irissample.WholeUiPresentationRobolectricTest',
    'com.iritech.irissample.sync.worker.SyncEnqueueConcurrencyRobolectricTest',
    'com.iritech.irissample.sync.worker.SyncScopeRobolectricTest',
    'com.iritech.irissample.sync.worker.SyncWorkerTest',
}
suites = []
destination = EVIDENCE / 'integration-20261210-post-results'
destination.mkdir(exist_ok=True)
for xml_path in sorted((ROOT / 'app/build/test-results/testDebugUnitTest').glob('TEST-*.xml')):
    suite = ET.parse(xml_path).getroot()
    suites.append(dict(suite=suite.attrib['name'], **{
        key: int(suite.attrib.get(key, 0)) for key in ('tests', 'failures', 'errors', 'skipped')
    }))
    shutil.copy2(xml_path, destination / xml_path.name)
assert {row['suite'] for row in suites} == expected, 'Unexpected postmerge suite set'
counts = {key: sum(row[key] for row in suites) for key in ('tests', 'failures', 'errors', 'skipped')}
assert counts == dict(tests=51, failures=0, errors=0, skipped=0), 'Unexpected test outcome'

changed = []
for row in read_json('integration-20261210-post-source.json'):
    if hashlib.sha256((ROOT / row['path']).read_bytes()).hexdigest() != row['sha256']:
        changed.append(row['path'])
assert not changed, 'Source changed after postmerge tests'
ios_changed = [row['path'] for row in read_json('integration-20261210-preserved-ios.json')
               if hashlib.sha256((ROOT / row['path']).read_bytes()).hexdigest() != row['sha256']]
assert not ios_changed, 'Unrelated iOS work changed'
lint_path = ROOT / 'app/build/reports/lint-results-debug.xml'
issues = ET.parse(lint_path).getroot().findall('issue')
lint_errors = sum(issue.attrib.get('severity') in ('Error', 'Fatal') for issue in issues)
lint_warnings = sum(issue.attrib.get('severity') == 'Warning' for issue in issues)
assert lint_errors == 0, 'Lint errors remain'
shutil.copy2(lint_path, EVIDENCE / 'integration-20261210-post-lint.xml')
apk_path = ROOT / 'app/build/outputs/apk/debug/app-debug.apk'
app_tree = git('rev-parse', 'HEAD:app')
assert app_tree == 'f8d1e2a41f0772f3368ffc72b457b05f3c4b7f60', 'Merged app tree differs'
assert not git('diff', 'HEAD', '--', 'app'), 'Uncommitted app changes'
assert not git('diff', '--name-only', '--diff-filter=U'), 'Unresolved merge conflicts'
subprocess.run(['git', 'merge-base', '--is-ancestor',
                'feature/android-assistant-group-face-20261209', 'HEAD'], cwd=ROOT, check=True)
result = dict(
    phase='POSTMERGE', verdict='PASS', exit=exit_code, suites=len(suites), **counts,
    sourceFiles=531, sourceChangesAfterRun=changed, preservedIosChanges=ios_changed,
    branch=git('branch', '--show-current'), appTree=app_tree,
    build='PASS', lint=dict(errors=lint_errors, warnings=lint_warnings),
    apk=dict(path=apk_path.relative_to(ROOT).as_posix(), bytes=apk_path.stat().st_size,
             sha256=hashlib.sha256(apk_path.read_bytes()).hexdigest()),
    suiteResults=suites, device='NOT RUN', liveBackend='NOT RUN',
    wholePremergeTests=1056, wholePremergeSourceIdentity='PASS through identical Git app tree',
    counting='51 postmerge cases overlap the whole1056; do not add to unique total',
)
(EVIDENCE / 'integration-20261210-post-summary.json').write_text(
    json.dumps(result, indent=2) + '\n', encoding='utf-8')
print(json.dumps({key: result[key] for key in ('verdict', 'tests', 'suites', 'build', 'lint', 'apk')}))
