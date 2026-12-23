<p align="center">
  <a href="README.md">English</a> ·
  <b>Deutsch</b> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.it.md">Italiano</a> ·
  <a href="README.ru.md">Русский</a>
</p>

<p align="center">
  <a href="https://dnsbunker.org/de/">
    <picture>
      <source media="(max-width: 600px)" srcset="artwork/readme/de/hero-small.svg">
      <img src="artwork/readme/de/hero.svg" width="100%" alt="DNSBunker für Android: Der Filter vor dem Klick. Verschlüsselter DNS, direkt aus Frankfurt. Werbung, Tracker, Phishing und Malware bleiben draußen.">
    </picture>
  </a>
</p>

<p align="center">
  <a href="https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk"><img src="artwork/readme/de/download.svg" height="56" alt="App herunterladen"></a>
  <a href="https://dnsbunker.org/de/#configuration"><img src="artwork/readme/de/setup.svg" height="56" alt="Ohne App einrichten"></a>
</p>

<p align="center">
  <b>Kostenlos · nicht-kommerziell · ohne Anmeldung</b><br>
  Ab Android 5.0 · Open Source (GPL-3.0) · aktualisiert sich selbst
</p>

**Du erzählst auch nicht jedem, wo du hingehst. Warum sollte dein DNS es tun?**

Bevor eine App oder eine Website etwas laden kann, fragt dein Handy einen DNS-Server nach der Adresse. Oft geschieht das unverschlüsselt, und das Netz, in dem du gerade bist, kann mitlesen. Und niemand prüft, ob die Adresse zu einem Tracker oder zu Betrügern gehört.

DNSBunker kümmert sich um beides. Die App schickt diese Anfragen verschlüsselt an einen Resolver in Frankfurt. Steht eine Domain auf einer der Sperrlisten, lautet die Antwort „gibt es nicht“, und dein Handy verbindet sich gar nicht erst damit. Das wirkt auch in deinen Apps, nicht nur im Browser.

<p align="center">
  <picture>
    <source media="(max-width: 600px)" srcset="artwork/readme/de/letter-small.svg">
    <img src="artwork/readme/de/letter.svg" width="100%" alt="Ohne Verschlüsselung ist eine DNS-Anfrage wie eine Postkarte: Dein WLAN, dein Provider und alle dazwischen lesen mit. Mit DNSBunker ist sie wie ein versiegelter Brief: Sichtbar ist nur der Empfänger.">
  </picture>
</p>

## Wofür DNSBunker steht

- **Keine Abfrageprotokolle.** DNSBunker führt keine Liste der Domains, die du abfragst. Deine IP-Adresse und deine Anfragen werden nie auf die Festplatte geschrieben. Niemand, auch nicht der Betreiber, kann später nachsehen, welche Seiten du besucht hast.
- **Kein Geschäft mit deinen Daten.** Keine Werbung, keine Investoren, kein Handel mit Daten. DNSBunker ist ein privates, nicht-kommerzielles Projekt aus Deutschland, und der Betreiber bezahlt den Server selbst.
- **Keine versteckten Absichten.** DNSBunker sperrt nur, was in den [veröffentlichten Listen](https://dnsbunker.org/de/#filtering) steht: HaGeZi Pro, HaGeZi TIF und eine kurze eigene Liste. Sperren aus politischen oder kommerziellen Gründen gibt es nicht.
- **Verschlüsselt oder gar nicht.** Der Server beantwortet nur verschlüsselte Anfragen. Erreicht die App ihn nicht, schlagen Anfragen fehl, statt dein Handy im Klartext zu verlassen. Wenn du möchtest, kannst du einen Ersatz festlegen.
- **Offene Bücher.** Der Quellcode der App ist offen, und jede Version ist signiert. Anfragen nach Nutzerdaten und Sperranordnungen stehen auf der [Transparenzseite](https://dnsbunker.org/de/#transparency).

## Was die App kann

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="artwork/readme/de/app-still.webp">
  <img src="artwork/readme/de/app.webp" align="right" width="310" alt="Die App in Bewegung, mit Beispieldaten: Der DNS-Schutz ist aktiv, die Statistik zeigt blockierte Domains nach App, und eine App wird vom WLAN und vom Mobilfunk getrennt.">
</picture>

- **Schutz zum Zuschauen.** Die Startseite zeigt live und für die letzten zwei Stunden, was beantwortet und was blockiert wird.
- **Sehen, welche App fragt.** Schalte die Liste der blockierten Domains ein. Dann siehst du, welche App welchen Tracker erreichen wollte und wie oft. *(ab Android 11)*
- **Apps vom Netz nehmen.** Trenne eine App vom WLAN, vom Mobilfunk oder von beidem. *(ab Android 11)*
- **Deine Regeln.** Sperre oder erlaube jede Domain. Füge eigene Blocklisten im AdBlock- und AdGuard-Format hinzu, die App hält sie aktuell.
- **Killswitch ab Werk.** Ist DNSBunker nicht erreichbar, wechselt nichts heimlich zu unverschlüsseltem DNS.
- **Findet den besten Weg.** DNS über HTTPS, QUIC oder TLS: Die App misst in jedem Netz, was am besten funktioniert, und wechselt von selbst.
- **Schnell.** Antworten aus dem Cache sind sofort da.
- **Passt in deinen Alltag.** Pause auf Knopfdruck, Kachel in den Schnelleinstellungen, Ausnahmen für Apps und WLANs, Hilfe bei der Anmeldung in öffentlichen WLANs, Android Auto sowie Tor über Orbot oder dein eigener Proxy.
- **Behält alles für sich.** Keine Werbung, keine Tracker, keine Telemetrie, kein Konto. Updates werden nur installiert, wenn Prüfsumme und Signaturzertifikat stimmen.
- **Sechs Sprachen.** Deutsch, Englisch, Französisch, Spanisch, Italienisch und Russisch.

Das [Handbuch](docs/GUIDE.md) erklärt jede Einstellung (auf Englisch).

<br clear="both">

## In drei Schritten startklar

1. [Lade **DNSBunker.apk** herunter](https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk) und öffne die Datei auf deinem Handy. Android bittet dich, Installationen aus deinem Browser zu erlauben.
2. Stelle ab Android 9 in den Netzwerkeinstellungen **Privates DNS** auf **Aus**. Solange es aktiv ist, kann die App dich nicht schützen.
3. Öffne DNSBunker, tippe auf **Schutz aktivieren** und erlaube die VPN-Verbindung. Das VPN bleibt auf deinem Handy und dient nur dem Filter. Dein Datenverkehr nimmt keinen Umweg über einen fremden Server.

## Geht auch ohne App

iPhone, iPad, Windows, macOS, Linux, Browser und Router können denselben Filter nutzen. Die [Anleitung](https://dnsbunker.org/de/#configuration) führt dich Schritt für Schritt durch. Das sind die Adressen:

| Protokoll | Adresse |
|---|---|
| DNS over TLS, Privates DNS (Android) | `dnsbunker.org` |
| DNS over HTTPS | `https://dnsbunker.org/dns-query` |
| DNS over QUIC | `quic://dnsbunker.org` |

## Was DNSBunker nicht kann

- DNSBunker sperrt ganze Domains. Werbung von derselben Domain wie der Inhalt bleibt, zum Beispiel Videowerbung auf YouTube. Dort hilft ein Werbeblocker im Browser.
- DNSBunker filtert DNS und verbirgt deine IP-Adresse nicht. Dein Provider sieht weiterhin, mit welchen IP-Adressen du dich verbindest.
- Apps mit eigenem verschlüsseltem DNS können den Filter umgehen. Eine solche App kannst du in DNSBunker vom Netz nehmen.
- Android lässt immer nur eine VPN-App zu, und DNSBunker braucht diesen Platz für den Filter.
- Virenschutz und Vorsicht bei verdächtigen Links ersetzt DNSBunker nicht.

Ist etwas gesperrt, das du brauchst? Erlaube die Domain in der App und melde sie bei [HaGeZi](https://github.com/hagezi/dns-blocklists/issues), denn von dort kommen die Listen.

## Eine Version prüfen

Zu jeder Version gehören `SHA256SUMS` und OpenPGP-Signaturen (`.asc`), erstellt mit dem Release-Schlüssel von DNSBunker. Den öffentlichen Schlüssel findest du unter <https://github.com/DNSBunker.gpg>. Das ist sein Fingerabdruck:

```
C062 8376 18FD 65ED 2BED  1163 1E89 5311 330D 6DB7
```

```sh
curl -s https://github.com/DNSBunker.gpg | gpg --import
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum -c SHA256SUMS
```

Seit Version 0.3.9 ist die APK mit dem Zertifikat signiert, das diesen SHA-256-Fingerabdruck hat. Prüfen kannst du das mit `apksigner verify --print-certs DNSBunker-<version>.apk`:

```
3219c0298d51f498134faf32b4b43d91400a0d891e44d7e21ad57ec908de2e93
```

<details>
<summary><b>Umstieg von 0.3.8 oder älter</b></summary>

Beim Umstieg von 0.3.8 oder älter musst du die App einmal neu installieren, weil sich der Android-Signaturschlüssel geändert hat. Brich das Update in der App ab, lade zuerst die neue APK herunter, prüfe sie und notiere dir deine Einstellungen. Beim Deinstallieren gehen sie verloren, und der Schutz ist unterbrochen. Deinstalliere die alte App, installiere die neue APK, verbinde dich und erlaube den VPN-Zugriff erneut. Stelle deine Regeln wieder her und prüfe in Android die Einstellungen für das durchgehend aktive VPN und die Sperre von Verbindungen ohne VPN.

Bis 0.3.8 hatte das APK-Zertifikat den SHA-256-Fingerabdruck `f13a62cbbaded75adbdc7583075b6adfa851cf7badc6dc40aa46969b5eb2ee16`.

</details>

## Mehr zu DNSBunker

- [Handbuch](docs/GUIDE.md): alle Einstellungen im Detail, vom Always-on-VPN bis zu Proxy und Orbot (auf Englisch)
- [Bauen und testen](docs/BUILDING.md): die App selbst aus dem Quellcode bauen (auf Englisch)
- [Alle Versionen](https://github.com/DNSBunker/DNSBunker-Android-App/releases) mit Versionshinweisen
- [Datenschutzerklärung](https://dnsbunker.org/de/privacy.html) und [Nutzungsbedingungen](https://dnsbunker.org/de/tos.html)

## Weitersagen

Hilft dir DNSBunker? Dann gib dem Projekt einen Stern und erzähl allen davon, die Werbung und Tracker satthaben. [Fehler und Ideen kannst du hier melden.](https://github.com/DNSBunker/DNSBunker-Android-App/issues) Sicherheitslücken bitte an <security@dnsbunker.org>.

Wenn du dich an den Serverkosten beteiligen möchtest, kannst du [DNSBunker über Liberapay unterstützen](https://liberapay.com/xRuffKez). Dienst und App bleiben für alle kostenlos, auch ohne Beitrag.

## Lizenz

DNSBunker für Android ist freie Software unter der [GNU General Public License](LICENSE), Version 3 oder nach deiner Wahl jeder späteren Version. Mitgelieferte Komponenten anderer und ihre Lizenzen stehen in [licenses/NOTICE.md](licenses/NOTICE.md). Die Sperrlisten kommen von [HaGeZi](https://github.com/hagezi/dns-blocklists). Vielen Dank!
