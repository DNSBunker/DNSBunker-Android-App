<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.es.md">Español</a> ·
  <b>Français</b> ·
  <a href="README.it.md">Italiano</a> ·
  <a href="README.ru.md">Русский</a>
</p>

<p align="center">
  <a href="https://dnsbunker.org/fr/">
    <picture>
      <source media="(max-width: 600px)" srcset="artwork/readme/fr/hero-small.svg">
      <img src="artwork/readme/fr/hero.svg" width="100%" alt="DNSBunker pour Android : le filtre avant le clic. DNS chiffré, directement depuis Francfort. Publicités, traqueurs, phishing et logiciels malveillants restent dehors.">
    </picture>
  </a>
</p>

<p align="center">
  <a href="https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk"><img src="artwork/readme/fr/download.svg" height="56" alt="Télécharger l’application"></a>
  <a href="https://dnsbunker.org/fr/#configuration"><img src="artwork/readme/fr/setup.svg" height="56" alt="Configurer sans l’application"></a>
</p>

<p align="center">
  <b>Gratuit · non commercial · sans inscription</b><br>
  Android 5.0 ou version ultérieure · Open source (GPL-3.0) · se met à jour toute seule
</p>

**Vous ne dites pas à tout le monde où vous allez. Pourquoi votre DNS le ferait-il ?**

Avant qu’une application ou un site puisse charger quoi que ce soit, votre téléphone demande l’adresse à un serveur DNS. Il le fait souvent en clair, et le réseau que vous utilisez peut lire la requête. De plus, personne ne vérifie si l’adresse appartient à un traqueur ou à des escrocs.

DNSBunker s’occupe des deux. L’application envoie ces requêtes chiffrées à un résolveur situé à Francfort, en Allemagne. Si un domaine figure sur l’une des listes de blocage, la réponse est « n’existe pas » et votre téléphone ne s’y connecte jamais. Cela fonctionne aussi dans vos applications, pas seulement dans le navigateur.

<p align="center">
  <picture>
    <source media="(max-width: 600px)" srcset="artwork/readme/fr/letter-small.svg">
    <img src="artwork/readme/fr/letter.svg" width="100%" alt="Sans chiffrement, une requête DNS est comme une carte postale : votre Wi-Fi, votre fournisseur et tout intermédiaire peuvent la lire. Avec DNSBunker, elle est comme une lettre cachetée : seul le destinataire est visible.">
  </picture>
</p>

## Ce que défend DNSBunker

- **Aucun journal de requêtes.** DNSBunker ne conserve aucun historique des domaines que vous consultez. Votre adresse IP et vos requêtes ne sont jamais écrites sur disque : personne, pas même l’exploitant, ne peut vérifier après coup quels sites vous avez visités.
- **Aucun commerce de vos données.** Pas de publicité, pas d’investisseurs, pas de vente de données. DNSBunker est un projet privé et non commercial venu d’Allemagne, et c’est l’exploitant qui paie le serveur.
- **Aucune intention cachée.** DNSBunker ne bloque que ce que contiennent ses [listes publiées](https://dnsbunker.org/fr/#filtering) : HaGeZi Pro, HaGeZi TIF et une courte liste propre au projet. Rien n’est bloqué pour des raisons politiques ou commerciales.
- **Chiffré, sinon rien.** Le serveur ne répond qu’aux requêtes chiffrées. Si l’application ne peut pas le joindre, les requêtes échouent au lieu de quitter votre téléphone en clair. Vous pouvez définir un serveur de secours si vous le souhaitez.
- **Tout est ouvert.** L’application est open source et chaque version est signée. Les demandes de données d’utilisateurs et les ordres de blocage sont publiés sur la [page de transparence](https://dnsbunker.org/fr/#transparency).

## Ce que l’application sait faire

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="artwork/readme/fr/app-still.webp">
  <img src="artwork/readme/fr/app.webp" align="right" width="310" alt="L’application en mouvement, avec des données d’exemple : la protection DNS est active, les statistiques montrent les domaines bloqués par application, et une application est coupée du Wi-Fi et des données mobiles.">
</picture>

- **Une protection visible.** L’écran d’accueil montre ce qui reçoit une réponse et ce qui est bloqué, en direct et sur les deux dernières heures.
- **Voyez quelle application demande.** Activez la liste des domaines bloqués et découvrez quelle application voulait joindre quel traqueur, et combien de fois. *(Android 11 ou version ultérieure)*
- **Coupez le réseau à une application.** En Wi-Fi, sur les données mobiles ou les deux. *(Android 11 ou version ultérieure)*
- **Vos règles.** Bloquez ou autorisez n’importe quel domaine. Ajoutez des listes de blocage au format AdBlock et AdGuard, l’application les tient à jour.
- **Killswitch par défaut.** Si DNSBunker est injoignable, rien ne bascule vers un DNS non chiffré à votre insu.
- **Trouve le meilleur chemin.** DNS sur HTTPS, QUIC ou TLS : l’application mesure ce qui fonctionne le mieux sur chaque réseau et change toute seule.
- **Rapide.** Les réponses déjà en cache arrivent aussitôt.
- **S’adapte à votre quotidien.** Pause d’un geste, tuile de réglages rapides, exceptions pour des applications et des réseaux Wi-Fi, aide à la connexion aux Wi-Fi publics, Android Auto, et Tor via Orbot ou votre propre proxy.
- **Discrète.** Pas de publicité, pas de traqueurs, pas de télémétrie, pas de compte. Une mise à jour ne s’installe que si la somme de contrôle et le certificat de signature correspondent.
- **Six langues.** Français, anglais, allemand, espagnol, italien et russe.

Le [guide d’utilisation](docs/GUIDE.md) explique chaque réglage (en anglais).

<br clear="both">

## Prêt en trois étapes

1. [Téléchargez **DNSBunker.apk**](https://github.com/DNSBunker/DNSBunker-Android-App/releases/latest/download/DNSBunker.apk) sur votre téléphone et ouvrez le fichier. Android vous demande d’autoriser l’installation depuis votre navigateur.
2. Sous Android 9 ou version ultérieure, désactivez **DNS privé** dans les paramètres réseau. Tant qu’il est actif, l’application ne peut pas vous protéger.
3. Ouvrez DNSBunker, touchez **Activer la protection** et autorisez la connexion VPN. Le VPN reste sur votre téléphone et ne sert qu’au filtre. Votre trafic ne fait aucun détour par un serveur tiers.

## Fonctionne aussi sans l’application

iPhone, iPad, Windows, macOS, Linux, navigateurs et routeurs peuvent utiliser le même filtre. Le [guide de configuration](https://dnsbunker.org/fr/#configuration) vous accompagne pas à pas. Voici les adresses :

| Protocole | Adresse |
|---|---|
| DNS over TLS, DNS privé d’Android | `dnsbunker.org` |
| DNS over HTTPS | `https://dnsbunker.org/dns-query` |
| DNS over QUIC | `quic://dnsbunker.org` |

## Ce que DNSBunker ne peut pas faire

- DNSBunker bloque des domaines entiers. Les publicités servies depuis le même domaine que le contenu restent, comme les pubs vidéo sur YouTube. Un bloqueur de publicités dans le navigateur aide dans ce cas.
- Il filtre le DNS et ne masque pas votre adresse IP. Votre fournisseur voit toujours à quelles adresses IP vous vous connectez.
- Les applications qui ont leur propre DNS chiffré peuvent contourner le filtre. Dans DNSBunker, vous pouvez couper le réseau à une telle application.
- Android n’autorise qu’une seule application VPN à la fois, et DNSBunker a besoin de cette place pour son filtre.
- Il ne remplace ni un antivirus ni la prudence face aux liens suspects.

Quelque chose dont vous avez besoin est bloqué ? Autorisez le domaine dans l’application et signalez-le à [HaGeZi](https://github.com/hagezi/dns-blocklists/issues), car les listes viennent de là.

## Vérifier une version

Chaque version contient `SHA256SUMS` et des signatures OpenPGP (`.asc`) créées avec la clé de publication de DNSBunker. La clé publique se trouve sur <https://github.com/DNSBunker.gpg>, et voici son empreinte :

```
C062 8376 18FD 65ED 2BED  1163 1E89 5311 330D 6DB7
```

```sh
curl -s https://github.com/DNSBunker.gpg | gpg --import
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum -c SHA256SUMS
```

Depuis la version 0.3.9, l’APK est signé avec le certificat portant cette empreinte SHA-256. Vous pouvez la vérifier avec `apksigner verify --print-certs DNSBunker-<version>.apk` :

```
3219c0298d51f498134faf32b4b43d91400a0d891e44d7e21ad57ec908de2e93
```

<details>
<summary><b>Passer de la version 0.3.8 ou d’une version antérieure</b></summary>

Passer de la version 0.3.8 ou d’une version antérieure demande une réinstallation unique, car la clé de signature Android a changé. Annulez la mise à jour dans l’application, téléchargez et vérifiez d’abord le nouvel APK, puis notez vos réglages. La désinstallation les efface et interrompt la protection. Désinstallez l’ancienne application, installez le nouvel APK, connectez-vous et autorisez de nouveau l’accès au VPN. Rétablissez vos règles et vérifiez dans Android les réglages du VPN permanent et du blocage des connexions sans VPN.

Jusqu’à la version 0.3.8, l’empreinte SHA-256 du certificat de l’APK était `f13a62cbbaded75adbdc7583075b6adfa851cf7badc6dc40aa46969b5eb2ee16`.

</details>

## En savoir plus

- [Guide d’utilisation](docs/GUIDE.md) : tous les réglages en détail, du VPN permanent au proxy et à Orbot (en anglais)
- [Compiler et tester](docs/BUILDING.md) : compiler l’application à partir du code source (en anglais)
- [Toutes les versions](https://github.com/DNSBunker/DNSBunker-Android-App/releases) avec leurs notes
- [Politique de confidentialité](https://dnsbunker.org/fr/privacy.html) et [conditions d’utilisation](https://dnsbunker.org/fr/tos.html)

## Faites passer le mot

DNSBunker vous est utile ? Donnez une étoile au projet et parlez-en à celles et ceux qui en ont assez des publicités et des traqueurs. Vous pouvez [signaler un bug ou proposer une idée ici](https://github.com/DNSBunker/DNSBunker-Android-App/issues). Pour une faille de sécurité, écrivez à <security@dnsbunker.org>.

Si vous souhaitez participer aux frais de serveur, vous pouvez [soutenir DNSBunker sur Liberapay](https://liberapay.com/xRuffKez). Le service et l’application restent gratuits pour tout le monde, avec ou sans contribution.

## Licence

DNSBunker pour Android est un logiciel libre sous [GNU General Public License](LICENSE), version 3 ou, à votre choix, toute version ultérieure. Les composants tiers inclus et leurs licences sont listés dans [licenses/NOTICE.md](licenses/NOTICE.md). Les listes de blocage viennent de [HaGeZi](https://github.com/hagezi/dns-blocklists). Un grand merci !
