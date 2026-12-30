"""Lectura de audio de un emulador de laboratorio. Se devuelve únicamente estadística."""
import json,os,sys
from pathlib import Path
import numpy as np
sys.path.insert(0,str(Path.cwd()/'tools'))
from salida_pcm import connect
from audio_metrics import RATE,coverage

reader=connect(os.environ['ANDROID_SERIAL'])
if not reader:raise RuntimeError('Sin canal de laboratorio')
print("LISTO",flush=True)
duration=int(input())
reader.start(duration)
events=json.loads(input())
reader.thread.join(duration+5)
assert not reader.thread.is_alive() and not reader.error
frames=len(reader.samples)//2
info=coverage(reader.times,frames,duration,events)
info['packets']=len(reader.times)
a=np.array(reader.samples,dtype='<i2').reshape(-1,2)/32768.0
N=RATE//20
parts=a[:len(a)//N*N].reshape(-1,N,2)
# 50 ms contienen exactamente 105 periodos de la señal de referencia a 2100 Hz.
basis=np.exp((-2j*np.pi*2100/RATE)*np.arange(N))
levels=np.abs(np.einsum('tnc,n->tc',parts,basis))*2/N
levels=20*np.log10(np.maximum(levels,1e-9))
worst=levels.min(axis=1)
m=float(np.median(worst))
info.update(frequency_hz=2100,window_ms=50,total_windows=len(worst),median_dbfs=round(m,2),
            p05_dbfs=round(float(np.percentile(worst,5)),2),minimum_dbfs=round(float(worst.min()),2),
            reference_windows_dbfs=worst.round(2).tolist(),
            drops_3db=int(np.sum(worst<m-3)),drops_6db=int(np.sum(worst<m-6)),
            data_channel='quieter')
# Además del tono, medir la energía en bloques de 10 ms para distinguir
# un desfase de una interrupción breve de la otra aplicación.
short=RATE//100
blocks=a[:len(a)//short*short].reshape(-1,short,2)
rms=np.sqrt(np.mean(blocks**2,axis=1)).min(axis=1)
db=(20*np.log10(np.maximum(rms,1e-9))).round(2)
median=round(float(np.median(db)),2)
info.update(rms_10ms_dbfs=db.tolist(),rms_10ms_median=median,
            rms_10ms_drops=int(np.sum(db<median-3)))
print(json.dumps(info))

