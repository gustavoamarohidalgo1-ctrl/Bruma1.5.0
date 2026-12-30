#!/usr/bin/env python3
"""Deterministic, local-only Android WebView checks, no third party downloads."""
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from io import BytesIO
from urllib.parse import urlparse
import json, math, re, struct, wave, subprocess, tempfile, time, threading

folder = tempfile.TemporaryDirectory(prefix='bruma-diagnostic-')
movie = Path(folder.name)/'video.mp4'
subprocess.run(['ffmpeg','-loglevel','error','-f','lavfi','-i','testsrc2=size=320x176:rate=15:duration=8',
    '-f','lavfi','-i','sine=frequency=730:sample_rate=44100:duration=8','-c:v','libx264','-threads','2',
    '-crf','30','-pix_fmt','yuv420p','-c:a','aac','-movflags','faststart',str(movie)],check=True)
def tone(freq):
    data = BytesIO()
    with wave.open(data,'wb') as stream:
        stream.setparams((1,2,22050,0,'NONE','NONE'))
        stream.writeframes(b''.join(struct.pack('<h',int(7200*math.sin(i*freq*math.tau/22050))) for i in range(22050*4)))
    return data.getvalue()
files = { '/audio.wav':('audio/wav',tone(537)), '/frame.wav':('audio/wav',tone(1191)),
    '/video.mp4':('video/mp4',movie.read_bytes()), '/file.txt':('text/plain',b'Bruma - prueba local\n') }
html = """<!doctype html><html lang="es"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta charset="utf-8"><title>Pruebas de Bruma</title>
<style>body{font:16px system-ui;background:#f2f8fa;color:#123;padding:16px;margin:0}
button,a{display:block;font:600 16px system-ui;line-height:40px;text-align:center;margin:6px auto;width:96%;border:0;
border-radius:14px;color:white;background:#235f70;text-decoration:none}
video{display:block;width:100%;max-height:170px;border-radius:12px}
h2{font-size:18px;margin:9px 0}iframe{border:0;width:100%;height:32px}</style>
<button id="play">Probar audio, vídeo y Web Audio</button><div id="status">En espera</div>
<video id="v" playsinline controls loop preload="auto" src="/video.mp4"></video>
<audio id="a" loop preload="auto" src="/audio.wav"></audio>
<iframe id="child" src="/frame"></iframe>
<a id="another" href="/second" target="_blank">Abrir en otra pestaña</a>
<button id="pop">Ventana emergente</button>
<a id="redir" href="/go">Redirección</a>
<a href="/file.txt" download>Descargar texto</a>
<div class="ad-slot" id="advert">Recuadro de publicidad</div>
<img id="tracker" alt="Prueba de filtro" src="https://ad.doubleclick.net/ads/pixel.png">
<input placeholder="Texto de prueba" type="text" />
<script>
window.firstScriptGuard = window[Symbol.for('bruma.silence.3')] === true;
let ctx, osc; const v=document.getElementById("v"), a=document.getElementById("a");
window.attempts = 0;
function play() {
  window.attempts++;
  if (!ctx) {
    ctx=new AudioContext();
    const g=ctx.createGain(); g.gain.value=.17; g.connect(ctx.destination);
    osc=ctx.createOscillator(); osc.frequency.value=953; osc.connect(g); osc.start();
  }
  ctx.resume(); a.muted=false; v.muted=false; a.volume=1; v.volume=1;
  a.play().catch(()=>{}); v.play().catch(()=>{});
  document.getElementById("child").contentWindow.startAudio();
  if (location.pathname==="/full") v.requestFullscreen().catch(()=>{});
  if(location.pathname.startsWith('/stress') && !window.storm) {
    const marker=document.createElement('div');
    marker.id='report';
    marker.style='color:#064e5c;font-size:15px';
    document.getElementById('status').after(marker);
    window.writes=0;
    const f=document.getElementById('child').contentWindow.document.querySelector('audio');
    const players=[v,a,f];
    window.storm=setInterval(()=>{
      for(const player of players) {
        player.removeAttribute('muted');
        player.muted=false;
        player.volume=1;
      }
      window.writes++;
      const muted=players.filter(p=>p.muted && p.volume===0).length;
      marker.textContent='Intentos '+window.writes+' · En silencio '+muted+'/3';
    },35);
  }
  if(!window.interval) window.interval=setInterval(()=>{
    const f=document.getElementById("child").contentWindow.document.querySelector("audio");
    window.testState=[ctx.state,a.currentTime,v.currentTime,f.currentTime, v.muted,a.muted,document.visibilityState,f.muted,v.volume,a.volume,f.volume,window.writes || 0,window.firstScriptGuard];
    // Only the synthetic fixture sends local test counters. Nothing is added
    // to the app or the ordinary diagnostic page.
    const trial=location.pathname.match(/^[/]stress-([0-9]{16})(?:-inicio|-continuo)?$/);
    if(trial && window.writes < (location.pathname.endsWith('-continuo') ? 2400 : 500)) {
      fetch('/medicion/'+trial[1],{method:'POST',body:JSON.stringify(window.testState)}).catch(()=>{});
    }
    document.getElementById('status').textContent = "Vídeo "+v.currentTime.toFixed(1)+" s · audio "+a.currentTime.toFixed(1)+" s · "+ctx.state;
  },200)
}
document.getElementById("play").onclick=play;
document.getElementById("pop").onclick=()=>window.open('/popup','test','width=220,height=260');
</script></html>""".encode()
frame = b"""<html><body style="margin:4px;font:14px system-ui">Audio interno en marco
<audio preload="auto" loop src="/frame.wav"></audio>
<script>function startAudio(){document.querySelector('audio').play().catch(()=>{})}</script>"""
# Short-lived counters from our own localhost fixture, held only in memory.
samples = {}
lock = threading.Lock()
class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        size = self.headers.get('Content-Length','')
        if (self.headers.get('Origin')!='http://127.0.0.1:18766'
            or not re.fullmatch('/medicion/[0-9]{16}',self.path)
            or not size.isdecimal() or not 1<=int(size)<=512):
            self.send_error(400)
            return
        try:
            data = json.loads(self.rfile.read(int(size)))
            if not isinstance(data,list) or len(data)!=13:
                raise ValueError()
        except ValueError:
            self.send_error(400)
            return
        with lock:
            now = time.monotonic()
            for k in list(samples):
                if samples[k][-1][0] < now-60:
                    del samples[k]
            if len(samples)<100 or self.path in samples:
                samples[self.path] = (samples.get(self.path,[])+[(now,data)])[-90:]
        self.send_response(204)
        self.end_headers()

    def do_GET(self):
        path = urlparse(self.path).path
        if re.fullmatch('/medicion/[0-9]{16}',path):
            with lock:
                data = json.dumps([v for t,v in samples.get(path,[]) if t>time.monotonic()-60]).encode()
            self.send_response(200)
            self.send_header('Content-Type','application/json')
            self.send_header('Content-Length',str(len(data)))
            self.send_header('Cache-Control','no-store')
            self.end_headers()
            self.wfile.write(data)
            return
        if path == '/go':
            self.send_response(302);self.send_header('Location','/after');self.end_headers();return
        if path == '/lento': time.sleep(4)
        if path == '/strict':
            files[path] = ('text/html;charset=utf-8',b'<!doctype html><meta charset="utf-8"><title>Sin scripts del sitio</title><video controls preload="metadata" src="/video.mp4"></video>')
        if path == '/service.js':
            files[path] = ('application/javascript', b"""
              self.addEventListener('install', e => self.skipWaiting());
              self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
              self.addEventListener('message', e => e.waitUntil((async()=>{
                const r=await fetch('/banner-publicidad-prueba.jpg',{cache:'no-store'});
                e.source.postMessage('status:'+r.status);
              })()));
            """)
        item = files.get(path, ('text/html;charset=utf-8',frame if path=='/frame' else html))
        t, data = item
        if path not in ('/start','/second','/es-anuncio'):
            data=data.replace(b'https://ad.doubleclick.net/ads/pixel.png', b'/icon')
        if re.fullmatch('/stress-[0-9]{16}(?:-inicio|-continuo)?',path):
            # Keep the signed test screen focused on the four synthetic sources.
            # Status and counts below come from the live HTML players.
            data=data.replace(b'</style>',b"""
              body{background:#eef5fa;color:#18384c}
              button{background:#145563}
              #status{font-weight:600;font-size:16px;margin:15px 3px 7px}
              #report{margin:0 3px 14px}
              iframe{display:block;height:26px;margin:7px 0 0}
              section{background:white;border-radius:15px;padding:15px;margin:16px 0}
              h2{font-size:17px;margin:0 0 12px}
              section div{display:flex;justify-content:space-between;line-height:29px}
              small{display:block;font-size:14px;line-height:21px;color:#294b61;margin:0 3px}
              </style>""")
            data = data.split(b'<a id="another"',1)[0] + """
              <section><h2>Señales de la prueba local</h2>
              <div>Audio de la página <b>537 Hz</b></div>
              <div>Sonido del vídeo <b>730 Hz</b></div>
              <div>Web Audio <b>953 Hz</b></div>
              <div>Audio del marco <b>1191 Hz</b></div></section>
              <small>La página intenta activar tres reproductores y subir su volumen cada 35 milisegundos.</small>
              <script>""".encode() + data.split(b'<script>',1)[1]
            data = data.replace(b'document.getElementById("pop").onclick',b'window.testPopup')
            data = data.replace('+" s · "+ctx.state'.encode(),b'+" s"')
        if path == '/arrival' or re.fullmatch('/stress-[0-9]{16}-inicio',path):
            data = data.replace(b'</script></html>', b"window.addEventListener('load',play,{once:true});</script></html>")
        if path == '/es-anuncio':
            data=data.replace(b'https://ad.doubleclick.net/ads/pixel.png', b'/banner-publicidad-prueba.jpg')
        start = 0
        if self.headers.get('Range','').startswith('bytes='):
            start = int(self.headers.get('Range').split('=')[1].split('-')[0] or 0)
            self.send_response(206)
            self.send_header('Content-Range','bytes %d-%d/%d' % (start,len(data)-1,len(data)))
        else:self.send_response(200)
        if path == '/strict': self.send_header('Content-Security-Policy',"default-src 'self'; script-src 'none'; object-src 'none'")
        self.send_header('Content-Type',t)
        self.send_header('Content-Length',str(len(data)-start))
        if path=='/file.txt':self.send_header('Content-Disposition','attachment; filename=bruma.txt')
        self.send_header('Accept-Ranges','bytes')
        self.send_header('Cache-Control','no-store')
        self.end_headers()
        try:self.wfile.write(data[start:])
        except (BrokenPipeError, ConnectionResetError): pass
print("127.0.0.1:18766",flush=True)
ThreadingHTTPServer(('127.0.0.1',18766),Handler).serve_forever()
