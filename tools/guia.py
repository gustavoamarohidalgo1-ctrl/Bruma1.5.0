#!/usr/bin/env python3
"""Genera la guía sin conexión con las capturas de la edición instalada."""
from base64 import b64encode
from html import escape
from pathlib import Path
import re
from verificar_apk import VERSION

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main"
DATA = ROOT / "pruebas" / VERSION

# The first element of each topic is both a durable fragment and a screenshot.
SECTIONS = [
    ("Lectura", [
        ("articulo", "Abrir un artículo", "El relato La otra orilla abierto en Bruma",
         "En la página del artículo, abre **Menú → Modo de lectura**. Bruma reúne los párrafos en una vista de texto. El sitio permanece abierto y en silencio.",
         "Si ves varias noticias, abre una de ellas. En páginas muy largas o con avisos pendientes, sigue leyendo en el sitio o cierra primero el aviso."),
        ("lectura", "Volver al sitio sin perder el hilo", "Modo de lectura con el dominio, el idioma y el título del artículo",
         "Arriba verás el dominio y, si el sitio lo indica, el idioma. Puedes consultar párrafos, citas y listas. Para ver las imágenes, tablas o formularios, vuelve al sitio con la **flecha de la izquierda**.",
         "Si abres otra vez el lector en el mismo documento, Bruma intenta recuperar tu posición. Navegar a otra dirección o recargar descarta esa referencia."),
        ("aspecto", "Cambiar la letra y el fondo", "Ajustes de tamaño, tipo de letra y color de página",
         "Pulsa **Aa**. Usa **−** y **+** para cambiar el tamaño. Elige **Serif** o **Manrope** y prueba los fondos **Noche** y **Papel**. Toca **Listo** para volver.",
         "Bruma recuerda el aspecto de la lectura normal. En privado, los cambios duran hasta que sales del lector."),
        ("buscar", "Encontrar una frase", "Búsqueda dentro del texto con una coincidencia resaltada",
         "Toca la **lupa** y escribe una palabra o una frase. Las flechas saltan a la coincidencia anterior o siguiente. Si aparece **500+**, puedes recorrer las primeras 500.",
         "La búsqueda se hace en el texto abierto. La consulta se descarta al cerrar la búsqueda y no se envía al buscador de Internet."),
        ("indice", "Ir a una sección", "Índice con apartados y enlaces de La otra orilla",
         "Pulsa el icono de lista **Índice y enlaces**. Elige un título para saltar a ese apartado. **Principio del artículo** vuelve al comienzo.",
         "El índice depende de los títulos que haya marcado el sitio. Al final encontrarás los enlaces disponibles."),
        ("enlace", "Revisar un enlace", "Confirmación con el destino completo de un enlace",
         "Toca un enlace subrayado o elígelo en el índice. Revisa el dominio y la dirección. Con **Cancelar** sigues en el artículo.",
         "Si confirmas **Abrir enlace**, Bruma lo abre en otra pestaña. Desde una lectura privada, la pestaña nueva también es privada."),
    ]),
    ("Vídeo", [
        ("pausa", "Pausar los vídeos", "Menú de una página con la acción Pausar vídeos",
         "En la página, abre **Menú → Pausar vídeos**. Bruma solicita una sola pausa a los vídeos activos del documento principal. Para continuar, usa los controles del sitio.",
         "Los reproductores incrustados en otros marcos pueden requerir sus propios controles. La acción deja intactas las demás pestañas y aplicaciones. Abrir el lector permite que el vídeo continúe en silencio."),
        ("pistas", "Elegir subtítulos", "Pistas en español e inglés disponibles en el vídeo",
         "Deja un solo vídeo a la vista. Si ocupa la pantalla completa, sal de ella. Abre **Menú → Subtítulos del vídeo** y elige el idioma.",
         "Bruma consulta las pistas cuando tú lo pides. Al elegir una, el sitio puede descargar el texto. El navegador no graba ni transcribe la pista de audio."),
        ("subtitulos", "Cambiar de idioma o deshacer", "Una pista de subtítulos en español durante la reproducción",
         "Vuelve a **Subtítulos del vídeo**. La pista elegida aparece **En uso**. Selecciona otra o toca **Deshacer mi selección** para recuperar el ajuste anterior cuando siga disponible.",
         "Si falla una pista, pulsa **Reintentar**. Algunos sitios solo muestran subtítulos desde su propio reproductor."),
        ("comprobado", "Comprobar el silencio", "Silencio nativo y protección de la página confirmados",
         "Entra en **Menú → Silencio permanente** y pulsa **Comprobar ahora**. Aquí, **Silencio nativo** muestra **2 de 2** porque hay dos páginas cargadas, el artículo y el vídeo.",
         "**Protección de página** muestra **1 de 1** porque solo la página del vídeo está activa. Bruma volverá a comprobar el artículo cuando regreses a esa pestaña."),
        ("reproduccion", "Cómo se probó el audio", "Página local de ensayo con vídeo y reproductores en movimiento",
         "En emuladores Android reproducimos tonos conocidos con y sin protección. También giramos la pantalla, abrimos el lector sobre un vídeo y lo pusimos en pausa mientras sonaba otra aplicación.",
         "Las mediciones cubren salidas virtuales. El resultado en altavoces y auriculares físicos requiere pruebas en esos equipos."),
    ]),
    ("Navegación", [
        ("inicio", "Instalar o actualizar", "Pantalla de inicio de Bruma con el buscador y los accesos rápidos",
         "Abre **Bruma-1.5.0-prueba.apk** en Archivos. Si ya usas **Bruma 1.4 · Prueba** con la misma firma, acepta la actualización sin desinstalar. La edición de distribución mantiene sus datos por separado.",
         "En **Bruma 1.5 · Prueba**, toca la barra blanca para buscar o escribir una dirección. Puedes cambiar el buscador en **Menú → Ajustes → Buscador**."),
        ("barra", "Detener una carga y volver", "Barra de dirección con el escudo del sitio y el botón de recarga",
         "Toca la dirección para editarla o mantenla pulsada para copiarla. Usa el botón de la derecha para recargar o detener una carga. En privado verás la palabra **Privada**.",
         "Si un sitio ofrece un archivo, puedes cancelar la descarga. Si la carga queda pendiente, pulsa **Detener y volver** para recuperar la página anterior cuando esté disponible."),
        ("pestanas", "Cambiar de pestaña", "Selector de pestañas normales de Bruma",
         "Pulsa el botón numerado de la barra inferior para cambiar de pestaña. Si tocas **Inicio** desde una página, puedes volver con **Atrás**.",
         "En **Menú → Ajustes**, **Restaurar pestañas** permite recuperar direcciones normales al iniciar. **Guardar historial** controla las visitas y las sugerencias por separado."),
        ("webview-antiguo", "Si aparece «Actualizar WebView»", "Carga detenida porque el proveedor no admite el silencio nativo",
         "Bruma detiene la carga si falta la protección necesaria. Actualiza **Android System WebView** y, si corresponde, **Chrome**. Cierra y abre Bruma. Pulsa **Reintentar**.",
         "Puedes consultar el proveedor en **Menú → Ajustes → Acerca de Bruma**. La versión de Android por sí sola no asegura la compatibilidad."),
    ]),
    ("Privacidad", [
        ("proteccion", "Ajustar la protección del sitio", "Opciones de bloqueo de anuncios y rastreadores",
         "Toca el **escudo** junto a la dirección. Puedes cambiar **Bloquear anuncios** y **Bloquear rastreadores** por separado. La página se recarga y el silencio sigue activo.",
         "En Inicio, abre **Protección** para ver los totales. Si una solicitud coincide con ambas categorías, se cuenta una sola vez como rastreo."),
        ("listas", "Actualizar los filtros", "Las tres listas de filtros incluidas en Bruma",
         "En **Escudo → Listas de filtros**, elige una y pulsa **Actualizar esta lista**. Con **Actualizar todas** se revisan las tres.",
         "Con la revisión automática activada, Bruma comprueba los plazos al abrir o volver a la aplicación. Si falla una descarga, conserva la última copia válida."),
        ("limpieza", "Cerrar una sesión privada", "Estado de los perfiles que esperan una comprobación de limpieza",
         "Entra con **Menú → Privada**. Al cerrar la última pestaña privada, Bruma descarta las excepciones y los contadores de esa sesión y solicita borrar los datos de sitios del perfil.",
         "En **Menú → Ajustes → Limpieza privada** puedes revisar si queda un perfil pendiente. Android puede conservarlo hasta el siguiente inicio. Los favoritos, las descargas y lo que compartas pueden permanecer."),
        ("borrado", "Borrar datos de navegación", "Aviso de confirmación del borrado con los datos que se conservan",
         "En **Menú → Ajustes → Borrar datos de navegación** puedes cerrar las pestañas y eliminar el historial, las cookies, los datos de sitios y las excepciones. Se conservan favoritos, accesos rápidos, descargas y contadores.",
         "Espera mientras aparece **Preparando borrado**. Una vez guardada la solicitud, Bruma puede retomarla si se cierra la aplicación. Si aparece un error, pulsa **Reintentar borrado**."),
    ]),
]


def uri(file):
    if not file.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError("Captura inválida · "+file.name)
    return 'data:image/png;base64,'+b64encode(file.read_bytes()).decode()


def paragraph(text):
    return '<p>'+re.sub(r'\*\*([^*]+)\*\*', r'<strong>\1</strong>', escape(text))+'</p>'


def assemble():
    template = (ROOT/'tools/guia.html').read_text(encoding='utf-8')
    licence = (ASSETS/'assets/manrope-license.txt').read_text()
    if '-->' in licence:
        raise ValueError('Licencia no compatible con el documento')
    menu, sections, images = [], [], []
    for group, (name, topics) in enumerate(SECTIONS):
        menu.append(f'<button type="button" aria-pressed="{str(group==0).lower()}" aria-controls="g{group}">{escape(name)}</button>')
        body = []
        for i, (key, title, alt, first, second) in enumerate(topics):
            active = group == i == 0
            body.append(f'<section id="{key}"><button type="button" aria-controls="t-{key}" aria-expanded="{str(active).lower()}">'
                        f'<span>{i+1:02d}</span>{escape(title)}</button>'
                        f'<div class="detail" id="t-{key}">{paragraph(first)}{paragraph(second)}</div></section>')
            images.append(f'<img src="{uri(DATA/(key+".png"))}" alt="{escape(alt)}"'
                          +('' if active else ' hidden')+'>')
        sections.append(f'<div class="group" id="g{group}"><h2>{escape(name)}</h2>'+''.join(body)+'</div>')
    font = b64encode((ASSETS/'res/font/manrope.ttf').read_bytes()).decode()
    return (template.replace('@@TOPICS@@','\n'.join(sections)).replace('@@MENUS@@',''.join(menu))
            .replace('@@IMAGES@@','\n'.join(images)).replace('@@FONT@@',font)
            .replace('@@VERSION@@',VERSION).replace('@@LICENSE@@',licence))


if __name__ == '__main__':
    (ROOT/'Guia.html').write_text(assemble(),encoding='utf-8')
    print('Guía generada con', sum(len(group) for name, group in SECTIONS), 'pantallas de la edición', VERSION)
