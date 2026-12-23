<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.fr.md">Français</a> ·
  <b>Italiano</b> ·
  <a href="README.ru.md">Русский</a>
</p>

<p align="center">
  <a href="https://dnsbunker.org/it/">
    <picture>
      <source media="(max-width: 600px)" srcset="artwork/readme/it/hero-small.svg">
      <img src="artwork/readme/it/hero.svg" width="100%" alt="DNSBunker per Android: il filtro prima del clic. DNS cifrato, direttamente da Francoforte. Pubblicità, tracker, phishing e malware restano fuori.">
    </picture>
  </a>
</p>

<p align="center">
  <a href="https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk"><img src="artwork/readme/it/download.svg" height="56" alt="Scarica l’app"></a>
  <a href="https://dnsbunker.org/it/#configuration"><img src="artwork/readme/it/setup.svg" height="56" alt="Configura senza l’app"></a>
</p>

<p align="center">
  <b>Gratuito · non commerciale · senza registrazione</b><br>
  Android 5.0 o successivo · Open source (GPL-3.0) · si aggiorna da sola
</p>

**Non diresti a tutti dove stai andando. Perché dovrebbe farlo il tuo DNS?**

Prima che un’app o un sito possa caricare qualcosa, il telefono chiede l’indirizzo a un server DNS. Spesso lo fa in chiaro, e la rete che stai usando può leggere la richiesta. Inoltre nessuno controlla se l’indirizzo appartiene a un tracker o a una truffa.

DNSBunker pensa a entrambe le cose. L’app invia queste richieste cifrate a un resolver a Francoforte, in Germania. Se un dominio è in una delle blocklist, la risposta è “non esiste” e il telefono non si collega nemmeno. Funziona anche nelle tue app, non solo nel browser.

<p align="center">
  <picture>
    <source media="(max-width: 600px)" srcset="artwork/readme/it/letter-small.svg">
    <img src="artwork/readme/it/letter.svg" width="100%" alt="Senza cifratura, una query DNS è come una cartolina: il tuo Wi-Fi, il tuo provider e chiunque stia nel mezzo possono leggerla. Con DNSBunker è come una lettera sigillata: si vede solo il destinatario.">
  </picture>
</p>

## I principi di DNSBunker

- **Nessun log delle query.** DNSBunker non conserva alcuna cronologia dei domini che cerchi. Il tuo indirizzo IP e le tue richieste non vengono mai scritti su disco, quindi nessuno, nemmeno il gestore, può verificare in seguito quali siti hai visitato.
- **Nessun affare con i tuoi dati.** Niente pubblicità, niente investitori, nessun commercio di dati. DNSBunker è un progetto privato e non commerciale tedesco, e il gestore paga il server di tasca propria.
- **Nessun secondo fine.** DNSBunker blocca solo ciò che contengono le sue [liste pubbliche](https://dnsbunker.org/it/#filtering): HaGeZi Pro, HaGeZi TIF e una breve lista propria. Non ci sono blocchi per motivi politici o commerciali.
- **Cifrato o niente.** Il server risponde solo a query cifrate. Se l’app non riesce a raggiungerlo, le query falliscono invece di uscire in chiaro dal telefono. Se vuoi, puoi impostare un server di riserva.
- **Tutto alla luce del sole.** L’app è open source e ogni versione è firmata. Le richieste di dati degli utenti e gli ordini di blocco sono pubblicati nella [pagina sulla trasparenza](https://dnsbunker.org/it/#transparency).

## Cosa sa fare l’app

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="artwork/readme/it/app-still.webp">
  <img src="artwork/readme/it/app.webp" align="right" width="310" alt="L’app in movimento, con dati di esempio: la protezione DNS è attiva, le statistiche mostrano i domini bloccati per app e un’app viene esclusa dal Wi-Fi e dai dati mobili.">
</picture>

- **Protezione in diretta.** La schermata iniziale mostra cosa riceve risposta e cosa viene bloccato, in tempo reale e nelle ultime due ore.
- **Scopri quale app chiede.** Attiva l’elenco dei domini bloccati e vedi quale app voleva contattare quale tracker, e quante volte. *(Android 11 o successivo)*
- **Togli la rete alle app.** Escludi un’app dal Wi-Fi, dai dati mobili o da entrambi. *(Android 11 o successivo)*
- **Le tue regole.** Blocca o consenti qualsiasi dominio. Aggiungi blocklist nel formato AdBlock e AdGuard, e l’app le tiene aggiornate.
- **Killswitch predefinito.** Se DNSBunker non è raggiungibile, nulla passa di nascosto a un DNS non cifrato.
- **Trova la strada migliore.** DNS su HTTPS, QUIC o TLS: l’app misura cosa funziona meglio in ogni rete e cambia da sola.
- **Veloce.** Le risposte già in cache arrivano subito.
- **Si adatta alla tua giornata.** Pausa con un tocco, riquadro nelle impostazioni rapide, eccezioni per app e reti Wi-Fi, aiuto per l’accesso alle reti Wi-Fi pubbliche, Android Auto e Tor tramite Orbot o il tuo proxy.
- **Discreta.** Niente pubblicità, niente tracker, niente telemetria, nessun account. Gli aggiornamenti si installano solo se il checksum e il certificato di firma corrispondono.
- **Sei lingue.** Italiano, inglese, tedesco, francese, spagnolo e russo.

La [guida all’uso](docs/GUIDE.md) spiega ogni impostazione (in inglese).

<br clear="both">

## Pronta in tre passi

1. [Scarica **DNSBunker.apk**](https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk) sul telefono e apri il file. Android ti chiede di consentire l’installazione dal browser.
2. Su Android 9 o successivo disattiva **DNS privato** nelle impostazioni di rete. Finché è attivo, l’app non può proteggerti.
3. Apri DNSBunker, tocca **Attiva protezione** e consenti la connessione VPN. La VPN resta sul telefono e serve solo al filtro. Il tuo traffico non fa deviazioni attraverso un server esterno.

## Funziona anche senza l’app

iPhone, iPad, Windows, macOS, Linux, browser e router possono usare lo stesso filtro. La [guida alla configurazione](https://dnsbunker.org/it/#configuration) ti accompagna passo passo. Questi sono gli indirizzi:

| Protocollo | Indirizzo |
|---|---|
| DNS over TLS, DNS privato di Android | `dnsbunker.org` |
| DNS over HTTPS | `https://dnsbunker.org/dns-query` |
| DNS over QUIC | `quic://dnsbunker.org` |

## Cosa DNSBunker non può fare

- DNSBunker blocca domini interi. Gli annunci serviti dallo stesso dominio del contenuto restano, come gli annunci video di YouTube. Lì aiuta un ad blocker nel browser.
- Filtra il DNS e non nasconde il tuo indirizzo IP. Il tuo provider vede ancora a quali indirizzi IP ti colleghi.
- Le app con un proprio DNS cifrato possono aggirare il filtro. In DNSBunker puoi togliere la rete a un’app del genere.
- Android consente una sola app VPN alla volta, e DNSBunker ha bisogno di quel posto per il suo filtro.
- Non sostituisce l’antivirus né la prudenza con i link sospetti.

È bloccato qualcosa che ti serve? Consenti il dominio nell’app e segnalalo a [HaGeZi](https://github.com/hagezi/dns-blocklists/issues), perché le liste vengono da lì.

## Verificare una versione

Ogni versione contiene `SHA256SUMS` e firme OpenPGP (`.asc`) create con la chiave di rilascio di DNSBunker. La chiave pubblica è su <https://github.com/DNSBunker.gpg> e questa è la sua impronta:

```
C062 8376 18FD 65ED 2BED  1163 1E89 5311 330D 6DB7
```

```sh
curl -s https://github.com/DNSBunker.gpg | gpg --import
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum -c SHA256SUMS
```

Dalla versione 0.3.9 l’APK è firmato con il certificato che ha questa impronta SHA-256. Puoi verificarla con `apksigner verify --print-certs DNSBunker-<version>.apk`:

```
3219c0298d51f498134faf32b4b43d91400a0d891e44d7e21ad57ec908de2e93
```

<details>
<summary><b>Passare dalla 0.3.8 o da una versione precedente</b></summary>

Per passare dalla 0.3.8 o da una versione precedente bisogna reinstallare l’app una sola volta, perché la chiave di firma Android è cambiata. Annulla l’aggiornamento nell’app, scarica e verifica prima il nuovo APK, poi annota le tue impostazioni. La disinstallazione le cancella e interrompe la protezione. Disinstalla la vecchia app, installa il nuovo APK, connettiti e consenti di nuovo l’accesso alla VPN. Ripristina le tue regole e controlla in Android le impostazioni della VPN sempre attiva e del blocco delle connessioni senza VPN.

Fino alla 0.3.8 l’impronta SHA-256 del certificato dell’APK era `f13a62cbbaded75adbdc7583075b6adfa851cf7badc6dc40aa46969b5eb2ee16`.

</details>

## Per saperne di più

- [Guida all’uso](docs/GUIDE.md): tutte le impostazioni in dettaglio, dalla VPN sempre attiva al proxy e a Orbot (in inglese)
- [Compilare e testare](docs/BUILDING.md): come compilare l’app dal codice sorgente (in inglese)
- [Tutte le versioni](https://github.com/DNSBunker/DNSBunker-Android-App/releases) con le note di rilascio
- [Informativa sulla privacy](https://dnsbunker.org/it/privacy.html) e [termini di servizio](https://dnsbunker.org/it/tos.html)

## Passaparola

DNSBunker ti è utile? Dai una stella al progetto e parlane con chi non ne può più di pubblicità e tracker. Puoi [segnalare errori e idee qui](https://github.com/DNSBunker/DNSBunker-Android-App/issues). Per problemi di sicurezza scrivi a <security@dnsbunker.org>.

Se vuoi contribuire alle spese del server, puoi [sostenere DNSBunker su Liberapay](https://liberapay.com/xRuffKez). Il servizio e l’app restano gratuiti per tutti, con o senza contributo.

## Licenza

DNSBunker per Android è software libero con licenza [GNU General Public License](LICENSE), versione 3 o, a tua scelta, qualsiasi versione successiva. I componenti di terze parti inclusi e le loro licenze sono elencati in [licenses/NOTICE.md](licenses/NOTICE.md). Le blocklist sono di [HaGeZi](https://github.com/hagezi/dns-blocklists). Grazie!
