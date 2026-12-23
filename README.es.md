<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <b>Español</b> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.it.md">Italiano</a> ·
  <a href="README.ru.md">Русский</a>
</p>

<p align="center">
  <a href="https://dnsbunker.org/es/">
    <picture>
      <source media="(max-width: 600px)" srcset="artwork/readme/es/hero-small.svg">
      <img src="artwork/readme/es/hero.svg" width="100%" alt="DNSBunker para Android: el filtro antes del clic. DNS cifrado, directo desde Fráncfort. Anuncios, rastreadores, phishing y malware se quedan fuera.">
    </picture>
  </a>
</p>

<p align="center">
  <a href="https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk"><img src="artwork/readme/es/download.svg" height="56" alt="Descargar la app"></a>
  <a href="https://dnsbunker.org/es/#configuration"><img src="artwork/readme/es/setup.svg" height="56" alt="Configurar sin la app"></a>
</p>

<p align="center">
  <b>Gratis · sin ánimo de lucro · sin registro</b><br>
  Android 5.0 o posterior · Código abierto (GPL-3.0) · se actualiza sola
</p>

**No le cuentas a todo el mundo adónde vas. ¿Por qué debería hacerlo tu DNS?**

Antes de que una app o una web pueda cargar algo, tu móvil pregunta la dirección a un servidor DNS. A menudo lo hace sin cifrar, y la red que estás usando puede leer la consulta. Además, nadie comprueba si la dirección pertenece a un rastreador o a una estafa.

DNSBunker se ocupa de ambas cosas. La app envía esas consultas cifradas a un resolver en Fráncfort (Alemania). Si un dominio está en una de las listas de bloqueo, la respuesta es «no existe» y tu móvil ni siquiera llega a conectarse. Funciona también en tus apps, no solo en el navegador.

<p align="center">
  <picture>
    <source media="(max-width: 600px)" srcset="artwork/readme/es/letter-small.svg">
    <img src="artwork/readme/es/letter.svg" width="100%" alt="Sin cifrado, una consulta DNS es como una postal: tu wifi, tu proveedor y cualquiera en medio pueden leerla. Con DNSBunker es como una carta sellada: solo se ve el destinatario.">
  </picture>
</p>

## Qué defiende DNSBunker

- **Sin registros de consultas.** DNSBunker no guarda ningún historial de los dominios que consultas. Tu dirección IP y tus consultas nunca se escriben en disco, así que nadie, ni siquiera el operador, puede comprobar después qué sitios visitaste.
- **Sin negocio con tus datos.** Sin publicidad, sin inversores y sin comercio de datos. DNSBunker es un proyecto privado y sin ánimo de lucro de Alemania, y el operador paga el servidor de su bolsillo.
- **Sin intenciones ocultas.** DNSBunker solo bloquea lo que contienen sus [listas publicadas](https://dnsbunker.org/es/#filtering): HaGeZi Pro, HaGeZi TIF y una breve lista propia. No hay bloqueos por motivos políticos o comerciales.
- **Cifrado o nada.** El servidor solo responde a consultas cifradas. Si la app no puede llegar a él, las consultas fallan en vez de salir de tu móvil en texto claro. Si lo prefieres, puedes configurar un servidor de respaldo.
- **Todo a la vista.** La app es de código abierto y cada versión está firmada. Las solicitudes de datos de usuarios y las órdenes de bloqueo se publican en la [página de transparencia](https://dnsbunker.org/es/#transparency).

## Qué puede hacer la app

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="artwork/readme/es/app-still.webp">
  <img src="artwork/readme/es/app.webp" align="right" width="310" alt="La app en movimiento, con datos de ejemplo: la protección DNS está activa, las estadísticas muestran los dominios bloqueados por app y una app se queda sin wifi ni datos móviles.">
</picture>

- **Protección a la vista.** La pantalla de inicio muestra qué se responde y qué se bloquea, en directo y durante las dos últimas horas.
- **Descubre qué app pregunta.** Activa la lista de dominios bloqueados y verás qué app quería contactar con qué rastreador y cuántas veces. *(Android 11 o posterior)*
- **Deja apps sin red.** Corta a una app la wifi, los datos móviles o ambos. *(Android 11 o posterior)*
- **Tus reglas.** Bloquea o permite cualquier dominio. Añade listas de bloqueo en formato AdBlock y AdGuard, y la app las mantiene al día.
- **Killswitch de serie.** Si DNSBunker no está disponible, nada cambia a un DNS sin cifrar a tus espaldas.
- **Encuentra la mejor ruta.** DNS sobre HTTPS, QUIC o TLS: la app mide qué funciona mejor en cada red y cambia sola.
- **Rápida.** Las respuestas que están en la caché llegan al instante.
- **Encaja en tu día a día.** Pausa con un toque, botón en los ajustes rápidos, excepciones para apps y redes wifi, ayuda para iniciar sesión en wifis públicas, Android Auto y Tor a través de Orbot o tu propio proxy.
- **Discreta.** Sin anuncios, sin rastreadores, sin telemetría y sin cuenta. Las actualizaciones solo se instalan si coinciden la suma de comprobación y el certificado de firma.
- **Seis idiomas.** Español, inglés, alemán, francés, italiano y ruso.

La [guía de uso](docs/GUIDE.md) explica cada ajuste (en inglés).

<br clear="both">

## Lista en tres pasos

1. [Descarga **DNSBunker.apk**](https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk) en tu móvil y abre el archivo. Android te pide que permitas instalar apps desde tu navegador.
2. En Android 9 o posterior, desactiva **DNS privado** en los ajustes de red. Mientras esté activo, la app no puede protegerte.
3. Abre DNSBunker, toca **Activar protección** y permite la conexión VPN. La VPN se queda en tu móvil y solo sirve para el filtro. Tu tráfico no da ningún rodeo por un servidor ajeno.

## También funciona sin la app

El iPhone, el iPad, Windows, macOS, Linux, los navegadores y los routers pueden usar el mismo filtro. La [guía de configuración](https://dnsbunker.org/es/#configuration) te lleva paso a paso. Estas son las direcciones:

| Protocolo | Dirección |
|---|---|
| DNS over TLS, DNS privado de Android | `dnsbunker.org` |
| DNS over HTTPS | `https://dnsbunker.org/dns-query` |
| DNS over QUIC | `quic://dnsbunker.org` |

## Lo que DNSBunker no puede hacer

- DNSBunker bloquea dominios completos. La publicidad que llega desde el mismo dominio que el contenido se queda, como los anuncios de vídeo de YouTube. Ahí ayuda un bloqueador de anuncios en el navegador.
- Filtra el DNS y no oculta tu dirección IP. Tu proveedor sigue viendo a qué direcciones IP te conectas.
- Las apps con su propio DNS cifrado pueden eludir el filtro. Desde DNSBunker puedes dejar sin red a una app así.
- Android solo admite una app VPN a la vez, y DNSBunker necesita ese lugar para su filtro.
- No sustituye al antivirus ni a la prudencia ante enlaces sospechosos.

¿Se bloquea algo que necesitas? Permite el dominio en la app y comunícalo a [HaGeZi](https://github.com/hagezi/dns-blocklists/issues), porque de ahí vienen las listas.

## Verificar una versión

Cada versión incluye `SHA256SUMS` y firmas OpenPGP (`.asc`) creadas con la clave de publicación de DNSBunker. La clave pública está en <https://github.com/DNSBunker.gpg> y esta es su huella:

```
C062 8376 18FD 65ED 2BED  1163 1E89 5311 330D 6DB7
```

```sh
curl -s https://github.com/DNSBunker.gpg | gpg --import
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum -c SHA256SUMS
```

Desde la versión 0.3.9, el APK está firmado con el certificado que tiene esta huella SHA-256. Puedes comprobarlo con `apksigner verify --print-certs DNSBunker-<version>.apk`:

```
3219c0298d51f498134faf32b4b43d91400a0d891e44d7e21ad57ec908de2e93
```

<details>
<summary><b>Actualizar desde la 0.3.8 o anterior</b></summary>

Para actualizar desde la 0.3.8 o anterior hay que reinstalar la app una sola vez, porque cambió la clave de firma de Android. Cancela la actualización dentro de la app, descarga y verifica primero el nuevo APK y después apunta tus ajustes. Al desinstalar se borran y la protección se interrumpe. Desinstala la app antigua, instala el nuevo APK, conéctate y vuelve a permitir el acceso a la VPN. Restaura tus reglas y revisa en Android los ajustes de VPN siempre activa y de bloqueo de conexiones sin VPN.

Hasta la 0.3.8, la huella SHA-256 del certificado del APK era `f13a62cbbaded75adbdc7583075b6adfa851cf7badc6dc40aa46969b5eb2ee16`.

</details>

## Más sobre DNSBunker

- [Guía de uso](docs/GUIDE.md): todos los ajustes en detalle, desde la VPN siempre activa hasta el proxy y Orbot (en inglés)
- [Compilar y probar](docs/BUILDING.md): cómo compilar la app a partir del código fuente (en inglés)
- [Todas las versiones](https://github.com/DNSBunker/DNSBunker-Android-App/releases) con sus notas
- [Política de privacidad](https://dnsbunker.org/es/privacy.html) y [términos de servicio](https://dnsbunker.org/es/tos.html)

## Corre la voz

¿Te ayuda DNSBunker? Dale una estrella al proyecto y cuéntaselo a quien esté harto de anuncios y rastreadores. Puedes [comunicar errores e ideas aquí](https://github.com/DNSBunker/DNSBunker-Android-App/issues). Para problemas de seguridad, escribe a <security@dnsbunker.org>.

Si quieres contribuir a los gastos del servidor, puedes [apoyar a DNSBunker en Liberapay](https://liberapay.com/xRuffKez). El servicio y la app siguen siendo gratis para todos, aportes o no.

## Licencia

DNSBunker para Android es software libre bajo la [GNU General Public License](LICENSE), versión 3 o, si lo prefieres, cualquier versión posterior. Los componentes de terceros incluidos y sus licencias figuran en [licenses/NOTICE.md](licenses/NOTICE.md). Las listas de bloqueo son de [HaGeZi](https://github.com/hagezi/dns-blocklists). ¡Muchas gracias!
