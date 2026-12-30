#!/usr/bin/env python3
"""Receptor A2DP opcional de laboratorio. Utiliza solo Netsim local, sin dispositivos físicos.
Los controles y datos temporales se escriben en un directorio nuevo del emulador de prueba.
"""
import argparse,asyncio,os,signal,re,sys,time,struct,subprocess
from pathlib import Path
from bumble.device import Device,DeviceConfiguration
from bumble.transport import open_transport
from bumble.transport.android_netsim import find_grpc_port
from bumble.keys import MemoryKeyStore
from bumble import a2dp,avdtp

def codec():
    sbc=a2dp.SbcMediaCodecInformation
    config=sbc(
        sampling_frequency=sbc.SamplingFrequency.from_int(44100),
        channel_mode=sbc.ChannelMode.JOINT_STEREO|sbc.ChannelMode.STEREO,
        block_length=sbc.BlockLength.BL_16,
        subbands=sbc.Subbands.S_8,
        allocation_method=sbc.AllocationMethod.LOUDNESS,
        minimum_bitpool_value=2,maximum_bitpool_value=53)
    return avdtp.MediaCodecCapabilities(media_type=avdtp.AVDTP_AUDIO_MEDIA_TYPE,
        media_codec_type=a2dp.A2DP_SBC_CODEC_TYPE,media_codec_information=config)

async def run(args):
    if sys.version_info<(3,12):
        raise SystemExit("El receptor usa Python 3.12 o superior")
    serial=os.environ.get("ANDROID_SERIAL","")
    if not serial.startswith('emulator-'):
        raise SystemExit("Selecciona un emulador desechable mediante ANDROID_SERIAL")
    def prop(key):
        return subprocess.check_output(['adb','-s',serial,'shell','getprop',key],text=True).strip()
    if prop('ro.hardware')!='ranchu':
        raise SystemExit("Solo se admite un emulador local")
    devices=subprocess.check_output(['adb','devices'],text=True).splitlines()
    if [line.split()[0] for line in devices if line.startswith('emulator-')]!=[serial]:
        raise SystemExit("Usa un único emulador de laboratorio")
    args.port=find_grpc_port(0)
    if not 1024<args.port<65536:
        raise SystemExit("No se encontró el simulador de Bluetooth local del emulador")
    args.system=int(prop('ro.build.version.release').split('.')[0])
    args.dir.mkdir(parents=True,exist_ok=True,mode=0o700)
    if any(args.dir.iterdir()):
        raise SystemExit("Elige una carpeta vacía para este ensayo")
    stop=asyncio.Event()
    loop=asyncio.get_running_loop()
    for sig in [signal.SIGTERM,signal.SIGINT]:
        loop.add_signal_handler(sig,stop.set)
    name='Bruma Lab '+str(args.system)
    print('Starting',name,flush=True)
    cfg=DeviceConfiguration(name=name,classic_enabled=True,le_enabled=False,class_of_device=0x240414)
    def log(event):
        print(f'{time.monotonic():.3f}',event,flush=True)
    async with await open_transport(f'android-netsim:127.0.0.1:{args.port},name=BrumaLab{args.system}') as (source,sink):
        radio=Device.from_config_with_hci(cfg,source,sink)
        radio.keystore=MemoryKeyStore()
        handle=0x10001
        radio.sdp_service_records={handle:a2dp.make_audio_sink_service_sdp_records(handle)}
        await radio.power_on()
        connected=set()
        state={'n':0}
        outputs={}
        def on_link(link):
            log('Link up')
            connected.add(link)
            def disconnected(*args):
                connected.discard(link)
                log('Link down')
            link.on('disconnection',disconnected)
        def packet(rtp):
            state['n']+=1
            if state['n'] in (1,10,100) or state['n']%500==0:log(str(state['n'])+' packets')
            if not outputs:return
            dest=next(iter(outputs.values()))
            body=rtp.payload
            dest.write(struct.pack('>dHII',time.monotonic(),rtp.sequence_number,rtp.timestamp,len(body)))
            dest.write(body)
        def connect(protocol):
            log('AVDTP signaling')
            receiver=protocol.add_sink(codec())
            receiver.on('rtp_packet',packet)
            for event in ('start','stop','suspend','rtp_channel_open','rtp_channel_close'):
                receiver.on(event,lambda *a,e=event:log('Audio '+e))
            protocol.on('close',lambda *a:log('Transport closed'))
        radio.on('connection',on_link)
        service=avdtp.Listener.for_device(radio)
        service.on('connection',connect)
        await radio.set_discoverable(True)
        await radio.set_connectable(True)
        print('Vincula',name,'en los dispositivos conectados de tu emulador.',flush=True)
        log('READY')
        file=args.dir/'control'
        while not stop.is_set():
            if file.exists():
                cmd=file.read_text().strip()
                file.unlink()
                if cmd=='stop':
                    break
                if cmd=='disconnect':
                    for link in list(connected):
                        await link.disconnect()
                if cmd=='finish':
                    for f in outputs.values():
                        f.close()
                    outputs.clear()
                    log('Capture closed')
                if cmd.startswith('start '):
                    ident=cmd[6:]
                    if not re.fullmatch('[a-z0-9-]+',ident) or outputs:
                        raise ValueError("Nombre de captura incorrecto o prueba ya en curso")
                    outputs[ident]=(args.dir/(ident+'.rtp')).open('xb',buffering=0)
                    log('Capture '+ident)
            await asyncio.sleep(.03)
        for f in outputs.values():
            f.close()
        for link in list(connected):
            await link.disconnect()
        await radio.power_off()
        log('Done')

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--dir',type=Path,required=True,help='Carpeta temporal vacía y privada')
    asyncio.run(run(parser.parse_args()))
