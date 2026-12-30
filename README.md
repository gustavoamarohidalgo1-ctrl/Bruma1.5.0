# Bruma 1.5.0 para Android

**Bruma mantiene en silencio las páginas web.** Puedes leer un artículo sin distracciones, ver un vídeo con subtítulos o ponerlo en pausa mientras escuchas otra aplicación. El navegador deja intacto el volumen del teléfono. El silencio permanece activo en todas las pestañas.

**[Descargar Bruma 1.5.0 para Android · APK de prueba, 12,3 MiB](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/Bruma-1.5.0-prueba.apk)**

Android 8 o posterior con WebView compatible · Compilación 9 · [Archivos de la versión](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/tag/v1.5.0)

[Guía ilustrada](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/Bruma-1.5.0-guia.html) · [Vídeo sin audio de 57 segundos](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/Bruma-1.5.0-recorrido.mp4) · [Instalación](#instalación-y-actualización) · [Compilación](#proyecto) · [Pruebas y límites](VERIFICACION.md)

<p align="center">
  <img src="pruebas/1.5.0/lectura.png" alt="El relato La otra orilla en modo de lectura" width="30%">
  <img src="pruebas/1.5.0/aspecto.png" alt="Tamaño de letra, tipografía y colores del lector" width="30%">
  <img src="pruebas/1.5.0/subtitulos.png" alt="Vídeo local en movimiento con subtítulos en español" width="30%">
</p>

## Novedades

- **Modo de lectura.** Lee el texto en una vista nativa. Puedes cambiar el tamaño, la tipografía y el fondo, buscar una frase y saltar a un apartado. Al salir vuelves a la misma página.
- **Pausar vídeos.** Puedes detener el movimiento de los vídeos de la página sin tocar el reproductor de otra aplicación. Para reanudar, usa los controles de la web.
- **Memoria.** Los menús y el lector reutilizan las variantes de letra por grosor. Cada vista conserva su propio texto y tamaño. En artículos largos el lector prepara las filas visibles a medida que avanzas.
- **Accesibilidad.** El teclado permanece en el panel que has abierto. El índice y los enlaces también están disponibles como lista. Con letra grande, las acciones se distribuyen en filas.
- **Privacidad.** El lector funciona en el dispositivo y solo cuando lo pides. Los cambios de aspecto hechos en una lectura privada se descartan al salir. Bruma no añade permisos.

## Instalación y actualización

La **compilación 9** mantiene por separado la edición de prueba (`app.bruma.browser.prueba`) y la de distribución (`app.bruma.browser`). Cada una tiene su propio almacenamiento.

El [APK de prueba](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/Bruma-1.5.0-prueba.apk) es el archivo que puedes instalar. El [ZIP de fuentes](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/Bruma-1.5.0-fuentes.zip) incluye el proyecto y las pruebas. Puedes verificar ambos con las [huellas SHA-256](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/SHA256SUMS.txt).

1. Abre `Bruma-1.5.0-prueba.apk` en Archivos. Si ya tienes **Bruma 1.4 · Prueba** con la misma firma, acepta la actualización sin desinstalar. Si tienes la edición de distribución, aparecerá **Bruma 1.5 · Prueba** como una aplicación independiente. La actualización de la edición de distribución requiere la firma original.
2. Pulsa **Buscar o escribir URL**. Google es el buscador inicial. En **Menú → Ajustes → Buscador** también puedes elegir Brave Search, DuckDuckGo o Bing.
3. Para recibir los enlaces compatibles de otras aplicaciones, usa **Menú → Ajustes → Navegador predeterminado**. Android te pedirá que confirmes la elección. Algunas aplicaciones siguen usando sus propios navegadores.

**Requisitos.** El paquete admite Android 8.0 o posterior. Bruma utiliza Chromium a través del proveedor Android System WebView instalado en el teléfono. El proveedor debe admitir tanto el silencio nativo como la protección al inicio de cada documento. Si no están disponibles, Bruma impide cargar páginas. Si aparece **Actualizar WebView**, actualiza Android System WebView y, cuando corresponda, Chrome. Cierra y vuelve a abrir Bruma. Puedes ver el proveedor en **Menú → Ajustes → Acerca de Bruma**.

## Leer un artículo

1. Abre un artículo y elige **Menú → Modo de lectura**. Arriba aparecen el dominio, el idioma si la página lo declara y el título. La vista separa párrafos, títulos, citas y listas del resto de la página.
2. Toca **Aa** para ajustar el tamaño entre 16 y 26, elegir **Serif** o **Manrope** y alternar entre **Noche** y **Papel**. También se aplica la escala de texto de Android. En una pestaña normal, Bruma recuerda estas tres preferencias.
3. Abre **Índice y enlaces** para ir a un apartado o volver al principio. Al tocar un enlace, revisa el dominio y la dirección completa. Para abrirlo confirma **Abrir enlace**. Se abre otra pestaña del mismo modo, normal o privado.
4. La lupa busca dentro del artículo sin enviar la consulta a un buscador. Las flechas recorren hasta 500 coincidencias. El signo **+** indica que hay más. La consulta admite hasta 128 unidades UTF-16.
5. Pulsa **Atrás** para cerrar un panel o la búsqueda. Con **Volver a la página** regresas al documento sin recargarlo. Mientras siga abierto el mismo documento, Bruma puede recordar la posición en el artículo. La posición no se restaura desde el disco.

El lector trabaja con una copia temporal de texto del documento principal. La vista nativa recibe texto y direcciones de enlaces. Bruma conserva una sola vista web y no añade el texto del artículo ni las búsquedas locales al historial. La web original sigue abierta y puede cambiar, cargar recursos o reproducir vídeo en silencio. Cierra y abre el lector para ver el texto nuevo.

En portadas con varias noticias, páginas muy extensas o con avisos pendientes, Bruma puede pedir que abras un artículo concreto o sigas leyendo en el sitio. El formato puede omitir elementos como imágenes, tablas, formularios, contenido oculto y marcos. Para consultar el original, vuelve a la página.

## Pausar el movimiento

Abre **Menú → Pausar vídeos**. La acción se aplica una sola vez a los vídeos HTML activos del documento principal. Mantiene la posición y la selección de subtítulos del reproductor cuando el sitio las respeta. No alcanza reproductores de marcos, elementos de solo audio ni otras pestañas o aplicaciones. Algunas webs vuelven a iniciar sus vídeos por su cuenta. En esos casos, usa sus controles. Abrir el lector por sí solo deja que el vídeo siga avanzando.

## Ver un vídeo con subtítulos

1. Deja un vídeo visible y abre **Menú → Subtítulos del vídeo**. Para elegir una pista en pantalla completa, sal primero a la vista del navegador.
2. Si hay varias, elige el idioma o una pista con sonidos descritos. Una pista marcada **En uso** ya está activa. El sitio puede descargar el archivo de texto al elegirlo.
3. Vuelve a abrir el mismo menú y pulsa **Deshacer mi selección** para restaurar el estado anterior, siempre que el reproductor conserve el vídeo y sus pistas.

La consulta se realiza al pulsar **Subtítulos del vídeo** y se limita a un vídeo visible del documento principal. Bruma utiliza las pistas existentes de subtítulos y de texto descriptivo. No graba, transcribe, traduce ni envía el vídeo a un servicio externo. El menú recibe etiquetas breves de idioma y estado. El texto de los subtítulos se queda en el reproductor.

Si hay varios vídeos a la vista, desplázate hasta dejar uno solo. Si el sitio cambia de vídeo, vuelve a elegir. En emisiones en directo sin texto preparado, reproductores personalizados o vídeos incrustados en otros marcos, usa los controles del sitio cuando estén disponibles.

Para practicar sin depender de una web externa, las fuentes incluyen **Una noche en el lago**, un vídeo local sin audio con dos pistas WebVTT, y el relato **La otra orilla**. Ambos están enlazados entre sí. El [ensayo en un teléfono](VERIFICACION.md#comprobación-manual-en-un-teléfono) explica cómo abrirlos con Python y una conexión USB. El vídeo de ejemplo y las herramientas de medición quedan fuera del APK.

## Silencio permanente

Abre una página y elige **Menú → Silencio permanente → Comprobar ahora**. Si es la única página cargada y está lista, ambas filas indicarán **1 de 1**. La fila nativa incluye todas las vistas cargadas. La comprobación del documento cuenta las páginas activas que pueden responder. Se informa aparte de las vistas en pausa o con error. Al regresar, Bruma vuelve a comprobar las páginas que estaban en pausa.

| Indicador | Qué comprueba Bruma |
| --- | --- |
| **Silencio nativo** | Al crear cada vista, Bruma activa [el silencio de AndroidX WebKit](https://developer.android.com/reference/androidx/webkit/WebViewCompat#setAudioMuted(android.webkit.WebView,boolean)) y confirma el estado antes de cargar una dirección o restaurar una sesión. |
| **Protección de página** | Una segunda protección local se instala [al comienzo de cada documento](https://developer.android.com/reference/androidx/webkit/WebViewCompat#addDocumentStartJavaScript(android.webkit.WebView,java.lang.String,java.util.Set%3Cjava.lang.String%3E)). El navegador comprueba la instalación en el documento principal tras cargarlo. |
| **Correcciones detectadas** | Si se pierde una configuración, Bruma vuelve a aplicarla y comprueba el resultado. El contador describe ajustes reparados en las pestañas cargadas. No mide sonidos emitidos. |
| **Carga detenida** | Si no puede confirmar el silencio nativo, Bruma impide la carga. Si falla la protección de la página, cierra la vista. Puedes reintentar la navegación. Si persiste el error, actualiza WebView. |

La protección local fija a cero el volumen de los reproductores web y bloquea la salida de Web Audio hacia los altavoces. También limita la síntesis de voz de la página, la vibración, el cambio de salida y la reproducción remota. El silencio permanece activo en privado, en pantalla completa y aunque desactives los filtros de anuncios y rastreadores. Algunos reproductores pueden mostrar controles de sonido sin efecto o dejar de funcionar si exigen audio.

Mientras Bruma está visible revisa las vistas cargadas cada segundo. Repite la comprobación en cambios de pestaña, de foco, de pantalla completa y de salida de audio. Si el documento principal ya cargado no responde a la verificación en 12 segundos mientras está activo, se cierra la vista. Un aviso atrasado de una página anterior se descarta.

Bruma no modifica el volumen del teléfono ni solicita acceso al micrófono. Los avisos del sistema, el teclado, la accesibilidad y las demás aplicaciones conservan sus propios ajustes. El panel informa de las protecciones activas. No graba ni escucha el entorno. Las pruebas en emuladores no certifican cada página, modelo de teléfono o dispositivo Bluetooth.

## Anuncios, rastreadores y ventanas

Abre el **escudo** junto a la dirección. Cada dominio dispone de dos controles independientes.

| Control | Qué hace |
| --- | --- |
| **Bloquear anuncios** | Usa EasyList y EasyList Spanish para interceptar solicitudes y ocultar elementos de publicidad. |
| **Bloquear rastreadores** | Usa EasyPrivacy para interceptar solicitudes de seguimiento. |

Un cambio recarga la página y mantiene el silencio. Las excepciones normales se guardan por dominio. Las privadas duran hasta cerrar la última pestaña privada. Si vienes de 1.0.1, una excepción anterior sigue permitiendo anuncios y el bloqueo de rastreadores queda activado. En **Excepciones por sitio** puedes restablecer la protección.

Los enlaces HTTP y HTTPS que el usuario pulsa para abrir otra ventana pueden convertirse en pestañas nuevas protegidas. Bruma rechaza las ventanas de scripts sin enlace válido, las de fondo y las aperturas repetidas de forma inmediata. No entrega el control de una vista adicional al sitio.

Bruma observa elementos nuevos y cambios de clase o identificador en el documento visible. Revisa las páginas grandes por lotes. El filtrado tiene límites. Los anuncios incrustados en el mismo flujo de vídeo, parte de la publicidad nativa, los marcos y las solicitudes que WebView no expone pueden escapar a las reglas. No se garantiza eliminar toda la publicidad de YouTube ni de otros sitios.

### Listas independientes

Abre **Escudo → Listas de filtros**. Toca una lista y **Actualizar esta lista**, o usa **Actualizar todas**. Puedes desactivar la comprobación automática.

| Lista | Frecuencia automática | Fuente |
| --- | --- | --- |
| EasyList | Cada 4 días | [easylist.to](https://easylist.to/easylist/easylist.txt) |
| EasyList Spanish | Cada día | [Adblock Plus](https://easylist-downloads.adblockplus.org/easylistspanish.txt) |
| EasyPrivacy | Cada 4 días | [easylist.to](https://easylist.to/easylist/easyprivacy.txt) |

Bruma comprueba los plazos al arrancar o volver a la aplicación. Las solicitudes de actualización por HTTPS no incluyen el historial de navegación. Los servidores reciben la petición de descarga. Cada fuente tiene su propia fecha de revisión y su copia local. Una fuente lenta no retrasa la descarga de las demás. Se compila una lista por vez para limitar el uso de memoria. Si una revisión automática falla, se conserva la versión activa y se espera al menos seis horas antes de otro intento automático.

La app incluye reglas precompiladas para funcionar sin conexión. Antes de instalar una actualización valida el formato, el tamaño, el nombre, la versión y ejemplos de bloqueo y de navegación permitida. Una suma SHA-256 comprueba la integridad de la copia local. Bruma comprueba que el archivo temporal contenga los mismos datos aceptados por el motor antes de reemplazar la copia anterior. Si falla el reemplazo, intenta restaurar la versión previa. Si al iniciar se encuentra una copia dañada, se recupera la lista incluida en el APK.

### Cómo leer los contadores

- El escudo muestra la carga actual. **Dominios bloqueados** detalla hasta 40 dominios y se descarta al cambiar de página. El contador sigue sumando solicitudes aunque se alcance ese límite.
- En el inicio, **Protección → Cómo se cuentan los bloqueos** muestra los totales y la parte procedente de tareas web de fondo. Si una solicitud coincide con ambas categorías, se cuenta una sola vez como rastreo. Las ventanas rechazadas tienen su propio contador. Ocultar un elemento mediante estilos no suma una solicitud.
- Las cifras antiguas no se vuelven a clasificar. Las solicitudes de 1.0.1 se conservan como total anterior sin desglose. Puedes borrar los totales normales desde **Reiniciar contadores**. Los datos privados nunca se incorporan a esos totales.

## Navegación y privacidad

- Cuando una petición deja la página anterior abierta, Bruma aprovecha el aviso de WebView si está disponible. Si el proveedor no avisa, usa **Detener y volver** o el botón para detener la carga. Una descarga cancelada no se guarda como pestaña pendiente.
- Se admiten hasta 48 pestañas en total. Se conservan hasta doce miniaturas normales en memoria y se pueden descartar si Android necesita espacio. Se mantienen hasta cuatro vistas web cargadas. Al suspender otra, Bruma intenta conservar su navegación en memoria con un límite de tamaño. Tras cerrar el proceso restaura las direcciones normales, la selección, el estado de inicio y el modo de escritorio según **Restaurar pestañas**. No se garantiza recuperar formularios, sesiones caducadas ni el historial completo de cada vista. Con 48 pestañas, un enlace externo pide permiso antes de sustituir la actual.
- **Guardar historial** y **Restaurar pestañas** son ajustes diferentes. Desactivar el historial evita visitas y sugerencias nuevas. Las visitas anteriores se conservan hasta que las borres. El historial admite hasta 1.000 direcciones. Dentro de una misma página, se esperan 450 ms antes de anotar una ruta nueva que siga visible. Cambiar solo los parámetros o el fragmento actualiza la dirección de la pestaña. Las sugerencias usan datos locales. Una búsqueda se envía al proveedor elegido al confirmarla.
- Las pestañas privadas comparten un perfil independiente. Requieren un proveedor compatible con múltiples perfiles. Sus direcciones no entran en el historial ni en la restauración y sus miniaturas no se capturan. El navegador descarta las excepciones y los contadores de esa sesión al cerrar la última pestaña.
- **Menú → Ajustes → Limpieza privada** muestra si quedan perfiles pendientes. Bruma pide borrar los datos web, comprueba las cookies y el almacenamiento que permite enumerar WebView e intenta retirar el perfil. Algunos proveedores conservan un perfil cargado hasta el siguiente inicio del proceso. Bruma lo vuelve a buscar sin volver a usar ese perfil para navegar. La comprobación es lógica y no acredita el borrado físico del almacenamiento.
- En proveedores que carecen del borrado completo de WebView, Bruma también revisa las cachés y los procesos web en segundo plano de cada sitio que WebView enumera. Para hacerlo usa documentos locales aislados de la red. Si no puede confirmar la limpieza, informa que queda pendiente.
- **Menú → Ajustes → Borrar datos de navegación** cierra las pestañas y elimina el historial, las direcciones guardadas para restaurar, las excepciones y los datos de sitios. Espera mientras aparece **Preparando borrado**. Una vez guardada la solicitud, la navegación queda bloqueada hasta que termine el borrado, incluso si Android cierra el proceso. Si aparece un error, pulsa **Reintentar borrado**. Se conservan favoritos, accesos rápidos, descargas y contadores normales.
- El modo privado no oculta el tráfico a los sitios ni al operador de red. Lo que guardes en favoritos, descargues, copies o compartas puede permanecer fuera de la sesión. La app no incorpora servicios propios de analítica, cuentas ni sincronización.
- Se bloquean las cookies de terceros, el acceso web a cámara, micrófono y ubicación, y los enlaces que intentan abrir reproductores externos. Algunos sitios dependen de estas funciones. Al escribir un dominio sin esquema se usa HTTPS. Las páginas HTTP se marcan en coral. Las descargas se confirman y pasan al gestor de Android sin copiar las cookies de navegación.

## Resultados de la versión

En seis configuraciones de emulador se completaron 486 ejecuciones funcionales y 1.296 comprobaciones de interfaz. En Android 15, 16 y 17 también se realizaron 54 recorridos de lectura con vídeo. El [informe técnico](VERIFICACION.md) explica cómo se contrastaron las señales de audio y qué falta por probar con teléfonos y auriculares físicos.

Para comparar las mediciones por sistema, [descarga los resultados](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/Bruma-1.5.0-resultados.zip), descomprime el ZIP y abre `Resultados.html`. Mantén los archivos JSON en la misma carpeta. Si ya tienes el proyecto, puedes abrir la [guía](Guia.html) y los [resultados](pruebas/1.5.0/Resultados.html) sin conexión.

## Proyecto

Clona el repositorio o descomprime las fuentes y abre en Android Studio la carpeta que contiene `settings.gradle.kts`. Para usar la terminal, sitúate en esa misma carpeta.

Se utilizó JDK 21, Android SDK 36, Gradle 8.13, Android Gradle Plugin 8.10.1 y Kotlin 2.2.10. La configuración compila para Java 17. Están incluidos los binarios de filtrado para arm64-v8a, armeabi-v7a y x86_64, las reglas compiladas y sus fuentes. Para la compilación normal no hace falta instalar Rust ni el NDK.

Para ejecutar las pruebas locales, el análisis de Android y la compilación de prueba, usa el siguiente comando. En Windows sustituye `./gradlew` por `.\gradlew.bat`.

```sh
./gradlew testDebugUnitTest testPruebaUnitTest testReleaseUnitTest lintDebug lintPrueba lintRelease assemblePrueba
```

| Variante | Identificador | Salida dentro de `app/build/outputs/apk/` |
| --- | --- | --- |
| `prueba` | `app.bruma.browser.prueba` | `prueba/app-prueba.apk` optimizado y firmado con la clave de desarrollo |
| `debug` | `app.bruma.browser.debug` | `debug/app-debug.apk` para instrumentación |
| `release` | `app.bruma.browser` | `release/app-release.apk` con la firma configurada o `release/app-release-unsigned.apk` sin ella |

**Para reproducir la compilación verificada**, extrae el [ZIP de fuentes de la versión 1.5.0](https://github.com/gustavoamarohidalgo1-ctrl/Bruma1.5.0/releases/download/v1.5.0/Bruma-1.5.0-fuentes.zip) fuera de cualquier repositorio Git. Al compilar un clon, Gradle incluye el identificador del commit en `META-INF/version-control-info.textproto`. Este dato cambia la huella del contenido que comprueba el verificador de distribución. La firma de prueba también depende de la clave local. El [informe de reconstrucción](VERIFICACION.md#dos-reconstrucciones-locales) detalla qué se comparó.

Para una actualización de distribución usa `./gradlew assembleRelease` en el entorno que conserva la clave original. Protege `.private/bruma.jks` y `.private/firma.properties`. Una firma nueva no permite actualizar la instalación anterior. Comprueba la identidad con `python3 tools/verificar_apk.py --distribucion nueva.apk --anterior anterior.apk` y consulta la [verificación](VERIFICACION.md). Las fuentes excluyen claves y contraseñas.

### Recompilar el motor

El componente de filtrado en Rust conserva la versión interna 1.2.0. Sus tres bibliotecas nativas son idénticas a las de la entrega anterior. La versión de la aplicación Android es 1.5.0, compilación 9.

El puente JNI está en `native/src/lib.rs`. Para regenerar las bibliotecas, usa Rust con Cargo y el NDK r30, define `ANDROID_NDK_HOME` y ejecuta desde la raíz del proyecto lo siguiente.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
bash tools/native.sh
python3 tools/creditos.py
./gradlew assembleRelease
```

Las versiones están fijadas en `native/Cargo.lock`. Los textos originales están en `filters/`. Las atribuciones se incluyen en **Ajustes → Acerca de Bruma → Créditos y licencias** y en `app/src/main/assets/`. Se utiliza [adblock 0.14.0](https://crates.io/crates/adblock/0.14.0) bajo MPL 2.0, [las listas de The EasyList authors](https://easylist.to/pages/licence.html) bajo CC BY-SA 3.0 y Manrope bajo SIL OFL. Las listas compiladas conservan su licencia.

El [resumen por versión de Android](pruebas/1.5.0/Resultados.html) permite comparar la lectura, la pausa, la salida virtual, los subtítulos y el guardado. El [informe de verificación](VERIFICACION.md) describe cómo repetir las pruebas de audio, almacenamiento, actualización y compatibilidad. Para contrastar las mediciones y el instalador sin conexión, ejecuta `python3 tools/revisar_pruebas.py ../Bruma-1.5.0-prueba.apk` desde la carpeta `Bruma-1.5.0-fuentes`. La verificación de firma y recursos del APK usa el SDK de Android y se ejecuta con `python3 tools/verificar_apk.py --prueba ../Bruma-1.5.0-prueba.apk`.
