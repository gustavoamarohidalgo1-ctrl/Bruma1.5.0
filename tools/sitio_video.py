"""Recursos sintéticos. Solo bucle local. Requiere ffmpeg. No guarda solicitudes."""
from http.server import ThreadingHTTPServer,BaseHTTPRequestHandler
from pathlib import Path
import re,time,tempfile,subprocess
from urllib.parse import urlsplit

def make_video():
    with tempfile.TemporaryDirectory() as td:
        target=Path(td)/'patron.mp4'
        subprocess.run(['ffmpeg','-nostdin','-v','error','-f','lavfi','-i',
              'testsrc2=size=512x288:rate=12:duration=20','-f','lavfi','-i',
              'sine=frequency=730:sample_rate=44100:duration=20','-filter:v',
              'hue=s=0.43,eq=brightness=-0.15','-pix_fmt','yuv420p','-c:v','libx264','-threads','2','-crf','29',
              '-c:a','aac','-movflags','+faststart',str(target)],check=True)
        return target.read_bytes()

style="""<!doctype html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Laboratorio de vídeo</title>
<style>body{background:#091821;color:#e3efeb;padding:20px 10px;font:16px/1.55 system-ui}h1{font-size:23px;font-weight:600}
p{color:#9cb2bb}small{letter-spacing:.14em;color:#81dbc5;font-weight:bold}video{display:block;width:100%;background:#061017;border-radius:8px}
::cue{color:white;background:rgba(0,0,0,.83);font-size:145%}button,a{display:block;background:#80dcca;color:#002825;border:0;border-radius:14px;margin:18px 0;padding:14px 20px;font:600 15px system-ui;text-decoration:none}
@media (orientation:landscape) {
  body.movie{margin:0;padding:0}
  body.movie>small,body.movie>h1{display:none}
  body.movie>video{width:100%;height:100vh;object-fit:contain}
}
</style></head><body><small>LABORATORIO LOCAL</small>"""
stable=style+"""<h1>Esta página sigue abierta</h1><a href="/sin-documento" id="vacio">Continuar</a>
<a href="/fichero" id="archivo">Descargar archivo de prueba</a><a href="/lenta" id="lenta">Página lenta</a>"""

def video(kind,ticket):
    def track(x,lang,fmt,label,selected=""):
        return f'<track src="/{x}.vtt?{ticket}" id="{x}" kind="{fmt}" srclang="{lang}" label="{label}" {selected}>'
    spanish=track('es','es','subtitles','Español')
    english=track('en','en','captions','English')
    data={'cine':spanish+english,'ver':spanish+english,'otra':english,'ingles':spanish+track('en','en','captions','English','default'),
          'sinpista':track('nota','es','metadata','Índice'),'fallida':track('err','es','subtitles','Español'),
          'varios':spanish,'espera':track('tarde','es','subtitles','Español'),
          'dinamica':'','vacia':track('nada','es','captions','Español')}[kind]
    extra='<video playsinline preload="metadata" src="/video.mp4">'+spanish+'</video>' if kind=='varios' else ''
    js="""<script>
    const v=document.getElementById("v");
    document.getElementById("jugar").onclick=()=>v.play().catch(()=>{});
    window.teclas=0;setInterval(()=>window.teclas++,100);
    </script>"""
    if kind=='dinamica':
        js+="""<script>v.addEventListener('playing',()=>{const t=v.addTextTrack('captions','Español','es');t.addCue(new VTTCue(0,19.9,'Sigue el movimiento.')); t.mode='disabled';},{once:true});</script>"""
    # On short landscape displays the lab heading alone can fill the viewport.
    layout=style.replace('<body>','<body class="movie">')
    return (layout+'<h1>Vídeo de prueba</h1><video id="v" playsinline preload="auto" loop src="/video.mp4">'+data+'</video>'
            +'<button id="jugar">Reproducir vídeo</button>'+extra+'<p>Patrón de movimiento con una pista de audio de 730 Hz y texto de prueba.</p>'+js)

def article(section):
    first = ('El sendero comienza al otro lado del río, entre dos sauces junto al puente. '
             'Una pequeña brújula de bolsillo señala el norte incluso cuando el sol queda detrás de las nubes. ')
    second = ('Bajo el agua se distinguen las curvas de las piedras. '
              'Sobre el agua, la sombra de los árboles marca el paso de las horas y el cambio de la luz. ')
    sample = ('<article lang="es"><header><h1>Cartas desde el río</h1></header>'
              '<p>'+first+'</p><p>'+second+'</p>'
              '<h2>El sendero</h2><p>Una ruta para <a href="/estable">seguir a pie</a> hasta el puente. '
              '<a href="mailto:persona@example.invalid">Correo</a> y <a href="javascript:void(0)">botón</a>.</p>'
              '<div hidden><p>Texto reservado</p></div><p style="opacity:0">Invisible</p>'
              '<aside>Publicidad ajena</aside><form><label>Clave<input value="dato local"></label></form>'
              '<div contenteditable="true">Borrador personal</div><p aria-hidden="true">Secreto</p>'
              '<blockquote>Antes de cruzar el río, mira el agua.</blockquote><ul><li>Una cantimplora</li><li>Un mapa</li></ul>'
              '<pre>agua &lt; cielo</pre>'
              +''.join('<p>'+str(i+1)+'. '+first+second+'</p>' for i in range(9))+
              '<h2>La desembocadura</h2><p>En la costa, una luz naranja.'
              ' Más al norte hay un faro. <a href="/cine">Vídeo local</a>.</p></article>')
    if section=='varios-articulos': return style+sample+sample
    if section=='articulo-grande': return style+'<article><h1>Una historia</h1>'+('<p>'+first+'</p>')*570+'</article>'
    if section=='articulo-modal': return style+'<dialog open>Anterior</dialog>'+sample
    if section=='articulo-video': return video('cine','')+sample
    if section=='articulo-dos':
        return (video('cine','')+'<video id="otro" playsinline preload="auto" loop src="/video.mp4"></video>'
                +'<script>jugar.onclick=()=>{v.play();otro.play()}</script>'+sample)
    if section=='articulo-rtl':
        return style+'<article lang="ar" dir="rtl"><h1>على ضفاف النهر</h1>'+(
            '<p>تظهر الأضواء في نهاية الطريق ويمر القارب بهدوء تحت الجسر الصغير.</p>')*5+'</article>'
    return style+'<nav>Inicio del portal</nav><main>'+sample+'</main><footer>Pie de página</footer>'

class Server(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def do_HEAD(self): self.do_GET()
    def do_GET(self):
        url=urlsplit(self.path)
        section=url.path.lstrip('/')
        offset=None
        typ='text/html; charset=utf-8'
        code=200
        if section in ('sin-documento','vacio'):
            self.send_response(204);self.end_headers();return
        if section=='lenta':time.sleep(3.0)
        if section in ('redir','redir204','redirfile'):
            self.send_response(302)
            self.send_header('Location',dict(redir='/estable',redir204='/sin-documento',redirfile='/fichero')[section])
            self.end_headers()
            return
        if section=='fichero': body=b'Texto de prueba.';typ='text/plain'
        elif section=='temprana':
            body=(style+"<script>history.replaceState(null,'','/ruta-inicial')</script><h1>Ruta inicial</h1>").encode()
        elif section=='video.mp4':
            body=media;typ='video/mp4'
            m=re.fullmatch(r'bytes=(\d+)-(\d*)',self.headers.get('Range',''))
            if m:
                start=int(m[1]);end=min(int(m[2] or len(body)-1),len(body)-1)
                if start>end:self.send_error(416);return
                offset=f'bytes {start}-{end}/{len(body)}';code=206;body=body[start:end+1]
        elif section.endswith('.vtt'):
            if section=='err.vtt':self.send_error(404);return
            if section=='tarde.vtt': time.sleep(3)
            cue='Watch the pattern.' if section=='en.vtt' else 'Sigue el movimiento.'
            body=('WEBVTT\n\n00:00:00.000 --> 00:00:19.900\n'+cue+'\n\n').encode()
            if section=='nada.vtt': body=b'WEBVTT\n\n'
            typ='text/vtt; charset=utf-8'
        elif section in ('cine','otra','ingles','sinpista','fallida','varios','dinamica','vacia','espera','ver'):
            body=video(section,re.sub('[^0-9]','',url.query)).encode()
        elif section in ('articulo','varios-articulos','articulo-grande','articulo-modal','articulo-video','articulo-dos','articulo-rtl'):
            body=article(section).encode()
        elif section=='favicon.ico':self.send_error(404);return
        else:body=stable.encode()
        self.send_response(code)
        self.send_header('Content-Type',typ)
        if section=='fichero':self.send_header('Content-Disposition','attachment; filename=ejemplo.txt')
        if section=='video.mp4': self.send_header('Accept-Ranges','bytes')
        if offset:self.send_header('Content-Range',offset)
        self.send_header('Content-Length',str(len(body)))
        self.send_header('Cache-Control','no-store')
        self.end_headers()
        if self.command!='HEAD':
            try:self.wfile.write(body)
            except ConnectionError:pass

if __name__=='__main__':
    media=make_video()
    print('Servidor de ensayo en el bucle local. MP4',len(media),flush=True)
    ThreadingHTTPServer(('127.0.0.1',18767),Server).serve_forever()
