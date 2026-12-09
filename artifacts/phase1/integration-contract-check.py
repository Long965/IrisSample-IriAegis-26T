"""Read-only static checks for proposed QR routes; no API/network/database calls."""
import json
import re
from pathlib import Path
import yaml

root = Path(__file__).resolve().parents[2]
spec = yaml.safe_load((root / 'docs/harness/dynamic-qr.openapi.yml').read_text(encoding='utf-8-sig'))
refs = []
def walk(value):
    if isinstance(value, dict):
        if '$ref' in value:
            ref = value['$ref']
            assert ref.startswith('#/'), 'Only local schema references are permitted'
            node = spec
            for part in ref[2:].split('/'):
                node = node[part.replace('~1', '/').replace('~0', '~')]
            refs.append(ref)
        for item in value.values():
            walk(item)
    elif isinstance(value, list):
        for item in value:
            walk(item)
walk(spec)
normalize = lambda path: re.sub(r'\{[^}]+\}', '{}', '/' + path.lstrip('/'))
expected = {(method.upper(), normalize(path)) for path, item in spec['paths'].items()
            for method in item if method.lower() in ('get', 'post')}
actual = set()
for name in ('DynamicQrApi.java', 'AttendanceSessionRepository.java'):
    source = (root / 'app/src/main/java/com/iritech/irissample' / name).read_text(encoding='utf-8-sig')
    actual.update((method, normalize(path)) for method, path in re.findall(r'@(GET|POST)\("([^"\n]+)"\)', source)
                  if '/qr/' in path or '/qr-check-ins' in path)
assert expected == actual, 'Client and proposed QR route sets differ'
result = dict(verdict='PASS', kind='STATIC_ONLY', proposedRoutes=len(expected), resolvedLocalReferences=len(refs),
              serverImplemented=False, liveRequests=0, clientMatchesProposedRoutes=True)
(root / 'artifacts/phase1/integration-20261210-contract.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf-8')
print(json.dumps(result))
