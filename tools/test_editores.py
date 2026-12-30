"""Datos sintéticos para comprobar el lector de listas y los registros de actualización."""
import copy
from hashlib import sha256
import struct
import unittest

from probar_editores import SOURCES, FETCH, REOPEN, snapshot
from revisar_pruebas import check_publishers


def cache(name, version, length=1200):
    data = b'x' * length
    digest = sha256(f'{name}@{version}:'.encode() + data).digest()
    return struct.pack('>IIQI', 0x42520102, SOURCES.index(name), version, length) + digest + data


class PublisherChecks(unittest.TestCase):
    def test_rejects_truncation_corruption_and_incorrect_source(self):
        version = 202610220100
        name = SOURCES[1]
        raw = cache(name, version)
        self.assertEqual(snapshot(name, version, raw)['sha256'], sha256(raw).hexdigest())
        for broken in [raw[:51], raw[:-2], raw+b'x', raw[:-1]+b'y', b'X'+raw[1:], cache(name,version,90),
                       cache(SOURCES[2], version), cache(name, version+1)]:
            with self.assertRaises(ValueError):
                snapshot(name, version, broken)

    def test_rejects_missing_source_downgrade_and_cache_loss(self):
        bundled, current = 202610220100, 202610230200
        apk = {'lists': {name:str(bundled) for name in SOURCES}}
        build = dict(debug_sha256='1'*64, instrumentation_sha256='2'*64)
        saved = {key:snapshot(key,current,cache(key,current)) for key in SOURCES[:2]}
        records = {key:dict(version=current if key in saved else bundled, checked=1800000000000)
                   for key in SOURCES}
        ok = dict(**build, android=16, fetch=FETCH, reopen=REOPEN, lists=records,
                  after_fetch=saved, after_restart=copy.deepcopy(saved))
        check_publishers(16, ok, apk, build)
        ok['failed_at_startup'] = {
            key:dict(version=bundled,checked=0,attempted=1799999999000,failed=True)
            for key in SOURCES}
        check_publishers(16,ok,apk,build)
        for damage in [lambda d: d['failed_at_startup'][SOURCES[0]].update(failed=False),
                       lambda d: d['failed_at_startup'][SOURCES[1]].update(version=current),
                       lambda d: d['failed_at_startup'][SOURCES[2]].update(attempted=1800000000010),
                       lambda d: d['lists'].pop(SOURCES[0]),
                       lambda d: d['lists'][SOURCES[-1]].update(version=bundled-1),
                       lambda d: d['after_restart'][SOURCES[0]].update(sha256='b'*64),
                       lambda d: d['after_fetch'].clear(), lambda d: d.update(reopen=FETCH),
                       lambda d: d.update(debug_sha256='3'*64)]:
            sample = copy.deepcopy(ok)
            damage(sample)
            with self.assertRaises(ValueError):
                check_publishers(16, sample, apk, build)


if __name__ == '__main__':
    unittest.main()
