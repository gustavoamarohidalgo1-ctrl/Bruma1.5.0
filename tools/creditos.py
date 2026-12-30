#!/usr/bin/env python3
"""Build offline acknowledgements from the actual lock file and release classpath."""
from pathlib import Path
from collections import defaultdict
import subprocess, json, re
root = Path(__file__).resolve().parents[1]
assets=root/'app'/'src'/'main'/'assets'
data=json.loads(subprocess.check_output(['cargo','metadata','--locked','--format-version=1','--filter-platform','aarch64-linux-android'],cwd=root/'native'))
deps=subprocess.check_output([str(root/'gradlew'),'--console=plain','-q',':app:dependencies','--configuration','releaseRuntimeClasspath'],cwd=root,text=True)
android = set()
for line in deps.splitlines():
    m=re.search(r'--- ([\w.-]+:[\w.-]+):(?:[^\s]+)(?: -> [^\s]+)?',line)
    if m:
        dep=m.group(0)[4:]
        if ' -> ' in dep: dep=m.group(1)+':'+dep.split(' -> ')[-1]
        android.add(dep)
texts=defaultdict(list)
credits=['Bruma · Componentes de terceros','Android y Kotlin · Apache License 2.0','\n'.join(sorted(android)),
         'Filtros de red y de presentación',
         'EasyList, EasyList Spanish y EasyPrivacy · The EasyList authors · https://easylist.to/\nCC BY-SA 3.0 Unported · https://creativecommons.org/licenses/by-sa/3.0/\nListas combinadas y compiladas para esta aplicación. Los datos compilados conservan la licencia de las listas.\nhttps://easylist.to/easylist/easylist.txt\nhttps://easylist.to/easylist/easyprivacy.txt\nhttps://easylist-downloads.adblockplus.org/easylistspanish.txt',
         'adblock-rust · The Brave Authors · MPL-2.0\nCódigo fuente del motor sin modificar en https://crates.io/crates/adblock/0.14.0\nEl puente de Bruma se incluye con el proyecto en native/src/.',
         'Marcas de los accesos rápidos · Sus nombres y logotipos pertenecen a sus respectivos titulares. Se muestran para identificar los sitios enlazados.',
         'Paquetes de Rust']
for p in data['packages']:
    if p['name']=='bruma': continue
    label=p['name']+' '+p['version']
    credits.append(label+' · '+p['license']+'\nhttps://crates.io/crates/'+p['name']+'/'+p['version'])
    src=Path(p['manifest_path']).parent
    if p['name']=='adblock':
        (assets/'mpl.txt').write_text((src/'LICENSE').read_text())
        continue
    if p['name']=='jni':
        apache=(src/'LICENSE-APACHE').read_text().strip()
        texts[apache].append('AndroidX · JetBrains · Google · JSpecify')
    for path in sorted(src.iterdir()):
        if not path.is_file() or not path.name.upper().startswith(('LICENSE','COPYING','NOTICE')): continue
        body = path.read_text(errors='replace').strip()
        if body: texts[body].append(label)
    if p['name'] in ('cesu8','flatbuffers','jni-sys-macros'):
        credits.append(p['repository']+' · '+', '.join(k.split('<')[0].strip() for k in p['authors']))
    if p['name']=='seahash':
        common = 'Copyright (c) The SeaHash contributors · ticki, Tom Almeida\n\n'
        mit = next((src.parent/'jni-0.21.1').glob('LICENSE-MIT')).read_text()
        texts[common + mit[mit.find('Permission is hereby granted'):].strip()].append(label)
for body,labels in texts.items():
    credits.append(' · '.join(labels)+'\n\n'+body)
(assets/'notices.txt').write_text('\n\n'.join(credits)+'\n')
