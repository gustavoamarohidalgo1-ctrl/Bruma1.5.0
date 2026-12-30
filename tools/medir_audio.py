#!/usr/bin/env python3
"""Compare local diagnostic tones. This only captures the virtual Android output, never the Mac or a microphone."""
import os, subprocess as sp, time, sys, tempfile, json
from audio_metrics import capture, check_signals, compare
from pathlib import Path
from salida_pcm import prepare

serial = os.environ.get("ANDROID_SERIAL","")
if not serial.startswith("emulator-"):
    sys.exit("Se necesita un emulador aislado con ANDROID_SERIAL=emulator-…")
def adb(*args):
    return sp.check_output(['adb','-s',serial,*args],text=True).strip()
if 'ranchu' not in adb('shell','getprop','ro.hardware'):
    sys.exit("La prueba solo admite un emulador Android.")
all_modes = ['stressControl','nativeOnly','scriptOnly','stress','repair','arrivalControl','arrival',
             'control','normal','private','new','allow','full','background','switch',
             'crossControl','cross','directControl','direct','rtcControl','rtc']
modes = sys.argv[1:] or all_modes
runner = 'app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner'
out = Path(os.environ.get('BRUMA_TEST_OUTPUT') or tempfile.mkdtemp(prefix="bruma-pcm-")).resolve()
out.mkdir(exist_ok=True,parents=True)
print(out,flush=True)
results = {}
sample_clock = os.environ.get('BRUMA_CLOCK','true')
if sample_clock not in ('true','false'): raise ValueError('BRUMA_CLOCK debe ser true o false')
def measure_mode(mode):
    if mode not in all_modes: raise RuntimeError(mode)
    dest = out/(mode+str(time.time_ns())+'.webm')
    direct=prepare(serial)
    start=adb("shell","date","+%s.%3N")
    proc=sp.Popen(['adb','-s',serial,'shell','am','instrument','-w','-e','fixture','true','-e','probe',mode,'-e','sampleClock',sample_clock,
           '-e','class','app.bruma.browser.BrowserTest#audioProbe',runner],stdout=sp.PIPE,text=True)
    def probe_log():
        return adb('logcat','-v','epoch','-d','-s','BrumaProbe:I')
    for i in range(240):
        lines=probe_log().splitlines()
        if any(line.strip().endswith('READY_'+mode) and float(line.split()[0]) >= float(start) for line in lines):break
        if proc.poll() is not None:raise RuntimeError(proc.communicate()[0])
        time.sleep(.15)
    else:
        raise RuntimeError('La vista de prueba no está lista')
    print('Capturando',mode,flush=True)
    changing=mode in ('background','switch')
    duration=12 if changing else 8
    mark=float(adb("shell","date","+%s.%3N"))
    if direct: direct.start(duration)
    adb('emu','screenrecord','start','--size','270x600','--fps','6','--time-limit',str(duration),str(dest))
    until=time.monotonic()+duration+.6
    # ActivityScenario may take time to become idle while a player continually
    # updates its controls. This timeout only bounds shutdown of the test. The
    # captured interval and the assertions on actual playback are unchanged.
    run=proc.communicate(timeout=180)[0]
    print(probe_log().splitlines()[-2:],flush=True)
    if 'OK (1 test)' not in run: raise RuntimeError(run)
    if time.monotonic()<until:time.sleep(max(0,until-time.monotonic()))
    for i in range(30):
        if dest.exists() and dest.stat().st_size>10000:break
        time.sleep(.3)
    # Use markers from THIS process run. Never miss the start of a tab switch.
    events = {}
    logs = probe_log().splitlines()
    markers = ["PLAY","BACK"] if changing else (["LOAD"] if mode.startswith("arrival") else ["PLAY"])
    if mode=="repair":
        markers.append("RESTORED")
    for marker in markers:
        times = [float(line.split()[0]) for line in logs if marker+'_'+mode+' ' in line
                 and float(line.split()[0])>=mark]
        if len(times)!=1:raise RuntimeError(('Marcador ausente o ambiguo',mode,marker,times))
        events[marker.lower()]=round(times[0]-mark,3)
    frequencies = (1681,) if mode in ("rtcControl","rtc","directControl","direct") else (537,730,953,1191)
    try:
        result = capture(dest,frequencies,duration,events)
    finally:
        if mode=='private':
            dest.unlink(missing_ok=True)
    if direct: result['pcm_s16'] = direct.report(frequencies,events)
    result['zero_clock'] = sample_clock == 'true'
    # Keep the final counters and media state, never a history or page address.
    final = [line.split('END_'+mode+' ',1)[1].split(' clock=',1)[0] for line in logs
             if 'END_'+mode+' ' in line and float(line.split()[0])>=mark]
    if len(final)!=1: raise RuntimeError(('Estado final ausente o ambiguo',mode))
    result['player'] = json.loads(final[0])
    if mode=="repair":
        spans = [int(line.split('RESTORED_repair ms=',1)[1]) for line in logs
                 if 'RESTORED_repair ms=' in line and float(line.split()[0])>=mark]
        if len(spans)!=1 or not 0<=spans[0]<=4500: raise RuntimeError("Falta la corrección de la bandera nativa")
        result['repair_observed_ms'] = spans[0]
    print(json.dumps(result),flush=True)
    return result


incomplete=[]
for mode in modes:
    if mode in results:
        raise RuntimeError("Escenario duplicado · "+mode)
    for attempt in range(4):
        signal = measure_mode(mode)
        # A detected tone or an invalid control fails even a partial recording.
        # Only repeat undersampled clocks. Preserve every such observation.
        trial = {**results,mode:signal}
        check_signals(trial)
        if 'pcm_s16' in signal:
            check_signals({k:v['pcm_s16'] for k,v in trial.items()})
        if not signal['sparse'] and not signal.get('pcm_s16',{}).get('sparse'):
            results[mode] = signal
            (out/'results.json').write_text(json.dumps(results,indent=2))
            break
        incomplete.append(dict(mode=mode,attempt=attempt+1,measurement=signal))
        (out/'incomplete.json').write_text(json.dumps(incomplete,indent=2))
        print("Muestras insuficientes ·",mode,attempt+1,flush=True)
    else:
        raise RuntimeError("El reloj virtual sigue incompleto · "+mode)
compare(results)
if os.environ.get('BRUMA_GRPC_INFO'):
    compare({k:v['pcm_s16'] for k,v in results.items()})
print("Señales de control y silencio comprobados en el emulador.")
