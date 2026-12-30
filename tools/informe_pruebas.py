#!/usr/bin/env python3
"""Genera un resumen portátil y legible directamente desde los ensayos verificados."""
import base64
from html import escape
import json
from pathlib import Path
from statistics import median

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'pruebas' / '1.5.0'
ASSETS = ROOT / 'app' / 'src' / 'main'
SYSTEMS = (15, 16, 17)
NAMES = {
    'control': 'Interrupción de control',
    'solo': 'Reproductor solo',
    'normal': 'Pestaña normal',
    'privada': 'Pestaña privada',
    'automatico': 'Inicio automático',
    'regreso': 'Salir y volver',
}


def read(name):
    return json.loads((DATA / name).read_text(encoding='utf-8'))


def number(value, digits=0):
    return f'{value:,.{digits}f}'.replace(',', ' ').replace('.', ',').replace('-', '−')


def peak(sample):
    return 'Cero digital' if sample['all_samples_zero'] else number(sample['peak_dbfs'], 1) + ' dBFS'


def sample_row(label, sample):
    seconds = number(sample['requested_seconds'])
    return f"""<tr><th scope="row">{label}</th><td>{seconds} s</td>
      <td>{number(sample['samples_per_channel'])}</td><td>{peak(sample)}</td></tr>"""


def excluded_captions(data):
    notes = []
    for attempt in data.get('additional_attempts', []):
        sample = attempt['trial']['pcm']
        action, mode = attempt['phase'].split('-')
        label = 'con giro' if action == 'giro' else 'sin giro'
        notes.append(f"""<p class="note cc-retry">En la {NAMES[mode].lower()} {label}, una captura solo cubrió el
        {number(sample['coverage_fraction']*100,2)} % de los ocho segundos. Se conservó por separado.
        La tabla muestra la repetición con datos suficientes.</p>""")
    return ''.join(notes)


def subtitle_row(label, record):
    pcm = record['pcm']
    return f"""<tr><th scope="row">{label}</th>
      <td>{number(record['advance_seconds'], 2)} s</td><td>{number(record['track_requests']['/es.vtt'])}</td>
      <td>{peak(pcm)}</td></tr>"""


def timeline(label, record):
    """Actual RMS energy of the quieter channel, one observation per 10 ms."""
    audio = record['audio']
    rms = audio['rms_10ms_dbfs']
    ref = audio['rms_10ms_median']
    loss = [i for i, level in enumerate(rms) if level < ref - 3]
    spans = []
    for i in loss:
        if not spans or spans[-1][1] != i:
            spans.append([i, i+1])
        else:
            spans[-1][1] = i+1
    # Each cell represents 10 ms. Leave any unsampled tail blank.
    seconds = audio['requested_seconds']
    last = min(100, len(rms) / seconds)
    parts = ''.join(f'<i style="left:{a/seconds:.4f}%;width:{(b-a)/seconds:.4f}%"></i>' for a, b in spans)
    detail = f"{number(len(loss)*10)} ms"
    return f"""<div class="timeline"><span>{label}</span>
      <div class="track" aria-hidden="true"><div style="width:{last:.4f}%"></div>{parts}</div>
      <strong>{detail}</strong></div>"""


def timings(session):
    rows = []
    series = zip(session['1.4.0'], session['1.5.0'])
    for old, new in series:
        if old['length'] != new['length']:
            raise ValueError('Tamaños de sesión incompatibles')
        def ms(row, field):
            return number(median(row[field]) / 1000, 3)
        rows.append(f"""<tr><th scope="row">{number(new['length'])}</th>
          <td>{ms(old, 'ui_us')}</td><td>{ms(new, 'ui_us')}</td>
          <td>{ms(old, 'completion_us')}</td><td>{ms(new, 'completion_us')}</td></tr>""")
    return ''.join(rows)


def bluetooth(data):
    with_app = data['handover']
    closed = data['closed_handover']
    def by_route(label, item):
        return f"""<tr><th scope="row">{label}</th><td>{peak(item['before'])}</td>
          <td>{peak(item['change'])}</td><td>{peak(item['after'])}</td></tr>"""
    return f"""<section>
    <h2>De Bluetooth al altavoz</h2>
    <p>El receptor virtual registró {number(data['signed']['samples_per_channel'])} muestras por canal
    al reproducir el vídeo. La medición dio <strong>{peak(data['signed']).lower()}</strong>. Las dos
    señales de control alcanzaron {peak(data['controls'][0])} y {peak(data['controls'][1])}.</p>
    <div class="wide"><table><caption>Pico medido en cada tramo</caption><thead>
      <tr><th scope="col">Ensayo</th><th scope="col">Antes</th><th scope="col">Transición</th>
      <th scope="col">Después</th></tr></thead><tbody>
      {by_route('Con vídeo', with_app)}{by_route('Bruma cerrada', closed)}</tbody></table></div>
    <p class="note">Se midieron cinco segundos en cada salida estable. Durante el cambio se indican los datos
    recibidos en la ventana de tres segundos. El altavoz virtual entregó el equivalente a
    {number(with_app['change']['samples_per_channel']/with_app['change']['rate'], 2)} s con vídeo y
    {number(closed['change']['samples_per_channel']/closed['change']['rate'], 2)} s con Bruma cerrada.
    Los intervalos sin muestras quedan sin evaluar. La prueba no identifica el origen de cada muestra.</p>
    </section>"""


def coexistence(data, captions):
    records = data['focus']
    charts = ''.join(timeline(title, records[key]) for key, title in NAMES.items())
    charts += timeline('Subtítulos y giro', captions['normal'])
    charts += timeline('Subtítulos en privado', captions['privada'])
    buttons = sum(len(item['acciones']) for item in data['buttons'].values())
    omissions = []
    for item in data.get('incomplete_focus', []):
        mode = item['mode']
        initial = item['audio']['coverage_fraction']
        repeat = records[mode]['audio']['coverage_fraction']
        omissions.append(f"""<p class="note focus-retry"><b>{NAMES[mode]}.</b> Una grabación recogió el
        {number(100 * initial, 2)} % de la referencia externa. No se puede evaluar la continuidad en el tiempo restante.
        La repetición representada cubrió el {number(100 * repeat, 2)} %.</p>""")
    return f"""<section>
    <h2>¿Qué pasó con la otra aplicación?</h2>
    <p>Un reproductor independiente mantuvo el foco de audio y el volumen al usar Bruma.
    Los {buttons} mandos de reproducción se dirigieron a ese reproductor.
    En la primera fila otra aplicación interrumpió a propósito la señal de referencia.
    Las últimas dos filas recogen la selección de subtítulos y el giro de pantalla mientras sonaba el reproductor.</p>
    <figure><figcaption>Tiempo con una caída de energía superior a 3 dB</figcaption>
    <div class="legend"><span>Referencia</span><span>Caída</span></div>{charts}
    <div class="ticks"><span>0 s</span><span>3 s</span><span>6 s</span><span>9 s</span></div></figure>
    <p class="note">Lecturas de 10 ms en el canal más débil. Se suma el tiempo por debajo de la mediana
    de cada captura menos 3 dB. La comparación del tono de 2100 Hz en ventanas de 50 ms se conserva
    por separado en el registro. Son mediciones del emulador.</p>
    {''.join(omissions)}
    </section>"""


def stages_table(detail):
    groups = [row for group in detail['rounds'] for row in group]
    titles = [('before','Antes de reproducir'), ('play','Vídeo en la página'), ('reader','Al abrir el lector'),
              ('native','Lectura y giro'), ('return','Vuelta a la página'),
              ('pause','Al solicitar la pausa'), ('paused','Pausa confirmada')]
    def count(stage, reference):
        return sum(item['nonzero_samples'] for trial in groups if ('reference' in trial) == reference
                   for item in trial['pcm']['by_packet']['stages'] if item['stage'] == stage)
    rows = ''.join(f"""<tr><th scope="row">{title}</th><td>{number(count(stage, False))}</td>
        <td>{number(count(stage, True))}</td></tr>""" for stage, title in titles)
    samples = [g['pcm'] for g in groups]
    omitted = []
    for attempt in detail['incomplete']:
        trial = attempt['trial']
        sample = trial['pcm']
        profile = 'privada' if trial['private'] else 'normal'
        source = 'sin pista' if 'reference' in trial else 'con pista'
        omitted.append(f"""<p class="note retry">Se repitió una lectura {profile} {source}.
        La captura inicial cubrió el {number(sample['coverage_fraction']*100,2)} % y el mayor intervalo
        entre paquetes fue de {number(sample['max_packet_gap_s']*1000)} ms. Conservamos sus
        {number(sample['nonzero_samples'])} muestras distintas de cero en el registro de lectura.
        Esa captura queda fuera de la tabla y del total de recorridos completos.</p>""")
    return f"""<details><summary>¿En qué momento se recibieron muestras distintas de cero?</summary>
    <p>Se hicieron {len(groups)} recorridos adicionales. Alternamos el orden de las pestañas y de los vídeos
    con y sin pista sonora en dos rondas. En cada una probamos las cuatro combinaciones.
    Las mediciones de la primera tabla se conservan por separado.</p>
    <div class="wide"><table><caption>Muestras distintas de cero en las repeticiones</caption>
    <thead><tr><th scope="col">Etapa</th><th scope="col">Con pista</th>
    <th scope="col">Sin pista</th></tr></thead><tbody>{rows}</tbody></table></div>
    <p>La tabla suma ambos canales. Cada paquete se asignó a la etapa indicada por su hora en el emulador.
    Las etapas tienen distinta duración. Estos recuentos no miden el volumen ni indican la causa de cada señal.
    La cobertura mínima de los recorridos completos fue del {number(min(t['coverage_fraction'] for t in samples)*100, 2)} %.</p>
    {''.join(omitted)}
    </details>"""


def reading_continuity(data):
    tests = read(f"continuidad-{data['android']}.json")
    samples = [('Normal inicial', data['simultaneous_reader']['normal']),
               ('Privada inicial', data['simultaneous_reader']['privada'])]
    for index, group in enumerate(tests, 1):
        for entry in group:
            title = 'Sin Bruma' if entry['mode'] == 'solo' else NAMES[entry['mode']]
            samples.append((f'{title} · {index}', entry['trial']))
    tracks = ''.join(timeline(label, trial) for label, trial in samples)
    floor = min(trial['audio']['coverage_fraction'] for _,trial in samples)
    tones = []
    for label, trial in samples:
        signal = trial['audio']
        tones.append(f"""<tr><th scope="row">{label}</th>
            <td>{signal['drops_3db']}</td><td>{signal['drops_6db']}</td>
            <td>{number(signal['median_dbfs']-signal['minimum_dbfs'],2)}</td></tr>""")
    return f"""<details><summary>Comparar los giros con Bruma abierta y cerrada</summary>
    <p>Cada fila representa 14 segundos de la señal de la otra aplicación.
    Tras las primeras dos lecturas repetimos el giro en dos órdenes inversos.
    En las filas «Sin Bruma» verificamos que el proceso del navegador estaba detenido.</p>
    <figure class="reading-audio"><figcaption>Tiempo acumulado con caída de energía</figcaption>
    <div class="legend"><span>Referencia</span><span>Caída</span></div>{tracks}
    <div class="ticks"><span>0 s</span><span>7 s</span><span>14 s</span></div></figure>
    <p>Se cuenta cada tramo de 10 ms que quedó más de 3 dB por debajo de la mediana de su captura.
    La cobertura mínima fue del {number(floor*100,2)} %.</p>
    <div class="wide"><table class="tone-windows">
    <caption>Variación del tono de 2100 Hz en ventanas de 50 ms</caption>
    <thead><tr><th scope="col">Giro</th><th scope="col">Baja más de 3 dB</th>
    <th scope="col">Baja más de 6 dB</th><th scope="col">Máxima caída (dB)</th></tr></thead>
    <tbody>{''.join(tones)}</tbody></table></div>
    <p>Las dos columnas centrales cuentan ventanas por debajo de la mediana del tono en cada captura.
    Una caída de más de 6 dB también cuenta en la columna de 3 dB. El gráfico mide la energía de toda
    la señal y la tabla mide una sola frecuencia. Un cambio de fase dentro de la ventana puede reducir la
    amplitud medida del tono incluso cuando la energía se mantiene. Una caída aislada no identifica su causa.</p></details>"""


def reading(data):
    rows = []
    for key in ('normal', 'privada'):
        direct = data['reader'][key]
        rows.append(f"""<tr><th scope="row">{NAMES[key]}</th>
          <td>{number(direct['advance_seconds'],2)} s</td>
          <td>{number(direct['paused_drift_seconds']*1000,1)} ms</td>
          <td>{peak(direct['pcm'])}</td></tr>""")
    comparison = ''.join(f"""<tr><th scope="row">{NAMES[mode]}</th>
        <td>{number(data['reader'][mode]['pcm']['nonzero_samples'])}</td>
        <td>{number(data['reader_reference'][mode]['pcm']['nonzero_samples'])}</td>
        <td>{peak(data['reader_reference'][mode]['pcm'])}</td></tr>""" for mode in ('normal','privada'))
    times = ''.join(f"""<tr><th scope="row">{number(test['paragraphs'])}</th>
          <td>{number(test['visible'])}</td>
          <td>{number(median(test['elapsed_us'])/1000,1)} ms</td></tr>"""
          for test in data['reader_benchmark'])
    cycles = read(f"ciclos-{data['android']}.json")
    count = sum(len(v['cycles']) for v in cycles.values())
    target = cycles['normal']['target']
    external = data['simultaneous_reader']
    losses = sum(item['audio']['rms_10ms_drops'] for item in external.values())
    drop_text = (f'En {number(losses)} intervalos de 10 ms el nivel cayó más de 3 dB'
                 if losses else 'En ningún intervalo de 10 ms cayó el nivel más de 3 dB')
    return f"""<section><h2>Lectura y pausa del vídeo</h2>
    <p>Abrimos el lector sobre un vídeo con un tono de 730 Hz. Giramos la pantalla y volvimos
    a la página. El vídeo avanzó hasta que pulsamos <strong>Pausar vídeos</strong>.
    El formulario conservó su valor y el documento se cargó una sola vez.</p>
    <div class="wide"><table><caption>Salida del APK durante 14 segundos por perfil</caption>
    <thead><tr><th scope="col">Perfil</th><th scope="col">Avance al leer</th>
    <th scope="col">Avance en pausa</th><th scope="col">Pico</th></tr></thead>
    <tbody>{''.join(rows)}</tbody></table></div>
    <details><summary>Comparar con el mismo vídeo sin pista de audio</summary>
    <p>Se repitieron lectura, giro, regreso y pausa tras retirar la pista sonora. Verificamos que
    los datos de imagen eran idénticos. Los recuentos suman los dos canales de la salida del emulador,
    desde antes de tocar el botón de reproducción.</p>
    <div class="wide"><table><caption>Muestras distintas de cero en 14 segundos</caption>
    <thead><tr><th scope="col">Perfil</th><th scope="col">Con pista</th>
    <th scope="col">Sin pista</th><th scope="col">Pico sin pista</th></tr></thead>
    <tbody>{comparison}</tbody></table></div>
    <p>Los picos aislados pueden tener causas distintas. Para identificar el tono de 730 Hz analizamos
    su nivel por separado en ambos canales. El umbral con protección fue de −75 dBFS.</p></details>
    {stages_table(read(f"lectura-{data['android']}.json"))}
    <p>En la primera comparación por perfil, otra aplicación reproducía una referencia de 2100 Hz.
    Conservó el foco y el volumen en ambos perfiles. {drop_text} respecto a la mediana del ensayo.</p>
    {reading_continuity(data)}
    <details><summary>Tiempo hasta que aparece el texto</summary>
    <p>Medimos la versión de diagnóstico desde la petición hasta la primera disposición
    de los párrafos. Cada artículo se abrió una vez antes de medir. El lector usa
    una vista de texto nativa con filas reutilizables y conserva una única vista web.</p>
    <div class="wide"><table><caption>Mediana de cinco aperturas por artículo</caption>
    <thead><tr><th scope="col">Párrafos</th><th scope="col">Filas visibles al abrir</th>
    <th scope="col">Tiempo</th></tr></thead><tbody>{times}</tbody></table></div>
    <p>Son documentos locales de ensayo. Las páginas complejas, el teléfono y la carga del equipo
    pueden cambiar estos tiempos.</p>
    <p>En otro ensayo abrimos el lector {count} veces en el APK de prueba, diez por perfil.
    El párrafo {target} de 450 se mantuvo a la vista tras cada reapertura. Android informó de
    una sola vista web y una actividad tanto en la lectura como al volver al sitio.
    La página se cargó una vez por perfil.</p></details></section>"""


def memory_comparison():
    report = read('memoria-17.json')
    def sample(group, n):
        run = report[group]
        reading = run['cycles'][n-1]['page'] if n else run['idle_after_15s']
        return number(reading['pss_kib']/1024, 2)
    rows = ''.join(f"""<tr><th scope="row">{('Apertura '+str(n)) if n else 'Tras 15 s de reposo'}</th>
      <td>{sample('before',n)}</td><td>{sample('after',n)}</td></tr>""" for n in (1,10,30,60,0))
    return f"""<section>
    <h2>Volver al artículo 60 veces</h2>
    <p>La primera compilación preparaba una variante de la letra para cada etiqueta.
    La versión entregada reutiliza la misma fuente para cada grosor. El texto, los tamaños
    y las vistas de cada pestaña siguen separados.</p>
    <div class="wide"><table><caption>Memoria proporcional del proceso al volver a la página, en MiB</caption>
    <thead><tr><th scope="col">Medición</th><th scope="col">Primera prueba</th>
    <th scope="col">Entrega</th></tr></thead>
    <tbody>{rows}</tbody></table></div>
    <p class="note">Se abrió el mismo artículo de 450 párrafos en una sola pestaña normal.
    Se registraron la memoria proporcional (PSS), las vistas y la posición. Las dos series
    se realizaron en el mismo emulador y cada una partió de datos de prueba limpios.
    La medición excluye el proceso de renderizado. La memoria varía con la actividad y las cachés.</p>
    <nav aria-label="Ensayo de memoria">
    <a href="memoria-17.json">Ambas series completas</a>
    <a href="preliminares-17.json">Audio de la primera compilación</a></nav>
    <p class="note">Las capturas de audio de la primera compilación se conservan aparte y no
    se cuentan entre los resultados de la versión entregada.</p></section>"""


def device(system):
    data = read(f'android-{system}.json')
    trial = read(f'continuo-{system}.json')
    long = trial['accepted']
    views = layout_count(data)
    prior = ('En una primera consulta fallaron las tres descargas y Bruma mantuvo las listas '
             'incluidas. Se repitió el ensayo desde una instalación de diagnóstico limpia.'
             if data['publishers'].get('failed_at_startup') else '')
    cc = data['optimized_captions']
    turns = data['rotated_captions']
    controls = data['multimedia']
    playback = data['signed']
    cuts = data['process_cuts']
    observations = data['functional']['observations']
    classic = any(x.startswith('NAV observer=false ') for x in observations)
    navigation = ('Se probó el retorno manual con <b>Detener y volver</b>.' if classic else
                  'WebView informó a Bruma cuando la navegación terminó sin sustituir la página.')
    engine = escape(data['provider'].rsplit(', ', 1)[-1].rstrip(')'))
    sign = playback['releaseArrival']['pcm_s16']
    arrival = (f"{number(sign['nonzero_samples'])} muestras distintas de cero entre ambos canales"
               if sign['nonzero_samples'] else "todas las muestras en cero")
    rows = [
        ('Control sin protección', controls['stressControl']['pcm_s16']),
        ('Bruma cerrada', playback['baseline']['pcm_s16']),
        ('Tras reiniciar', playback['releaseCold']['pcm_s16']),
        ('Pestaña normal', playback['releaseStress']['pcm_s16']),
        ('Pestaña privada', playback['releasePrivate']['pcm_s16']),
        ('Inicio automático', sign),
        ('Reproducción continua', long['pcm_s16']),
        ('Bruma cerrada · referencia', trial['reference']['longClosed']['pcm_s16']),
        ('Página estática', trial['reference']['longStatic']['pcm_s16']),
        *((f'Repetición con vídeo {i}', sample['pcm_s16']) for i, sample in enumerate(trial['repeats'], 1)),
    ]
    background = trial['reference']['longClosed']['pcm_s16']
    residual = 'También se recibieron muestras distintas de cero con Bruma cerrada.' if not background['all_samples_zero'] else 'Con Bruma cerrada se obtuvo cero digital durante la referencia larga.'
    highest = max(max(rec['pcm_s16']['signal_dbfs'].values()) for rec in [long, *trial['repeats']])
    tones = 'Todas las muestras de ambas reproducciones largas fueron cero.' if all(
        rec['pcm_s16']['all_samples_zero'] for rec in [long, *trial['repeats']]) else (
        f'En las dos reproducciones largas, el máximo en las frecuencias de prueba fue de {number(highest, 1)} dBFS.')
    capture_rows = ''.join(sample_row(k, v) for k, v in rows)
    lengths = data['session_benchmark']
    early = data['launch_comparison']
    retry = (len(data['incomplete_captures']) + len(data['unusable_positive_controls']) +
             len(trial['incomplete']) + len(early['incomplete']) + len(trial['reference']['incomplete']))
    failed_controls = ''.join(f"""<p class="control-retry">Un control que debía emitir sonido
      cubrió el {number(row['measurement']['pcm_s16']['coverage_fraction']*100, 2)} % en PCM
      y el {number(row['measurement']['coverage_fraction']*100, 2)} % en WebM. Al faltar la señal
      de referencia, se detuvo ese ensayo y se repitió antes de validar la protección.</p>"""
      for row in data['unusable_positive_controls'])
    launch_rows = ''.join(sample_row('Inicio automático' if trial['automatic'] else 'Página estática', trial['pcm'])
                          for trial in early['observations'])
    launch_notes = []
    for auto, label in ((False, 'página estática'), (True, 'reproducción automática')):
        partial = [number(row['pcm']['coverage_fraction']*100, 2)+' %'
                   for row in early['incomplete'] if row['automatic'] == auto]
        if partial:
            launch_notes.append(f"""<p class="note launch-retry">En los intentos excluidos con {label}
            se obtuvo una cobertura del {', '.join(partial)}. Solo los arranques completos figuran en la tabla.</p>""")
    technical = ''.join(f'<a href="{name}-{system}.json">{label}</a>' for name, label in
                        [('android', 'Android y audio'), ('lectura', 'Lectura por etapas'),
                         ('ciclos', 'Reaperturas'), ('continuo', '72 segundos'),
                         ('bluetooth', 'Bluetooth'), ('convivencia', 'Otra aplicación'),
                         ('continuidad', 'Giro y audio externo')])
    return f"""<article aria-labelledby="sistema-{system}" id="datos-{system}">
    <h2 class="platform" id="sistema-{system}">Android {system}<span>WebView {engine}
    <b>·</b> ARM64 <b>·</b> Páginas de {data['page_size']//1024} KiB</span></h2>
    {reading(data)}
    {memory_comparison() if system == 17 else ''}
    <section>
    <h2>Salida de audio del navegador</h2>
    <p>El vídeo siguió avanzando mientras la página intentaba subir el volumen.
    Durante la prueba continua hubo <strong>{number(long['player'][11])} intentos</strong> en 72 segundos.
    Se verificó el avance en {len(long['intervals'])} momentos.</p>
    <div class="wide"><table><caption>Salida virtual en estéreo</caption><thead>
      <tr><th scope="col">Prueba</th><th scope="col">Duración</th>
      <th scope="col">Muestras por canal</th><th scope="col">Pico</th></tr></thead>
      <tbody>{capture_rows}</tbody></table></div>
    <p class="note"><b>Cero digital</b> significa que todas las muestras recibidas fueron cero. Un valor
    en dBFS mide el pico respecto al máximo digital. Cuanto más negativo, menor es la señal.
    En el inicio automático se registraron {arrival}.</p>
    <p>{tones} {residual} Medir un pico aislado no identifica su origen.</p>
    <details><summary>Cuatro arranques en condiciones comparables</summary>
      <p>Abrimos la misma versión del navegador cuatro veces desde el proceso detenido. Los dos
      arranques centrales cargaron un vídeo que intentó emitir sonido desde el inicio.</p>
      <div class="wide"><table><caption>Arranques adicionales en orden de ejecución</caption>
      <thead><tr><th scope="col">Página</th><th scope="col">Duración</th>
      <th scope="col">Muestras por canal</th><th scope="col">Pico</th></tr></thead>
      <tbody>{launch_rows}</tbody></table></div>{''.join(launch_notes)}</details>
    <details><summary>Cómo se comprobó la medición</summary>
      <p>Se contrastaron {len(controls)} escenarios de diagnóstico, incluidos controles que debían emitir señal,
      con muestras PCM de 16 bits y grabaciones WebM. El APK optimizado se instaló por separado.
      En la tabla, el primer control pertenece al diagnóstico.</p>
      <p>Se exigió al menos un 95 % de cobertura y se rechazaron huecos superiores a 180 ms.
      En el barrido, los tonos de control debían superar −60 dBFS. Con protección, se exigieron
      tonos por debajo de −75 dBFS, una diferencia de más de 30 dB y un pico inferior a −65 dBFS.</p>
      <p>En el barrido de diagnóstico, los ensayos de arranque y las pruebas prolongadas se conservaron
      las repeticiones y sus registros previos. El número de capturas excluidas por cobertura insuficiente
      o por un control incompleto fue de {retry}.</p>
      {failed_controls}
    </details>
    </section>
    <section>
    <h2>Subtítulos a petición</h2>
    <p>Antes de elegir no se pidió ninguna pista. Al elegir español, el sitio recibió una petición
    de texto en ese idioma. La pista inglesa siguió desactivada.</p>
    <div class="wide"><table><caption>Selección en el APK de prueba</caption><thead>
      <tr><th scope="col">Pestaña</th><th scope="col">Avance</th>
      <th scope="col">Peticiones</th><th scope="col">Pico</th></tr></thead><tbody>
      {subtitle_row('Normal',cc['normal'])}{subtitle_row('Privada',cc['privada'])}
      {subtitle_row('Normal con giro',turns['normal'])}{subtitle_row('Privada con giro',turns['privada'])}</tbody></table></div>
    {excluded_captions(data)}
    <p>En las pruebas con giro, la pista siguió activa al pasar de vertical a horizontal y al volver.
    La ventana privada mantuvo la protección contra capturas en las tres posiciones.</p>
    <p class="note">El control de 730 Hz se detectó a
    {number(data['captions']['control']['pcm']['signal_dbfs']['730'], 1)} dBFS.
    Bruma usa el texto que ofrece el reproductor. No graba ni transcribe el vídeo.</p>
    </section>
    {coexistence(read(f'convivencia-{system}.json'),data['simultaneous_captions'])}
    {bluetooth(read(f'bluetooth-{system}.json'))}
    <section>
    <h2>Cuando la navegación se interrumpe</h2>
    <p>{navigation} Al cancelar una descarga, se conservaron la página anterior y sus contadores.
    Al reiniciar, Bruma no volvió a ofrecer el archivo.</p>
    <p>En los {len(cuts)} cierres forzados después de aceptar el borrado, Bruma retomó la limpieza.
    El servidor recibió <strong>{sum(c['navigation_requests'] for c in cuts)} solicitudes</strong> de
    la sesión anterior o del enlace entrante. En cada intento, la comprobación de red obtuvo respuesta.</p>
    <p>Probamos la actualización de 1.4.0 a 1.5.0 con los APK de prueba y también con dos APK
    de laboratorio. Ambos recorridos conservaron dos pestañas, la selección, un favorito
    y la excepción de anuncios con el bloqueo de rastreadores activo.</p>
    </section>
    <section>
    <h2>Guardar 48 pestañas</h2>
    <p>Bruma guarda la sesión en segundo plano. El tiempo en la interfaz indica cuánto esperó la pantalla.
    El total incluye la espera de la escritura y una confirmación adicional.</p>
    <div class="wide"><table class="times"><caption>Mediana de nueve ensayos en milisegundos</caption>
      <thead><tr><th rowspan="2" scope="col">Caracteres<br>por URL</th>
      <th colspan="2" scope="colgroup">Interfaz</th><th colspan="2" scope="colgroup">Total</th></tr>
      <tr><th scope="col">1.4.0</th><th scope="col">1.5.0</th><th scope="col">1.4.0</th><th scope="col">1.5.0</th></tr></thead>
      <tbody>{timings(lengths)}</tbody></table></div>
    <p class="note">Se restauraron las 48 direcciones completas en todos los tamaños. Los tiempos dependen
    del equipo y de la carga. Una interfaz más libre no implica que la escritura total dure menos.</p>
    </section>
    <section>
    <h2>Registros de Android {system}</h2>
    <p>Se superaron {data['functional']['passed']} pruebas funcionales y
    {views} revisiones de interfaz. Probamos las mismas 18 pantallas en tamaños de móvil y de tableta,
    en vertical y en horizontal, con texto al 100 %, 150 % y 200 %.
    Los registros incluyen los ensayos de borrado, reproducción, actualización y privacidad.</p>
    <p>{prior} Las tres listas de filtros se comprobaron por HTTPS y se volvieron a abrir tras reiniciar el proceso.</p>
    <nav aria-label="Mediciones de Android {system}">{technical}</nav>
    </section></article>"""


def layout_count(record):
    groups = (record['interface'], record['landscape'],
              record['tablet']['portrait'], record['tablet']['landscape'])
    return sum(len(stages) for sizes in groups for stages in sizes.values())


def overview(systems):
    records = [read(f'android-{n}.json') for n in systems]
    if 17 in systems:
        records += [read(f'android-17-{kind}.json') for kind in ('google','aosp')]
    records.append(read('android-11-actualizado.json'))
    functional = sum(row['functional']['passed'] for row in records)
    layouts = sum(layout_count(row) for row in records)
    reading_runs = sum(len(row[k]) for row in records[:len(systems)]
                       for k in ('reader','reader_reference','simultaneous_reader'))
    reading_runs += sum(len(batch) for n in systems for batch in read(f'lectura-{n}.json')['rounds'])
    reading_runs += sum(entry['mode'] != 'solo' for n in systems
                        for group in read(f'continuidad-{n}.json') for entry in group)
    return f"""<dl class="counts">
      <div><dt>Pruebas funcionales</dt><dd>{number(functional)}</dd></div>
      <div><dt>Revisiones de interfaz</dt><dd>{number(layouts)}</dd></div>
      <div><dt>Lecturas con vídeo</dt><dd>{number(reading_runs)}</dd></div>
    </dl>
    <p class="scope">Sumamos las ejecuciones de la misma batería en {len(records)} configuraciones.
    Incluimos Android 11 tras actualizar WebView. Los ensayos de lectura con vídeo corresponden al APK de prueba en los sistemas seleccionables.</p>"""


def assemble(systems=SYSTEMS):
    template = (ROOT / 'tools' / 'informe.html').read_text(encoding='utf-8')
    logo = (ROOT / 'Guia.html').read_text(encoding='utf-8').split('<div class="brand">', 1)[1].split('</div>', 1)[0]
    font = base64.b64encode((ASSETS / 'res' / 'font' / 'manrope.ttf').read_bytes()).decode()
    licence = (ASSETS / 'assets' / 'manrope-license.txt').read_text(encoding='utf-8')
    if '-->' in licence:
        raise ValueError('Licencia no compatible con el formato del informe')
    systems = tuple(systems)
    tabs = ''.join(f'<button type="button" aria-controls="datos-{s}">Android {s}</button>' for s in systems)
    body = '\n'.join(device(s) for s in systems)
    return (template.replace('@@LOGO@@', logo).replace('@@FONT@@', font).replace('@@LICENCE@@', licence)
            .replace('@@OVERVIEW@@', overview(systems)).replace('@@BUTTONS@@', tabs).replace('@@REPORTS@@', body))


if __name__ == '__main__':
    path = DATA / 'Resultados.html'
    path.write_text(assemble(), encoding='utf-8')
    print('Informe generado en', path.relative_to(ROOT))
