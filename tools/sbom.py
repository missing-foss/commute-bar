"""The plugin ZIP's SBOM: CycloneDX 1.7 JSON, the version the handbook's
release convention sets, written beside the ZIP by tools/build.py.

Nothing third-party goes into the ZIP: the manifest, plugin.jar (the plugin's
own classes; the SDK is only on d8's classpath), the LICENSE, the icon and the dashboard card's template.
So the SBOM lists the plugin itself and no components, which states the
absence rather than implying it.

It fails closed (SystemExit) when the manifest lacks an id, a version or a
licence, or when the ZIP holds an entry outside that first-party set. The set
is named file by file, the icon included, so a font or a vendored file under
assets/ fails too: a file added to the package later has to be looked at
here, and listed in the SBOM if it isn't the plugin's own.
"""
import hashlib
import json
import uuid
import zipfile
from datetime import datetime, timezone
from pathlib import Path

# The ZIP's entries that are the plugin's own work. Anything else fails.
FIRST_PARTY = (
    'kiosk-satellite-plugin.json', 'plugin.jar', 'LICENSE',
    'assets/icon.png', 'assets/cards/commute.json',
)


def sbom(package: Path, manifest: dict) -> dict:
    for key in ('id', 'version', 'license'):
        if not manifest.get(key):
            raise SystemExit(f'sbom: the manifest has no {key}')
    with zipfile.ZipFile(package) as archive:
        names = archive.namelist()
    if not names:
        raise SystemExit(f'sbom: {package.name} is empty')
    other = [n for n in names if n not in FIRST_PARTY]
    if other:
        raise SystemExit(f'sbom: {package.name} holds entries that are not the plugin\'s own: '
                         f'{", ".join(other)}. List them in the SBOM, or keep them out of the ZIP.')
    digest = hashlib.sha256(package.read_bytes()).hexdigest()
    ref = f"{manifest['id']}@{manifest['version']}"
    return {
        'bomFormat': 'CycloneDX',
        'specVersion': '1.7',
        'serialNumber': f'urn:uuid:{uuid.uuid4()}',
        'version': 1,
        'metadata': {
            'timestamp': datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'),
            'component': {
                'type': 'application',
                'bom-ref': ref,
                'name': manifest['id'],
                'version': manifest['version'],
                'licenses': [{'license': {'id': manifest['license']}}],
                'hashes': [{'alg': 'SHA-256', 'content': digest}],
            },
        },
        'components': [],
        'dependencies': [{'ref': ref, 'dependsOn': []}],
    }


def write(package: Path, manifest: dict) -> Path:
    """Writes <package name>.cdx.json beside the package and returns its path."""
    out = package.with_name(package.name + '.cdx.json')
    out.write_text(json.dumps(sbom(package, manifest), indent=2) + '\n', encoding='utf-8')
    return out
