"""The package rules Kiosk Satellite applies when it installs a plugin, for CI to check the built ZIP against.

They follow PluginPackage.kt: the allowed entries, DEX-only code, the dashboard files the manifest
names, and its icon.
"""
import io
import json
import re
import zipfile

MANIFEST_NAME = 'kiosk-satellite-plugin.json'
MAX_PACKAGE_BYTES = 4 * 1024 * 1024
MAX_ICON_BYTES = 256 * 1024


def valid_asset_path(path):
    return 1 <= len(path) <= 240 and all(
        part not in ('.', '..') and re.fullmatch(r'[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}', part) for part in path.split('/')
    )


def png_size(data):
    """A PNG's width and height from its header, or None for anything else."""
    if len(data) < 24 or data[:8] != b'\x89PNG\r\n\x1a\n' or data[12:16] != b'IHDR':
        return None
    return int.from_bytes(data[16:20], 'big'), int.from_bytes(data[20:24], 'big')


def validate_package(data, manifest):
    """The package rules from PluginPackage.kt: allowed entries, DEX only code and the reviewed manifest.

    Returns the icon's bytes, or None when the manifest names no icon.
    """
    if not 1 <= len(data) <= MAX_PACKAGE_BYTES:
        raise ValueError('Plugin ZIP must be at most 4 MB')
    data_only = 'entryClass' not in manifest
    required = {MANIFEST_NAME, 'LICENSE'} if data_only else {MANIFEST_NAME, 'plugin.jar', 'LICENSE'}
    native = re.compile(r'native/(arm64-v8a|armeabi-v7a|x86_64)/lib[a-zA-Z0-9_]+\.so')
    try:
        archive = zipfile.ZipFile(io.BytesIO(data))
    except zipfile.BadZipFile as error:
        raise ValueError('The package is not a ZIP file') from error
    seen, expanded, natives = set(), 0, []
    with archive:
        for entry in archive.infolist():
            name = entry.filename
            allowed = name in required or (name == 'plugin.jar' and not data_only) or native.fullmatch(name) or (
                name.startswith('assets/') and valid_asset_path(name[len('assets/'):]))
            if entry.is_dir() or not allowed or name in seen:
                raise ValueError(f'Unexpected or duplicate ZIP entry: {name}')
            seen.add(name)
            if len(seen) > 512:
                raise ValueError('At most 512 package files are supported')
            expanded += entry.file_size
            if expanded > MAX_PACKAGE_BYTES:
                raise ValueError('Expanded plugin exceeds 4 MB')
            if name == MANIFEST_NAME and entry.file_size > 32768:
                raise ValueError('Manifest exceeds 32 KB')
            if native.fullmatch(name):
                natives.append(name)
        if not required <= seen:
            raise ValueError('Package needs kiosk-satellite-plugin.json and LICENSE' if data_only
                             else 'Package needs kiosk-satellite-plugin.json, plugin.jar and LICENSE')
        if natives and 'native' not in manifest.get('capabilities', []):
            raise ValueError('Native libraries require the native capability')
        if len(natives) > 12:
            raise ValueError('At most 12 native libraries are supported')
        for name in natives:
            header = archive.read(name)[:20]
            abi = name.split('/')[1]
            machine = header[18] | (header[19] << 8) if len(header) == 20 else -1
            expected = {'arm64-v8a': 183, 'armeabi-v7a': 40}.get(abi, 62)
            if (len(header) != 20 or header[:4] != b'\x7fELF' or header[5] != 1 or machine != expected
                    or header[4] != (1 if abi == 'armeabi-v7a' else 2)):
                raise ValueError(f'Native library ABI does not match its directory: {name}')
        try:
            packaged = json.loads(archive.read(MANIFEST_NAME))
        except ValueError as error:
            raise ValueError('The packaged manifest is not valid JSON') from error
        if packaged != manifest:
            raise ValueError('Package manifest does not match the release manifest')
        if not data_only:
            _validate_dex(archive.read('plugin.jar'))
        _validate_dashboard_files(archive, seen, manifest)
        icon = manifest.get('icon')
        if icon is None:
            return None
        if f'assets/{icon}' not in seen:
            raise ValueError(f'The icon assets/{icon} is not in the package')
        data = archive.read(f'assets/{icon}')
        if len(data) > MAX_ICON_BYTES or png_size(data) != (256, 256):
            raise ValueError('The icon must be a 256 by 256 PNG of at most 256 KB')
        return data


def _validate_dashboard_files(archive, seen, manifest):
    """The dashboard files from PluginPackage.kt: each one named is in the package, a JSON object within its limit."""
    def read(path, limit, what):
        name = f'assets/{path}'
        if name not in seen:
            raise ValueError(f'The {what} {name} is not in the package')
        data = archive.read(name)
        if len(data) > limit:
            raise ValueError(f'The {what} {name} exceeds {limit // 1024} KB')
        return data

    def json_object(path, limit, what):
        try:
            value = json.loads(read(path, limit, what))
        except ValueError as error:
            raise ValueError(f'The {what} assets/{path} is not a JSON object') from error
        if not isinstance(value, dict):
            raise ValueError(f'The {what} assets/{path} is not a JSON object')
        return value

    dashboard = manifest.get('dashboard') or {}
    for skin in dashboard.get('skins') or []:
        body = json_object(skin['skin'], 65536, 'dashboard skin file')
        for font in skin.get('fonts', []):
            read(font, MAX_PACKAGE_BYTES, 'dashboard skin font')
        # The looks it gives built-in cards, each a template of its own.
        if 'cards' in body:
            cards = body['cards']
            if not isinstance(cards, dict) or len(cards) > 32:
                raise ValueError('Dashboard skin cards must be an object of at most 32 card types')
            for card_type, path in cards.items():
                if not re.fullmatch(r'[a-z][a-z0-9_-]{0,31}', card_type):
                    raise ValueError('Dashboard skin card type is invalid')
                if not isinstance(path, str) or not path.endswith('.json'):
                    raise ValueError('Dashboard skin card template must be a .json file')
                json_object(path, 65536, 'dashboard skin card template')
    for card in dashboard.get('cards') or []:
        json_object(card['template'], 65536, 'dashboard card template')
        if 'popup' in card:
            json_object(card['popup']['template'], 65536, 'dashboard card template')
    for template in dashboard.get('templates') or []:
        json_object(template['template'], 131072, 'dashboard template')
        if 'preview' in template:
            read(template['preview'], 524288, 'dashboard template preview')
    for view in manifest.get('views') or []:
        if 'template' in view:
            json_object(view['template'], 131072, 'plugin view template')


def _validate_dex(jar):
    try:
        archive = zipfile.ZipFile(io.BytesIO(jar))
    except zipfile.BadZipFile as error:
        raise ValueError('plugin.jar is not a JAR file') from error
    seen, expanded = set(), 0
    with archive:
        for entry in archive.infolist():
            if not re.fullmatch(r'classes(?:[2-9]|[1-9][0-9]+)?\.dex', entry.filename) or entry.filename in seen:
                raise ValueError('plugin.jar must contain only DEX files')
            seen.add(entry.filename)
            body = archive.read(entry)
            if not body:
                raise ValueError('Empty DEX file')
            if body[:4] != b'dex\n':
                raise ValueError('Invalid DEX header')
            expanded += len(body)
            if expanded > MAX_PACKAGE_BYTES:
                raise ValueError('Expanded DEX exceeds 4 MB')
    if 'classes.dex' not in seen:
        raise ValueError('plugin.jar has no classes.dex')
