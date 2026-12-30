"""S16 output of the user's deliberately isolated lab emulator around a virtual route change."""
import os,sys,json,time,array
from salida_pcm import connect
from audio_metrics import measure,coverage,RATE
reader=connect(os.environ['ANDROID_SERIAL'])
if not reader:
    raise SystemExit('Falta la ficha local del emulador')
print('READY',flush=True)
if sys.stdin.readline().strip()!='start':raise SystemExit(1)
t0=time.time()
print(t0,flush=True)
marks=[]
before=array.array('h');after=array.array('h')
start=3
end=start+5
packets=reader.stream(end+1)
for p in packets:
    elapsed=p.timestamp/1_000_000-t0
    if elapsed>end:
        packets.cancel()
        break
    if elapsed<0 or not p.audio:continue
    assert p.format==reader.fmt and len(p.audio)%4==0
    if elapsed<start:
        before.frombytes(p.audio)
        continue
    marks.append(round(elapsed-start,6))
    after.frombytes(p.audio)
reader.channel.close()
def metrics(raw):
    result=measure([[v/32768 for v in raw[i::2]] for i in (0,1)],(537,730,953,1191))
    return {**result,'format':'s16le','rate':RATE,
            'peak_int':max(abs(v) for v in raw),'nonzero_samples':sum(v!=0 for v in raw)}
result=dict(post=metrics(after),earlier=metrics(before) if before else None,
            analysis_start_s=start)
result['post'].update(coverage(marks,len(after)//2,end-start,dict(midpoint=2.5)))
result['post']['packets']=len(marks)
print(json.dumps(result),flush=True)
