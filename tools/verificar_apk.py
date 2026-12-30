#!/usr/bin/env python3
"""Local, read-only verification of the Bruma 1.5 release and its signing identity."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import zipfile

root = Path(__file__).resolve().parents[1]
VERSION = '1.5.0'
CODE = 9
abis = ['arm64-v8a', 'armeabi-v7a', 'x86_64']


def executable(tool):
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    exe = Path(sdk)/"build-tools"/"36.0.0"/tool if sdk else None
    return str(exe) if exe and exe.exists() else tool


def run(tool, *args):
    return subprocess.check_output([executable(tool),*args],text=True)


def require(condition, msg):
    if not condition:
        raise ValueError(msg)


def certificate(apk):
    checked = run('apksigner','verify','--verbose','--print-certs',apk)
    require('Number of signers: 1' in checked, "La firma debe identificar un único certificado")
    require('Verified using v2 scheme (APK Signature Scheme v2): true' in checked,
            "No se pudo comprobar la firma con el esquema v2")
    return re.search('certificate SHA-256 digest: ([0-9a-f]+)',checked).group(1)


def native_calls(lines):
    """Check the optimized call sites in this release, not just strings in its DEX."""
    writes = reads = 0
    previous = ""
    for line in lines:
        # AndroidX declares addJavascriptInterface in a Chromium boundary
        # interface. Check actual calls so that a declaration is not a bridge.
        if 'invoke-' in line:
            require(not any(name in line for name in ('.addJavascriptInterface:', '.requestAudioFocus:',
                    '.setStreamMute:', '.setMicrophoneMute:', '.setStreamVolume:', '.adjustStreamVolume:',
                    '.adjustVolume:')), "Se invoca un puente Java o una API de audio no permitida")
        if 'invoke-' in line and '.setAudioMuted:' in line:
            # R8 inlines WebViewCompat in this build. Fail closed if either the
            # register or the instruction immediately before the call changes.
            call = re.search(r'invoke-interface \{v\d+, (v\d+)\}, Lorg/chromium/support_lib_boundary/'
                             r'WebViewProviderBoundaryInterface;\.setAudioMuted:\(Z\)V',line)
            require(call and re.search(r'const/4 '+call.group(1)+r', #int 1\b',previous),
                    "El DEX no permite confirmar que el silencio se activa siempre")
            writes += 1
        if 'invoke-' in line and '.isAudioMuted:()Z' in line:
            reads += 1
        previous = line
    require(writes==1 and reads>=1, "Falta la activación o la consulta de silencio en el DEX")
    return dict(writes=writes,checks=reads,constant_true=True)


def check_document_script(name, code):
    """Check source identity separately. These are release regressions, not a JS sandbox."""
    require(name in ('reader', 'pause') and b'location.href !== expected' in code and
            b'window !== window.top' in code, 'Acción sin comprobación del documento')
    for mark in (b'.play(', b'.volume', b'.muted', b'.src =', b'fetch(', b'XMLHttpRequest', b'.currentTime',
                 b'.addEventListener(', b'getUserMedia', b'setInterval(', b'setTimeout(', b'innerHTML', b'outerHTML',
                 b'insertAdjacentHTML', b'localStorage', b'sessionStorage', b'document.cookie', b'postMessage(',
                 b'AudioContext', b'new Audio(', b'new Image(', b'WebSocket(', b'sendBeacon('):
        require(mark not in code, 'La acción de documento excede su alcance · '+name)
    if name == 'pause':
        require(b"getElementsByTagName('video')" in code and
                code.count(b'HTMLMediaElement.prototype.pause.call(video)') == 1, 'Falta la pausa explícita de vídeo')
    else:
        require(b'.pause' not in code and b'JSON.stringify(result)' in code, 'El lector excede su alcance')
    return hashlib.sha256(code).hexdigest()


def load_alignments(elf):
    require(elf[:4]==b'\x7fELF' and elf[5]==1, "Formato ELF no admitido")
    wide = elf[4]==2
    word = '<Q' if wide else '<I'
    offset = struct.unpack_from(word,elf,32 if wide else 28)[0]
    size, n = struct.unpack_from('<HH',elf,54 if wide else 42)
    values = []
    for i in range(n):
        base = offset + size*i
        if struct.unpack_from('<I',elf,base)[0] == 1:
            values.append(struct.unpack_from(word,elf,base+(48 if wide else 28))[0])
    require(values and all(v>=16384 for v in values), "Alineación ELF insuficiente")
    return values


def payload(archive):
    """Identify every packaged entry independently of the Android signing block."""
    entries = archive.namelist()
    require(len(set(entries)) == len(entries), "El instalador contiene entradas repetidas")
    signed = re.compile(r'META-INF/(?:MANIFEST\.MF|[^/]+\.(?:RSA|EC|DSA|SF))', re.IGNORECASE)
    result = hashlib.sha256()
    for name in sorted(entries):
        if signed.fullmatch(name):
            continue
        raw = name.encode("utf-8")
        result.update(len(raw).to_bytes(4, 'big'))
        result.update(raw)
        result.update(hashlib.sha256(archive.read(name)).digest())
    return result.hexdigest()


def distribution(data, original, tested):
    """The separately signed lab APK proves payload identity only, never authorship."""
    require(data['package'] == tested['package'] == original['package'] == 'app.bruma.browser'
            and data['version_code'] == tested['version_code'] == CODE and original['version_code'] == 7,
            "Paquete o compilación inesperados")
    require(data['certificate_sha256'] == original['certificate_sha256'],
            "Esta firma no corresponde a la distribución de Bruma 1.3.1")
    require(data['payload_sha256'] == tested['payload_sha256'],
            "El contenido difiere de la compilación de distribución probada")
    if data.get('update_from'):
        require(data['update_from'] == original['sha256'], "El APK anterior no coincide con la edición 1.3.1")
    data['previous_distribution'] = original['sha256']


def verify(apk, previous=None, preview=False):
    package = 'app.bruma.browser.prueba' if preview else 'app.bruma.browser'
    cert = certificate(apk)
    if previous:
        require(certificate(previous)==cert, "El certificado no coincide con la versión instalada")
        badge = run("aapt","dump","badging",previous)
        version = re.search(f"package: name='{re.escape(package)}' versionCode='([0-9]+)'",badge)
        require(version and int(version.group(1)) < CODE, "La edición anterior no corresponde a este paquete")
    run("zipalign","-c","-P","16","4",apk)
    badge = run("aapt","dump","badging",apk)
    require(f"package: name='{package}' versionCode='{CODE}' versionName='{VERSION}'" in badge,"Paquete incorrecto")
    require("sdkVersion:'26'" in badge and "targetSdkVersion:'36'" in badge,"SDK no esperado")
    require('application-debuggable' not in badge, 'APK depurable')
    requested = sorted(re.findall(r"uses-permission(?:-sdk-\d+)?: name='([^']+)'",badge))
    require(requested == ['android.permission.INTERNET',package+'.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'],
            "Hay permisos distintos de los esperados")
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    data = dict(version=VERSION,version_code=CODE,package=package,sha256=digest,
                certificate_sha256=cert,signature_v2=True,bytes=apk.stat().st_size,min_sdk=26,target_sdk=36,permissions=requested,
                update_from=hashlib.sha256(previous.read_bytes()).hexdigest() if previous else None,
                zipalign_16k=True,elf_load_alignments={})
    # DEX string constants contain modified UTF-8. Only read the ASCII
    # instruction names and operands, one line at a time.
    with subprocess.Popen([executable('dexdump'),'-d',apk],stdout=subprocess.PIPE) as dump:
        data['native_mute'] = native_calls(raw.decode('latin1') for raw in dump.stdout)
        require(dump.wait()==0,"No se pudo inspeccionar el DEX de la aplicación")
    with zipfile.ZipFile(apk) as archive:
        require(archive.testzip() is None, 'APK dañado')
        data['payload_sha256'] = payload(archive)
        names = archive.namelist()
        require(sorted(n for n in names if n.endswith('.so')) ==
                [f'lib/{abi}/libbruma.so' for abi in abis], "Bibliotecas imprevistas")
        for abi in abis:
            native = archive.read(f'lib/{abi}/libbruma.so')
            require(native == (root / 'app/src/main/jniLibs' / abi / 'libbruma.so').read_bytes(),
                    'El motor del APK no coincide con el proyecto · '+abi)
            data['elf_load_alignments'][abi]=load_alignments(native)
        for name in ['rules.properties','cosmetics.js','silence.js','captions.js','reader.js','pause.js',
                     'rules-easylist.dat',
                     'rules-easylistspanish.dat','rules-easyprivacy.dat','notices.txt']:
            require(archive.read('assets/'+name)==(root/'app/src/main/assets'/name).read_bytes(),
                    'Recurso incorrecto · '+name)
        guard=archive.read('assets/silence.js')
        for mark in [b'bruma.silence.3', b'HTMLMediaElement.prototype', b'AudioNode.prototype',
                     b'speechSynthesis', b'setSinkId', b'RemotePlayback']:
            require(mark in guard, "Protección de página incompleta")
        data['silence_js_sha256'] = hashlib.sha256(guard).hexdigest()
        captions = archive.read('assets/captions.js')
        for marker in [b'.play(', b'.volume', b'.muted', b'.src = ', b'.fetch(', b'XMLHttpRequest',
                       b'.currentTime', b'.addEventListener(', b'.activeCues', b'getUserMedia', b'setInterval(']:
            require(marker not in captions, 'El módulo de subtítulos excede su alcance')
        data['captions_js_sha256'] = hashlib.sha256(captions).hexdigest()
        for feature in ('reader', 'pause'):
            data[feature+'_js_sha256'] = check_document_script(feature, archive.read('assets/'+feature+'.js'))
        data['lists'] = dict(line.split('=') for line in archive.read('assets/rules.properties').decode().splitlines())
        require('assets/rules.dat' not in names, "Motor combinado obsoleto")
        api = {b"setAudioMuted", b"isAudioMuted"}
        for name in names:
            if not name.endswith('.dex'):
                continue
            dex = archive.read(name)
            for label in (b'En silencio. Ver protecci', b'Actualizar WebView para navegar en silencio'):
                require(label not in dex, "La barra conserva una etiqueta del antiguo botón de sonido")
            api = {method for method in api if method not in dex}
            for marker in [b'BrumaProbe',b'BrumaCheck',b'BrumaTrace',b'BrumaCCLab',b'BrumaFase',b'127.0.0.1:18767',b'127.0.0.1:18766',b'actualizacion.invalid',b'rtcControl',
                           b'MIXER_RUNNING',b'bruma_marker',b'BrumaGuard',b'arrivalControl',b'RESTORED_repair',b'stressControl',b'scriptOnly',b'Landroid/media/AudioTrack;']:
                require(marker not in dex, "Se incluyeron diagnósticos de desarrollo")
            for marker in [b'setStreamVolume',b'adjustStreamVolume',b'adjustVolume',b'setStreamMute',b'requestAudioFocus',b'setMicrophoneMute']:
                require(marker not in dex, "Se encontró una API para modificar el audio del dispositivo")
        require(not api, "Falta una API de activación o comprobación del silencio")
        data['old_toolbar_audio_labels_absent']=True
        data['archive_entries']=len(names)
    return data


if __name__ == "__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("apk",type=Path)
    parser.add_argument("--anterior",type=Path)
    kind=parser.add_mutually_exclusive_group()
    kind.add_argument("--prueba",action="store_true",help="Verifica la instalación paralela app.bruma.browser.prueba")
    kind.add_argument("--distribucion",action="store_true",help="Exige la firma de 1.3.1 y el contenido probado de 1.5.0")
    args=parser.parse_args()
    data=verify(args.apk,args.anterior,args.prueba)
    if args.distribucion:
        original=json.loads((root/'pruebas/1.3.1/apk.json').read_text())
        tested=json.loads((root/'pruebas'/VERSION/'apk-laboratorio.json').read_text())
        distribution(data,original,tested)
    print(json.dumps(data,indent=2))
