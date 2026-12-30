import io
import unittest
from pathlib import Path
import warnings
import zipfile

from reconstruir import compare_preview, metadata_range, PREVIEW, METADATA
from tempfile import TemporaryDirectory
from verificar_apk import CODE, check_document_script, distribution, payload


def identify(*files):
    memory = io.BytesIO()
    with zipfile.ZipFile(memory, 'w') as archive:
        for name, value in files:
            archive.writestr(name, value)
    with zipfile.ZipFile(memory, 'r') as archive:
        return payload(archive)


class ReleaseChecks(unittest.TestCase):
    def test_only_unique_sdk_block_may_change_between_local_previews(self):
        for entire, blob in [(b'x', b''), (b'ab', b'c'), (b'xaaxaay', b'aa'), (b'aaa', b'aa')]:
            with self.assertRaises(ValueError):
                metadata_range(entire, blob)
        with TemporaryDirectory() as folder:
            old, new = Path(folder)/'a', Path(folder)/'b'

            def write_pair(base, data, prefix=b'123', suffix=b'456'):
                apk = base/'outputs/apk'/PREVIEW
                sdk = base/METADATA
                apk.parent.mkdir(parents=True, exist_ok=True)
                sdk.parent.mkdir(parents=True, exist_ok=True)
                apk.write_bytes(prefix+data+suffix)
                sdk.write_bytes(data)

            write_pair(old, b'aa')
            write_pair(new, b'ab')
            self.assertEqual(1, compare_preview(old, new, PREVIEW)['changed_bytes'])
            for change in [dict(data=b'a'), dict(data=b'ab', prefix=b'12x'), dict(data=b'ab', suffix=b'x56')]:
                write_pair(new, **change)
                with self.assertRaises(ValueError):
                    compare_preview(old, new, PREVIEW)

    def test_document_actions_are_limited_and_separate(self):
        assets = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
        for name in ('reader', 'pause'):
            code = (assets / (name+'.js')).read_bytes()
            self.assertEqual(64, len(check_document_script(name, code)))
            for addition in (b'v.play()', b'fetch(url)', b'v.currentTime=0', b'v.muted=false', b'localStorage.x=1'):
                with self.subTest(name=name, action=addition):
                    with self.assertRaises(ValueError):
                        check_document_script(name, code+addition)
            with self.assertRaises(ValueError):
                check_document_script('pause' if name=='reader' else 'reader', code)

    def test_signing_does_not_change_payload(self):
        first = ('classes.dex', b'code')
        second = ('assets/silence.js', b'guard')
        expected = identify(first, second)
        self.assertEqual(expected, identify(second, first, ('META-INF/MANIFEST.MF', b'manifest'),
                                           ('META-INF/LAB.SF', b'map'), ('META-INF/LAB.RSA', b'cert')))
        self.assertNotEqual(expected, identify(first, (second[0], b'new guard')))
        self.assertNotEqual(expected, identify(first, second, ('META-INF/other', b'new resource')))

    def test_ambiguous_package_is_rejected(self):
        with warnings.catch_warnings():
            warnings.simplefilter('ignore', UserWarning)
            with self.assertRaises(ValueError):
                identify(('classes.dex', b'one'), ('classes.dex', b'two'))

    def test_requires_original_identity_and_exact_build(self):
        old = dict(package='app.bruma.browser', version_code=7, certificate_sha256='release', sha256='old')
        lab = dict(package=old['package'], version_code=CODE, certificate_sha256='lab', payload_sha256='tested')
        official = {**lab, 'certificate_sha256': 'release', 'update_from': 'old'}
        distribution(official, old, lab)
        self.assertEqual('old', official['previous_distribution'])
        for change in [dict(certificate_sha256='lab'), dict(payload_sha256='other'), dict(update_from='other'),
                       dict(package='app.bruma.browser.prueba'), dict(version_code=7)]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                distribution({**official, **change}, old, lab)


if __name__ == '__main__':
    unittest.main()
