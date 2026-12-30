#!/usr/bin/env python3
"""Repite dos compilaciones locales en carpetas vacías y compara los cuatro APK."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as xml
from zipfile import ZipFile

from revisar_pruebas import build_sources, require
from verificar_apk import certificate, payload, root

FLAGS = ['--offline', '--no-daemon', '--no-configuration-cache', '--no-build-cache', '--max-workers=3']
TASKS = ['assembleDebug', 'assembleDebugAndroidTest', 'assembleRelease', 'assemblePrueba',
         'testDebugUnitTest', 'testReleaseUnitTest', 'testPruebaUnitTest',
         'lintDebug', 'lintRelease', 'lintPrueba']
PREVIEW = 'prueba/app-prueba.apk'
UNSIGNED = 'release/app-release-unsigned.apk'
DEBUG = 'debug/app-debug.apk'
TEST = 'androidTest/debug/app-debug-androidTest.apk'
PACKAGES = (PREVIEW, UNSIGNED, DEBUG, TEST)
REPORT = 'intermediates/metadata_library_dependencies_report/prueba/collectPruebaDependencies/dependencies.pb'
METADATA = 'intermediates/sdk_dependency_data/prueba/sdkPruebaDependencyData/sdkDependencyData.pb'


def fingerprint(artifact):
    """Include every uncompressed ZIP entry, independent of the outer signature block."""
    with ZipFile(artifact) as archive:
        identity = payload(archive)
        entries = {name: sha256(archive.read(name)).digest() for name in archive.namelist()}
    return dict(sha256=sha256(artifact.read_bytes()).hexdigest(), entries=len(entries),
                payload_sha256=identity), entries


def metadata_range(artifact, data):
    offset = artifact.find(data)
    require(data and offset >= 0 and artifact.find(data, offset+1) < 0,
            'No se pudo localizar un único bloque de dependencias del SDK')
    return offset, artifact[:offset] + artifact[offset+len(data):]


def compare_preview(original, rebuilt, filename):
    old, new = ((folder/'outputs/apk'/filename).read_bytes() for folder in (original, rebuilt))
    a, b = ((folder/METADATA).read_bytes() for folder in (original, rebuilt))
    before, stable = metadata_range(old, a)
    after, comparison = metadata_range(new, b)
    require(before == after and stable == comparison and len(a) == len(b),
            'Hay diferencias fuera del bloque de dependencias del SDK')
    return dict(sdk_dependency_data_bytes=len(b), sdk_dependency_data_offset=after,
                sdk_dependency_data_sha256=sha256(b).hexdigest(),
                identical_outside_dependency_data=True, changed_bytes=sum(x != y for x, y in zip(a, b)))


def inspect_checks(build):
    tests, lint = {}, {}
    for variant in ('debug', 'prueba', 'release'):
        tests[variant] = []
        for file in (build/'test-results'/f'test{variant.capitalize()}UnitTest').glob('TEST-*.xml'):
            suite = xml.parse(file).getroot()
            require(all(int(suite.attrib[key]) == 0 for key in ('failures', 'errors', 'skipped')),
                    'Pruebas fallidas u omitidas en '+variant)
            tests[variant].extend(case.attrib['classname'].rsplit('.', 1)[-1] + '.' + case.attrib['name']
                                  for case in suite.iter('testcase'))
        tests[variant].sort()
        lint[variant] = (build/f'reports/lint-results-{variant}.txt').read_text().strip()
        require(tests[variant] and len(tests[variant]) == len(set(tests[variant])) and
                tests[variant] == tests['debug'] and lint[variant] == 'No issues found.',
                'Resultado de pruebas o lint inválido en '+variant)
    return tests, lint


def rebuild(work, inputs, baseline, reference, checks):
    for name, digest in inputs.items():
        target = work/name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(root/name, target)
        require(sha256(target.read_bytes()).hexdigest() == digest, 'La fuente ha cambiado · '+name)
    command = ['sh', './gradlew', *FLAGS, '--console=plain', *(':app:'+name for name in TASKS)]
    proc = subprocess.run(command, cwd=work, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if proc.returncode:
        raise RuntimeError(proc.stdout[-2500:])
    executed = re.search(r'(\d+) actionable tasks?: (\d+) executed', proc.stdout)
    require('BUILD SUCCESSFUL' in proc.stdout and executed and executed[1] == executed[2],
            'No se ejecutaron todas las tareas de Gradle')
    build = work/'app/build'
    tests, lint = inspect_checks(build)
    require((tests, lint) == checks, 'Las pruebas o los resultados de lint han cambiado')
    report = sha256((build/REPORT).read_bytes()).hexdigest()
    require(report == sha256((baseline/REPORT).read_bytes()).hexdigest(), 'El informe de dependencias cambió')
    artifacts = []
    for name, (expected, entries) in reference.items():
        apk = build/'outputs/apk'/name
        record, content = fingerprint(apk)
        exact = record['sha256'] == expected['sha256']
        require(entries == content and expected['payload_sha256'] == record['payload_sha256'],
                'Contenido diferente en '+name)
        record.update(apk=name, bytes=apk.stat().st_size, identical_bytes=exact, all_entries_identical=True)
        if name == UNSIGNED:
            require(exact, 'Cambió el APK sin firmar')
        if name == PREVIEW:
            signer = certificate(apk)
            require(signer == certificate(baseline/'outputs/apk'/name), 'Cambió el certificado de prueba local')
            record.update(certificate_sha256=signer, signature_v2=True, dependency_report_sha256=report,
                          **compare_preview(baseline, build, name))
        artifacts.append(record)
    return dict(gradle_tasks_executed=int(executed[2]), artifacts=artifacts,
                units={name: len(cases) for name, cases in tests.items()}, lint=lint)


def run():
    baseline = root/'app/build'
    inputs = build_sources()
    checks = inspect_checks(baseline)
    reference = {name: fingerprint(baseline/'outputs/apk'/name) for name in PACKAGES}
    builds = []
    for i in range(2):
        print(f'Reconstrucción limpia {i+1} de 2', flush=True)
        with tempfile.TemporaryDirectory(prefix='bruma-') as folder:
            builds.append(rebuild(Path(folder), inputs, baseline, reference, checks))
    require(inputs == build_sources(), 'Las fuentes cambiaron durante la comparación')
    return dict(flags=FLAGS, tasks=TASKS, sources=len(inputs),
                dependency_report_sha256=sha256((baseline/REPORT).read_bytes()).hexdigest(),
                artifacts=[dict(apk=name, **record) for name, (record, _) in reference.items()], builds=builds)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--salida', type=Path, required=True, help='Nuevo archivo JSON para los resultados')
    args = parser.parse_args()
    if args.salida.exists():
        parser.error('Elige un archivo de salida que aún no exista')
    result = run()
    with args.salida.open('x', encoding='utf-8') as output:
        output.write(json.dumps(result, ensure_ascii=False, indent=2)+'\n')
    print('Los cuatro paquetes coinciden en las dos reconstrucciones locales')
