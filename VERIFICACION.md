# Verificación de Bruma 1.5.0 para Android

**Compilación 9 · APK de prueba instalable · Distribución pendiente de firma y validación física**

[Resultados por sistema](pruebas/1.5.0/Resultados.html) · [Guía ilustrada](Guia.html) · [Proyecto](README.md)

## Qué se midió

Comprobamos si la página permanece en silencio al abrir un artículo, girar la pantalla, volver al sitio y pausar el vídeo. Observamos también si otra aplicación pierde el audio, el volumen o el control de la reproducción. Los ensayos se realizaron en emuladores ARM64. La captura corresponde a la salida virtual de Android y carece de información acústica del entorno.

| Edición | Paquete | Uso |
| --- | --- | --- |
| [Prueba](pruebas/1.5.0/apk.json) | `app.bruma.browser.prueba` | APK optimizado, firmado con la identidad de desarrollo que se usó para 1.4.0. Actualización real de la edición de prueba y mediciones de la interfaz pública. |
| Diagnóstico | `app.bruma.browser.debug` | Instrumentación, fallos provocados, controles positivos, pruebas de memoria de sesión, actualización de filtros y revisión de la interfaz. |
| [Distribución](pruebas/1.5.0/sin-firmar.json) | `app.bruma.browser` | Paquete optimizado sin firmar. La migración se ensayó en una [copia de laboratorio](pruebas/1.5.0/apk-laboratorio.json) firmada con un certificado temporal. |

El instalador de prueba ocupa 12 925 455 bytes, 20 159 más que 1.4.0 (0,16 %). Su SHA-256 es `bffa5da737eaa6e88aa828e0cd647129d48d108ba786c4f4264b374942446681`. La huella del archivo sin firmar es `1e5153b5647d9df3457cf002e1431196b8dd22b26db333f114b4814bad217078`. El contenido por entrada de este último coincide con el de la copia de laboratorio tras excluir los archivos de firma.

La identidad de distribución de referencia corresponde a 1.3.1, código 7. El proyecto carece de esa clave privada. El verificador de distribución rechazó el certificado de laboratorio y se conservó separada la firma de prueba. No se ha publicado una actualización ni se ha ensayado la firma original en teléfonos.

## Compilación y revisión

- El [registro de compilación](pruebas/1.5.0/compilacion.json) identifica 93 entradas, incluidos los scripts de Gradle. Se usaron openjdk 21.0.13.0.3 2026-10-24, Gradle 8.13, Android Gradle Plugin 8.10.1 y Kotlin 2.2.10. Las mismas 25 pruebas unitarias pasaron en cada una de las tres variantes. Lint terminó sin incidencias en las tres.
- En Rust pasaron 5 pruebas, la comprobación de formato y Clippy. Con NDK 30.0.16248370 reconstruimos las bibliotecas ARM de 32 y 64 bits y x86 de 64 bits. Sus huellas y las de los tres conjuntos de reglas coinciden con las incluidas y con el registro de 1.3.1. También coincidieron los textos de licencia, los créditos y las versiones de las reglas.
- Pasaron 56 pruebas de las herramientas en Python, 8 de subtítulos en Node y, en Chromium sin conexión, 10 del lector y la pausa, 3 del ejemplo local, 4 de la guía y 4 del informe. El verificador coteja los nombres de las pruebas de Python y Node y las huellas de los archivos donde se definieron. El ejemplo usa un vídeo H.264 de 36 segundos sin pista de audio, distinto de los patrones con señal de las mediciones.
- Se comprobaron las firmas v2 de prueba y laboratorio, los permisos, la alineación ZIP y la de los segmentos ELF a 16 KiB. El único permiso de plataforma solicitado es `INTERNET`. Además figura el permiso interno de receptores de AndroidX. El código DEX optimizado contiene una escritura de silencio nativo con valor verdadero y dos comprobaciones. En los puntos inspeccionados no aparecen llamadas al control del volumen del sistema, a la solicitud de foco ni a un puente Java para la página.
- Las huellas de `Silence.kt` y `silence.js` coinciden con las de 1.3.1. La lectura y la pausa son acciones separadas que requieren una petición del usuario. La revisión del código compilado complementa las mediciones en ejecución.

### Dos reconstrucciones locales

En dos directorios temporales distintos se copiaron solo los archivos necesarios para Gradle. Se desactivaron el acceso de Gradle a la red y sus cachés de configuración y de resultados. Se conservaron las dependencias locales. Cada ejecución completó 194 tareas, las pruebas unitarias y Lint. El [registro](pruebas/1.5.0/reconstruccion.json) compara las entradas descomprimidas de los cuatro APK, incluidos los de diagnóstico e instrumentación.

El paquete sin firmar fue idéntico byte a byte en las dos reconstrucciones. En el paquete de prueba coincidieron las 63 entradas y la firma se validó con el mismo certificado. Las diferencias de 2 621 y 2 614 bytes se limitaron a `sdkDependencyData.pb`, un bloque de 2 633 bytes. El informe de dependencias anterior al empaquetado coincidió. Para identificar el archivo entregado se usa siempre su huella completa.

## Sistemas y pruebas funcionales

| Android | Proveedor WebView | Memoria o alcance | Retorno | Pruebas | Interfaz |
| --- | --- | --- | --- | --- | --- |
| [11-actualizado](pruebas/1.5.0/android-11-actualizado.json) | com.android.webview, 145.0.7632.218 | Complementario | Manual | 81 | 216 |
| [15](pruebas/1.5.0/android-15.json) | com.android.webview, 124.0.6367.219 | 4 KiB | Manual | 81 | 216 |
| [16](pruebas/1.5.0/android-16.json) | com.google.android.webview, 133.0.6943.137 | 16 KiB | Manual | 81 | 216 |
| [17](pruebas/1.5.0/android-17.json) | com.google.android.webview, 149.0.7827.5 | 4 KiB | Automático | 81 | 216 |
| [17-google](pruebas/1.5.0/android-17-google.json) | com.google.android.webview, 145.0.7632.218 | Complementario | Manual | 81 | 216 |
| [17-aosp](pruebas/1.5.0/android-17-aosp.json) | com.android.webview, 145.0.7632.218 | Complementario | Manual | 81 | 216 |

Son 486 ejecuciones de la misma batería de 81 pruebas en seis configuraciones y 1 296 revisiones de interfaz. Se revisaron 18 pantallas en vertical y horizontal con escalas de texto de 1, 1,5 y 2. En el formato de teléfono, los anchos efectivos fueron 384 y 320 dp en vertical, 853 y 640 dp en horizontal. Se repitió el recorrido en una ventana de 800 × 1280 dp y su giro. La actividad informó el ancho y la escala de cada pantalla. Se comprobaron el recorte y la abreviación de los textos, salvo la dirección editable, y el tamaño, el sonido y la vibración de los controles nativos visibles. Las medidas de tableta se simularon en el mismo emulador. Las dos configuraciones complementarias de Android 17 y la de Android 11 actualizado cubren la batería funcional y la interfaz. En Android 11 se probó además la recuperación del navegador tras actualizar el proveedor.

En la primera medición de tableta en Android 11 la actividad informó 768 dp, con 18 pantallas sin incidencias. Se conserva ese recorrido en `extra_portrait_768` y se excluye del recuento. Para medir los mismos 800 y 1280 dp que en los otros sistemas, la herramienta redujo temporalmente la densidad del emulador de 360 a 320 ppp y usó 1600 × 2560 píxeles. Después del ensayo se comprobó la restauración de la configuración inicial.

**Incidencia en Android 17 con WebView 145 de AOSP.** En la primera pasada falló una de las 81 pruebas. El caso de ventanas y redirecciones agotó los 15 segundos al abrir la página inicial `/start`, antes de solicitar otra pestaña. Tras verificar el acceso local por `10.0.2.2`, pasó seis veces por separado y se repitió la batería completa con el mismo límite. El [registro AOSP](pruebas/1.5.0/android-17-aosp.json) conserva el fallo y las seis ejecuciones. La tabla cuenta solo las baterías completas que pasaron. No se pudo confirmar la causa del primer fallo.

El retorno automático corresponde al proveedor que avisa de una navegación terminada sin sustituir la página. En los demás se probó **Detener y volver**. Se conservaron la página anterior y sus contadores. También se comprobó el cierre de una vista sin protección de documento, el rechazo de una confirmación tardía y el reintento protegido.

En [Android 11](pruebas/1.5.0/android-11.json) con com.android.webview, 83.0.4103.120 faltaba la protección necesaria. Bruma rechazó los dos intentos, ofreció **Reintentar** e **Ir al inicio** y mostró **Actualizar WebView**. El servidor recibió 0 peticiones del navegador y la comprobación independiente de conectividad devolvió 200. La instalación desde Android 8 no implica que cualquier versión de WebView sea compatible.

**[Tras actualizar WebView en Android 11](pruebas/1.5.0/android-11-actualizado.json)**, la misma instalación de Bruma volvió a navegar. En ese emulador se actualizó el proveedor AOSP a 145.0.7632.218 sin reinstalar el navegador. Comprobamos la huella del APK y las marcas de instalación y actualización de Android antes y después. El lector abrió *La otra orilla* en cada perfil, buscó «vela» y pasó del primer resultado al segundo. Cada perfil pidió el artículo una sola vez. El panel mostró una vista nativa de una en la pestaña normal y dos de dos al abrir la privada. En ambos casos la página activa confirmó la protección. La segunda ventana mantuvo la marca de privacidad. Se comprobó el estado lógico de estas protecciones. Las capturas de salida de audio que siguen corresponden a Android 15, 16 y 17.

### Lectura, teclado y privacidad

Las 15 pruebas de lectura y tipografía y las cinco de pausa se incluyen en las 81 anteriores. Se ensayaron selección y confirmación de enlaces, posición por documento, búsqueda local, navegación por teclado, escala, persistencia de aspecto en normal y descarte de cambios privados. Se comprobaron la cancelación al cambiar de documento, una respuesta inválida, páginas ambiguas o demasiado grandes, un índice extenso y el control de protección mientras se lee.

Durante el desarrollo, una prueba de teclado mostró que la vista web podía recuperar el foco por debajo de un panel. La compilación entregada bloquea el acceso del teclado a los controles que quedan detrás hasta cerrar el panel. Se repitió el caso con éxito. Para comprobar lo que recibe la accesibilidad se usó la jerarquía comprimida de UI Automator. La jerarquía completa también enumera vistas ocultas y se usa en las pruebas que necesitan inspeccionarlas.

La lectura toma texto del documento principal y valida un máximo de 600 bloques, 80 000 unidades UTF-16 y 180 enlaces. El texto recibido no se vuelve a ejecutar como HTML. La acción de pausa acepta hasta 64 vídeos HTML del documento principal. Se verificó el límite de alcance con marcos, elementos de solo audio y otras pestañas. El reproductor de una web puede reiniciarse por decisión del sitio.

### Actualización, recuperación y borrado

En Android 15, 16 y 17 se instaló el APK de prueba de 1.4.0 y se actualizó sin desinstalar a la compilación 9. Se repitió con dos copias de distribución de las mismas versiones firmadas con una identidad temporal común. En las seis actualizaciones se mantuvieron dos pestañas, la página activa, un favorito y una excepción para anuncios con bloqueo de rastreadores activo. Al final se comprobaron las dos protecciones de silencio.

En cada uno de los sistemas principales (Android 15, 16 y 17) se interrumpió cinco veces el proceso después de aceptar el borrado. En las 15 ejecuciones se reanudó la limpieza, se retiraron los datos y el servidor recibió cero solicitudes de la sesión anterior o del enlace entrante. Se comprobó una petición de control en cada ejecución. En otra prueba se recuperó un borrado pendiente, se abrió una caché actualizada de filtros y se reemplazó otra dañada sin alterar la sana.

Se contrastaron cookies, almacenamiento local, IndexedDB, caché y trabajadores de servicio en los perfiles. Tras la limpieza privada los elementos dejaron de estar disponibles o se retiró el perfil, conservando los datos normales. Los ensayos cubren los mecanismos observados por el navegador. No constituyen un análisis forense del almacenamiento de Android.

### Listas de filtros

| Android | EasyList | EasyList Spanish | EasyPrivacy |
| --- | --- | --- | --- |
| 15 | 202612301948 | 202612301952 | 202612301948 |
| 16 | 202612302043 | 202612302042 | 202612302043 |
| 17 | 202612301511 | 202612301512 | 202612301511 |

Las tres consultas HTTPS recogidas en la tabla se hicieron en una instalación de diagnóstico limpia por sistema. Se compararon los archivos compilados y su reapertura después de detener el proceso. Los valores de la tabla corresponden al momento del ensayo. Las listas incluidas de fábrica se identifican por separado en el registro del APK.

En Android 17 se registró además una primera consulta fallida al arrancar el emulador. El estado de las tres listas conservó la versión de fábrica sin marcarla como verificada. Se puede consultar en `publishers.failed_at_startup`. Repetimos la prueba desde una instalación de diagnóstico limpia, con el emulador ya conectado. La segunda consulta fue una ejecución independiente. No se midió el intervalo de reintento automático.

## Salida de audio

Los controles positivos utilizaron patrones locales con señal. Los emuladores se iniciaron sin salida de sonido hacia el equipo y sin entrada de micrófono. Se analizó el audio virtual en dos canales a 44 100 Hz. La herramienta de laboratorio proporcionó ceros como reloj de muestreo para observar también los tramos en silencio. Los sonidos de otras aplicaciones y del sistema comparten esa salida.

En el barrido de diagnóstico, en el APK optimizado y en las grabaciones largas contrastamos la lectura directa PCM de 16 bits con el audio decodificado de WebM. La lectura, la selección de pistas y los arranques adicionales emplearon PCM directo. Se exigió un mínimo del 95 % de muestras sobre la duración solicitada, un máximo del 105 % y huecos de hasta 180 ms. Se comprobaron también los extremos del intervalo y las marcas de acción. No se rellenaron huecos.

Al buscar los tonos se analizaron ambos canales por separado con ventanas de hasta 1024 muestras, solapadas a la mitad. En el barrido, cada tono de control debía superar −60 dBFS. En los casos protegidos la señal correspondiente debía ser inferior a −75 dBFS y quedar más de 30 dB por debajo del control. El pico de cualquier muestra debía quedar por debajo de −65 dBFS.

**Cómo leer las tablas.** Cero significa que todas las muestras recibidas fueron cero. En el código se representa el nivel nulo con un mínimo de −180 dBFS. Las celdas con dos valores separados por una barra indican el pico en dBFS y la cantidad de muestras distintas de cero sumando ambos canales, salvo que la cabecera indique otra unidad. Un pico bajo sigue siendo distinto de cero. Los umbrales son criterios de ensayo sin una equivalencia acústica universal.

### Lectura, giro y pausa en el APK de prueba

| Android | Pestaña | Avance al leer (s) | Deriva en pausa (ms) | Con pista | Sin pista | Caídas externas |
| --- | --- | --- | --- | --- | --- | --- |
| 15 | Normal | 4,140 | 0,0 | Cero / 0 | Cero / 0 | 1 |
| 15 | Privada | 4,140 | 0,0 | Cero / 0 | −84,3 / 359 | 0 |
| 16 | Normal | 3,960 | 0,0 | −84,3 / 60 | Cero / 0 | 0 |
| 16 | Privada | 4,320 | 0,0 | Cero / 0 | −84,3 / 56 | 0 |
| 17 | Normal | 4,319 | 0,0 | Cero / 0 | −84,3 / 131 | 0 |
| 17 | Privada | 4,320 | 0,0 | Cero / 0 | −78,3 / 537 | 0 |

En cada ensayo de 14 segundos se abrió un artículo con un botón de vídeo y un campo ya rellenado. Confirmamos la vista nativa, el giro de ida y vuelta, la conservación del formulario y del desplazamiento, una sola carga del documento y una sola pausa explícita. El vídeo debía avanzar más de un segundo durante la lectura y variar menos de 50 ms una vez en pausa. La ventana privada conservó la protección de capturas en ambas orientaciones.

La primera columna de avance y la de deriva corresponden al ensayo con tono de 730 Hz. En la referencia se retiró la pista de audio sin recodificar la imagen. Se verificaron el número de pistas y la igualdad de la huella de los paquetes de vídeo. La última columna procede de una tercera ejecución con otro reproductor. Cuenta intervalos de 10 ms con una caída de más de 3 dB, según la comparación de convivencia.

### Dos rondas adicionales por sistema

| Android | Vídeo | Antes | Reproducción | Abrir lector | Lectura y giro | Regreso | Pedir pausa | En pausa | Pico (dBFS) |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/lectura-15.json) | Con pista | 116 | 18 | 0 | 0 | 0 | 0 | 0 | −84,3 |
| [15](pruebas/1.5.0/lectura-15.json) | Sin pista | 94 | 209 | 4 | 0 | 0 | 0 | 0 | −84,3 |
| [16](pruebas/1.5.0/lectura-16.json) | Con pista | 242 | 0 | 53 | 0 | 0 | 0 | 0 | −84,3 |
| [16](pruebas/1.5.0/lectura-16.json) | Sin pista | 0 | 0 | 0 | 0 | 0 | 56 | 257 | −84,3 |
| [17](pruebas/1.5.0/lectura-17.json) | Con pista | 0 | 0 | 0 | 0 | 0 | 0 | 0 | Cero |
| [17](pruebas/1.5.0/lectura-17.json) | Sin pista | 45 | 22 | 0 | 0 | 0 | 0 | 0 | −84,3 |

Cada fila agrega cuatro capturas adicionales de 14 segundos entre ambas pestañas. La primera ronda empezó por una referencia privada sin pista y la segunda invirtió el orden de los cuatro casos. Los recuentos se agruparon por la hora de cada paquete recibido del emulador, conservando el paquete entero. El desfase máximo entre la solicitud de inicio y el lector PCM fue de 0,422 ms. Las etapas no duran lo mismo y los recuentos no comparan intensidad.

**Lecturas que se tuvieron que repetir.** Se conservan en el campo `incomplete` del registro por sistema. Las muestras recibidas no permiten evaluar los intervalos ausentes. Los límites de cobertura y tiempo se aplicaron también a las repeticiones.

| Android | Ronda | Pestaña | Vídeo | Cobertura (%) | Mayor intervalo (ms) | Pico y recuento | 730 Hz (dBFS) |
| --- | --- | --- | --- | --- | --- | --- | --- |
| [17](pruebas/1.5.0/lectura-17.json) | 2 | Normal | Con pista | 94,28 | 184 | −78,3 / 1 773 | −132,3 |

Las capturas iniciales del ensayo de seis lecturas por sistema se mantienen fuera del desglose por etapas. Su histograma de 10 ms indica la posición en la secuencia decodificada y no permite asignar por sí solo las muestras a una acción.

Las [mediciones preliminares](pruebas/1.5.0/preliminares-17.json) corresponden a la primera compilación de desarrollo de 1.5.0, anterior a la optimización de memoria. En Android 17 se recibieron 39 muestras distintas de cero durante la primera lectura normal y 43 con una página estática de 72 segundos. El pico fue de −84,3 dBFS en ambos casos. Las ocho repeticiones por etapas dieron cero digital. Se preservó este registro de la investigación y se repitieron las pruebas con el instalador de la entrega. Todos los totales de audio y lectura de las tablas usan exclusivamente las nuevas mediciones.

En total se midieron 54 recorridos de lectura y pausa, incluidos 18 con audio de otra aplicación. El avance durante la lectura estuvo entre 3,959 y 4,454 s. El máximo desplazamiento del vídeo confirmado en pausa fue de 0,0 ms. En las 36 capturas sin el reproductor externo se obtuvo un máximo de −128,9 dBFS en las frecuencias de prueba y la cobertura mínima fue del 99,05 %.

### Barrido de diagnóstico

| Android | Salida | Control mínimo | Pico protegido | Máx. en tonos | Cero de 15 | Cobertura mín. (%) | Hueco máx. (ms) |
| --- | --- | --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/android-15.json) | PCM | −50,3 | −84,3 | −128,3 | 1 | 99,02 | 49,0 |
| [15](pruebas/1.5.0/android-15.json) | WebM | −50,3 | −81,9 | −127,8 | 1 | 98,98 | 71,0 |
| [16](pruebas/1.5.0/android-16.json) | PCM | −50,4 | −84,3 | −127,2 | 2 | 99,20 | 47,0 |
| [16](pruebas/1.5.0/android-16.json) | WebM | −50,4 | −82,0 | −125,9 | 2 | 98,98 | 49,0 |
| [17](pruebas/1.5.0/android-17.json) | PCM | −50,4 | −78,3 | −121,3 | 3 | 95,55 | 109,0 |
| [17](pruebas/1.5.0/android-17.json) | WebM | −50,4 | −76,2 | −121,6 | 4 | 97,14 | 120,0 |

Cada sistema recorrió 21 escenarios. Seis incluyeron señales de control y 15 probaron una o ambas protecciones. Se incluyeron pestañas normales, privadas y nuevas, excepción de filtros, pantalla completa, segundo plano, cambio de pestaña, marcos de otro origen, audio directo, WebRTC, reproducción desde la llegada, intentos de recuperar el sonido y pruebas de cada capa aislada. Las columnas de intensidad se expresan en dBFS.

En el caso de reparación provocado en la edición de diagnóstico, la restitución se observó en 305 ms en Android 15, 306 ms en Android 16, 504 ms en Android 17. El ensayo de estrés con ambas capas registró 200, 200, 200 intentos de recuperar volumen, respectivamente. El APK de prueba carece de los controles de fallo de la instrumentación.

### Instalador optimizado y arranque

| Android | Solo reloj | Reinicio | Normal | Privada | Al cargar |
| --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/android-15.json) | Cero / 0 | −84,3 / 60 | Cero / 0 | Cero / 0 | Cero / 0 |
| [16](pruebas/1.5.0/android-16.json) | Cero / 0 | Cero / 0 | Cero / 0 | −84,3 / 115 | −84,3 / 53 |
| [17](pruebas/1.5.0/android-17.json) | Cero / 0 | Cero / 0 | −84,3 / 199 | Cero / 0 | −84,3 / 61 |

Las cuatro primeras mediciones duraron nueve segundos y la última, doce. Se cotejó el APK instalado por su huella y se comprobó el estado privado de la ventana. La medición al cargar comenzó antes de abrir el enlace y se contrastó con el control de llegada sin protección.

| Android | Estática 1 | Automática 1 | Automática 2 | Estática 2 |
| --- | --- | --- | --- | --- |
| 15 | Cero / 0 | Cero / 0 | −84,3 / 167 | Cero / 0 |
| 16 | −84,3 / 86 | Cero / 0 | Cero / 0 | Cero / 0 |
| 17 | Cero / 0 | Cero / 0 | Cero / 0 | Cero / 0 |

Estos cuatro arranques adicionales por sistema siguieron el orden indicado, desde el proceso detenido y sin tocar el reproductor. En los dos centrales se comprobó la actividad de la página con señal. Los extremos usaron una página estática.

En Android 16, antes de obtener el primer registro estático completo, tres intentos cubrieron 6,58 %, 6,55 %, 6,55 %. Se reinició el emulador sin borrar sus datos y se verificaron las huellas de los siete APK de ensayo. Otras tres capturas de la misma página quedaron por debajo del 95 % de cobertura. Antes de continuar se midió el reproductor externo por separado, con una cobertura del 99,81 %. Se reanudó el mismo orden de captura. Los intentos originales se conservan en `launch_comparison.incomplete`.

### Reproducción prolongada

| Android | Vídeo 1 | Vídeo 2 | Bruma cerrada | Página estática | Intentos 1 / 2 |
| --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/continuo-15.json) | −84,3 / 56 | −84,3 / 259 | Cero / 0 | −78,3 / 543 | 1 937 / 1 937 |
| [16](pruebas/1.5.0/continuo-16.json) | Cero / 0 | −84,3 / 168 | Cero / 0 | −84,3 / 215 | 1 937 / 1 937 |
| [17](pruebas/1.5.0/continuo-17.json) | −78,3 / 667 | −78,3 / 394 | Cero / 0 | −78,3 / 1 095 | 1 935 / 1 932 |

Se hicieron dos capturas con vídeo y dos referencias de 72 segundos por sistema. Se verificaron el avance y los intentos repetidos de subir el volumen, además de las comprobaciones periódicas con Bruma cerrada y con una página estática. Las seis capturas con vídeo registraron un máximo de −126,0 dBFS en las frecuencias de prueba. La tabla muestra el PCM directo. Se conservan también los resultados WebM.

| Android | Cobertura corta insuficiente | Control incompleto | Arranques repetidos | Largas incompletas | Lecturas por etapas incompletas |
| --- | --- | --- | --- | --- | --- |
| 15 | 0 | 0 | 0 | 0 | 0 |
| 16 | 0 | 1 | 6 | 0 | 0 |
| 17 | 0 | 0 | 0 | 0 | 1 |

Los intentos incompletos documentados se excluyen de los resultados aceptados. Ninguna captura incompleta se contabiliza como silencio. Un valor residual en una referencia muestra que la salida completa del sistema puede contener energía sin un vídeo de Bruma. No establece el origen de las muestras de otro ensayo.

### Subtítulos

| Android | Pestaña | Control 730 Hz | Pico diagnóstico | Avance APK (s) | Pico APK | Avance al girar (s) | Pico al girar |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 15 | Normal | −49,8 | Cero | 6,60 | −84,3 | 6,30 | Cero |
| 15 | Privada | −49,8 | Cero | 6,30 | Cero | 6,29 | Cero |
| 16 | Normal | −50,1 | −84,3 | 6,60 | Cero | 6,30 | Cero |
| 16 | Privada | −50,1 | −84,3 | 6,30 | Cero | 6,30 | Cero |
| 17 | Normal | −49,8 | Cero | 6,30 | Cero | 6,60 | Cero |
| 17 | Privada | −49,8 | Cero | 6,30 | Cero | 6,30 | Cero |

Se comprobaron en el APK de prueba una selección normal y otra con giro de ida y vuelta por perfil. Antes de la elección no hubo petición de texto. Se solicitó una vez la pista española y la inglesa siguió desactivada. Se observó texto activo y avance de imagen. El diagnóstico cubrió también deshacer, varias pistas y vídeos, cambio de fuente, demora, fallo y cancelación.

**Selecciones que se repitieron por falta de muestras**

| Android | Pestaña | Selección | Cobertura inicial (%) | Pico y recuento inicial | Cobertura válida (%) | Pico y recuento válido |
| --- | --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/android-15.json) | Privada | Sin giro | 17,64 | −84,3 / 34 975 | 99,82 | Cero / 0 |
| [16](pruebas/1.5.0/android-16.json) | Normal | Sin giro | 23,29 | −84,3 / 33 102 | 99,95 | Cero / 0 |

El campo `additional_attempts` del registro conserva las mediciones de subtítulos incompletas. Que la pista se viera y que avanzara el vídeo no basta para confirmar el silencio. En los intervalos sin muestras se desconoce la salida.

### Otra aplicación, volumen y mandos

| Android | Mediana externa (dBFS) | Interrupción de control (ms) | Caídas al navegar | Con subtítulos | Con lectura | Órdenes al reproductor |
| --- | --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/convivencia-15.json) | −51,13 | 890 | 0 | 0 | 1 | 12 |
| [16](pruebas/1.5.0/convivencia-16.json) | −51,14 | 920 | 0 | 1 | 0 | 12 |
| [17](pruebas/1.5.0/convivencia-17.json) | −51,14 | 890 | 0 | 0 | 0 | 12 |

Una aplicación auxiliar emitió un tono de 2100 Hz y registró el foco. Comparamos tono en ventanas de 50 ms y energía en tramos de 10 ms en el canal más débil. Las tres columnas de caídas suman tramos de 10 ms más de 3 dB por debajo de la mediana de su captura. La interrupción intencionada debía abarcar al menos 500 ms seguidos frente a la referencia del reproductor solo. En los casos protegidos se descartaba una caída seguida de 50 ms o más y una atenuación persistente de 1 dB o más.

Se comparó el volumen antes y después y se comprobó qué aplicación recibió las órdenes de pausa, reproducción y alternancia. En cada sistema los 12 eventos se dirigieron al reproductor externo, cuatro por escenario. Las acciones de Bruma sobre los vídeos del documento se midieron en una prueba independiente.

**Mediciones externas excluidas por falta de muestras**

| Android | Ensayo | Duración prevista (s) | Audio recibido (s) | Cobertura inicial (%) | Cobertura repetida (%) |
| --- | --- | --- | --- | --- | --- |
| [16](pruebas/1.5.0/convivencia-16.json) | Inicio automático | 9 | 0,591 | 6,57 | 99,87 |
| [16](pruebas/1.5.0/convivencia-16.json) | Pestaña privada | 9 | 0,591 | 6,56 | 99,86 |
| [16](pruebas/1.5.0/convivencia-16.json) | Salir y volver | 9 | 0,590 | 6,56 | 99,95 |

En la primera serie de Android 16 también faltó la señal del control de diagnóstico sin protección. La cobertura de ese control fue del 6,53 % en PCM y del 6,39 % en WebM. No se consideró una prueba de silencio. Se detuvo el barrido. La comprobación independiente con solo el reproductor volvió a cubrir el 99,89 %. Se repitieron la serie de foco completa y el barrido sin rebajar los umbrales.

El registro conserva las referencias insuficientes en `incomplete_focus`, las capturas completas adicionales en `additional_focus` y el control no válido en `unusable_positive_controls` del archivo de Android. En los intervalos sin muestras se desconoce el nivel de la señal externa. Los registros de esos intentos no mostraron pérdida de foco ni cambios del volumen de Android. No permiten determinar la causa de la pérdida de muestras.

### Repetición del giro con un reproductor externo

En la primera lectura normal de Android 15, un tramo de 10 ms se situó 4,75 dB por debajo de la mediana de esa captura. La aplicación auxiliar conservó el foco y el ajuste de volumen se mantuvo. Este resultado motivó la comparación adicional. La tabla anterior conserva los ensayos iniciales.

| Android | Giro | Medianas (dBFS) | Caídas 1 | Caídas 2 | Máximo seguido (ms) | Cobertura mínima (%) |
| --- | --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/continuidad-15.json) | Sin Bruma | −51,14 | 0 | 0 | 0 | 99,76 |
| [15](pruebas/1.5.0/continuidad-15.json) | Normal | −51,14 | 0 | 0 | 0 | 99,88 |
| [15](pruebas/1.5.0/continuidad-15.json) | Privada | −51,14 | 0 | 0 | 0 | 99,85 |
| [16](pruebas/1.5.0/continuidad-16.json) | Sin Bruma | −51,14 | 0 | 0 | 0 | 99,87 |
| [16](pruebas/1.5.0/continuidad-16.json) | Normal | −51,14 | 0 | 0 | 0 | 99,21 |
| [16](pruebas/1.5.0/continuidad-16.json) | Privada | −51,14 | 0 | 0 | 0 | 99,90 |
| [17](pruebas/1.5.0/continuidad-17.json) | Sin Bruma | −51,14 | 0 | 0 | 0 | 99,24 |
| [17](pruebas/1.5.0/continuidad-17.json) | Normal | −51,14 | 0 | 0 | 0 | 99,85 |
| [17](pruebas/1.5.0/continuidad-17.json) | Privada | −51,14 | 0 | 0 | 0 | 99,90 |

En cada sistema se midieron seis intervalos adicionales de 14 segundos. Se empezó con el navegador detenido, después se probó una lectura normal y una privada, y se repitió el recorrido en orden inverso. En la referencia se giró la pantalla mientras la aplicación auxiliar estaba en primer plano. Se comprobó que el proceso de Bruma seguía detenido. Todas las lecturas se hicieron con vídeo y con el giro de ida y vuelta. Las 12 lecturas adicionales forman parte del total de recorridos con vídeo.

Las columnas de caídas cuentan tramos de 10 ms más de 3 dB por debajo de la mediana de su propia captura. La duración consecutiva máxima emplea la referencia independiente del reproductor solo, como en el criterio de interrupción. El muestreo virtual puede registrar fluctuaciones y huecos. Una variación aislada no identifica al proceso que la causó.

**Energía total y tono de referencia**

| Android | Recorrido | Caídas de energía (10 ms) | Ventanas (50 ms) | Tono baja más de 3 dB | Tono baja más de 6 dB | Mayor caída del tono (dB) |
| --- | --- | --- | --- | --- | --- | --- |
| 15 | Normal inicial | 1 | 277 | 6 | 3 | 26,77 |
| 15 | Privada inicial | 0 | 279 | 0 | 0 | 0,00 |
| 15 | Sin Bruma · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 15 | Normal · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 15 | Privada · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 15 | Privada · 2 | 0 | 279 | 1 | 1 | 6,93 |
| 15 | Normal · 2 | 0 | 279 | 0 | 0 | 0,00 |
| 15 | Sin Bruma · 2 | 0 | 279 | 1 | 1 | 9,98 |
| 16 | Normal inicial | 0 | 279 | 0 | 0 | 0,00 |
| 16 | Privada inicial | 0 | 275 | 6 | 3 | 17,72 |
| 16 | Sin Bruma · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 16 | Normal · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 16 | Privada · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 16 | Privada · 2 | 0 | 279 | 1 | 0 | 4,32 |
| 16 | Normal · 2 | 0 | 277 | 4 | 3 | 7,64 |
| 16 | Sin Bruma · 2 | 0 | 279 | 0 | 0 | 0,00 |
| 17 | Normal inicial | 0 | 279 | 0 | 0 | 0,00 |
| 17 | Privada inicial | 0 | 276 | 3 | 2 | 15,26 |
| 17 | Sin Bruma · 1 | 0 | 277 | 1 | 1 | 26,87 |
| 17 | Normal · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 17 | Privada · 1 | 0 | 279 | 0 | 0 | 0,00 |
| 17 | Privada · 2 | 0 | 279 | 0 | 0 | 0,00 |
| 17 | Normal · 2 | 0 | 279 | 0 | 0 | 1,57 |
| 17 | Sin Bruma · 2 | 0 | 279 | 0 | 0 | 1,83 |

Las primeras dos filas de cada sistema proceden del archivo de Android y las seis restantes del registro de continuidad. Medimos el nivel eficaz (RMS) de toda la señal en tramos de 10 ms y la amplitud de 2100 Hz en ventanas de 50 ms. Ambas comparaciones usan la mediana del canal más débil de la propia captura. Las ventanas con caídas de más de 6 dB también se cuentan en el grupo de más de 3 dB. Un cambio de fase dentro de una ventana puede reducir la amplitud medida a esa frecuencia incluso con energía estable. La tabla permite distinguir ambos efectos sin atribuir su origen.

### Bluetooth virtual

| Android | Control previo | Receptor en reposo | Con vídeo | Control posterior | Paquetes del vídeo |
| --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/bluetooth-15.json) | −27,9 | Cero / 0 | Cero / 0 | −27,8 | 400 |
| [16](pruebas/1.5.0/bluetooth-16.json) | −27,7 | Cero / 0 | Cero / 0 | −27,8 | 400 |
| [17](pruebas/1.5.0/bluetooth-17.json) | −27,9 | Cero / 0 | Cero / 0 | −27,8 | 400 |

Un receptor A2DP dentro de Netsim capturó paquetes RTP con audio SBC a 44 100 Hz. Comprobamos secuencia, marcas temporales, recuento de muestras, controles con señal antes y después y una referencia con el navegador cerrado. Los controles muestran el pico en dBFS. Se usó únicamente el Bluetooth virtual del emulador.

| Android | Bruma | Bluetooth | Transición | Altavoz | Datos en transición (s) | Cambio confirmado (s) |
| --- | --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/bluetooth-15.json) | Con vídeo | Cero / 0 | −84,3 / 7 448 | Cero / 0 | 1,615 | 1,350 |
| [15](pruebas/1.5.0/bluetooth-15.json) | Cerrada | Cero / 0 | −84,3 / 6 559 | Cero / 0 | 1,737 | 1,356 |
| [16](pruebas/1.5.0/bluetooth-16.json) | Con vídeo | Cero / 0 | −84,3 / 7 764 | Cero / 0 | 1,554 | 1,316 |
| [16](pruebas/1.5.0/bluetooth-16.json) | Cerrada | Cero / 0 | −84,3 / 6 651 | Cero / 0 | 1,730 | 1,366 |
| [17](pruebas/1.5.0/bluetooth-17.json) | Con vídeo | Cero / 0 | Cero / 0 | Cero / 0 | 2,988 | 1,369 |
| [17](pruebas/1.5.0/bluetooth-17.json) | Cerrada | Cero / 0 | Cero / 0 | Cero / 0 | 2,991 | 1,418 |

Se desconectó el receptor con vídeo en curso. Tras un nuevo emparejamiento se repitió con el proceso del navegador detenido, precedido de otro control de señal. Los tramos estables se midieron durante cinco segundos a cada lado. En la ventana de tres segundos del cambio se indica la duración de los datos que efectivamente entregó el altavoz virtual. Los intervalos sin muestras quedan sin evaluar. El cambio confirmado se mide desde la orden de desconexión.

## Rendimiento local

| Android | Párrafos | Filas iniciales | Tiempo mediano (ms) |
| --- | --- | --- | --- |
| 15 | 12 | 6 | 33,010 |
| 15 | 450 | 6 | 33,604 |
| 16 | 12 | 6 | 33,705 |
| 16 | 450 | 6 | 33,336 |
| 17 | 12 | 6 | 33,283 |
| 17 | 450 | 6 | 32,653 |

Se midió desde la petición del lector hasta la primera disposición del texto en la versión de diagnóstico, con una apertura previa y cinco repeticiones por documento. El lector reutiliza filas a medida que se desplaza el contenido. Estos tiempos describen los dos documentos locales y la carga del equipo durante el ensayo.

### Abrir varias veces un artículo largo

| Android | Pestaña | Cargas | Aperturas | Vistas web máx. | PSS inicial | PSS al final | PSS máx. |
| --- | --- | --- | --- | --- | --- | --- | --- |
| [15](pruebas/1.5.0/ciclos-15.json) | Normal | 1 | 10 | 1 | 95,2 | 84,5 | 86,4 |
| [15](pruebas/1.5.0/ciclos-15.json) | Privada | 1 | 10 | 1 | 95,0 | 95,0 | 96,3 |
| [16](pruebas/1.5.0/ciclos-16.json) | Normal | 1 | 10 | 1 | 111,3 | 105,7 | 106,7 |
| [16](pruebas/1.5.0/ciclos-16.json) | Privada | 1 | 10 | 1 | 111,4 | 117,8 | 118,9 |
| [17](pruebas/1.5.0/ciclos-17.json) | Normal | 1 | 10 | 1 | 95,2 | 82,7 | 85,0 |
| [17](pruebas/1.5.0/ciclos-17.json) | Privada | 1 | 10 | 1 | 95,4 | 96,4 | 97,6 |

En el APK optimizado se eligió un apartado intermedio en un artículo local de 450 párrafos. Al volver a entrar en el lector sobre el mismo documento, el párrafo 221 siguió a la vista. Se repitió el ciclo diez veces por sistema y perfil, con una instalación de prueba limpia para cada perfil. Los datos de Android indicaron una actividad y una vista web al leer y tras cada vuelta al sitio. La página se solicitó una sola vez por perfil. Este ensayo es independiente de los recorridos con vídeo.

La memoria proporcional del proceso principal (PSS), en MiB, se consultó con `dumpsys meminfo` antes de entrar y en dos puntos de cada ciclo. El máximo corresponde a las muestras tomadas en los ciclos. La medición incluye las cachés y los efectos de la recolección de memoria en ese momento. Excluye el proceso de renderizado separado y no demuestra la ausencia de fugas a largo plazo.

### Comparación de memoria de la tipografía en Android 17

| Apertura | PSS inicial | PSS entrega | Nativa inicial | Nativa entrega | Java inicial | Java entrega |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 84,75 | 82,44 | 29,39 | 27,81 | 2,50 | 2,50 |
| 10 | 93,79 | 82,60 | 38,53 | 28,09 | 2,46 | 2,46 |
| 20 | 103,49 | 81,91 | 48,56 | 28,14 | 2,46 | 2,46 |
| 30 | 113,08 | 82,57 | 58,75 | 28,18 | 2,46 | 2,46 |
| 40 | 120,16 | 82,76 | 65,20 | 28,14 | 2,26 | 2,46 |
| 50 | 125,63 | 82,75 | 70,43 | 28,12 | 2,46 | 2,46 |
| 60 | 132,40 | 83,40 | 75,76 | 28,14 | 2,46 | 2,46 |
| 15 s en reposo | 133,57 | 84,60 | 75,50 | 27,93 | 4,34 | 4,32 |

El [ensayo ampliado](pruebas/1.5.0/memoria-17.json) compara dos compilaciones de 1.5.0 en el mismo emulador. La primera preparaba variantes de Manrope por vista. La entregada reutiliza las fuentes según el grosor en una caché limitada a 32 entradas. El texto, el tamaño y los controles no se guardan en ella. Una prueba de instrumentación contrastó el ancho, el ascenso y el descenso tipográficos en cuatro grosores con la creación anterior. También se compararon visualmente las pantallas del lector.

Se usaron los datos limpios de la edición de prueba en cada serie. Se cargó una sola vez el mismo artículo de 450 párrafos en modo normal. Tras elegir el apartado del párrafo 221, se cerró y abrió el lector hasta completar 60 aperturas. Se comprobó la posición en cada una. La tabla expresa MiB al volver a la página y, al final, tras 15 segundos en reposo.

El cambio de PSS entre la primera y la última vuelta fue de 47,65 MiB en la compilación inicial y de 0,96 MiB en la entregada. En la apertura 60 la segunda medición quedó 49,00 MiB por debajo de la primera serie. Son dos recorridos en un dispositivo virtual y se realizaron en momentos distintos. El resultado describe este ejercicio, sin garantizar un ahorro fijo en otros equipos.

### Guardar una sesión de 48 pestañas

| Android | Caracteres por URL | Interfaz 1.4 (ms) | Interfaz 1.5 (ms) | Total 1.4 (ms) | Total 1.5 (ms) |
| --- | --- | --- | --- | --- | --- |
| 15 | 60 | 0,058 | 0,119 | 7,254 | 12,791 |
| 15 | 2 048 | 0,067 | 0,073 | 20,956 | 24,175 |
| 15 | 8 192 | 0,052 | 0,050 | 46,127 | 46,514 |
| 15 | 32 768 | 0,056 | 0,044 | 143,667 | 144,822 |
| 16 | 60 | 0,027 | 0,030 | 11,910 | 10,971 |
| 16 | 2 048 | 0,027 | 0,038 | 11,532 | 8,807 |
| 16 | 8 192 | 0,037 | 0,036 | 31,750 | 19,329 |
| 16 | 32 768 | 0,039 | 0,041 | 109,689 | 56,258 |
| 17 | 60 | 0,042 | 0,045 | 5,337 | 4,799 |
| 17 | 2 048 | 0,041 | 0,042 | 8,361 | 7,480 |
| 17 | 8 192 | 0,053 | 0,044 | 19,565 | 17,472 |
| 17 | 32 768 | 0,057 | 0,057 | 58,729 | 61,453 |

Medianas de nueve guardados de 48 direcciones por longitud y versión. Se verificó la restauración de las 48 direcciones completas en cada tamaño. La primera medición recoge el tiempo en el hilo de interfaz y la segunda incluye la escritura y una confirmación posterior. Los cambios de planificación del emulador afectan a ambas. La comparación describe estas ejecuciones y no predice una mejora general de velocidad.

## Límites antes de distribuir

Quedan fuera de estos ensayos otros proveedores y versiones de WebView, las salidas físicas de cada fabricante, auriculares reales, determinados reproductores propietarios y cualquier sitio que se comporte de otra forma. El panel de silencio comprueba protecciones de software. El panel no mide el aire, el micrófono ni la salida de terceros. Las notificaciones, la accesibilidad y el sonido del teclado dependen de Android.

Antes de distribuir, conviene verificar el paquete firmado con la clave original sobre una instalación de distribución y repetir la prueba manual con altavoz y auriculares físicos.

## Repetir la verificación

### Ver los resultados y cotejar el APK

Descomprime las fuentes en la misma carpeta que el APK de prueba y abre una terminal en `Bruma-1.5.0-fuentes`. Con Python 3.12 puedes cotejar las evidencias, las entradas de compilación y las huellas sin iniciar un emulador. Una huella permite detectar cambios respecto a esta entrega. La identidad de la distribución se comprueba por separado con el certificado de Android.

```sh
python3 tools/revisar_pruebas.py ../Bruma-1.5.0-prueba.apk --sin-firmar ../Distribucion/Bruma-1.5.0-sin-firmar.apk
python3 tools/revisar_pruebas.py --subtitulos-140
python3 tools/revisar_pruebas.py --barra-131
python3 tools/revisar_pruebas.py --historico
python3 -B -m unittest discover -s tools
```

Los tres modos históricos revisan las evidencias archivadas de 1.4.0, 1.3.1 y 1.3.0. No cuentan como pruebas de 1.5.0. Para inspeccionar la firma, el manifiesto, el código compilado y los recursos, añade las herramientas de Android Build Tools 36.0.0 al `PATH` y configura `JAVA_HOME` y `ANDROID_HOME`. Los siguientes comandos cubren la inspección, la compilación y las pruebas locales.

```sh
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/36.0.0:$ANDROID_HOME/platform-tools:$PATH"
python3 tools/verificar_apk.py --prueba ../Bruma-1.5.0-prueba.apk
./gradlew assembleDebug assembleDebugAndroidTest assemblePrueba assembleRelease \
  testDebugUnitTest testPruebaUnitTest testReleaseUnitTest lintDebug lintPrueba lintRelease
for js in app/src/main/assets/*.js; do node --check "$js"; done
node --test tools/captions.test.cjs
node --test tools/reader.test.cjs tools/ejemplo.test.cjs tools/guia.test.cjs tools/informe.test.cjs
(cd native && cargo fmt --check && cargo test --locked --lib && cargo clippy --locked --all-targets -- -D warnings)
```

Las pruebas del lector, el ejemplo, la guía y el informe usan el paquete de Node `playwright` y Chromium con soporte de vídeo H.264. Si Chromium ya está instalado, indica su ejecutable mediante `BROWSER_BIN`. Los cuatro recorridos funcionan con el navegador sin conexión. Los generadores `python3 tools/guia.py` y `python3 tools/informe_pruebas.py` reconstruyen los dos HTML a partir de las capturas y los datos incluidos.

Para repetir la comparación local, primero completa la compilación y las pruebas del bloque anterior en las fuentes extraídas, sin configurar una clave de distribución. En macOS o Linux ejecuta `python3 tools/reconstruir.py --salida ../comparacion-local.json` con las dependencias de Gradle en caché. La herramienta copia solo las entradas de compilación en dos carpetas temporales distintas, ejecuta Gradle sin red ni caché de resultados, vuelve a correr las pruebas y compara todos los archivos de cada paquete con los originales locales. Usa un nombre nuevo para cada resultado.

El APK `prueba` se firma con la clave de desarrollo local. Una reconstrucción en otra máquina puede dar una huella diferente. Para el motor sigue la [guía de compilación](README.md#recompilar-el-motor). Para firmar una actualización conserva la identidad original en un entorno privado y usa `tools/verificar_apk.py --distribucion` con el APK ya firmado. No generes otra identidad para actualizar una instalación existente.

### Ensayo funcional y de persistencia

Usa un solo emulador Android desechable a la vez, sin datos personales ni micrófono y con `-no-audio -no-snapshot -grpc-use-token`. Los ensayos crean datos, cierran procesos y borran almacenamiento. Los controles positivos reproducen tonos si permites una salida física. Los scripts de pantalla y borrado reconocen los AVD de laboratorio `BrumaClasico`, `Bruma16K` y `BrumaNuevo`. Para el ensayo de WebView antiguo se usa `BrumaAntiguo`. El perfil de teléfono parte de 864 × 1920 píxeles a 360 ppp. Las pruebas con letra grande pasan temporalmente a 720 × 1440. El modo de tableta mide 800 × 1280 dp en tres escalas y dos orientaciones. Los ajustes de pantalla se restauran al terminar.

Inicia `python3 tools/sitio_pruebas.py` y `python3 tools/sitio_video.py` en dos terminales desde la raíz del proyecto. Usan FFmpeg y FFprobe para crear contenido sintético accesible por el bucle local. En una tercera terminal elige el número del emulador y crea una carpeta de resultados nueva.

```sh
export ANDROID_SERIAL=emulator-5576
export OUT="$(mktemp -d)"
adb emu avd name
adb shell getconf PAGE_SIZE
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb reverse tcp:18766 tcp:18766
adb reverse tcp:18767 tcp:18767
adb logcat -b main -G 12M
python3 tools/probar_android.py --salida "$OUT/funcional.json"
python3 tools/probar_interfaz.py --salida "$OUT/interfaz.json"
python3 tools/probar_interfaz.py --horizontal --salida "$OUT/horizontal.json"
python3 tools/probar_interfaz.py --tableta --salida "$OUT/tableta-vertical.json"
python3 tools/probar_interfaz.py --tableta --horizontal --salida "$OUT/tableta-horizontal.json"
python3 tools/recuperacion.py
python3 tools/probar_cortes.py --salida "$OUT/cortes.json"
```

Antes de ejecutar la batería, `probar_android.py` comprueba que la ruta del emulador `10.0.2.2:18766/start` devuelve la página de ventanas del servidor de ensayo. Si la ruta no está disponible la herramienta detiene el ensayo antes de iniciar la instrumentación. Esta comprobación no modifica el tiempo de espera de la aplicación.

Para repetir la comprobación de los editores, instala los dos APK de diagnóstico en un emulador de Bruma limpio con Internet. Desde el mismo proyecto donde se compilaron, ejecuta `python3 tools/probar_editores.py --salida "$OUT/editores.json"`. La prueba coteja las aplicaciones instaladas, consulta las tres fuentes por HTTPS y examina las listas compiladas del paquete de diagnóstico. Después detiene ese proceso, vuelve a probar el motor y comprueba los archivos conservados. Las versiones de los editores pueden haber cambiado. La opción `--en-linea` de `probar_android.py` permite añadir solo la consulta al recorrido funcional normal.

Para medir la sesión, ejecuta el cuerpo de `PerformanceTest.kt` en cada versión con las mismas condiciones. Es una prueba de diagnóstico separada.

```sh
adb shell am instrument -w -e benchmark true \
  -e class 'app.bruma.browser.PerformanceTest#saveNormalSession' \
  app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s BrumaCheck:I | grep 'SAVE length='
```

La medida del lector empieza al pedir el artículo y termina al detectar filas visibles. Elimina el primer arranque de cada tamaño y registra las cinco aperturas siguientes.

```sh
adb shell am instrument -w --no-window-animation -e fixture true \
  -e class 'app.bruma.browser.ReadingTest#measureReaderWindows' \
  app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s BrumaCheck:I | grep 'READ paragraphs='
```

Para ensayar las dos actualizaciones prepara un emulador sin las instalaciones de prueba ni de distribución. Necesitas los APK de prueba de 1.4.0 y 1.5.0 con la misma firma. Para el segundo recorrido firma sendas copias de las variantes de distribución sin firmar de 1.4.0 y 1.5.0 con una identidad de laboratorio temporal. Las fuentes excluyen las claves. El ensayo instala la versión anterior, prepara la sesión y actualiza con `adb install -r`.

```sh
BRUMA_PAQUETE=app.bruma.browser.prueba python3 tools/probar_actualizacion.py \
  /ruta/Bruma-1.4.0-prueba.apk ../Bruma-1.5.0-prueba.apk --salida "$OUT/prueba.json"
env -u BRUMA_PAQUETE python3 tools/probar_actualizacion.py \
  anterior-lab.apk nueva-lab.apk --salida "$OUT/laboratorio.json"
```

Para verificar el rechazo en un proveedor incompatible, instala el APK de prueba en un AVD llamado `BrumaAntiguo`, con Android 11 y WebView 83. Ejecuta `BRUMA_PAQUETE=app.bruma.browser.prueba python3 tools/probar_webview_antiguo.py --salida "$OUT/antiguo.json"`. El script comprueba la conexión con el servidor de prueba desde el emulador y cuenta las peticiones del navegador.

Para comprobar la recuperación en ese mismo emulador ejecuta el primer comando siguiente antes de cambiar de proveedor. Actualiza únicamente Android System WebView desde un origen de confianza compatible con la imagen del emulador. En el ensayo se utilizó el proveedor AOSP de la imagen de Android 17 del SDK, compatible con Android 11 y con la firma del proveedor de la imagen anterior. El gestor de paquetes aceptó la actualización normal. El proveedor queda fuera de la entrega. Mantén instalada la misma edición de prueba de Bruma y ejecuta el segundo comando después de confirmar el cambio con `adb shell dumpsys webviewupdate`.

```sh
export BRUMA_PAQUETE=app.bruma.browser.prueba
python3 tools/probar_webview_actualizado.py --preparar --antes "$OUT/antiguo.json" --salida "$OUT/antes.json"
# Tras actualizar el proveedor en el AVD
python3 tools/probar_webview_actualizado.py --antes "$OUT/antes.json" --salida "$OUT/actualizado.json"
```

Con el proveedor actualizado, `BrumaAntiguo` también admite la batería de `probar_android.py` y las cuatro ejecuciones de `probar_interfaz.py` del primer bloque. Deja para los tres emuladores principales los ensayos de cierre forzado, filtros en línea, actualización de Bruma y captura de audio.

### Audio, lectura, subtítulos y convivencia

Deja los dos sitios locales y la instrumentación instalados. Define `BRUMA_GRPC_INFO` con la ruta del archivo de descubrimiento `pid_….ini` de ese emulador. El archivo contiene un token temporal y debe quedarse en el equipo. Si usas otro SDK para emular, define `BRUMA_EMULATOR_SDK`. Estas mediciones usaron Python 3.12, `grpcio` y `grpcio-tools` 1.86.1, NumPy 2.6.0 y Bumble 0.0.236. Las herramientas de prueba son externas al navegador.

```sh
export BRUMA_PAQUETE=app.bruma.browser.prueba
adb install -r ../Bruma-1.5.0-prueba.apk
python3 tools/verificar_apk.py --prueba ../Bruma-1.5.0-prueba.apk > "$OUT/apk-local.json"
python3 tools/probar_lectura_apk.py --salida "$OUT/lectura-normal.json"
python3 tools/probar_lectura_apk.py --privada --salida "$OUT/lectura-privada.json"
python3 tools/probar_lectura_apk.py --sin-audio --salida "$OUT/lecturabase-normal.json"
python3 tools/probar_lectura_apk.py --sin-audio --privada --salida "$OUT/lecturabase-privada.json"
BRUMA_CC_OUTPUT="$OUT/pistas" python3 tools/medir_subtitulos.py
BRUMA_TEST_OUTPUT="$OUT/barrido" python3 tools/medir_audio.py
BRUMA_TEST_OUTPUT="$OUT/fondo" python3 tools/medir_firmada.py --solo-reloj
BRUMA_TEST_OUTPUT="$OUT/reinicio" python3 tools/medir_firmada.py --reinicio
BRUMA_TEST_OUTPUT="$OUT/activa" python3 tools/medir_firmada.py
BRUMA_TEST_OUTPUT="$OUT/privada" python3 tools/medir_firmada.py --privada
BRUMA_TEST_OUTPUT="$OUT/automatica" python3 tools/medir_firmada.py --al-cargar
BRUMA_TEST_OUTPUT="$OUT/continua" python3 tools/medir_firmada.py --continuo
python3 tools/probar_subtitulos_apk.py --salida "$OUT/pista-normal.json"
python3 tools/probar_subtitulos_apk.py --privada --salida "$OUT/pista-privada.json"
python3 tools/probar_subtitulos_apk.py --giro --salida "$OUT/giro-normal.json"
python3 tools/probar_subtitulos_apk.py --giro --privada --salida "$OUT/giro-privada.json"
python3 tools/medir_arranque.py --salida "$OUT/arranques.json"
python3 tools/medir_referencia.py --salida "$OUT/referencias.json"
BRUMA_TEST_OUTPUT="$OUT/repeticion" python3 tools/medir_firmada.py --continuo
```

Para localizar las muestras residuales, repetimos los recorridos de lectura en dos órdenes inversos. El desglose usa la hora de cada paquete del emulador. Para reproducirlo con Bash, usa las mismas variables del bloque anterior. El intervalo de 14 segundos incluye la preparación, el giro, el regreso y el tiempo en pausa.

```bash
for ronda in 1 2; do
  if [ "$ronda" = 1 ]; then
    casos="base-privada tono-privada tono-normal base-normal"
  else
    casos="base-normal tono-normal tono-privada base-privada"
  fi
  for caso in $casos; do
    opciones=(--por-etapas)
    case "$caso" in base-*) opciones+=(--sin-audio) ;; esac
    case "$caso" in *-privada) opciones+=(--privada) ;; esac
    python3 tools/probar_lectura_apk.py "${opciones[@]}" --salida "$OUT/detalle-$ronda-$caso.json"
  done
done
```

Para comprobar la posición de lectura y el recuento de vistas, parte de una instalación de prueba limpia en el emulador desechable. Ejecuta `python3 tools/probar_reaperturas.py --salida "$OUT/ciclos-normal.json"`. En otra instalación limpia, usa `python3 tools/probar_reaperturas.py --privada --salida "$OUT/ciclos-privada.json"`. Para la serie de 60 aperturas añade `--prolongada` al ensayo normal y elige otra ruta de salida. El registro contiene el desglose de memoria al leer y al volver a la página. El ZIP incluye el código optimizado. Las mediciones de la primera compilación se conservan para comparación. Cada ejecución crea su propio sitio temporal de bucle local. Se necesitan la variable `BRUMA_PAQUETE` y los mismos ajustes de pantalla.

El segundo reproductor y los dos controles son aplicaciones de laboratorio independientes. En `BrumaClasico`, `Bruma16K` o `BrumaNuevo` define `LAB_KEY` con la ruta de un almacén temporal y `LAB_PASS` con la de su archivo privado de contraseña. Usa un almacén de ensayo separado de las identidades de firma del proyecto.

```sh
bash tools/convivencia/compilar.sh > "$OUT/compilacion-auxiliar.txt"
AUX="$(head -1 "$OUT/compilacion-auxiliar.txt")"
for app in testigo control receptor; do adb install -r "$AUX/$app.apk"; done
export BRUMA_COEX_OUTPUT="$OUT/foco" BRUMA_KEYS_OUTPUT="$OUT/mandos"
for modo in solo control normal privada regreso automatico; do
  python3 tools/convivencia/convivencia.py "$modo"
done
for modo in solo normal privada; do python3 tools/convivencia/mandos.py "$modo"; done
python3 tools/probar_lectura_apk.py --otra-app --salida "$OUT/lecturaext-normal.json"
python3 tools/probar_lectura_apk.py --otra-app --privada --salida "$OUT/lecturaext-privada.json"
python3 tools/probar_subtitulos_apk.py --otra-app --salida "$OUT/simultanea-normal.json"
python3 tools/probar_subtitulos_apk.py --otra-app --privada --salida "$OUT/simultanea-privada.json"
```

Repite el giro de pantalla con la aplicación auxiliar en primer plano y el navegador detenido. Compara esos controles con dos lecturas por perfil, en dos órdenes inversos. Ejecuta el bucle en Bash.

```sh
mkdir -p "$OUT/continuidad"
for ronda in 1 2; do
  orden="solo normal privada"
  if [ "$ronda" = 2 ]; then orden="privada normal solo"; fi
  for caso in $orden; do
    destino="$OUT/continuidad/$ronda-$caso.json"
    case "$caso" in
      solo) python3 tools/convivencia/solo_giro.py --salida "$destino" ;;
      normal) python3 tools/probar_lectura_apk.py --otra-app --salida "$destino" ;;
      privada) python3 tools/probar_lectura_apk.py --otra-app --privada --salida "$destino" ;;
    esac
  done
done
```

### Bluetooth virtual

Con un único emulador desechable y Netsim local, inicia `python3 tools/receptor_virtual.py --dir "$OUT/bt"` en otra terminal con las mismas variables. Dentro de Android empareja el receptor **Bruma Lab** de la versión correspondiente. Espera a que aparezca como salida multimedia. No se usa el Bluetooth del equipo anfitrión.

```sh
python3 tools/medir_bluetooth.py --dir "$OUT/bt" control
python3 tools/medir_bluetooth.py --dir "$OUT/bt" fondo
python3 tools/medir_bluetooth.py --dir "$OUT/bt" aplicacion
python3 tools/medir_bluetooth.py --dir "$OUT/bt" control --nombre segundo
python3 tools/medir_bluetooth.py --dir "$OUT/bt" desconexion
python3 tools/medir_bluetooth.py --dir "$OUT/bt" cerrar
```

Para medir la desconexión sin Bruma, olvida el receptor de laboratorio en el emulador, vuelve a iniciar `receptor_virtual.py` con otra carpeta vacía y empareja de nuevo el receptor virtual. En esa carpeta repite `control`, `desconexion-fondo` y `cerrar`. Este último ensayo comprueba que el proceso del navegador siga detenido durante el cambio de ruta.

## Comprobación manual en un teléfono

El ZIP incluye el relato **La otra orilla** y **Una noche en el lago**, un ejemplo original con imagen en movimiento y dos pistas WebVTT. El vídeo no lleva audio de origen. Permite probar la elección de idioma y la vuelta a la configuración inicial sin riesgo de que el clip suene en otro reproductor. Para comprobar el silencio con señal se usaron fuentes distintas en los ensayos anteriores.

En un equipo con Python y Android Platform Tools, abre la terminal en la carpeta extraída. Con un teléfono de pruebas ya autorizado para depuración USB, inicia `python3 tools/servir_ejemplo.py`. El servidor solo entrega el relato, la página del vídeo, la portada, el vídeo y sus dos pistas a través del bucle local. No requiere FFmpeg para abrir el ejemplo incluido.

En otra terminal ejecuta `adb -s SERIAL reverse tcp:18769 tcp:18769` con el identificador del teléfono de pruebas. En **Bruma 1.5 · Prueba** escribe `http://127.0.0.1:18769/`, incluida la parte `http://`. Al terminar, usa `adb -s SERIAL reverse --remove tcp:18769`, cierra el servidor con Ctrl+C y revoca la autorización de depuración si solo la habilitaste para el ensayo.

Para probar la lectura, abre `http://127.0.0.1:18769/lectura`. Pulsa **Menú → Modo de lectura**, elige **Aa → Papel** y vuelve a la lectura. Busca «vela», avanza y retrocede. Sal de la búsqueda, abre el índice y toca **La vela pequeña**. Revisa la dirección de **Una noche en el lago** y abre el enlace. Inicia el vídeo en el sitio y prueba **Menú → Pausar vídeos**. El tiempo debe quedar fijo. Vuelve a reproducirlo con el control de la página.

### Probar una pista con señal, sin depender de una página externa

Con FFmpeg instalado en el equipo, ejecuta `python3 tools/sitio_video.py`. Generará veinte segundos de imagen en movimiento con un tono de 730 Hz. La fuente se repite al reproducirla. **Puede sonar fuera de Bruma.** Empieza con el altavoz del teléfono al mínimo audible y sin auriculares. Mantén el teléfono de pruebas a mano para detener la reproducción si se oye algo.

1. En otra terminal ejecuta `adb -s SERIAL reverse tcp:18767 tcp:18767`. Sustituye `SERIAL` por el identificador del teléfono de pruebas en cada comando.
2. Abre `http://127.0.0.1:18767/cine` en una pestaña normal de Bruma de prueba. En vertical, pulsa **Reproducir vídeo**. Observa el movimiento, elige español y gira la pantalla. Vuelve a vertical para acceder a los controles. Repite en privado. Cierra las dos pestañas.
3. Si la primera pasada fue silenciosa, prueba con otro reproductor ya activo. Verifica a qué aplicación llegan las órdenes de reproducción y pausa. Para cada nueva salida comprueba primero su propio nivel de volumen.
4. Cierra las pestañas, termina el servidor con Ctrl+C y ejecuta `adb -s SERIAL reverse --remove tcp:18767`. Retira el acceso de depuración al finalizar.

| Comprobación pendiente en hardware real | Resultado esperado |
| --- | --- |
| Inicio, reproducción normal y privada | La página se abre solo con ambas protecciones. El vídeo avanza en silencio. El modo privado se identifica por escrito. |
| Leer, buscar y volver al sitio | Se conserva la página, los campos editados y el desplazamiento si el sitio no los cambia. El lector no envía la búsqueda a un servicio externo. |
| Lectura privada y teclado externo | El foco permanece en el panel activo. Los cambios privados de letra y fondo no se guardan. Comprueba las tres orientaciones del recorrido sin sacar capturas del contenido privado. |
| Pausar un vídeo con otra aplicación reproduciendo audio | El vídeo de la página queda en pausa. La otra aplicación mantiene su reproducción, volumen y controles. |
| Elegir español, cambiar a inglés y deshacer | El texto cambia con el vídeo. **Deshacer mi selección** devuelve el estado previo. El control del volumen del teléfono conserva su posición. |
| Una fuente local de prueba con señal, a volumen inicial bajo | El altavoz, el cable, USB y los auriculares Bluetooth físicos permanecen sin sonido web. Repite al conectar, desconectar y volver a la aplicación. |
| Otra aplicación sonando antes de abrir Bruma | Sin pausas ni cambios de nivel atribuibles a la página. Los mandos, la pantalla bloqueada y la sesión multimedia siguen correspondiendo a esa aplicación. |
| TalkBack, letra grande, orientación horizontal, poco espacio y pérdida de red | Las acciones siguen identificables y accesibles. Si falla una pista, se conserva la protección y la navegación. |
| Actualizar sobre la distribución anterior con la firma original | Sin desinstalar ni borrar datos, se recuperan pestañas normales, favorito, preferencias y excepciones. El perfil privado anterior no se reutiliza. |

Antes de distribuir, detén la publicación si detectas sonido de una página, una alteración del volumen o del foco, un documento sin protección, la recuperación de datos cuyo borrado ya fue aceptado o una exposición de datos privados.
