# Launcher TV

Limpia y personaliza una tele o un reproductor con Android TV o Google TV **desde el móvil, sin ordenador**. En el móvil no se instala nada: la tele muestra un código QR y el panel se abre en el navegador del iPhone o del Android.

**[Página de descarga e instrucciones](https://jonathanpissurno46.github.io/launcher-tv/)**

Código para la app Downloader de la tele: **9326740**

## Qué hace

- «Optimizar mi tele» lo hace todo de una vez, desde la tele o desde el móvil.
- Quita publicidad, sugerencias y seguimiento, sin borrar las apps.
- Libera memoria, vacía cachés y borra instaladores descargados.
- Instala «Inicio», una pantalla sin anuncios con fondos, modelos, letras y orden de apps a tu gusto.
- Guarda una copia antes del primer cambio y permite deshacerlo todo.
- Protege las apps del sistema: lo que no conoce no se puede quitar.

## Qué necesita

- Android 8 o posterior en la tele, y el móvil en el mismo WiFi.
- **Depuración USB** activada en las opciones de desarrollador.
- Que el aparato abra la depuración en la red (puerto 5555). Los que solo admiten depuración inalámbrica con código todavía no funcionan.

Probado en una Xiaomi MiTV-MOSR1 con Android 11. En otros modelos debería funcionar, pero no está comprobado.

## Seguridad

- La app habla con la depuración de la propia tele. No envía datos a ningún servidor.
- El panel solo responde a quien tenga el código secreto del QR. Usa HTTP dentro de tu red, así que úsalo en un WiFi de confianza.
- «Inicio» consulta el tiempo en Open-Meteo y, para saber la zona, usa la ubicación de Android, ipwho.is y BigDataCloud.
- Al terminar, «He terminado: proteger la tele» apaga la depuración y las opciones de desarrollador.

## Compilar

`tele-facil/probar.sh` ejecuta las pruebas con una tele simulada y `tele-facil/compilar.sh` genera las dos apps. Hace falta Java 17, Gradle y el SDK de Android.

Proyecto personal, sin relación con Xiaomi ni con Google.
