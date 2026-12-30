#!/usr/bin/env python3
"""Prueba opcional por HTTPS en una instalación debug limpia de un emulador de Bruma."""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import struct
import subprocess

from verificar_apk import require

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = 'app.bruma.browser.debug'
SOURCES = ('easylist', 'easylistspanish', 'easyprivacy')
RUNNER = PACKAGE + '.test/androidx.test.runner.AndroidJUnitRunner'
FETCH = 'ShieldsTest#livePublisherCheck'
REOPEN = 'BrowserTest#engineAndCosmeticsAreAvailableOffline'
STATUS = re.compile(r'LIST (\w+) ListStatus\(version=(\d{12}), checked=(\d+), attempted=(\d+), failed=(true|false)\)')


def snapshot(name, version, raw):
    require(len(raw) >= 52, 'Cabecera incompleta')
    marker, slot, number, length = struct.unpack('>IIQI', raw[:20])
    require(marker == 0x42520102 and slot == SOURCES.index(name) and number == version,
            'Identidad o versión inesperada en ' + name)
    require(len(raw) == length+52 and 1024 <= length <= 32_000_000, 'Tamaño inesperado en ' + name)
    require(sha256(f'{name}@{number}:'.encode()+raw[52:]).digest() == raw[20:52],
            'La comprobación de integridad falló en ' + name)
    return dict(version=number, bytes=len(raw), sha256=sha256(raw).hexdigest())


def adb(*parts, binary=False):
    serial = os.environ.get('ANDROID_SERIAL', '')
    require(re.fullmatch('emulator-[0-9]+', serial), 'Selecciona un emulador de pruebas con ANDROID_SERIAL')
    data = subprocess.check_output(['adb', '-s', serial, *parts], timeout=200)
    return data if binary else data.decode().strip()


def installed(package, apk):
    target = adb('shell', 'pm', 'path', package)
    require(target.startswith('package:') and '\n' not in target, 'Se necesita un solo APK instalado')
    digest = adb('shell', 'sha256sum', target.split(':', 1)[1]).split()[0]
    require(digest == sha256((ROOT / 'app/build/outputs/apk' / apk).read_bytes()).hexdigest(),
            'La compilación instalada no coincide con ' + apk)
    return digest


def run_test(name):
    extra = ['-e', 'live', 'true'] if name == FETCH else []
    output = adb('shell', 'am', 'instrument', '-w', '--no-window-animation', *extra,
                 '-e', 'class', 'app.bruma.browser.'+name, RUNNER)
    require('OK (1 test)' in output and 'FAILURES' not in output, output[-1200:])
    return name


def cached(versions, bundled):
    folder = adb('shell', 'run-as', PACKAGE, 'ls', '-1', 'no_backup').splitlines()
    result = {}
    for name in SOURCES:
        file = f'bruma-v2-{name}.bin'
        require(file+'.candidate' not in folder, 'Quedó una actualización pendiente')
        if versions[name] == bundled[name]:
            require(file not in folder, 'Se esperaba la versión de fábrica en ' + name)
        else:
            require(file in folder, 'Falta la lista ' + name)
            raw = adb('exec-out', 'run-as', PACKAGE, 'cat', 'no_backup/'+file, binary=True)
            result[name] = snapshot(name, versions[name], raw)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--salida', required=True, type=Path)
    args = parser.parse_args()
    require(not args.salida.exists(), 'Usa un archivo nuevo de resultados')
    require(adb('shell', 'getprop', 'ro.hardware') == 'ranchu' and
            adb('emu', 'avd', 'name').splitlines()[0] in ('BrumaClasico', 'Bruma16K', 'BrumaNuevo'),
            'Solo en un emulador desechable de Bruma')
    report = dict(android=int(adb('shell', 'getprop', 'ro.build.version.release').split('.')[0]),
                  debug_sha256=installed(PACKAGE, 'debug/app-debug.apk'),
                  instrumentation_sha256=installed(PACKAGE+'.test', 'androidTest/debug/app-debug-androidTest.apk'))
    bundled = {k:int(v) for k,v in (line.split('=') for line in
               (ROOT / 'app/src/main/assets/rules.properties').read_text().splitlines() if '=' in line)}
    start = float(adb('shell', 'date', '+%s.%3N'))
    report['fetch'] = run_test(FETCH)
    records = {}
    for line in adb('logcat', '-v', 'epoch', '-d', '-s', 'BrumaCheck:I').splitlines():
        if 'BrumaCheck: LIST ' not in line or float(line.split()[0]) < start:
            continue
        m = STATUS.fullmatch(line.split('BrumaCheck: ', 1)[1].strip())
        require(m is not None, 'Formato de la comprobación inesperado')
        name, version, checked, attempted, failed = m.groups()
        require(name not in records and failed == 'false' and checked == attempted and
                int(checked) >= start * 1000 and int(version) >= bundled[name], line)
        records[name] = dict(version=int(version), checked=int(checked))
    require(set(records) == set(SOURCES), 'Se esperaban las tres fuentes')
    report['lists'] = records
    versions = {k:v['version'] for k,v in records.items()}
    report['after_fetch'] = cached(versions, bundled)
    # BrowserScenario desactiva la actualización programada antes de abrir la actividad.
    adb('shell', 'am', 'force-stop', PACKAGE)
    report['reopen'] = run_test(REOPEN)
    report['after_restart'] = cached(versions, bundled)
    require(report['after_fetch'] == report['after_restart'], 'Los archivos cambiaron al abrir de nuevo')
    args.salida.parent.mkdir(exist_ok=True, parents=True)
    args.salida.write_text(json.dumps(report, indent=2)+'\n')
    print('Tres editores comprobados, motor y filtros visuales verificados al reiniciar.', versions)


if __name__ == '__main__':
    main()
