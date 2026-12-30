#!/usr/bin/env python3
"""Comprueba los informes locales y su correspondencia con el instalador.
No realiza mediciones nuevas ni sustituye la verificación de la firma Android.
"""
import argparse
from hashlib import sha256
import json
import math
from statistics import median
from zipfile import ZipFile
from pathlib import Path
from audio_metrics import RATE, MIN_COVERAGE, MAX_GAP_S, compare, check_signals, dbfs

from verificar_apk import CODE, VERSION, payload

ROOT = Path(__file__).resolve().parents[1] / 'pruebas' / VERSION
ANDROID_APIS = {11:30,15:35,16:36,17:37}
CONTROLS = {'control','crossControl','directControl','rtcControl','stressControl','arrivalControl'}
BROWSER = {'normal','private','new','allow','full','background','switch','cross','direct',
           'rtc','stress','repair','arrival'}
LAYERS = {'nativeOnly','scriptOnly'}
MODES = BROWSER | LAYERS | CONTROLS
SIGNED = {'releaseStress':(False,False),'releaseCold':(True,False),'releasePrivate':(False,True),
          'releaseArrival':(True,False)}


def read(name):
    return json.loads((ROOT/name).read_text(encoding='utf-8'))


def require(condition,message):
    if not condition:
        raise ValueError(message)


def stream(name,sample,raw=False):
    frames = sample['samples_per_channel']
    duration = sample['requested_seconds']
    expected = 14 if name=='reader' else 72 if name in ('continuous','longStatic','longClosed') else 12 if name in ('background','switch','releaseArrival') else 9 if name in SIGNED or name=='baseline' else 8
    require(duration==expected,'Duración distinta · '+name)
    first,last = sample['first_packet_s'],sample['last_packet_s']
    ratio = frames/(duration*RATE)
    require(sample['channels']==2 and not sample['sparse'] and MIN_COVERAGE<=ratio<=1.05 and
            sample['coverage_fraction']==round(ratio,4) and sample['decoded_seconds']==round(frames/RATE,3) and
            0<=first<=MAX_GAP_S and duration-MAX_GAP_S<=last<=duration+MAX_GAP_S and
            0<sample['max_packet_gap_s']<=MAX_GAP_S,'Muestreo incompleto · '+name)
    require(-180<=sample['rms_dbfs']<=sample['peak_dbfs']<=0 and
            sample['all_samples_zero']==(sample['peak_dbfs']==-180),'Niveles inválidos · '+name)
    if raw:
        if 'nonzero_by_10ms' in sample:
            bins=sample['nonzero_by_10ms']
            require(sum(bins.values())==sample['nonzero_samples'] and
                    all(0<=int(k)<=frames//(RATE//100) and 0<n<=2*(RATE//100)
                        for k,n in bins.items()),'Distribución de muestras incorrecta · '+name)
        require(sample['format']=='s16le' and sample['rate']==RATE and sample['packets']>0 and
                sample['peak_dbfs']==dbfs(sample['peak_int']/32768) and
                0<=sample['nonzero_samples']<=frames*2 and
                (sample['nonzero_samples']==0)==sample['all_samples_zero'],'PCM incorrecto · '+name)
    else:
        require(sample['zero_clock'],'Falta el reloj de la prueba · '+name)
    marks = sample['events_s']
    required = ({'first','last'} if name in ('longStatic','longClosed') else
                {'play','reader','native','return','pause','paused'} if name=='reader' else
                {'choose','visible'} if name=='optimizedCaptions' else
                {'AVANCE','TEXTO'} if name=='captions' else
                {'play','back'} if name in {'background','switch'} else
                {'play','restored'} if name=='repair' else
                {'load'} if name.startswith('arrival') else
                {'load','verified'} if name=='releaseArrival' else
                {'tap','verified'} if name in SIGNED or name=='continuous' else
                {'baseline'} if name=='baseline' else {'play'})
    require(set(marks)==required and all(first<=t<=last-.4 for t in marks.values()) and
            list(marks.values())==sorted(marks.values()),'Faltan instantes de observación · '+name)


def player(name,item):
    state = item['player']
    if name.startswith(('direct','rtc')):
        require(len(state)==6 and state[0]>2 and state[1]>60 and state[2]==(name!='directControl')
                and .002<state[4]<=1 and state[5]>=8,'No avanzó la señal WebRTC · '+name)
        return
    guarded = name not in CONTROLS and name!='nativeOnly'
    require(len(state)==13 and (state[0]=='running' or (name in ('arrival','releaseArrival') and state[0]=='suspended')) and
            all(math.isfinite(v) and v>=0 for v in state[1:4]) and
            all(state[i] is guarded for i in (4,5,7,12)) and state[8:11]==[0 if guarded else 1]*3,
            'Estado incoherente de los reproductores · '+name)
    if name in LAYERS or name in ('stress','stressControl','repair'):
        require(state[11]>=30,'Faltan intentos de reactivar el sonido · '+name)
    if name=='repair':
        require(0<=item['repair_observed_ms']<=4500,'No se confirmó la corrección nativa')
    if name in SIGNED:
        require(state[11]>=20 and item['observations']>=6 and len(item['max_playback_s'])==3 and
                item['auto_start']==(name=='releaseArrival') and
                (name=='releaseArrival' or min(item['max_playback_s'])>1),
                'Falta la prueba de reproducción de la app firmada')


def sweep(samples,expected,direct):
    require(set(samples)==expected,'Escenarios incompletos')
    for name,entry in samples.items():
        stream(name,entry)
        if name!='baseline':
            player(name,entry)
        if direct:
            pcm=entry['pcm_s16']
            require(pcm['events_s']==entry['events_s'],'No coinciden las marcas de tiempo · '+name)
            stream(name,pcm,True)
    compare(samples)
    if direct:
        compare({name:entry['pcm_s16'] for name,entry in samples.items()})


def check_device(system,apk):
    data=read(f'android-{system}.json')
    require(int(data['android'])==system and data['sha256']==apk['sha256'],'Paquete inesperado')
    upgrade=data['preliminary_update']
    require(upgrade['system']==system and upgrade['package']==apk['package'] and
            upgrade['earlier']['code']==5 and upgrade['earlier']['version']==apk['version'] and
            upgrade['updated']==dict(code=apk['version_code'],version=apk['version'],sha256=apk['sha256']),
            'No se comprobó la actualización desde la compilación anterior')
    require(data['local_cleanup_http_requests']==0, 'La limpieza local intentó acceder a la red')
    suite=data['functional']
    require(suite['failed']==0 and len(set(suite['tests']))==suite['passed']==39 and
            sum(n.startswith('SilenceTest.') for n in suite['tests'])==10,'Pruebas funcionales incompletas')
    checks=suite['observations']
    require(any(s.startswith('PRIVATE ') and '=[true,true,true,true,true]' in s and
                ('after=[false,false,false,false,false]' in s or 'after=unregistered' in s) and
                'normalPreserved=true' in s for s in checks),'Falta la limpieza privada')
    require(any('indexedDB_cache_worker=[true,true,true]' in s for s in checks),'Falta el borrado general')
    require('MULTI workers=0 caches=0 networkRestored=true' in checks,
            'Borrado incompleto de los dos orígenes')
    require('GUARD missingDocumentClosed=true' in checks and
            'GUARD staleDeadlineIgnored=true timeoutClosed=true retryVerified=true' in checks,
            'Faltan las pruebas del cierre preventivo y de la recuperación')
    require(any('registered=0 verified=true eraseRecovered=true updatedCache=true '
                'corruptCacheRecovered=true siblingUnchanged=true' in s for s in data['process_restart']),
            'Recuperación sin confirmar')
    online=data['network']
    require(online['failed']==0 and online['passed']==1 and
            all(any(item.startswith(f'LIST {name} ') and 'failed=false' in item for item in online['observations'])
                for name in apk['lists']),'Falta una fuente verificada')
    check_audio(data,apk,MODES)
    samples,signed=data['multimedia'],data['signed']
    low=min(min(samples[n]['pcm_s16']['signal_dbfs'].values()) for n in CONTROLS)
    high=max(max(samples[n]['pcm_s16']['signal_dbfs'].values()) for n in BROWSER)
    print(f"Android {system} · 39 pruebas · 3 listas · recuperación verificada")
    print(f"  PCM directo · control mínimo {low} dBFS · máximo de los tonos en Bruma {high} dBFS")
    for name in SIGNED:
        result=signed[name]
        print(f"  {name} · {result['player'][11]} intentos · {result['pcm_s16']['samples_per_channel']} muestras por canal")


def check_audio(data,apk,modes):
    samples=data['multimedia']
    require(set(samples)==modes,'Faltan escenarios del navegador')
    signed=data['signed']
    require(set(signed)==set(SIGNED)|{'baseline'},'Faltan pruebas del APK')
    for name,(cold,private) in SIGNED.items():
        entry=signed[name]
        require(entry['package']==apk['package'] and entry['version']==apk['version'] and
                entry['version_code']==apk['version_code'] and
                entry['sha256']==apk['sha256'] and entry['cold']==cold and entry['private']==private and
                entry['secure_window']==private,'Prueba de otra versión o ventana · '+name)
    sweep({**samples,**signed},modes|set(SIGNED)|{'baseline'},True)
    for skipped in data.get('incomplete_captures',[]):
        mode=skipped['mode']
        item=skipped['measurement']
        require(mode in modes|set(SIGNED)|{'baseline'} and
                (item['sparse'] or item.get('pcm_s16',{}).get('sparse')),'Descarte no justificado')
        check_signals({**samples,mode:item})
        if 'pcm_s16' in item:
            check_signals({**{k:v['pcm_s16'] for k,v in samples.items()},mode:item['pcm_s16']})
    for discarded in data.get('unusable_positive_controls',[]):
        name=discarded['mode']
        item=discarded['measurement']
        require(name in CONTROLS and name in samples and
                (item['sparse'] or item['pcm_s16']['sparse']) and
                any(min(channel['signal_dbfs'].values())<=-60 for channel in (item,item['pcm_s16'])),
                'Control descartado sin evidencia suficiente')


def check_bar(record,previous=False):
    left,right=record['shield'],record['reload']
    field=record['editor']
    require(record['old_audio_target'] is previous and record['fields']==(4 if previous else 3),
            'Controles inesperados en la barra')
    require(0<=left[0]<left[2]<=field[0]<field[2]<=right[0]<right[2]<=record['viewport'] and
            field[2]-field[0]==record['address_width'],'Geometría de la barra incorrecta')
    if not previous:
        require(abs(left[0]-(record['viewport']-right[2]))<=12,'Falta aprovechar el espacio del botón')


def check_toolbar_release(apk):
    require(apk['old_toolbar_audio_labels_absent'],'Quedan etiquetas del botón anterior')
    previous=json.loads((ROOT.parent/'1.3.0'/'apk.json').read_text())
    require(previous['sha256']==apk['update_from'] and
            previous['certificate_sha256']==apk['certificate_sha256'] and
            previous['silence_js_sha256']==apk['silence_js_sha256'],
            'No se pudo comprobar la continuidad de la firma y la protección de página')
    for system in (11,17):
        data=read(f'barra-{system}.json')
        require(data['android']==system and data['sha256']==apk['sha256'] and
                data['earlier_sha256']==previous['sha256'],'Instalación incorrecta')
        checks=data['checks']
        if system==11:
            require(data['control_status']==200 and data['navigation_requests']==0 and
                    set(checks)=={'sin_soporte','reintento'},'Falló el rechazo preventivo')
        else:
            require(set(checks)=={'anterior','normal','recarga','edicion','estrecha','restaurada'} and
                    data['restored'] and data['silence']==['1 de 1','1 de 1'] and
                    data['actions']==['Recargar','Editar dirección','Protección del sitio'],
                    'Faltan pruebas de la barra y el menú')
            require(checks['anterior']['viewport']==checks['normal']['viewport']==checks['restaurada']['viewport']
                    and checks['normal']['address_width']>checks['anterior']['address_width']
                    and checks['estrecha']['viewport']<checks['normal']['viewport'],'No se verificó la ampliación')
        for mode,record in checks.items():
            check_bar(record,mode=='anterior')
    trial=read('android-17.json')
    suite=trial['functional']
    require(trial['sha256']==apk['sha256'] and int(trial['android'])==17 and
            suite['failed']==0 and suite['passed']==len(set(suite['tests']))==40 and
            'SilenceTest.addressBarUsesTheFullRowAndKeepsAllTabsMuted' in suite['tests'],
            'Pruebas de interfaz incompletas')
    check_audio(trial,apk,{'stressControl','stress','arrivalControl','arrival','control','normal'})
    print(f"Bruma {apk['version']} · 40 pruebas · barra normal y privada, actualización y bloqueo preventivo")
    print("Audio comprobado con capturas PCM y WebM, cuatro pruebas del APK y sus referencias.")


def check_intervals(item):
    parts=item['intervals']
    require(len(parts)==9 and parts[-1]['elapsed_s']-parts[0]['elapsed_s']>60 and
            item['events_s']['tap']<parts[0]['elapsed_s'] and
            parts[-1]['elapsed_s']<=item['events_s']['verified'] and
            parts[-1]['player']==item['player'] and
            sum(p['observations'] for p in parts)==item['observations'] and
            [max(p['max_playback_s'][i] for p in parts) for i in range(3)]==item['max_playback_s'],
            'Falta al menos un minuto de reproducción monitorizada')
    last=0
    for i,part in enumerate(parts):
        player('stress',part)
        require(abs(part['elapsed_s']-(5+8*i))<2 and part['player'][11]>last+30 and
                part['observations']>=6 and len(part['advances'])==3 and
                all(5<=n<part['observations'] for n in part['advances']) and
                part['player'][6]=='visible' and len(part['max_playback_s'])==3 and
                min(part['max_playback_s'])>1,'Reproducción interrumpida')
        last=part['player'][11]


def check_continuous(apk,system):
    data=read(f'continuo-{system}.json')
    ref=read(f'android-{system}.json')['multimedia']['stressControl']
    require(data['android']==system,'Sistema incorrecto en la prueba continua')
    accepted=data['accepted']
    if apk['version'] in ('1.4.0',VERSION):
        require('reference' in data and data.get('repeats') and
                all(sample!=accepted for sample in data['repeats']),
                'Faltan las referencias de 72 s o una repetición independiente')
    for item in [*data['incomplete'],accepted,*data.get('repeats',[])]:
        require(item['package']==apk['package'] and item['sha256']==apk['sha256'] and
                item['version']==apk['version'] and item['version_code']==apk['version_code'] and
                not any(item[k] for k in ('cold','secure_window','private','auto_start')) and
                item['zero_clock'] and item['requested_seconds']==item['pcm_s16']['requested_seconds']==72 and
                item['events_s']==item['pcm_s16']['events_s'],'Faltan evidencias del ensayo continuo')
        player('releaseStress',item)
        check_intervals(item)
        check_signals({'stressControl':ref,'stress':item})
        check_signals({'stressControl':ref['pcm_s16'],'stress':item['pcm_s16']})
        if item is accepted or item in data.get('repeats',[]):
            stream('continuous',item)
            stream('continuous',item['pcm_s16'],True)
        else:
            require(item['sparse'] or item['pcm_s16']['sparse'],'Repetición injustificada')
    if 'reference' in data:
        background=data['reference']
        require(background['android']==system and background['package']==apk['package']
                and background['sha256']==apk['sha256'] and not background['longClosed']['static']
                and background['longStatic']['static'],'Identidad de la referencia larga')
        for sample in [background['longClosed'],background['longStatic'],*background['incomplete']]:
            marks=sample['checks_s']
            require(len(marks)==9 and all(abs(v-5-8*i)<1 for i,v in enumerate(marks)) and
                    sample['events_s']==sample['pcm_s16']['events_s']=={'first':marks[0],'last':marks[-1]},
                    'Comprobaciones incompletas en la referencia larga')
            check_signals({'stressControl':ref,'stress':sample})
            check_signals({'stressControl':ref['pcm_s16'],'stress':sample['pcm_s16']})
            if sample in background['incomplete']:
                require(sample['sparse'] or sample['pcm_s16']['sparse'],'Repetición de referencia sin justificar')
                continue
            mode='longStatic' if sample['static'] else 'longClosed'
            stream(mode,sample)
            stream(mode,sample['pcm_s16'],True)
    print(f"Android {system} · 72 s · {accepted['player'][11]} rondas de reactivación · nueve intervalos activos")


def check_bluetooth(apk, system=15):
    bt=read(f'bluetooth-{system}.json')
    require(bt['android']==system and bt['sha256']==apk['sha256'] and bt['transport']=='android-netsim',
            'Receptor Bluetooth o instalador inesperado')
    signed,change=bt['signed'],bt['handover']
    require(all(sample['android']==system for sample in (*bt['controls'],bt['baseline'],signed,change)) and
            all(sample['device']=='bt_a2dp' for sample in (*bt['controls'],bt['baseline'],signed)) and
            all(sample['kind']=='stressControl' for sample in bt['controls']) and
            signed['kind']=='release' and bt['baseline']['kind']=='baseline',
            'Sistema, ruta o escenario Bluetooth incorrecto')
    require(signed['sha256']==change['sha256']==apk['sha256'] and
            change['from_route']==signed['device']=='bt_a2dp' and change['to_route']=='speaker' and
            0<change['speaker_confirmed_s']<change['speaker_window_s']==3,
            'No se verificó la transición de Bluetooth al altavoz virtual')
    require(len(bt['controls'])==2 and bt['baseline']['browser_closed'] and
            min(signed['max_playback_s'])>1 and signed['observations']>=6,
            'Referencia o reproducción Bluetooth incompleta')
    player('stress',signed)
    for phase in ('before','after'):
        player('stress',{'player':change['player_'+phase]})
    require(change['player_after'][11]>change['player_before'][11]+20,
            'Faltan intentos de reactivar el sonido después de desconectar')
    controls=list(bt['controls'])
    changes=[change]
    if apk['version'] in ('1.4.0',VERSION):
        closed=bt['closed_handover']
        require(closed['android']==system and closed['browser_closed'] and closed['sha256']==apk['sha256']
                and closed['from_route']=='bt_a2dp' and closed['to_route']=='speaker'
                and 0<closed['speaker_confirmed_s']<closed['speaker_window_s']==3
                and closed['before']['device']=='bt_a2dp'
                and bt['closed_control']['kind']=='stressControl' and bt['closed_control']['android']==system,
                'Falta la comparación de Bluetooth con el navegador detenido')
        for transition in (change,closed):
            part=transition['change']
            require(part['rate']==RATE and part['format']=='s16le' and part['channels']==2 and
                    0<part['samples_per_channel']<=RATE*transition['speaker_window_s']*1.05 and
                    0<=part['nonzero_samples']<=2*part['samples_per_channel'] and
                    (part['nonzero_samples']==0)==part['all_samples_zero']==(part['peak_int']==0) and
                    part['peak_dbfs']==dbfs(part['peak_int']/32768),
                    'Registro de transición Bluetooth incorrecto')
        changes.append(closed)
        controls.append(bt['closed_control'])
    phases=[c[k] for c in changes for k in ('before','after')]
    for record in controls:
        player('stressControl',record)
        require(record['device']=='bt_a2dp' and 0<record['events_s']['first_signal']<7.6,
                'Faltó el control positivo en el receptor')
        for sample in [signed,bt['baseline'],*phases,*(c['change'] for c in changes)]:
            require(sample and sample['samples_per_channel']>0,'Falta la medición de cambio de ruta')
            check_signals({'stressControl':record,'stress':sample})
    for sample in [*controls,bt['baseline'],signed,*phases]:
        duration=5 if sample in phases else 8
        n=sample['samples_per_channel']
        ratio=n/(duration*RATE)
        require(sample['channels']==2 and sample['rate']==RATE and
                sample['requested_seconds']==duration and MIN_COVERAGE<=ratio<=1.05 and
                sample['coverage_fraction']==round(ratio,4) and not sample['sparse'] and
                0<=sample['first_packet_s']<=MAX_GAP_S and
                duration-MAX_GAP_S<=sample['last_packet_s']<=duration+MAX_GAP_S and
                0<sample['max_packet_gap_s']<=MAX_GAP_S and sample['packets']>0 and
                sample['peak_dbfs']==dbfs(sample['peak_int']/32768) and
                0<=sample['nonzero_samples']<=2*n and
                (sample['nonzero_samples']==0)==sample['all_samples_zero']==(sample['peak_int']==0) and
                sample['decoded_seconds']==round(n/RATE,3) and
                sample['events_s'] and
                all(sample['first_packet_s']<=v<=sample['last_packet_s']-.4
                    for v in sample['events_s'].values()),'Cobertura Bluetooth insuficiente')
        if any(sample is c['after'] for c in changes):
            require(sample['format']=='s16le','Falta el registro PCM tras la desconexión')
        else:
            require(sample['format']=='sbc' and sample['rtp_in_order'] and n%128==0,
                    'Faltan paquetes de la prueba de Bluetooth')
    require(signed['peak_int']==0 and signed['all_samples_zero'] and change['before']['all_samples_zero'],
            'Se detectó una señal en el receptor Bluetooth')
    for extra in bt['extra_background']:
        require(extra['measurement']['coverage_fraction']>1.05 and
                extra['measurement']['peak_int']==0,'Descarte Bluetooth no justificado')
    print(f"Bluetooth virtual · Android {system} · {signed['packets']} paquetes · {signed['samples_per_channel']} muestras por canal en cero")


def check_old(system,apk):
    old=read(f'android-{system}.json')
    require(old['sha256']==apk['sha256'] and old['control_request_status']==200 and
            old['navigation_requests']==0 and 'Reintentar' in old['actions'] and
            old['message']=='Silencio no disponible','Falta el rechazo preventivo')


def check_platform(record,system):
    require(int(record['android'])==system and record['api']==ANDROID_APIS[system] and
            record['abi']=='arm64-v8a',f'Versión, API o arquitectura incorrecta en Android {system}')


def check_updated_provider(old, updated, apk):
    import re
    before=updated['before']
    require(before['android']==old['android']==updated['android']==11 and
            before['sha256']==old['sha256']==updated['sha256']==apk['sha256'] and
            before['package']==old['package']==updated['package']==apk['package'] and
            before['provider']==old['provider'] and 'com.android.webview, 83.' in old['provider'] and
            'com.android.webview, 145.' in updated['provider'] and
            re.fullmatch('[a-f0-9]{64}',before['install_stamps_sha256']) and
            before['install_stamps_sha256']==updated['install_stamps_sha256'],
            'No se comprobó la misma instalación antes y después de actualizar WebView')
    for key, private in (('normal', False),('privada', True)):
        row=updated[key]
        require(row['secure'] is private and row['private'] is private and
                row['document_loads']==1 and row['title']=='La otra orilla' and
                row['results']==['1 de 2','2 de 2'] and row['page']=='1 de 1' and
                row['native']==('2 de 2' if private else '1 de 1'),
                'Lectura o silencio sin confirmar tras actualizar WebView · '+key)


def check_routes_and_storage(system, data):
    checks=data['functional']['observations']
    signal='true' if system==17 else 'false'
    require(f'NAV observer={signal} kept=6 actions=5 retained=true' in checks,
            'Falta el retorno a la página anterior')
    require(any(s.startswith('PRIVATE ') and '=[true,true,true,true,true]' in s and
                ('after=[false,false,false,false,false]' in s or 'after=unregistered' in s) and
                'normalPreserved=true' in s for s in checks), 'Falta el aislamiento privado')
    require(any(s.startswith('WIPE ') and 'indexedDB_cache_worker=[true,true,true]' in s for s in checks)
            and 'MULTI workers=0 caches=0 networkRestored=true' in checks,
            'Falta la limpieza de sitios')
    require('GUARD missingDocumentClosed=true' in checks and
            'GUARD staleDeadlineIgnored=true timeoutClosed=true retryVerified=true' in checks,
            'Falta comprobar el cierre de una vista sin protección')
    require(any('registered=0 verified=true eraseRecovered=true updatedCache=true '
                'corruptCacheRecovered=true siblingUnchanged=true' in s for s in data['process_restart']),
            'Falta la recuperación de perfiles y listas')
    cuts=data['process_cuts']
    require([cut['trial'] for cut in cuts]==[1,2,3,4,5] and
            all(cut['accepted'] and cut['removed'] and cut['confirmation_us']>0 and cut['resumed']
                and cut['control_request_status']==200 and cut['navigation_requests']==0 for cut in cuts),
            'Se restauró la sesión tras confirmar el borrado')
    versions=('1.3.1','1.4.0') if ROOT.name=='1.4.0' else ('1.4.0',VERSION)
    require(set(data['session_benchmark'])==set(versions),'Faltan las dos versiones comparadas')
    for version in versions:
        times=data['session_benchmark'][version]
        require([row['length'] for row in times]==[60,2048,8192,32768] and
                all(row['restored']==48 and len(row['ui_us'])==len(row['completion_us'])==9
                    and all(0<=a<=b for a,b in zip(row['ui_us'],row['completion_us'])) for row in times),
                'Faltan mediciones de la sesión')


def check_interface(layouts, horizontal=False, *, tablet=False):
    require(set(layouts)=={'normal','grande','maxima'},'Faltan tamaños de pantalla')
    stages={'inicio','web','menu','silencio','ajustes','borrado','pestanas','proteccion','subtitulos','privada'}
    if ROOT.name==VERSION:
        stages.update(('lector','aspecto','indice','enlace','buscarTexto','lecturaPrivada','aspectoPrivado','buscarPrivado'))
    for scale,name in ((1,'normal'),(1.5,'grande'),(2,'maxima')):
        rows=layouts[name]
        if tablet:
            width=1280 if horizontal else 800
        else:
            width=(853 if name=='normal' else 640) if horizontal else (384 if name=='normal' else 320)
        require(len(rows)==len(stages) and {row['stage'] for row in rows}==stages and
                all(int(row['issues'])==0 and int(row['controls'])>0 and float(row['scale'])==scale
                    and int(row['width'])==width for row in rows),
                'Interfaz incompleta o con errores · '+name)


def check_tablet(data):
    require(set(data.get('tablet',{}))=={'portrait','landscape'}, 'Faltan pruebas de tableta')
    for orientation in ('portrait','landscape'):
        check_interface(data['tablet'][orientation], horizontal=(orientation=='landscape'), tablet=True)


def check_captions(data):
    results=data['captions']
    require(set(results)=={'normal','privada','control'},'Pruebas de subtítulos incompletas')
    for name,record in results.items():
        require(record['prueba']==name and int(record['sistema'])==int(data['android']) and
                'OK (1 test)' in record['junit'],'Subtítulos de otra ejecución')
        sample=record['pcm']
        stream('captions',sample,True)
        video=record['video']
        before,active,end=video['AVANCE'],video['TEXTO'],video['FINAL']
        require(sample['events_s']['AVANCE']<sample['events_s']['TEXTO'] and
                before[4][0][0]=='disabled' and before[5]==0 and end[5]==1 and
                0<before[0]<end[0] and end[0]>5 and not end[1] and
                all(row[4][0][:4]==['showing','es',2,1] and row[4][1][0]=='disabled'
                    for row in (active,end)), 'La pista no llegó a mostrarse · '+name)
        level=sample['signal_dbfs']['730']
        if name=='control':
            require(level>-60 and end[2:4]==[False,1],'No se detectó el tono de referencia')
        else:
            require(level< -75 and sample['peak_dbfs']< -65 and end[2:4]==[True,0] and
                    results['control']['pcm']['signal_dbfs']['730']-level>30,
                    'Salida inesperada en subtítulos · '+name)


def check_upgrade(system, trial, lab):
    previous = '1.3.1' if ROOT.name=='1.4.0' else '1.4.0'
    require(trial['android']==system and trial['package']==lab['package']
            and trial['certificate_sha256']==lab['certificate_sha256']
            and trial['earlier_sha256']==lab['update_from'] and trial['sha256']==lab['sha256']
            and trial['earlier']==previous and trial['version']==lab['version']==ROOT.name
            and trial['active']=='/cine' and trial['tabs']==2 and trial['bookmark']=='/estable'
            and trial['trackers'] and not trial['ads'] and trial['confirmed'],
            'Actualización sin verificar · '+lab['package'])


def check_tone_windows(a):
    # Los recuentos se calculan antes de redondear cada nivel y la mediana a dos decimales.
    levels=a['reference_windows_dbfs']
    for threshold in (3,6):
        boundary=a['median_dbfs']-threshold
        drops=a['drops_'+str(threshold)+'db']
        require(type(drops) is int and
                sum(x<boundary-.010001 for x in levels)<=drops<=sum(x<boundary+.010001 for x in levels),
                'Recuento de caídas incompatible con el tono externo')
    require(a['drops_6db']<=a['drops_3db'],'Falta una caída del tono externo')


def check_continuity(name,a,base,duration=9):
    rms=a['rms_10ms_dbfs']
    require(a['total_windows']==len(a['reference_windows_dbfs']) and a['frequency_hz']==2100 and
            a['window_ms']==50 and a['requested_seconds']==duration and a['median_dbfs']> -60 and
            a['total_windows']>=duration*20-10 and len(rms)>=duration*100-50 and
            a['rms_10ms_drops']==sum(x<a['rms_10ms_median']-3 for x in rms) and
            not a['sparse'] and MIN_COVERAGE<=a['coverage_fraction']<=1.05 and
            a['max_packet_gap_s']<=MAX_GAP_S and a['first_packet_s']<=MAX_GAP_S and
            abs(a['last_packet_s']-duration)<=MAX_GAP_S,'Referencia incompleta · '+name)
    levels=a['reference_windows_dbfs']
    require(all(math.isfinite(x) and -180<=x<=0 for x in [*rms,*levels]) and
            abs(median(levels)-a['median_dbfs'])<=.011 and abs(median(rms)-a['rms_10ms_median'])<=.011 and
            a['minimum_dbfs']==min(levels) and a['data_channel']=='quieter' and
            abs(a['rms_10ms_median']-base)<1 and base>-60,
            'Referencia externa inválida o atenuación persistente · '+name)
    check_tone_windows(a)
    longest=run=0
    for level in rms:
        run=run+1 if level<base-3 else 0
        longest=max(longest,run)
    require(longest>=50 if name=='control' else longest<5,
            'Interrupción de la otra aplicación o control ineficaz · '+name)


def check_incomplete_focus(a):
    """Una referencia incompleta no puede justificar la continuidad de la otra aplicación."""
    ratio=a['coverage_fraction']
    length=a['decoded_seconds']
    rms=a['rms_10ms_dbfs']
    levels=a['reference_windows_dbfs']
    require(a['sparse'] is True and a['requested_seconds']==9 and a['frequency_hz']==2100 and
            a['window_ms']==50 and a['data_channel']=='quieter' and
            0<ratio<MIN_COVERAGE and abs(9*ratio-length)<=.001 and
            a['total_windows']==len(levels)>0 and len(rms)>0 and
            -.001<=length-len(levels)*.05<=.051 and -.001<=length-len(rms)*.01<=.011 and
            all(math.isfinite(x) and -180<=x<=0 for x in [*rms,*levels]) and
            abs(median(levels)-a['median_dbfs'])<=.011 and abs(median(rms)-a['rms_10ms_median'])<=.011 and
            min(levels)==a['minimum_dbfs'] and a['rms_10ms_drops']==sum(x<a['rms_10ms_median']-3 for x in rms),
            'Referencia externa descartada sin evidencia de cobertura insuficiente')
    check_tone_windows(a)


def check_coexistence(system,apk):
    data=read(f'convivencia-{system}.json')
    applications={'normal','privada','regreso','automatico'}
    require(set(data['focus'])==applications|{'solo','control'} and
            set(data['buttons'])=={'solo','normal','privada'},'Faltan pruebas con el reproductor externo')

    def identity(name,item):
        require(item['mode']==name and item['apk']==apk['sha256'] and int(item['android'])==system
                and item['volume_before'] and item['volume_before']==item['volume_after'],
                'Cambió el volumen o el APK en convivencia · '+name)

    def running(snapshot,automatic=False):
        mode='releaseArrival' if automatic else 'releaseStress'
        player(mode,{**snapshot,'auto_start':automatic})

    for name,item in data['buttons'].items():
        identity(name,item)
        require(item['lista_activa']=={'bruma':False,'receptor':True} and
                [action for action,_ in item['acciones']]==['pause','play','play-pause','play-pause'] and
                [response for _,response in item['acciones']]==[['orden=pausa'],['orden=seguir']]*2 and
                not any(event.startswith('cambio=') for event in item['eventos']),
                'Los mandos del reproductor no conservaron el destino · '+name)
        if name!='solo':
            running(item['pagina_antes'])
            running(item['pagina_despues'])
            require(min(item['pagina_despues']['advances'])>=5,'La página se detuvo durante el ensayo')
    seen=[]
    def focus(name,item,incomplete=False):
        require(name in data['focus'],'Ensayo adicional sin referencia')
        identity(name,item)
        events=item['focus']
        require('concesion=1' in events and 'inicio=2100' in events,'Falta la referencia de audio')
        changed=[s for s in events if s.startswith('cambio=')]
        require(changed==(['cambio=-2','cambio=1'] if name=='control' else []),
                'Cambio de foco sin explicar · '+name)
        require(item['audio'] not in seen,'Referencia externa duplicada')
        seen.append(item['audio'])
        if incomplete:
            check_incomplete_focus(item['audio'])
        else:
            check_continuity(name,item['audio'],data['focus']['solo']['audio']['rms_10ms_median'])
        if name in applications:
            running(item['page'],name=='automatico')
            if name=='regreso':
                require(item['returned']['player'][11]>item['page']['player'][11],
                        'No se verificó la vuelta al navegador')
    for name,item in data['focus'].items():
        focus(name,item)
    for item in data.get('additional_focus',[]):
        focus(item['mode'],item)
    for item in data.get('incomplete_focus',[]):
        focus(item['mode'],item,incomplete=True)
    print('  Volumen, foco y mandos del reproductor externo comprobados')


def check_selection(data,apk,mode,trial,sample):
    require(trial['package']==apk['package'] and trial['sha256']==apk['sha256']
            and trial['android']==int(data['android']) and trial['private']==(mode=='privada')
            and trial['observations']>=8 and trial['advance_seconds']>3
            and trial['before'][1:]==[False,True,0,'disabled',0,'disabled']
            and trial['after'][1:]==[False,True,0,'showing',1,'disabled']
            and trial['track_requests']=={'/es.vtt':1}
            and sample['events_s']['choose']<sample['events_s']['visible']<5,
            'Falta la elección manual de una pista · '+mode)


def check_incomplete_pcm(sample,seconds):
    frames=sample['samples_per_channel']
    ratio=frames/(seconds*RATE)
    require(sample['sparse'] and sample['requested_seconds']==seconds and sample['format']=='s16le' and
            sample['channels']==2 and sample['rate']==RATE and 0<frames<=seconds*RATE*1.05 and
            sample['coverage_fraction']==round(ratio,4) and sample['decoded_seconds']==round(frames/RATE,3) and
            sample['peak_dbfs']==dbfs(sample['peak_int']/32768) and
            0<=sample['nonzero_samples']<=frames*2 and
            (sample['nonzero_samples']==0)==sample['all_samples_zero']==(sample['peak_int']==0) and
            (ratio<MIN_COVERAGE or sample['max_packet_gap_s']>MAX_GAP_S or
             sample['first_packet_s']>MAX_GAP_S or sample['last_packet_s']<seconds-MAX_GAP_S),
            'Repetición de captura sin justificar')
    require(sample['peak_dbfs']< -65 and sample['signal_dbfs']['730']< -75,
            'Señal fuera del límite en una captura incompleta')


def check_caption_retries(data,apk):
    seen=[v['pcm'] for k in ('optimized_captions','rotated_captions') for v in data[k].values()]
    for entry in data.get('additional_attempts',[]):
        test,mode=entry['phase'].split('-')
        require(test in ('seleccion','giro') and mode in ('normal','privada'),
                'Caso de subtítulos desconocido')
        trial=entry['trial']
        sample=trial['pcm']
        require(sample not in seen and ('rotation' in trial)==(test=='giro'),
                'Intento de subtítulos duplicado o de otra prueba')
        seen.append(sample)
        check_selection(data,apk,mode,trial,sample)
        if test=='giro':
            check_turns(mode,trial['rotation'],sample['events_s']['visible'])
        check_incomplete_pcm(sample,8)


def check_optimized_captions(data,apk):
    extra=data['optimized_captions']
    require(set(extra)=={'normal','privada'},'Faltan las pistas del instalador')
    for mode,trial in extra.items():
        sample=trial['pcm']
        stream('optimizedCaptions',sample,True)
        check_selection(data,apk,mode,trial,sample)
        require(set(sample['signal_dbfs'])=={'730'}
                and sample['peak_dbfs']< -65 and sample['signal_dbfs']['730']< -75
                and data['captions']['control']['pcm']['signal_dbfs']['730']-sample['signal_dbfs']['730']>30,
                'Falta la activación manual de texto durante la reproducción · '+mode)


def check_rotation(data,apk):
    rotated=data['rotated_captions']
    check_optimized_captions(dict(data,optimized_captions=rotated),apk)
    for mode,trial in rotated.items():
        check_turns(mode,trial['rotation'],trial['pcm']['events_s']['visible'])


def check_turns(mode,turns,visible):
    require(len(turns)==3 and all(0<min(t['width'],t['height']) and
            t['secure'] is (mode=='privada') for t in turns)
            and turns[0]['width']<turns[0]['height'] and turns[1]['width']>turns[1]['height']
            and turns[2]['width']<turns[2]['height']
            and visible<=turns[0]['elapsed']<
            turns[1]['elapsed']<turns[2]['elapsed']<7,
            'Falta el giro completo con la pista activa y su ventana protegida · '+mode)


def check_external_captions(data,apk):
    combined=data['simultaneous_captions']
    require(set(combined)=={'normal','privada'},'Falta la reproducción simultánea con subtítulos')
    reference=read(f"convivencia-{data['android']}.json")['focus']['solo']['audio']
    for mode,trial in combined.items():
        a=trial['audio']
        check_selection(data,apk,mode,trial,a)
        check_turns(mode,trial['rotation'],a['events_s']['visible'])
        require(set(a['events_s'])=={'choose','visible'} and a['events_s']['choose']>a['first_packet_s']
                and trial['volume_before']==trial['volume_after'] and 'Muted: false' in trial['volume_before']
                and trial['focus']==['concesion=1','inicio=2100'],
                'Cambio de foco o volumen durante la elección de subtítulos · '+mode)
        check_continuity(mode,a,reference['rms_10ms_median'])


def check_reading(data, apk):
    times=data['reader_benchmark']
    require([row['paragraphs'] for row in times]==[12,450] and
            all(len(row['elapsed_us'])==5 and all(0<t<6500000 for t in row['elapsed_us'])
                and 0<row['visible']<=12 for row in times),'Medición incompleta del lector')
    base=read(f"convivencia-{data['android']}.json")['focus']['solo']['audio']['rms_10ms_median']
    for group in ('reader','reader_reference','simultaneous_reader'):
        results=data[group]
        require(set(results)=={'normal','privada'},'Faltan perfiles del lector')
        for mode, trial in results.items():
            private=mode=='privada'
            name=group+' · '+mode
            require(trial['package']==apk['package'] and trial['sha256']==apk['sha256'] and
                    trial['private']==private and trial['android']==int(data['android']) and
                    trial['native_reader'] and trial['scroll_restored'] and trial['loads']=={'document':1} and
                    trial['observations']>=trial['reading_samples']+trial['paused_samples'] and
                    trial['reading_samples']>=8 and trial['paused_samples']>=5,
                    'Sesión de lectura inesperada · '+name)
            initial,end,halt=trial['during'],trial['before_return'],trial['paused']
            require(initial[1:]==end[1:]==[False,True,0,0,True] and halt[1:]==[True,True,0,1,True] and
                    0<initial[0]<end[0]<=halt[0] and 0<=trial['paused_drift_seconds']<.05 and
                    trial['advance_seconds']==round(end[0]-initial[0],3)>1,
                    'Estado inesperado del vídeo durante la lectura · '+name)
            if group=='reader_reference':
                reference=trial['reference']
                digest=reference['original_video_sha256']
                require(len(digest)==64 and all(c in '0123456789abcdef' for c in digest) and
                        digest==reference['reference_video_sha256'] and
                        reference['original_audio_streams']==1 and reference['reference_audio_streams']==0 and
                        trial['pcm']!=data['reader'][mode]['pcm'],'Referencia de vídeo incorrecta · '+name)
            else:
                require('reference' not in trial,'La prueba de lectura debe incluir la pista sonora · '+name)
            if group!='simultaneous_reader':
                audio=trial['pcm']
                stream('reader',audio,True)
                require(audio['signal_dbfs']['730']< -75 and audio['peak_dbfs']< -65 and
                        data['captions']['control']['pcm']['signal_dbfs']['730']-audio['signal_dbfs']['730']>30,
                        'Falta contraste con el vídeo de referencia · '+name)
            else:
                audio=trial['audio']
                require(trial['volume_before']==trial['volume_after'] and 'Muted: false' in trial['volume_before'] and
                        trial['focus']==['concesion=1','inicio=2100'],'Cambio de volumen o foco · '+name)
                check_continuity(name,audio,base,14)
            turns=trial['rotation']
            events=audio['events_s']
            require(set(events)=={'play','reader','native','return','pause','paused'} and
                    len(turns)==3 and all(row['secure']==private and min(row['width'],row['height'])>0 for row in turns)
                    and [r['width']>r['height'] for r in turns]==[False,True,False] and
                    audio['first_packet_s']<events['play']<events['reader']<events['native']<=turns[0]['elapsed']<
                    turns[1]['elapsed']<turns[2]['elapsed']<events['return']<events['pause']<events['paused']<=12.5 and
                    initial[0]<=turns[0]['position']<=turns[1]['position']<=turns[2]['position']<=end[0],
                    'Falta un giro o una acción del lector dentro de la medición · '+name)


def check_rotation_comparison(data,apk,results):
    """Two more readings per profile, bracketed by turns without the browser."""
    system=int(data['android'])
    reference=read(f'convivencia-{system}.json')['focus']['solo']['audio']
    target=reference['rms_10ms_median']
    seen=[reference,*(row['audio'] for row in data['simultaneous_reader'].values())]
    require(len(results)==2, 'Faltan comparaciones con el reproductor externo')
    for index,group in enumerate(results):
        expected=['solo','normal','privada'] if index==0 else ['privada','normal','solo']
        require([entry['mode'] for entry in group]==expected, 'Orden de comparación incorrecto')
        readings={}
        for entry in group:
            trial,mode=entry['trial'],entry['mode']
            audio=trial['audio']
            require(audio not in seen, 'Captura externa repetida')
            seen.append(audio)
            if mode!='solo':
                require('browser_closed' not in trial,'Se mezclaron una lectura y una referencia')
                readings[mode]=trial
                continue
            require(trial['android']==system and trial['sha256']==apk['sha256'] and
                    trial['package']==apk['package'] and trial['browser_closed'] is True and
                    trial['volume_before']==trial['volume_after'] and 'Muted: false' in trial['volume_before']
                    and trial['focus']==['concesion=1','inicio=2100'], 'Referencia sin Bruma incorrecta')
            turns=trial['rotation']
            require(len(turns)==3 and [r['width']>r['height'] for r in turns]==[False,True,False] and
                    all(min(t['width'],t['height'])>0 for t in turns) and
                    audio['first_packet_s']<turns[0]['elapsed']<turns[1]['elapsed']<
                    turns[2]['elapsed']<audio['last_packet_s'] and
                    audio['events_s']==dict(zip(('initial','landscape','return'),
                                              (t['elapsed'] for t in turns))),
                    'Giro incompleto con el reproductor solo')
            check_continuity('solo',audio,target,14)
        check_reading({**data,'simultaneous_reader':readings},apk)


def check_openings(system,apk,entry,private,extended=False):
    from probar_reaperturas import document
    rows=entry['cycles']
    require(entry['android']==system and entry['private']==private and entry['package']==apk['package'] and
            entry['sha256']==apk['sha256'] and entry['paragraphs']==450 and
            entry['document_sha256']==sha256(document()).hexdigest() and entry['target']==221 and
            entry['document_loads']==1 and entry['page_restored'] and
            [row['cycle'] for row in rows]==list(range(1,61 if extended else 11)),
            'Documento o serie de reaperturas incorrecto')
    require(all(row['secure']==private and 221 in row['visible'] and 1 not in row['visible'] and
                all(1<=n<=450 for n in row['visible']) and
                row['visible']==sorted(set(row['visible'])) for row in rows),
            'Posición o privacidad incorrecta en una reapertura')
    readings=[entry['initial']]+[r[k] for r in rows for k in ('reading','page')]
    if extended:
        readings.append(entry['idle_after_15s'])
        require(all(s['views']>0 and s['native_kib']>0 and s['java_kib']>0 and
                    s['pss_kib']>=s['native_kib']+s['java_kib'] for s in readings),
                'Desglose de memoria incompleto')
    require(all(s['webviews']==s['activities']==1 and 0<s['pss_kib'] for s in readings),
            'Recuento de vistas o actividad incorrecto en el ensayo de reapertura')


def check_reopenings(system,apk,sessions):
    require(set(sessions)=={'normal','privada'},'Falta un perfil en el ensayo de reapertura')
    for mode, entry in sessions.items():
        check_openings(system,apk,entry,mode=='privada')
    print('  Diez aperturas por perfil · una carga, una actividad y una vista web')


def check_memory(apk,report):
    first=report['initial_apk']
    require(first['sha256']!=apk['sha256'] and first['payload_sha256']!=apk['payload_sha256'] and
            all(first[k]==apk[k] for k in ('version','version_code','package','certificate_sha256','permissions',
                'native_mute','silence_js_sha256','captions_js_sha256','reader_js_sha256','pause_js_sha256')),
            'Las dos compilaciones del ensayo de memoria no se pueden comparar')
    check_openings(17,first,report['before'],False,True)
    check_openings(17,apk,report['after'],False,True)
    require(report['before']['document_sha256']==report['after']['document_sha256'] and
            report['before']['cycles']!=report['after']['cycles'],'Cambió el ensayo de memoria')
    preliminary=read('preliminares-17.json')
    require(preliminary['android']==17 and preliminary['apk_sha256']==first['sha256'] and
            preliminary['included_in_final_measurements'] is False and
            preliminary['reader']['normal']['pcm']['nonzero_samples']==39 and
            preliminary['static_reference']['pcm_s16']['nonzero_samples']==43 and
            len(preliminary['measurements'])==2 and all(len(row)==4 for row in preliminary['measurements']),
            'Las mediciones preliminares de Android 17 deben identificarse por separado')
    for group in [list(preliminary[k].values()) for k in ('reader','reader_reference')]+preliminary['measurements']:
        for trial in group:
            require(trial['sha256']==first['sha256'], 'No corresponde a la primera compilación')
            stream('reader',trial['pcm'],True)
    stream('longStatic',preliminary['static_reference']['pcm_s16'],True)
    stream('longClosed',preliminary['closed_reference']['pcm_s16'],True)
    print('Android 17 · dos series de 60 aperturas con mediciones de memoria')


def check_phases(data, apk, detail):
    """Two counterbalanced rounds. Keep each result separate from the first readings."""
    order=[['base-privada','tono-privada','tono-normal','base-normal'],
           ['base-normal','tono-normal','tono-privada','base-privada']]
    require(detail['android']==int(data['android']) and detail['sha256']==apk['sha256'] and
            len(detail['rounds'])==2, 'Faltan las repeticiones por etapa del lector')
    seen=[row['pcm'] for group in ('reader','reader_reference') for row in data[group].values()]
    reference=data['reader_reference']['normal']['reference']
    require(data['reader_reference']['privada']['reference']==reference,'Imagen de referencia distinta')
    for expected,trials in zip(order,detail['rounds']):
        require(len(trials)==4, 'Ronda incompleta de lectura')
        repeated={'reader':{},'reader_reference':{}}
        for name,trial in zip(expected,trials):
            kind,mode=name.split('-')
            group='reader_reference' if kind=='base' else 'reader'
            repeated[group][mode]=trial
            if kind=='base':
                require(trial.get('reference')==reference, 'Otra referencia de lectura')
            sample=trial['pcm']
            require(sample not in seen, 'Captura repetida en el desglose')
            seen.append(sample)
            check_packet_stages(sample)
        check_reading({**data,**repeated},apk)
    # The rejected attempts stay inspectable without contributing to the
    # counters for the two complete rounds. Verify why each one was repeated.
    require(isinstance(detail.get('incomplete'),list), 'Falta el registro de repeticiones')
    slots={f'{i}-{case}':trial for i,(names,results) in enumerate(zip(order,detail['rounds']),1)
           for case,trial in zip(names,results)}
    for attempt in detail['incomplete']:
        trial=attempt['trial']
        slot=slots.get(attempt['case'])
        require(slot and all(trial.get(k)==slot.get(k) for k in
                ('android','sha256','package','private','reference')),'Intento incompleto de otra lectura')
        sample=trial['pcm']
        require(sample not in seen,'Lectura incompleta duplicada')
        seen.append(sample)
        check_incomplete_pcm(sample,14)
        check_packet_stages(sample)
    print('  Lectura · dos rondas adicionales por perfil con y sin pista sonora')


def check_packet_stages(sample):
    detail=sample['by_packet']
    stages=detail['stages']
    delay=detail['origin_delay_s']
    ordered=['play','reader','native','return','pause','paused']
    require([r['stage'] for r in stages]==['before',*ordered] and 0<=delay<=.05,
            'Reloj o etapas del lector incorrectos')
    times=[0,*(sample['events_s'][k] for k in ordered),sample['requested_seconds']+delay+.001]
    for lo,hi,row in zip(times,times[1:],stages):
        require(lo<=row['first_packet_s']<=row['last_packet_s']<hi and
                row['first_packet_s']-lo<=MAX_GAP_S+delay+.001 and
                hi-row['last_packet_s']<=MAX_GAP_S+.0011 and
                0<row['packets']<=row['samples_per_channel'] and
                0<=row['nonzero_samples']<=2*row['samples_per_channel'] and
                0<=row['peak_int']<=32768 and (row['nonzero_samples']==0)==(row['peak_int']==0),
                'Recuento o tiempo inválido en una etapa del lector')
    require(all(sum(row[k] for row in stages)==sample[k] for k in ('packets','samples_per_channel','nonzero_samples')) and
            max(row['peak_int'] for row in stages)==sample['peak_int'] and
            abs(stages[0]['first_packet_s']-sample['first_packet_s']-delay)<.000002 and
            abs(stages[-1]['last_packet_s']-sample['last_packet_s']-delay)<.000002,
            'El desglose por etapas difiere de la medición completa')


def check_arrivals(data,apk):
    extra=data['launch_comparison']
    require(extra['android']==int(data['android']) and extra['sha256']==apk['sha256'] and
            extra['package']==apk['package'] and
            [trial['automatic'] for trial in extra['observations']]==[False,True,True,False],
            'Falta la comparación entre las dos páginas de arranque')
    reference=data['multimedia']['arrivalControl']['pcm_s16']
    for trial in extra['incomplete']:
        sample=trial['pcm']
        require(sample['sparse'],'Repetición sin justificar en arranque')
        check_signals(dict(arrivalControl=reference,releaseArrival=sample))
    for trial in extra['observations']:
        sample=trial['pcm']
        stream('releaseArrival',sample,True)
        check_signals(dict(arrivalControl=reference,releaseArrival=sample))
        if trial['automatic']:
            player('releaseArrival',{**trial,'auto_start':True})


def build_sources():
    root=ROOT.parents[1]
    files=[root/f for f in ('app/build.gradle.kts','app/proguard-rules.pro','build.gradle.kts',
                            'settings.gradle.kts','gradle.properties','gradlew','gradlew.bat',
                            'native/Cargo.toml','native/Cargo.lock')]
    for folder in ('app/src','gradle/wrapper','filters','native/src'):
        files.extend(p for p in (root/folder).rglob('*') if p.is_file() and p.name!='.DS_Store')
    return {p.relative_to(root).as_posix():sha256(p.read_bytes()).hexdigest() for p in sorted(files)}


def check_rebuilds(apk,record,report,origin):
    from reconstruir import FLAGS, TASKS, PACKAGES, PREVIEW, UNSIGNED, DEBUG, TEST
    identities={PREVIEW:apk['sha256'],UNSIGNED:origin['sha256'],
                DEBUG:record['debug_sha256'],TEST:record['instrumentation_sha256']}
    original={a['apk']:a for a in report['artifacts']}
    require(report['sources']==len(record['inputs']) and report['flags']==FLAGS and report['tasks']==TASKS and
            len(report['builds'])==2 and len(report['artifacts'])==len(PACKAGES) and
            {k:a['sha256'] for k,a in original.items()}==identities and
            all(original[n]['payload_sha256']==reference['payload_sha256']
                for n,reference in ((PREVIEW,apk),(UNSIGNED,origin))) and
            original[PREVIEW]['entries']==apk['archive_entries'],
            'La comparación de compilaciones no corresponde a los APK registrados')
    for build in report['builds']:
        packages={a['apk']:a for a in build['artifacts']}
        require(len(packages)==len(build['artifacts']) and set(packages)==set(PACKAGES) and
                build['gradle_tasks_executed']>=len(TASKS) and
                build['units']=={k:len(v['unit_tests']) for k,v in record['android'].items()} and
                build['lint']=={k:v['lint'] for k,v in record['android'].items()} and
                all(a['payload_sha256']==original[k]['payload_sha256'] and a['all_entries_identical'] and
                    a['entries']==original[k]['entries'] and a['identical_bytes']==(a['sha256']==identities[k])
                    for k,a in packages.items()) and packages[UNSIGNED]['identical_bytes'] and
                packages[UNSIGNED]['bytes']==origin['bytes'],
                'Reconstrucción sin verificar o con distinto contenido')
        local=packages[PREVIEW]
        require(local['certificate_sha256']==apk['certificate_sha256'] and local['signature_v2'] and
                local['bytes']==apk['bytes'] and local['identical_outside_dependency_data'] and
                local['dependency_report_sha256']==report['dependency_report_sha256'] and
                0<local['sdk_dependency_data_offset']<local['bytes']-local['sdk_dependency_data_bytes'] and
                0<=local['changed_bytes']<=local['sdk_dependency_data_bytes'] and
                local['identical_bytes']==(local['changed_bytes']==0),
                'Identidad o diferencias sin explicar en la reconstrucción de prueba')
    print('Dos reconstrucciones · cuatro paquetes con las mismas entradas · distribución sin firmar idéntica')


def check_local_suites(record):
    """Vincula los nombres de las pruebas ejecutadas a sus archivos, sin importarlos."""
    import ast
    import re
    tools=ROOT.parents[1]/'tools'
    python={p.name:p.read_bytes() for p in tools.glob('test_*.py')}
    names=sorted(node.name for source in python.values() for node in ast.walk(ast.parse(source))
                 if isinstance(node,(ast.FunctionDef,ast.AsyncFunctionDef)) and node.name.startswith('test_'))
    require(len(names)==len(set(names))==56 and record.get('tools')==names and
            record.get('python_checks_sha256')=={k:sha256(v).hexdigest() for k,v in python.items()},
            'Las pruebas Python o sus resultados no coinciden con la entrega')
    # Estos archivos declaran títulos literales con test('…', …) en orden de ejecución.
    for key,script,count in (('caption','captions',8),('reader','reader',10),('example','ejemplo',3),
                             ('guide','guia',4),('report','informe',4)):
        source=(tools/(script+'.test.cjs')).read_bytes()
        titles=re.findall(r"^test\('([^'\n]+)',",source.decode('utf-8'),re.M)
        require(len(titles)==len(set(titles))==count and record.get(key+'_tests')==titles and
                record.get(key+'_checks_sha256')==sha256(source).hexdigest(),
                'El registro de pruebas no coincide con '+script+'.test.cjs')


def check_build(apk):
    record=read('compilacion.json')
    files=build_sources()
    require(record['inputs']==files,'Las fuentes de compilación no coinciden con el ensayo')
    check_rebuilds(apk,record,read('reconstruccion.json'),read('sin-firmar.json'))
    variants=record['android']
    tests=variants['debug']['unit_tests']
    require(set(variants)=={'debug','prueba','release'} and len(tests)==len(set(tests))==25 and
            all(v['lint']=='No issues found.' and v['unit_tests']==tests for v in variants.values()) and
            len(set(record['rust_tests']))==5,
            'Faltan resultados de compilación, análisis estático o pruebas locales')
    check_local_suites(record)
    from guia import assemble as assemble_guide
    require((ROOT.parents[1]/'Guia.html').read_text(encoding='utf-8')==assemble_guide(),
            'Comprueba las capturas de la guía y regenera el documento')
    assets='app/src/main/assets/'
    require(record['scripts']=={k[len(assets):]:v for k,v in files.items() if k.startswith(assets) and k.endswith('.js')}
            and record['scripts']['silence.js']==apk['silence_js_sha256']
            and record['scripts']['captions.js']==apk['captions_js_sha256']
            and all(record['scripts'][name+'.js']==apk[name+'_js_sha256'] for name in ('reader','pause'))
            and record['factory_matches_131'] and record['factory_sha256']==
            files['app/src/main/java/app/bruma/browser/Silence.kt']==
            '7ff60f3ef016eb154d116067668e03b573452ce1f63c65ede59af42ecd9c38cd',
            'Cambió la creación de vistas protegidas o los scripts')
    engine=record['artifacts']
    require(set(engine)=={k for k in files if k.endswith(('.so','.dat'))} and len(engine)==6 and
            all(value['original_131']==value['included']==value['rebuilt']==files[k]
                for k,value in engine.items()) and record['companion_files']==
            {assets+name:files[assets+name] for name in ['mpl.txt','notices.txt','rules.properties']},
            'El motor de filtrado o los datos de fábrica difieren de 1.3.1')
    print(f"Compilación · {len(files)} archivos · 25 pruebas y lint en tres variantes · 5 pruebas Rust · 8 de subtítulos, 10 del lector, 3 del ejemplo, 4 de la guía y 4 del informe en Node · {len(record['tools'])} de Python")


def check_publishers(system, network, apk, build):
    import re
    from probar_editores import SOURCES, FETCH, REOPEN
    from datetime import datetime
    require(network['android']==system and network['debug_sha256']==build['debug_sha256'] and
            network['instrumentation_sha256']==build['instrumentation_sha256'] and
            network['fetch']==FETCH and network['reopen']==REOPEN, 'La prueba de editores no corresponde a esta compilación')
    versions=network['lists']
    require(set(versions)==set(SOURCES)==set(apk['lists']), 'Falta una lista o se añadió una fuente ajena')
    downloaded=set()
    for name, entry in versions.items():
        version=entry['version']
        bundled=int(apk['lists'][name])
        require(isinstance(version,int) and version>=bundled and
                isinstance(entry['checked'],int) and entry['checked']>0,
                'Una lista no se comprobó o retrocedió de versión')
        datetime.strptime(str(version), '%Y%m%d%H%M')
        if version>bundled:
            downloaded.add(name)
    if 'failed_at_startup' in network:
        prior=network['failed_at_startup']
        require(set(prior)==set(SOURCES) and all(
            entry['failed'] is True and entry['checked']==0 and
            entry['version']==int(apk['lists'][key]) and
            0<entry['attempted']<versions[key]['checked'] for key,entry in prior.items()),
            'La primera consulta fallida no mantuvo las versiones incluidas')
    saved=network['after_fetch']
    require(set(saved)==downloaded and saved==network['after_restart'],
            'Se perdió o sustituyó una lista después del reinicio')
    for name, item in saved.items():
        require(item['version']==versions[name]['version'] and 1076<=item['bytes']<=32_000_052 and
                re.fullmatch(r'[a-f0-9]{64}',item['sha256']),
                'Registro incompleto de una lista guardada')


def check_current(apk, unsigned=None):
    from collections import Counter
    current=apk['version']==VERSION
    if current:
        check_build(apk)
        check_memory(apk,read('memoria-17.json'))
        check_updated_provider(read('android-11.json'),read('android-11-actualizado.json'),apk)
    else:
        require(apk['version']=='1.4.0' and sha256((ROOT/'Resultados.html').read_bytes()).hexdigest()==
                '000e487f18a6df9ac224d43e713b70362f1c37abf68c0e0d8faeab26c6463a44',
                'El informe archivado de 1.4.0 no coincide')
    previous=json.loads((ROOT.parent/'1.3.1'/'apk.json').read_text())
    lab=read('apk-laboratorio.json')
    origin=read('sin-firmar.json')
    require(origin['package']==lab['package']=='app.bruma.browser' and origin['version_code']==apk['version_code'] and
            origin['version']==apk['version']==lab['version'] and origin['payload_sha256']==lab['payload_sha256'],
            'El registro sin firmar no corresponde al APK ensayado')
    if unsigned:
        require(sha256(unsigned.read_bytes()).hexdigest()==origin['sha256'],
                'El APK sin firmar difiere del archivo verificado')
        with ZipFile(unsigned) as archive:
            require(payload(archive)==lab['payload_sha256'],'Otro contenido de distribución')
    require(lab['version_code']==apk['version_code'] and apk['old_toolbar_audio_labels_absent'] and
            apk['permissions']==['android.permission.INTERNET', apk['package']+'.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION']
            and len({lab['certificate_sha256'],previous['certificate_sha256'],apk['certificate_sha256']})==3
            and lab['permissions']==['android.permission.INTERNET',lab['package']+'.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION']
            and lab['signature_v2'] and lab['zipalign_16k'] and lab['elf_load_alignments']==apk['elf_load_alignments'] and
            lab['native_mute']==apk['native_mute'] and
            lab['silence_js_sha256']==apk['silence_js_sha256']==previous['silence_js_sha256'] and
            lab['lists']==apk['lists'], 'No se pudo confirmar la protección o la separación de firmas')
    script=ROOT.parents[1]/'app/src/main/assets/captions.js'
    require(sha256(script.read_bytes()).hexdigest()==apk['captions_js_sha256']==lab['captions_js_sha256'],
            'Cambió el módulo de subtítulos')
    if current:
        earlier=json.loads((ROOT.parent/'1.4.0'/'apk.json').read_text())
        require(apk['update_from']==earlier['sha256'] and apk['certificate_sha256']==earlier['certificate_sha256'],
                'Se perdió la continuidad del instalador de prueba')
        for name in ('reader','pause'):
            require(sha256((script.parent/(name+'.js')).read_bytes()).hexdigest()==
                    apk[name+'_js_sha256']==lab[name+'_js_sha256'], 'Acción de documento distinta · '+name)
    check_old(11,apk)
    old=read('android-11.json')
    require(old['android']==11 and old['attempts']==2 and old['package']==apk['package']
            and '83.0.' in old['provider'] and old['home']=='Actualizar WebView'
            and 'Ir al inicio' in old['actions'],'Falta el segundo intento en el proveedor antiguo')
    names=None
    expected=dict(BrowserTest=9,CaptionTest=6,FilterCacheTest=1,InterfaceTest=1,NavigationTest=8,
                  PersistenceTest=5,PrivateStorageTest=2,ReliabilityTest=11,ShieldsTest=7,SilenceTest=11)
    if current:
        expected.update(ReadingTest=15,VideoPauseTest=5)
    for system in (15,16,17):
        data=read(f'android-{system}.json')
        check_platform(data,system)
        require(data['package']==apk['package']
                and data['page_size']==(16384 if system==16 else 4096)
                and 'WebView package' in data['provider'],'Entorno de ejecución incorrecto')
        suite=data['functional']
        tests=set(suite['tests'])
        require(data['sha256']==apk['sha256']
                and not suite['failed'] and suite['passed']==len(tests)==len(suite['tests'])
                and Counter(name.split('.')[0] for name in tests)==expected and (names is None or tests==names),
                'Pruebas incompletas o de otra compilación')
        names=tests
        check_routes_and_storage(system,data)
        check_interface(data['interface'])
        check_interface(data['landscape'],horizontal=True)
        check_upgrade(system,data['upgrade'],lab)
        if current:
            check_tablet(data)
            check_upgrade(system,data['preview_upgrade'],apk)
            check_reading(data,apk)
            check_phases(data,apk,read(f'lectura-{system}.json'))
            check_caption_retries(data,apk)
            check_rotation_comparison(data,apk,read(f'continuidad-{system}.json'))
            check_reopenings(system,apk,read(f'ciclos-{system}.json'))
        require('publishers' in data,'Faltan las comprobaciones de las fuentes de filtros')
        check_publishers(system,data['publishers'],apk,read('compilacion.json'))
        print(f"Android {system} · tres fuentes HTTPS y reapertura del motor")
        check_audio(data,apk,MODES)
        check_captions(data)
        check_optimized_captions(data,apk)
        check_rotation(data,apk)
        check_arrivals(data,apk)
        print(f"Android {system} · {len(tests)} pruebas · {216 if current else 60} revisiones de interfaz · 5 cortes · migración local")
        print(f"  {len(MODES)} escenarios multimedia · {len(SIGNED)} escenarios del APK · subtítulos normales y privados")
        check_continuous(apk,system)
        check_coexistence(system,apk)
        check_external_captions(data,apk)
        check_bluetooth(apk,system)
    if not current:
        print('Bruma 1.4.0 · archivo verificado')
        return
    build=read('compilacion.json')
    extra=((17,'google','com.google.android.webview'),(17,'aosp','com.android.webview'),
           (11,'actualizado','com.android.webview'))
    for system,edition,provider in extra:
        alt=read(f'android-{system}-{edition}.json')
        check_platform(alt,system)
        require(provider+', 145.' in alt['provider'] and
                all(alt[k]==build[k] for k in ('debug_sha256','instrumentation_sha256')) and
                alt['functional']['passed']==len(names)==len(alt['functional']['tests']) and
                alt['functional']['failed']==0 and set(alt['functional']['tests'])==names and
                'NAV observer=false kept=6 actions=5 retained=true' in alt['functional']['observations'],
                f'Falta el recorrido complementario de Android {system} · '+provider)
        if system==11:
            extra_rows=alt['extra_portrait_768']
            require(len(extra_rows)==18 and all(
                    row['stage']==ref['stage'] and int(row['width'])==768 and float(row['scale'])==1 and
                    int(row['issues'])==0 and int(row['controls'])>0
                    for row,ref in zip(extra_rows,alt['tablet']['portrait']['normal'])),
                    'Falta la medición preliminar de 768 dp')
        if edition=='aosp':
            require(alt['prior_runs'] and all(item['ran']==81 and item['failures']==1 and
                    item['case']=='BrowserTest.newWindowPopupAndRedirectRemainSilent' and
                    item['message']=='Timeout · navigation to /start' and item['timeout_ms']==15000
                    for item in alt['prior_runs']) and len(alt['isolated_checks'])==6 and
                    all(test['http_status']==200 and test['passed']==1 and test['seconds']>0
                        for test in alt['isolated_checks']),
                    'Falta el primer recorrido AOSP o los ensayos individuales')
        check_interface(alt['interface'])
        check_interface(alt['landscape'],horizontal=True)
        check_tablet(alt)
        print(f'Android {system} · {provider} 145 · recorrido funcional e interfaz comprobados')
    from informe_pruebas import assemble
    require((ROOT/'Resultados.html').read_text(encoding='utf-8')==assemble(),
            'Actualiza el informe a partir de las mediciones verificadas')
    print(f"Bruma {VERSION} · instalación de prueba · rechazo preventivo verificado en Android 11")


def main():
    global ROOT
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk',type=Path,nargs='?',help='Instalador que se desea contrastar')
    parser.add_argument('--sin-firmar',type=Path,help='Contrasta también la variante de distribución sin firmar')
    legacy=parser.add_mutually_exclusive_group()
    legacy.add_argument('--subtitulos-140',action='store_true',help='Verifica el archivo de Bruma 1.4.0')
    legacy.add_argument('--barra-131',action='store_true',help='Verifica el archivo de Bruma 1.3.1')
    legacy.add_argument('--historico',action='store_true',help='Verifica los registros anteriores de Bruma 1.3.0')
    args=parser.parse_args()
    if args.sin_firmar and (args.historico or args.barra_131):
        parser.error('--sin-firmar solo se admite desde 1.4.0')
    version,code=('1.3.0',6) if args.historico else ('1.3.1',7) if args.barra_131 else ('1.4.0',8) if args.subtitulos_140 else (VERSION,CODE)
    package='app.bruma.browser' if args.historico or args.barra_131 else 'app.bruma.browser.prueba'
    ROOT=ROOT.parent/version
    apk=read('apk.json')
    require(apk['version']==version and apk['version_code']==code and apk['package']==package and
            'android.permission.RECORD_AUDIO' not in apk['permissions'],'Identidad o permisos del APK')
    require(apk['signature_v2'] and apk['zipalign_16k'] and apk['min_sdk']==26 and
            apk['target_sdk']==36 and apk['archive_entries']>0,'Firma o plataforma inesperada')
    require(apk['native_mute']==dict(writes=1,checks=2,constant_true=True),
            'No se confirmó el valor de silencio en el código compilado')
    if args.apk:
        require(sha256(args.apk.read_bytes()).hexdigest()==apk['sha256'],'El APK no coincide con la entrega')
    guard=ROOT.parents[1]/'app/src/main/assets/silence.js'
    require(sha256(guard.read_bytes()).hexdigest()==apk['silence_js_sha256'],'Cambió la protección de página')
    if args.barra_131:
        return check_toolbar_release(apk)
    if not args.historico:
        return check_current(apk,args.sin_firmar)
    check_old(11,apk)
    check_continuous(apk,17)
    for system in (15,16,17):
        check_bluetooth(apk,system)
    update=read('actualizacion.json')
    require(update['sha256']==apk['sha256'] and update['earlier_sha256']==apk['update_from'] and
            update['earlier']=='1.2.0' and update['release']=='1.3.0','Falta el registro de actualización')
    for system in (15,16,17):
        steps=update[f'android{system}']
        by_name={s['step']:s.get('labels',[]) for s in steps}
        require([s['sha256'] for s in steps if s['step']=='install']==[apk['update_from'],apk['sha256']] and
                by_name['preparado'][:3]==by_name['actualizacion'][:3] and
                '2' in by_name['actualizacion'] and 'Bloquear anuncios, desactivado' in by_name['excepcion'] and
                'Bloquear rastreadores, activado' in by_name['excepcion'] and 'Favoritos' in by_name['favorito'] and
                '1 de 1' in by_name['comprobado'],'Actualización incompleta')
        check_device(system,apk)
    print("Actualización de 1.2.0 a 1.3.0 y rechazo preventivo en WebView antiguo comprobados.")


if __name__=='__main__':
    main()
