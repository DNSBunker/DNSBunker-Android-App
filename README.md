# DNSBunker for Android

DNSBunker for Android 5.0 and newer sends system DNS queries to [dnsbunker.org](https://dnsbunker.org) over encrypted, certificate-verified connections by default. The resolver uses HaGeZi Pro, HaGeZi Threat Intelligence Feed and [DNSBunker CTI](https://github.com/DNSBunker/CTI) to filter advertising, tracking, phishing and malware.

The app uses a local VPN. It does not hide your IP address. Apps with their own encrypted DNS can bypass system DNS filtering.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_protection.png" width="200" alt="Protection">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_statistics.png" width="200" alt="Statistics">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_settings.png" width="200" alt="Settings">
</p>

[Animated preview with sample data](artwork/dns-activity.gif)

The protection screen shows the current connection and the last DNS result. A short pulse follows DNS activity, including cached answers and failures. Tap the two-hour activity chart to open **Local statistics**. Tabs remember their scroll positions. Back returns to protection.

## Features

- DNS over HTTPS (HTTP/2 and HTTP/3), DNS over QUIC and DNS over TLS, each with hostname SNI or certificate-verified IP identity
- Killswitch by default: without a working encrypted upstream, queries fail with SERVFAIL. Optionally the app falls back to the network's system DNS or to encrypted servers you define yourself (DoH, DoH/3, DoT, DoQ), with a built-in server test
- Picks the protocol per network automatically from measured speed and stability, remembers what worked on each Wi-Fi and on mobile data, and asks a second protocol in parallel when the first one stalls
- Small in-memory DNS cache (2,048 answers) that briefly serves recently expired answers when the mobile connection stalls
- Optional comprehensive mode: an on-device gVisor network stack also redirects apps that send DNS to public servers on port 53; there is no remote VPN exit and no TLS interception
- Session statistics kept only in memory: answered and blocked queries, HaGeZi Pro, HaGeZi TIF and DNSBunker CTI categories, response times
- Wi-Fi exceptions, app exceptions including system apps such as Android Auto, local name protection (`home.arpa`, `.local`, `fritz.box`, private reverse zones and, on trusted Wi-Fi, the router's DHCP search domain if it is a private name) and optional router DNS for trusted Wi-Fi networks
- Pause for 5, 15 or 60 minutes from the app or the notification. Wi-Fi sign-in uses a separate, time-limited exception for the Android sign-in app.
- Optional list of recently blocked domains (memory only) with links to Listseek for HaGeZi and GitHub for CTI. The CTI report form opens without sending the selected domain
- Status hints that tell apart no internet, an unreachable DNSBunker server and a disrupted DNS service; guide for using DNSBunker through Android's Private DNS without the app VPN
- Server addresses are learned over encrypted DNS and cached; built-in addresses are only a fallback. Connections by IP address must present a certificate valid for both the IP and `dnsbunker.org`
- Automatic recovery after network changes, connection monitor, EDNS padding
- Starts again by itself after app updates and phone restarts; Quick Settings tile; warning when another VPN takes over
- Updates itself from the GitHub releases after verifying the SHA-256 checksum and the signing certificate (can be turned off)
- Runs on Android 5.0 and newer
- No ads, no trackers, no telemetry, no account; Android backups disabled
- English, German, French, Spanish and Russian

Apps that bring their own encrypted DNS (for example some browsers) are not covered by any system DNS protection. Excluded apps and manual pauses may use the network’s normal DNS.

## Public Wi-Fi and tethering

When Android reports that the selected Wi-Fi requires sign-in, DNSBunker suspends Wi-Fi name exceptions, router DNS, fallback DNS and app bypass requests. With sign-in assistance enabled, only a uniquely identified system sign-in app with its own UID can receive a new exception. The VPN stays up and other covered DNS requests are blocked during the exception. Existing app exclusions still apply. The exception ends at sign-in, after at most ten minutes or when you tap **End exception**. If the handler cannot be identified, no new exception is added. This is DNS protection, not a firewall for every connection. Verify the Wi-Fi network before entering credentials.

Hotspot and USB tethering clients generally use separate network routes. Configure [DNSBunker](https://dnsbunker.org/) on each connected device. On Android 9 and later you can use the Private DNS hostname `dnsbunker.org` when the app VPN is off on that device.

## Optional controls

- **DNS protocols and server identity** lets you restrict the primary resolver to selected protocols or to IP or SNI. Automatic selection remains the default. These choices do not change separately configured fallback servers, app updates or the manual proxy test.
- **Compatibility mode** previews installed companion apps for Android Auto, watches and casting before excluding them. You can remove individual exceptions in the app picker. Turning the mode off preserves manual exclusions. Excluded apps may use unfiltered, unencrypted DNS.
- **Advanced statistics** is off by default. Enabling it keeps counts and response times per source in memory. On Android 6 or later, **Keep statistics across restarts** is a second, independent opt-in. It saves the existing aggregates and subsequent changes on the device using AES-256-GCM and an Android Keystore key. Writes are grouped over five seconds, so abrupt shutdowns can lose recent changes. The encrypted file is excluded from backup. No domains, SSIDs or per-query timestamps are stored in it. Turning off persistence deletes the file and key. Turning off advanced statistics also clears the in-memory counters. The optional blocked-domain history is separate. Filter that history by list or search for a domain.


## Fallback DNS

The default killswitch keeps public queries with DNSBunker. Under **Settings → When DNSBunker is unreachable**, you can choose encrypted servers and select any combination of HaGeZi’s [root, wurzn and juuri](https://github.com/hagezi/dns-servers) and [Robin Groppe’s dns.rbn.gr](https://www.robingroppe.de/serverzeug/dns-server/). These presets use DNS over HTTPS. Servers are tried in the order you add them. Without an app proxy, the network DNS resolves fallback hostnames.

The selected fallback provider can see your queries during an outage. The DNSBunker operator is not responsible for third-party DNS services, their availability, filtering or privacy practices. This also applies to the network’s system DNS, which may send queries in plain text.

## Checking a connection

With protection running, open **Local statistics → Check connection paths** to test the encrypted connections available on this network. Expand the results to see which paths answered and how long a second query took on a reused connection. One working path is enough. DNSBunker keeps choosing the protocol automatically.

## Proxy and Orbot

In **Settings → App proxy**, choose an unauthenticated SOCKS5 or HTTP CONNECT proxy by IPv4 address and port. The Orbot preset uses SOCKS5 at `127.0.0.1:9050` by default. Start Tor in Orbot, leave Orbot’s VPN mode off and match the SOCKS port. While this preset is active, DNSBunker excludes Orbot from the local VPN so that Tor can connect. DNSBunker cannot verify whether a local SOCKS listener is actually using Tor.

Select **Test proxy** before saving to send a DNS query over HTTPS through the proposed proxy. The test checks the TLS connection and the DNS reply. Changing the address, port or proxy type clears the result. A successful test does not confirm that Orbot is using Tor.

The proxy carries DNSBunker’s encrypted DNS, fallback probes, service diagnostics and update requests. The proxy can see destination addresses and hostnames. DNSBunker tries both known IP addresses and the hostname resolved by the proxy for DoH and DoT. TLS certificate verification remains enabled. Only DoH and DoT are used. QUIC, local router DNS, direct DNS bootstrap and system DNS fallback are suspended while a proxy is configured. If no proxied resolver can answer, new uncached protected queries fail. Previously selected settings apply again when the proxy is disabled.

Orbot, SOCKS5 and HTTP CONNECT suspend Wi-Fi exceptions, local router DNS and requests to bypass the VPN by binding directly to a network. Turning off the proxy restores the saved rules. Check your current network before switching off the proxy because an existing Wi-Fi exception may pause protection immediately.

The proxy does not route other apps’ traffic through Tor. Explicit app exclusions, manual pauses, the temporary system Wi-Fi sign-in exception and links opened in a browser remain outside this setting.

## Always-on VPN

On Android 7 or later, open **Settings → Protection → Always-on VPN** in DNSBunker. Approve the VPN request if prompted. This can disconnect another VPN. In Android’s VPN settings, tap the gear next to DNSBunker and enable **Always-on VPN**. Android controls this switch. No root or Shizuku access is required.

**Leave “Block connections without VPN” off.** This separate Android setting can interrupt internet access for the device and block excluded apps such as Android Auto and Orbot. When DNSBunker detects lockdown, it routes traffic through the local network stack and suspends Wi-Fi exceptions, pauses and direct network binding. Detection depends on Android version and device settings.

On Android 9 and later, turn off **Private DNS** before using the app VPN. DNSBunker stops the VPN if it detects a configured Private DNS provider or an active automatic Private DNS connection. Switch Private DNS off and restart protection manually. The app does not change Android settings.

For wireless Android Auto, use **Settings → Apps → Exclude Android Auto**. This immediately updates the app exclusion list. Allowing direct network connections alone only permits apps to choose a network.

## Download

- Latest APK: <https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk>
- All versions with checksums and signatures: [GitHub releases](https://github.com/DNSBunker/DNSBunker-Android-App/releases)
- Automatic checks run daily and can be turned off. After a failed request, automatic checks wait at least 15 minutes. You can retry manually at any time.

### Verifying a release

Every release contains `SHA256SUMS` and detached OpenPGP signatures (`.asc`) made with the DNSBunker release key:

```
C062 8376 18FD 65ED 2BED  1163 1E89 5311 330D 6DB7
```

The public key is available at <https://github.com/DNSBunker.gpg>.

```sh
curl -s https://github.com/DNSBunker.gpg | gpg --import
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum -c SHA256SUMS
```

**Upgrading from 0.3.8 or earlier** requires a one-time reinstall because the Android signing key changed. Cancel the in-app update, download and verify the new APK first, then note your settings. Uninstalling clears them and interrupts protection. Uninstall the old app, install the new APK, connect and grant VPN access again. Restore your rules and check Android’s always-on VPN and lockdown settings.

Through 0.3.8, the APK certificate SHA-256 fingerprint was `f13a62cbbaded75adbdc7583075b6adfa851cf7badc6dc40aa46969b5eb2ee16`.

Starting with 0.3.9, the APK signing certificate has the SHA-256 fingerprint

```
3219c0298d51f498134faf32b4b43d91400a0d891e44d7e21ad57ec908de2e93
```

which can be checked with `apksigner verify --print-certs DNSBunker-<version>.apk`.

## Building

Required toolchain (exact versions keep the build reproducible):

| Component | Version |
|---|---|
| JDK | 17 or 21 |
| Android SDK platform / build tools | 36 / 36.0.0 |
| Android NDK | r30 (30.0.16248370) |
| Go | 1.27.5 |

```sh
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME=/path/to/android-ndk-r30
./gradlew :app:assembleRelease
```

Gradle compiles the native QUIC and network stack library (`native/quic`) from source for arm64-v8a, armeabi-v7a, x86 and x86_64 before packaging; no prebuilt binaries are committed. Go modules are pinned and verified through `native/quic/go.mod` and `go.sum`.

Release builds are signed only when `DNSBUNKER_KEYSTORE`, `DNSBUNKER_STORE_PASSWORD`, `DNSBUNKER_KEY_PASSWORD` and optionally `DNSBUNKER_KEY_ALIAS` are set; otherwise an unsigned APK is produced.

### Tests

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug
(cd native/quic && go test ./...)
```

Instrumented tests in `app/src/androidTest` need a device or emulator with VPN consent already granted. Live VPN tests run only with `-Pandroid.testInstrumentationRunnerArguments.liveVpn=true`. The `networkprobe` module is a separate test-only app used by the system network tests.

## How it works

The VPN interface announces two virtual DNS servers (`198.18.0.1`, `fd77:db4b::1`) and routes only those addresses into the tunnel. Queries are validated, optionally padded to 128-byte blocks and resolved over the fastest verified transport. QUIC transports are used after background health checks succeed; HTTPS over TCP remains available when UDP is blocked. Sockets are protected from the VPN and bound to an explicit physical network.

In comprehensive mode the tunnel carries public IPv4/IPv6 routes. A gVisor user-space stack answers port 53 traffic locally through the encrypted resolver and relays all other TCP/UDP connections directly from protected sockets. Private networks stay outside the tunnel unless Android lockdown mode requires full routes.

The statistics use the filter marker returned by the resolver. A query matching several lists counts once. Ordinary NXDOMAIN answers without a block marker do not count as blocks. The app does not download the CTI list or send a separate lookup to classify a domain.

## Privacy

- [Privacy policy](https://dnsbunker.org/privacy.html)
- [Terms of service](https://dnsbunker.org/tos.html)

The app stores settings, the Wi-Fi names, app package names and fallback servers you add, the last known DNSBunker server addresses, update check times, and the available release tag and notes. Session statistics, the DNS cache and the optional list of blocked domains stay in memory. Only the optional advanced statistics can persist on this device. If you choose a fallback, the system DNS or the servers you entered see your queries while DNSBunker is unreachable. When encrypted DNS fails without an app proxy, the app may ask the network's DNS for `dnsbunker.org` and fetch `https://dnsbunker.org/app-status.json` to show a status notice.

## License

DNSBunker for Android is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See [LICENSE](LICENSE).

Bundled third-party components and their licenses are listed in [licenses/NOTICE.md](licenses/NOTICE.md).

---

### Kurz auf Deutsch

DNSBunker verschlüsselt standardmäßig die DNS-Anfragen deines Android-Geräts und schickt sie an den filternden Resolver von dnsbunker.org. Die App wählt automatisch zwischen DoH/2, DoH/3, DoQ und DoT. HaGeZi Pro, HaGeZi TIF und DNSBunker CTI filtern Werbung, Tracking, Betrug und Schadsoftware. Wenn du das System-DNS als Rückfalloption aktivierst, können Anfragen bei einem Ausfall unverschlüsselt übertragen werden.
