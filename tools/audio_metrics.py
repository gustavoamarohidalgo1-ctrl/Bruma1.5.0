"""Métricas para capturas de prueba. Las muestras que faltan nunca se rellenan."""
import array
import json
import math
import subprocess as sp

RATE = 44100
MIN_COVERAGE = .95
MAX_GAP_S = .18


def dbfs(level):
    return round(20 * math.log10(max(1e-9, level)), 1)


def signal(samples, frequency):
    """Amplitude in overlapping windows, including the last window and short clips."""
    frame = min(1024, len(samples))
    if not frame:
        raise ValueError("No hay señal para analizar")
    cosines = [math.cos(n * frequency * math.tau / RATE) for n in range(frame)]
    sines = [math.sin(n * frequency * math.tau / RATE) for n in range(frame)]
    last = len(samples) - frame
    starts = list(range(0, last, max(1, frame // 2))) + [last]
    top = 0
    for start in starts:
        part = samples[start:start + frame]
        re = sum(a*b for a,b in zip(part, cosines))
        im = sum(a*b for a,b in zip(part, sines))
        top = max(top, math.hypot(re, im) * 2 / frame)
    return dbfs(top)


def measure(channels, frequencies):
    if not channels or not channels[0] or len({len(c) for c in channels}) != 1:
        raise ValueError("Canales incompletos")
    if any(not math.isfinite(x) for c in channels for x in c):
        raise ValueError("PCM no válido")
    peak = max(abs(x) for c in channels for x in c)
    # A downmix could hide a tone in opposite phase on the other channel.
    levels = {str(f): max(signal(c, f) for c in channels) if peak else -180.0 for f in frequencies}
    rms = max(math.sqrt(sum(x*x for x in c) / len(c)) for c in channels)
    return dict(peak_dbfs=dbfs(peak), rms_dbfs=dbfs(rms), samples_per_channel=len(channels[0]),
                channels=len(channels), signal_dbfs=levels, all_samples_zero=(peak == 0))


def coverage(times, frames, duration, events):
    if len(times) < 2 or frames < 10240:
        raise ValueError("Pista de salida insuficiente")
    if not all(math.isfinite(t) for t in times) or any(b<a for a,b in zip(times,times[1:])):
        raise ValueError("Reloj de captura inválido")
    if not events or times[-1]-times[0] < duration-1 or any(
            not math.isfinite(t) or t < max(0,times[0]) or t > times[-1]-.4 for t in events.values()):
        raise ValueError(("La pista no abarca la reproducción observada", events, times[0], times[-1]))
    gap = max(b-a for a,b in zip(times,times[1:]))
    ratio = frames / (duration*RATE)
    return dict(first_packet_s=times[0], last_packet_s=times[-1], max_packet_gap_s=round(gap,3),
                decoded_seconds=round(frames/RATE,3), requested_seconds=duration,
                events_s=events, coverage_fraction=round(ratio,4),
                sparse=ratio<MIN_COVERAGE or gap>MAX_GAP_S or times[0]>MAX_GAP_S
                       or times[-1]<duration-MAX_GAP_S)


def capture(path, frequencies, duration, events):
    stream = json.loads(sp.check_output(['ffprobe','-loglevel','error','-select_streams','a:0',
        '-show_entries','stream=channels:packet=pts_time','-of','json',str(path)]))
    times = [float(x["pts_time"]) for x in stream["packets"]]
    n = int(stream['streams'][0]['channels'])
    pcm = array.array('f')
    pcm.frombytes(sp.check_output(['ffmpeg','-nostdin','-loglevel','error','-i',str(path),
        '-map','0:a:0','-ar',str(RATE),'-f','f32le','-']))
    info = coverage(times,len(pcm)//n,duration,events)
    info.update(measure([pcm[i::n] for i in range(n)],frequencies))
    return info


def check_signals(results):
    for name, result in results.items():
        ref = next((group+'Control' for group in ('rtc','direct','cross','arrival')
                    if name in (group, group+'Control')), 'control')
        if name in ('stressControl','stress','repair','scriptOnly','nativeOnly','releaseStress','releasePrivate','releaseCold'):
            ref = 'stressControl'
        if name == 'releaseArrival':
            ref = 'arrivalControl'
        if ref not in results:
            raise ValueError('Falta el control de esta ejecución · ' + ref)
        frequencies = {"1681"} if ref in ("directControl","rtcControl") else {"537","730","953","1191"}
        if set(result['signal_dbfs']) != frequencies or set(results[ref]['signal_dbfs']) != frequencies:
            raise ValueError("Frecuencias incompletas · " + name)
        if not all(math.isfinite(x) for x in [result['peak_dbfs'],result['rms_dbfs'],*result['signal_dbfs'].values()]):
            raise ValueError("Niveles no válidos · " + name)
        for f,value in result['signal_dbfs'].items():
            loud = results[ref]['signal_dbfs'][f]
            if loud <= -60:
                raise ValueError(('Señal de control demasiado baja',ref,f,loud))
            if name != ref and (value >= -75 or loud-value <= 30):
                raise ValueError(('Se detectó una señal de prueba',name,f,value))
        if name != ref and result['peak_dbfs'] >= -65:
            raise ValueError(('Se detectó un pico de salida',name,result['peak_dbfs']))


def compare(results):
    if not results:
        raise ValueError("No hay mediciones")
    check_signals(results)
    if any(item['sparse'] for item in results.values()):
        raise ValueError("Hay tramos sin muestras. No se valida el silencio con una pista incompleta.")
