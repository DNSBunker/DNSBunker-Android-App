<p align="center">
  <b>English</b> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.it.md">Italiano</a> ·
  <a href="README.ru.md">Русский</a>
</p>

<p align="center">
  <a href="https://dnsbunker.org/">
    <picture>
      <source media="(max-width: 600px)" srcset="artwork/readme/en/hero-small.svg">
      <img src="artwork/readme/en/hero.svg" width="100%" alt="DNSBunker for Android: the filter before the click. Encrypted DNS, straight from Frankfurt. Ads, trackers, phishing and malware stay outside.">
    </picture>
  </a>
</p>

<p align="center">
  <a href="https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk"><img src="artwork/readme/en/download.svg" height="56" alt="Download the app"></a>
  <a href="https://dnsbunker.org/#configuration"><img src="artwork/readme/en/setup.svg" height="56" alt="Set up without the app"></a>
</p>

<p align="center">
  <b>Free · non-commercial · no sign-up</b><br>
  Android 5.0 or later · Open source (GPL-3.0) · updates itself
</p>

**You wouldn’t tell everyone where you’re going. So why should your DNS?**

Before an app or a website can load anything, your phone asks a DNS server for the address. It often asks in the clear, so the network you’re on can read along. And nobody checks whether the address belongs to a tracker or a scam.

DNSBunker takes care of both. The app sends these lookups encrypted to a resolver in Frankfurt, Germany. If a domain is on one of the block lists, the answer is “does not exist”, and your phone never connects to it. That works across your apps, not only in the browser.

<p align="center">
  <picture>
    <source media="(max-width: 600px)" srcset="artwork/readme/en/letter-small.svg">
    <img src="artwork/readme/en/letter.svg" width="100%" alt="Without encryption, a DNS query is like a postcard: your Wi-Fi, your provider and anyone in between can read it. With DNSBunker it is like a sealed letter: only the recipient is visible.">
  </picture>
</p>

## What DNSBunker stands for

- **No query logs.** DNSBunker keeps no history of the domains you look up. Your IP address and your lookups are never written to disk, so nobody, the operator included, can check later which sites you visited.
- **No business with your data.** No ads, no investors, no trading in data. DNSBunker is a private, non-commercial project from Germany, and the operator pays for the server.
- **No hidden agenda.** DNSBunker blocks only what its [published lists](https://dnsbunker.org/#filtering) contain: HaGeZi Pro, HaGeZi TIF and a short list of its own. Nothing is blocked for political or commercial reasons.
- **Encrypted or not at all.** The server answers encrypted lookups only. If the app can’t reach it, lookups fail instead of leaving your phone in plain text. You can set up a fallback if you prefer one.
- **Open books.** The app is open source, and every release is signed. Requests for user data and blocking orders are published on the [transparency page](https://dnsbunker.org/#transparency).

## What the app can do

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="artwork/readme/en/app-still.webp">
  <img src="artwork/readme/en/app.webp" align="right" width="310" alt="The app in motion, with sample data: DNS protection is active, the statistics show blocked domains by app, and one app is cut off from Wi-Fi and mobile data.">
</picture>

- **Protection you can watch.** The start screen shows what is answered and blocked, live and over the last two hours.
- **See which app is asking.** Switch on the list of blocked domains to find out which app wanted to contact which tracker, and how often. *(Android 11 or later)*
- **Take apps offline.** Cut an app off from Wi-Fi, mobile data or both. *(Android 11 or later)*
- **Your own rules.** Block or allow any domain. Add blocklists in the AdBlock and AdGuard format, and the app keeps them up to date.
- **Killswitch by default.** If DNSBunker can’t be reached, nothing switches to plain DNS behind your back.
- **Finds the best route.** DNS over HTTPS, QUIC or TLS: the app measures what works best on each network and switches by itself.
- **Fast.** Answers from the cache are there at once.
- **Fits into your day.** Pause with a tap, Quick Settings tile, exceptions for apps and Wi-Fi networks, sign-in help for public Wi-Fi, Android Auto, and Tor through Orbot or your own proxy.
- **Keeps to itself.** No ads, no trackers, no telemetry, no account. Updates install only if the checksum and the signing certificate match.
- **Six languages.** English, German, French, Spanish, Italian and Russian.

The [user guide](docs/GUIDE.md) explains every setting.

<br clear="both">

## Up and running in three steps

1. [Download **DNSBunker.apk**](https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk) on your phone and open the file. Android asks you to allow installs from your browser.
2. On Android 9 or later, set **Private DNS** to **Off** in the network settings. While it is active, the app can’t protect you.
3. Open DNSBunker, tap **Enable protection** and allow the VPN connection. The VPN stays on your phone and only serves the filter. Your traffic takes no detour through a remote server.

## Works without the app, too

iPhone, iPad, Windows, macOS, Linux, browsers and routers can use the same filter. The [setup guide](https://dnsbunker.org/#configuration) takes you through it step by step. These are the addresses:

| Protocol | Address |
|---|---|
| DNS over TLS, Android Private DNS | `dnsbunker.org` |
| DNS over HTTPS | `https://dnsbunker.org/dns-query` |
| DNS over QUIC | `quic://dnsbunker.org` |

## What DNSBunker can’t do

- DNSBunker blocks whole domains. Ads that come from the same domain as the content stay, such as video ads on YouTube. An ad blocker in your browser helps there.
- It filters DNS and does not hide your IP address. Your provider can still see which IP addresses you connect to.
- Apps with their own encrypted DNS can get around the filter. You can take such an app offline in DNSBunker.
- Android runs only one VPN app at a time, and DNSBunker needs that slot for its filter.
- It doesn’t replace antivirus software or caution with suspicious links.

Is something you need blocked? Allow the domain in the app and report it to [HaGeZi](https://github.com/hagezi/dns-blocklists/issues), because that’s where the lists come from.

## Verifying a release

Every release contains `SHA256SUMS` and detached OpenPGP signatures (`.asc`) made with the DNSBunker release key. The public key is available at <https://github.com/DNSBunker.gpg>, and this is its fingerprint:

```
C062 8376 18FD 65ED 2BED  1163 1E89 5311 330D 6DB7
```

```sh
curl -s https://github.com/DNSBunker.gpg | gpg --import
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum -c SHA256SUMS
```

Since version 0.3.9, the APK has been signed with the certificate that has this SHA-256 fingerprint. You can check it with `apksigner verify --print-certs DNSBunker-<version>.apk`:

```
3219c0298d51f498134faf32b4b43d91400a0d891e44d7e21ad57ec908de2e93
```

<details>
<summary><b>Upgrading from 0.3.8 or earlier</b></summary>

Upgrading from 0.3.8 or earlier requires a one-time reinstall because the Android signing key changed. Cancel the in-app update, download and verify the new APK first, then note your settings. Uninstalling clears them and interrupts protection. Uninstall the old app, install the new APK, connect and grant VPN access again. Restore your rules and check Android’s always-on VPN and lockdown settings.

Through 0.3.8, the SHA-256 fingerprint of the APK certificate was `f13a62cbbaded75adbdc7583075b6adfa851cf7badc6dc40aa46969b5eb2ee16`.

</details>

## More about DNSBunker

- [User guide](docs/GUIDE.md): every setting in detail, from always-on VPN to proxy and Orbot
- [Building and testing](docs/BUILDING.md): build the app from source yourself
- [All versions](https://github.com/DNSBunker/DNSBunker-Android-App/releases) with release notes
- [Privacy policy](https://dnsbunker.org/privacy.html) and [terms of service](https://dnsbunker.org/tos.html)

## Spread the word

Does DNSBunker help you? Give the project a star and tell someone who is fed up with ads and trackers. You can [report bugs and ideas here](https://github.com/DNSBunker/DNSBunker-Android-App/issues). Please send security issues to <security@dnsbunker.org>.

If you would like to share the server costs, you can [support DNSBunker on Liberapay](https://liberapay.com/xRuffKez). The service and the app stay free for everyone, with or without a contribution.

## License

DNSBunker for Android is free software: you can redistribute it and/or modify it under the terms of the [GNU General Public License](LICENSE), either version 3 or (at your option) any later version. Bundled third-party components and their licenses are listed in [licenses/NOTICE.md](licenses/NOTICE.md). The block lists come from [HaGeZi](https://github.com/hagezi/dns-blocklists). Thank you!
