"""Lectura opcional de la salida estéreo del emulador local, sin contenedor ni códec.
No solicita el micrófono ni transmite los datos de descubrimiento a otros procesos.
"""
import array
from bisect import bisect_right
import math
import json
import subprocess as sp
import os
from pathlib import Path
import sys
from threading import Thread
import time

from audio_metrics import RATE, coverage, measure


def prepare(serial):
    return Reader(serial) if os.environ.get("BRUMA_GRPC_INFO") else None


class Reader:
    # Isolate the gRPC event loop from all adb and ffmpeg subprocesses.
    def __init__(self,serial):
        self.worker = sp.Popen([sys.executable,'-u',__file__,serial],stdin=sp.PIPE,stdout=sp.PIPE,text=True)
        if self.worker.stdout.readline().strip()!='READY':
            raise RuntimeError("No se inició el lector PCM local")

    def start(self,duration):
        print(duration,file=self.worker.stdin,flush=True)

    def report(self,frequencies,events,*,origin=None):
        # The optional origin is the test driver's monotonic timestamp just
        # before start(). This keeps packet phases independent of decoded offsets.
        request = [frequencies,events] if origin is None else [frequencies,events,origin]
        result = self.worker.communicate(input=json.dumps(request)+'\n',timeout=30)[0]
        if self.worker.returncode:
            raise RuntimeError("No se recibió la salida PCM local")
        return json.loads(result)


def connect(serial):
    discovery = os.environ.get("BRUMA_GRPC_INFO")
    if not discovery:
        return None
    if not serial.startswith('emulator-') or sys.byteorder!='little':
        raise RuntimeError("Solo se admite un emulador local con muestras little endian")
    import grpc
    config = dict(line.split('=',1) for line in Path(discovery).read_text().splitlines() if '=' in line)
    if "emulator-"+config.get("port.serial","")!=serial or not config.get("grpc.token"):
        raise RuntimeError("Se necesita la ficha del emulador seleccionado con autenticación por token")
    sdk = os.environ.get("BRUMA_EMULATOR_SDK") or os.environ['ANDROID_HOME']
    lib = Path(sdk)/'emulator'/'lib'
    if not (lib/'emulator_controller.proto').is_file():
        raise RuntimeError("Falta el protocolo que viene con Android Emulator")
    sys.path.insert(0,str(lib))
    try:
        schema, service = grpc.protos_and_services("emulator_controller.proto")
    finally:
        sys.path.pop(0)
    channel = grpc.secure_channel('127.0.0.1:'+str(int(config['grpc.port'])),grpc.local_channel_credentials())
    grpc.channel_ready_future(channel).result(timeout=5)
    endpoint = service.EmulatorControllerStub(channel).streamAudio
    fmt = schema.AudioFormat(samplingRate=RATE,format=schema.AudioFormat.AUD_FMT_S16,
                             channels=schema.AudioFormat.Stereo)

    def stream(duration):
        return endpoint(fmt,timeout=duration+2,metadata=(('authorization','Bearer '+config['grpc.token']),))
    return DirectOutput(stream,channel,fmt)


def packet_phases(times, sizes, samples, events, delay):
    """Group whole packets by their emulator timestamps without retaining their audio."""
    times_in_order = list(events.values())
    if (not 0 <= delay <= .05 or not times_in_order or 'before' in events or
            any(not math.isfinite(t) or t <= 0 for t in times_in_order) or
            times_in_order != sorted(set(times_in_order)) or len(sizes) != len(times) or
            not times or not all(math.isfinite(t) and t >= 0 for t in times) or
            any(a > b for a,b in zip(times,times[1:])) or any(size<=0 or size%2 for size in sizes) or
            sum(sizes) != len(samples)):
        raise ValueError("No se pueden sincronizar las etapas de audio")
    rows = [dict(stage=stage, packets=0, samples_per_channel=0, peak_int=0, nonzero_samples=0)
            for stage in ['before', *events]]
    offset = 0
    for timestamp, size in zip(times, sizes):
        elapsed = round(timestamp + delay, 6)
        row = rows[bisect_right(times_in_order, elapsed)]
        packet = samples[offset:offset+size]
        row.setdefault('first_packet_s', elapsed)
        row['last_packet_s'] = elapsed
        row['packets'] += 1
        row['samples_per_channel'] += size//2
        row['peak_int'] = max(row['peak_int'], max(map(abs, packet)))
        row['nonzero_samples'] += sum(v != 0 for v in packet)
        offset += size
    if not all(row['packets'] for row in rows):
        raise ValueError("Faltan paquetes en una etapa")
    return dict(origin_delay_s=round(delay,6), stages=rows)


class DirectOutput:
    def __init__(self,stream,channel,fmt):
        self.stream = stream
        self.channel = channel
        self.fmt = fmt
        self.samples = array.array("h")
        self.times = []
        self.sizes = []
        self.error = False

    def start(self,duration):
        self.duration = duration
        self.started = time.monotonic()
        self.begin = time.time()
        self.thread = Thread(target=self._read,daemon=True)
        self.thread.start()

    def _read(self):
        try:
            packets = self.stream(self.duration)
            for p in packets:
                elapsed = p.timestamp/1_000_000 - self.begin
                if elapsed>self.duration:
                    packets.cancel()
                    break
                if elapsed<0 or not p.audio:
                    continue
                if p.format!=self.fmt or len(p.audio)%4:
                    raise ValueError("Paquete PCM incompatible")
                self.times.append(round(elapsed,6))
                self.sizes.append(len(p.audio)//2)
                self.samples.frombytes(p.audio)
        except Exception:
            # Do not put transport metadata or credentials into test reports.
            self.error = True
        finally:
            self.channel.close()

    def report(self,frequencies,events,origin=None):
        self.thread.join(self.duration+3)
        if self.thread.is_alive() or self.error:
            raise RuntimeError("Se interrumpió la lectura directa del emulador")
        raw = self.samples
        info = coverage(self.times,len(raw)//2,self.duration,events)
        info.update(measure([[v/32768 for v in raw[i::2]] for i in (0,1)],frequencies))
        info.update(format='s16le',rate=RATE,packets=len(self.times),
                    peak_int=max(abs(v) for v in raw),nonzero_samples=sum(v!=0 for v in raw))
        if 0 < info['nonzero_samples'] <= 8192:
            # Locates sparse, low-amplitude samples without keeping any PCM.
            # Keys are offsets in the decoded stream, not wall-clock times.
            bins = {}
            for index, value in enumerate(raw):
                if value:
                    block = (index//2)//(RATE//100)
                    bins[block] = bins.get(block,0)+1
            info['nonzero_by_10ms'] = bins
        if origin is not None:
            info['by_packet'] = packet_phases(self.times, self.sizes, raw, events, self.started-origin)
        return info


if __name__=='__main__':
    reader = connect(sys.argv[1])
    if not reader:
        raise SystemExit("Selecciona el emulador en BRUMA_GRPC_INFO")
    print("READY",flush=True)
    duration = sys.stdin.readline()
    if duration:
        reader.start(int(duration))
        query = sys.stdin.readline()
        if query:
            print(json.dumps(reader.report(*json.loads(query))))
