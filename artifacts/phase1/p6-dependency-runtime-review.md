# P6 dependency/runtime review — 2026-12-06

## Scope and before-change evidence

Resolved all 40 production dependencies for CPython 3.12 Linux manylinux2014
using pip dry-run with binary wheels and ignore-installed. This is a
cross-platform resolver report, not a Linux installation or image build.
The resolver selected NumPy 1.26.4 through pandas 2.2.0's constraint;
the suspected NumPy 2 ABI mismatch was not reproduced by this resolution.

`p6-dependencies-before-audit.json` and `.log`: pip-audit exit 1, eight
entries in three packages. Duplicate entries collapse to four unique
advisories: Flask GHSA-68rp-wp8r-4726, Gunicorn GHSA-w3h3-4rj7-4ph4 and
GHSA-hc5x-x2vx-497g, python-dotenv GHSA-mf9w-mj56-hr94.
No exploitation was attempted or demonstrated. In particular, the dotenv
advisory concerns local file replacement; the app uses load_dotenv and this
review does not claim that the application exposes the vulnerable write API.

## Changes and rationale

- Flask 3.0.2 → 3.1.3: patched session access/Vary Cookie handling.
- Gunicorn 21.2.0 → 23.0.0: patched HTTP parser behavior, including the two
  advisories and subsequent parser corrections in the 23.0.0 release.
- python-dotenv 1.0.1 → 1.2.2: patched local file replacement behavior.
- Docker Python 3.9 → 3.12: use a supported Python branch while retaining
  compatibility with the existing pinned binary extensions.
- Added backend CI: Python 3.12, install both requirements files, pip check,
  tests/unit and JUnit artifact. Hosted Actions execution is NOT RUN.

Other direct pins and RQ 1.x interfaces are retained. The development/test
requirements remain installed in the existing image; image minimization is
not claimed. Linux Gunicorn/gevent/worker runtime acceptance remains open.

Primary references inspected:

- https://flask.palletsprojects.com/en/stable/changes/
- https://github.com/benoitc/gunicorn/releases/tag/23.0.0
- https://github.com/theskumar/python-dotenv/security/advisories/GHSA-mf9w-mj56-hr94
- https://devguide.python.org/versions/

## Verification boundaries

Python 3.12.16 was installed only under ignored `.gradle/p6-python`, using uv
with explicit local installation/cache directories, no executable bin links
and no registry registration. This uses Astral's python-build-standalone
distribution. No global Python/PATH/settings were changed.

Dependency installation in `.gradle/p6-backend-runtime-venv` completed exit 0.
`p6-python312-pip-check.log`: exit 0, no broken requirements.
After-change Linux cross-target resolution: exit 0, 40 production packages.
`p6-dependencies-after-audit.json` and `.log`: exit 0, no known vulnerabilities
reported for that resolved set. This is a point-in-time advisory check, not
proof of absence of vulnerabilities or a reproducible locked deployment.

Whole backend unit suite completed exit 0 on local Windows Python 3.12.16:
186 passed, 33 subtests passed, 1993 warnings in 117.44s. Evidence:
`p6-backend-python312-unit.log` and `.xml`. This is SQLite/mock/headless
coverage, not live PostgreSQL, Redis or Linux container acceptance.
The first invocation exited 4 before collection due
to a misspelled pytest option; its log is retained as
`p6-backend-python312-usage-failure.log`. Corrected to `--show-capture=no`.
Docker engine availability check failed; no engine was started. Image build,
live PostgreSQL migrations/concurrency and Redis integration are NOT RUN.
Device and real Iris acceptance are not covered by this task.
