"""Check the package rules on small ZIPs made here."""
import io
import json
import struct
import unittest
import zipfile

import package_check as pc


def manifest(**overrides):
    data = {
        'schemaVersion': 1, 'apiVersion': 1, 'id': 'weather', 'name': 'Weather', 'version': '1.2.0',
        'entryClass': 'org.example.weather.WeatherPlugin', 'capabilities': ['overlay'],
    }
    data.update(overrides)
    # None leaves the field out.
    return {k: v for k, v in data.items() if v is not None}


def jar(files=None):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, 'w') as archive:
        for name, body in (files or {'classes.dex': b'dex\n035\0'}).items():
            archive.writestr(name, body)
    return buffer.getvalue()


def package(data=None, extra=None, code=None):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, 'w') as archive:
        archive.writestr('kiosk-satellite-plugin.json', json.dumps(data or manifest()))
        if code is not False:
            archive.writestr('plugin.jar', code or jar())
        archive.writestr('LICENSE', 'MIT')
        for name, body in (extra or {}).items():
            archive.writestr(name, body)
    return buffer.getvalue()


def png(width=256, height=256):
    return b'\x89PNG\r\n\x1a\n' + b'\0\0\0\rIHDR' + struct.pack('>II', width, height) + b'\x08\x06\0\0\0' + b'\0' * 20


class PackageTest(unittest.TestCase):
    def refused(self, why, data, against):
        with self.subTest(why), self.assertRaisesRegex(ValueError, why):
            pc.validate_package(data, against)

    def test_a_valid_package(self):
        self.assertIsNone(pc.validate_package(package(extra={'assets/words.json': b'{}'}), manifest()))

    def test_what_the_app_refuses(self):
        plain = manifest()
        self.refused('Unexpected or duplicate ZIP entry', package(extra={'classes.dex': b'dex\n'}), plain)
        self.refused('Unexpected or duplicate ZIP entry', package(extra={'assets/../x': b'x'}), plain)
        self.refused('native capability', package(extra={'native/arm64-v8a/libx.so': b'\x7fELF' + b'\0' * 16}), plain)
        self.refused('does not match the release manifest', package(manifest(version='9.9.9')), plain)
        self.refused('only DEX files', package(code=jar({'Main.class': b'cafe'})), plain)
        self.refused('Invalid DEX header', package(code=jar({'classes.dex': b'cafe'})), plain)
        self.refused('needs kiosk-satellite-plugin.json, plugin.jar', package(code=False), plain)
        self.refused('not a ZIP file', b'cafe', plain)

    def test_the_icon_is_a_256_png_in_the_package(self):
        data = manifest(icon='icon.png')
        self.assertEqual(pc.validate_package(package(data, {'assets/icon.png': png()}), data), png())
        self.refused('is not in the package', package(data), data)
        self.refused('256 by 256', package(data, {'assets/icon.png': png(512, 512)}), data)
        self.refused('256 by 256', package(data, {'assets/icon.png': b'GIF89a' + b'\0' * 30}), data)

    def test_a_card_brings_its_template(self):
        data = manifest(dashboard={'cards': [{'key': 'ring', 'template': 'cards/ring.json'}]})
        pc.validate_package(package(data, {'assets/cards/ring.json': '{"type": "box"}'}), data)
        self.refused('cards/ring.json is not', package(data), data)
        self.refused('not a JSON object', package(data, {'assets/cards/ring.json': '[]'}), data)


if __name__ == '__main__':
    unittest.main()
