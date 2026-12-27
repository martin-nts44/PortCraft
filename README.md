# Portcraft

Mod Fabric, NeoForge et Forge pour Minecraft Java : ouvre à tes amis ton monde solo, ou ton propre serveur avec des plugins, avec un simple
code d'invitation.

- Le monde reste sur ton PC. Pas de Realms, pas de serveur à louer, pas de compte à créer.
- Rien à régler sur la box : aucun port à ouvrir.
- Tes amis ne voient jamais ton adresse IP, et le code n'en contient pas.
- Tu lances ton serveur (Paper, Fabric, NeoForge ou ton propre `.jar`) d'un clic, depuis le jeu.

**In English:** play your singleplayer world with friends using one invite code. No port forwarding, no Realms, no paid hosting, and your
friends never see your IP address. The in-game menu is in English and French. Download it from the [Releases](https://github.com/martin-nts44/PortCraft/releases).

Portcraft n'est pas un produit officiel de Minecraft.
**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**
Il faut avoir acheté Minecraft, toi comme tes amis.

## Installer

À faire par toi et par chaque ami :

1. Installer [Fabric Loader](https://fabricmc.net/use/) pour sa version de Minecraft, ou, en 1.21.1, NeoForge ou Forge (52.1 ou plus récent) si le
   modpack l'utilise.
2. Télécharger `portcraft-1.3.1.jar` dans les [Releases](https://github.com/martin-nts44/PortCraft/releases), puis le mettre dans le dossier `mods`, à la place
   de l'ancienne version s'il y en a une.

Le même fichier sert pour Fabric, de 1.21 à 26.4.1, et pour NeoForge en 1.21.1. Forge 1.21.1 a son propre fichier,
`portcraft-forge-1.21.1-1.3.1.jar` : il ne marche qu'avec Forge, et l'autre ne marche pas avec lui. Fabric API n'est pas nécessaire. Tout le
monde doit avoir **Portcraft 1.3.0 ou 1.3.1** : une version plus ancienne ne peut pas se connecter à celle-ci.

Le plus simple est d'avoir la même version de Minecraft, le même chargeur et les mêmes mods. Sinon, Portcraft regarde ce qui
diffère et te dit quoi faire : voir [Si vos mods ne sont pas les mêmes](#si-vos-mods-ne-sont-pas-les-mêmes), et les autres versions
de Minecraft dans [Tes serveurs](#tes-serveurs).

Ce qui change à chaque version : [CHANGELOG.md](CHANGELOG.md).

## Le menu Portcraft

Sur l'écran titre, clique sur l'icône à droite de **Multijoueur**.

**Héberger un monde.** Choisis tes réglages, puis une sauvegarde ou un nouveau monde. Il s'ouvre à tes amis dès qu'il est
chargé, et le lien d'invitation est copié tout seul : colle-le-leur en message privé. Tu peux aussi ouvrir un monde déjà
lancé, depuis le menu pause.

**Rejoindre.** Copie le lien ou le code reçu, ouvre le menu Portcraft, puis clique sur **Rejoindre**.
Un ami qui n'a pas encore le mod peut ouvrir le lien dans son navigateur : la page explique quoi faire et lui donne le mod.

L'ouverture prend de quelques secondes à deux ou trois minutes. Tu peux jouer pendant ce temps, un message te prévient.
La première fois, le mod télécharge l'outil de connexion de Cloudflare (56 Mo au plus).

## Si vos mods ne sont pas les mêmes

Une fois accepté par l'hôte, et avant d'entrer, Portcraft compare tes mods aux siens. S'ils vont ensemble, tu entres sans rien voir.
Sinon, il te montre la liste, et tu choisis mod par mod :

| Chez toi | Portcraft propose |
| --- | --- |
| Il te manque un mod | L'installer |
| Tu l'as, mais désactivé | L'activer |
| Tu en as un de trop, qui empêche d'entrer | Le désactiver |
| Ce n'est pas la même version | En changer |

- **D'où viennent les fichiers.** De Modrinth, avec contrôle de leur empreinte. Si le mod n'est que sur CurseForge, Portcraft ouvre sa
  page dans ton navigateur, tu cliques sur le téléchargement, et il reconnaît le fichier. Jamais du PC de ton ami.
- **Quand ça change.** Rien ne bouge avant que tu aies vu toute la liste et fermé le jeu. Relance-le ensuite comme d'habitude.
- **Revenir en arrière.** Rien n'est effacé : **Remettre mes mods comme avant**, dans le menu Portcraft. Fais-le avant d'ouvrir tes
  propres mondes, car un monde ouvert sans ses mods peut perdre des blocs.
- **Si le PC s'éteint en plein changement** et que le jeu ne démarre plus : double-clique sur **Portcraft - reparer mes mods**, à côté de ton
  dossier `mods`. Ce fichier n'existe que dans ce cas.
- **Beaucoup de différences.** Portcraft peut plutôt créer une **installation à part** (`.mrpack`), à ouvrir avec l'application Modrinth ou
  Prism Launcher. Ton jeu habituel ne change pas.

**Fabric, NeoForge et Forge ensemble.** Vous pouvez jouer ensemble, sans ralentissement, si aucun mod n'est exigé des deux côtés. Un mod qui ajoute des
blocs ou des objets n'existe que pour son chargeur, et rien ne le traduit : Portcraft propose alors l'installation à part.

## Joueurs et rôles

- **Demander avant l'entrée** : si c'est activé, tu acceptes ou refuses chaque nouveau joueur. Ceux que tu as
  acceptés reviennent ensuite sans attendre.
- **Visiteur** regarde sans rien toucher. **Joueur** joue normalement. **Admin** a en plus les commandes comme
  `/gamemode`, `/tp` et `/give`, y compris sur toi.
- **Tes propres rôles** : nom, mode de jeu, et six droits (construire, coffres, portes et boutons, frapper les joueurs,
  frapper les créatures, commandes).
- **Expulser** fait sortir un joueur, qui peut revenir. **Bannir** l'empêche de revenir.

Les rôles sont communs à tous tes mondes. Le rôle de chaque joueur est propre à chaque monde.

## Tes serveurs

Un monde solo ouvert ne peut pas charger de plugins : c'est une limite de Minecraft. Pour en avoir, Portcraft lance un vrai serveur
sur ton PC, à côté du jeu. Tout se passe dans le menu Portcraft, **Mes serveurs**.

**Ajouter ton serveur.** Montre son dossier ou son fichier `.jar` (tu peux le déposer sur la fenêtre du jeu). Ensuite, **Jouer** le
démarre et t'y fait entrer. Portcraft ne change rien à tes réglages sans que tu le demandes. Tu peux avoir autant de serveurs que
tu veux, mais un seul tourne à la fois.

**Créer un serveur.** Choisis un type :

| Type | Ce qu'il charge | À savoir |
| --- | --- | --- |
| Paper (conseillé) | Plugins | Tes amis n'ont que Portcraft à installer. Pas de mods qui ajoutent des blocs ou des objets. |
| Fabric ou NeoForge | Mods | Tes amis doivent avoir les mêmes mods de contenu. |
| Mods et plugins ensemble | Les deux | Tu prends toi-même le fichier sur la page de l'éditeur (Arclight ou Youer), puis tu le montres. Moins stable, et rien de fiable pour certaines versions : le mod te le dit. |
| Vanilla | Rien | Le serveur de Mojang. |

**Une survie déjà commencée.** Dans **Héberger un monde**, choisis **Avec des plugins**. Portcraft copie ta sauvegarde vers un
serveur : l'original ne change jamais. Les deux mondes avancent ensuite séparément. Depuis la fiche du serveur, tu peux copier son monde
vers tes mondes solo.

**La mémoire.** Un serveur prend de la mémoire en plus du jeu : compte 2 Go pour des plugins, 3 Go ou plus avec des mods. Portcraft
regarde ce qui est libre et te prévient avant de démarrer si ça ne tient pas.

**Les plugins.** Cherche-les dans le jeu (catalogue Modrinth), ou ajoute un fichier. Un plugin est un programme qui tourne sur ton PC :
n'installe que ce en quoi tu as confiance. Ce que tu retires va dans un dossier `portcraft-corbeille`.

**LuckPerms** règle les droits de chaque joueur. La case est cochée quand tu crées un serveur qui peut le charger. Il ne marche pas dans un monde
solo ouvert. `/lp editor` envoie la liste des joueurs et des droits au site de LuckPerms.

**Des amis dans une autre version.** Sur un serveur Paper, fiche du serveur, **Plus...**, puis **Autres versions**. Pour un monde solo, sous Fabric à
partir de 1.21.11, dans **Héberger un monde**. Portcraft installe ViaVersion et ViaBackwards chez toi ; tes amis n'ont que Portcraft à
installer. Le mieux reste d'avoir tous la même version : avec une plus ancienne, on voit d'autres blocs à la place des nouveaux, et il peut
y avoir des bugs. Impossible avec des mods qui ajoutent des blocs ou des objets.

**Les réglages.** Tout `server.properties` se modifie dans le jeu, avec une explication pour chaque réglage. Ils comptent au prochain
démarrage. Un monde solo ouvert a aussi les siens, dans **Inviter des amis** puis **Réglages du monde** : difficulté, PvP,
nombre de joueurs (8 d'origine, 20 au plus), distance de vue des amis, et toutes les règles du jeu.

**Inviter sur un serveur.** Même code, même relais, même demande d'entrée que pour un monde solo. Les rôles de Portcraft n'y
existent pas : les droits se règlent avec LuckPerms ou `/op`.

- Le serveur voit tous tes amis arriver de l'adresse `127.0.0.1`. N'utilise pas `/ban-ip` : il bloquerait tout le monde. Bannis
  depuis l'écran **Joueurs**. GriefPrevention demande deux réglages, que l'écran des plugins indique.
- Le serveur s'arrête, après avoir enregistré, quand tu fermes le jeu ou s'il plante.

**Le contrat de Minecraft.** Mojang demande d'accepter son [contrat](https://aka.ms/MinecraftEULA) pour lancer un serveur. Portcraft te le montre
et n'accepte rien à ta place. Tu es responsable de ton serveur.

## Ce qu'il faut savoir

**Le relais.** Deux PC reliés directement voient forcément leurs adresses IP. Pour l'éviter, le trafic passe par
un relais gratuit de Cloudflare (Quick Tunnels). Il est chiffré de bout en bout par le mod : le relais ne peut pas
lire vos échanges. Cloudflare voit en revanche les adresses IP de ceux qui s'y connectent, comme n'importe quel
site web.

**L'IP de tes amis.** Le relais transmet au PC de l'hôte l'adresse IP de chaque ami. Le mod l'ignore : il ne
l'affiche pas et ne l'enregistre pas, mais un hôte qui trafiquerait son PC pourrait l'obtenir. L'IP de l'hôte,
elle, n'est transmise à aucun ami.

**Le code est une clé.** Toute personne qui l'a peut entrer. Ne le publie pas. En cas de doute, arrête le partage
et recommence : l'ancien code ne marchera plus.

**Qui est qui.** Comme pour une partie en réseau local, Minecraft laisse entrer un joueur même quand il ne peut pas
vérifier son compte, y compris si l'hôte a le mod Essential. Portcraft reconnaît donc chaque ami à une clé propre à son installation, et non à son pseudo.
Un ami qui réinstalle Minecraft redevient un inconnu. Un joueur banni peut faire pareil : dans ce cas, garde
« Demander avant l'entrée » activé, ou relance le partage pour changer de code.

**Compte hors ligne.** Si ton jeu est lancé avec un compte hors ligne, il ne peut vérifier le compte d'aucun ami : ils entrent, mais
avec un inventaire à part. Portcraft te prévient avant le partage. Le remède est de relancer le jeu avec ton compte Microsoft.

**Ce que les rôles ne bloquent pas.** Quelques actions indirectes passent encore : marcher sur une plaque de pression,
tirer une flèche sur un bouton en bois, repousser un joueur sans le blesser, ramasser des objets au sol.

**La disponibilité.** Cloudflare prévoit ce service pour des tests et ne garantit pas qu'il marche toujours. Il
limite aussi le nombre de partages ouverts d'affilée depuis une même connexion. Dans ce cas, le mod te le dit, et il
faut attendre au moins 30 minutes sans réessayer. Ouvre le partage une fois pour la soirée plutôt que de le relancer. Ce relais n'est
pas fait pour un serveur public ouvert jour et nuit.

**Ton PC est le serveur.** Il doit rester allumé avec le monde ouvert, et ta vitesse d'envoi compte.

## Ce qui passe par Internet

Portcraft n'a pas de serveur à lui et n'envoie rien à son auteur. Il contacte seulement, quand tu t'en sers :

| Service | Quand | Ce qu'il voit |
| --- | --- | --- |
| Cloudflare | Partage et connexion | Adresses IP et volume, jamais le contenu, qui est chiffré |
| Google (`8.8.8.8`) | Partage ou connexion, seulement si le DNS de Cloudflare ne répond pas | Ton adresse IP et le nom du relais |
| GitHub | Premier partage | Ton adresse IP |
| Mojang | Création et démarrage d'un serveur, vérification des comptes | Adresse IP et compte des joueurs |
| PaperMC, Fabric, NeoForged | Création d'un serveur | Ton adresse IP et la version demandée |
| Modrinth | Recherche de plugins, tri de tes mods, mods pour rejoindre un ami | Ton adresse IP, tes recherches, les empreintes de mods |
| CurseForge | Dans ton navigateur, si tu ouvres la page d'un mod | Ce que voit tout site web |
| ViaVersion (`update.viaversion.com`) | Démarrage du serveur ou du jeu, si tu acceptes d'autres versions de Minecraft | Ton adresse IP |

Paper envoie d'origine des statistiques anonymes à bStats. Portcraft les coupe sur les serveurs qu'il crée, mais pas sur les tiens. Chaque
plugin peut aussi contacter Internet. Le dossier d'un serveur garde les pseudos, les identifiants et la discussion de tes joueurs : ne le publie pas.

**Tes mods et tes amis.** Un ami que tu acceptes reçoit, par la liaison chiffrée, la liste des mods qu'il lui faut pour jouer avec toi (nom,
version, empreinte). La comparaison se fait chez lui : il ne t'envoie que sa version de Minecraft et son chargeur.

## Programmes téléchargés à la demande

Aucun n'est inclus dans le mod. Chacun vient de son éditeur ou de Modrinth, avec contrôle de son empreinte. Le fichier pour Forge contient seulement
[MixinExtras](https://github.com/LlamaLad7/MixinExtras), sous licence MIT, dont Portcraft a besoin.

| Programme | Licence |
| --- | --- |
| [cloudflared](https://github.com/cloudflare/cloudflared) | Apache 2.0 |
| [Paper](https://papermc.io/) | GPL 3 |
| [Fabric](https://fabricmc.net/) | Apache 2.0 |
| [NeoForge](https://neoforged.net/) | LGPL 2.1 |
| [Serveur Minecraft](https://www.minecraft.net/en-us/download/server) | Contrat de Mojang |
| [LuckPerms](https://luckperms.net/) | MIT |
| [ViaVersion, ViaBackwards et ViaFabric](https://viaversion.com/) | GPL 3 |

## Compiler

Il faut un JDK 25, indiqué par la variable `JAVA_HOME`.

```powershell
.\gradlew :core:test universalJar
```

Pour Forge 1.21.1, dans un fichier à part :

```powershell
.\gradlew -Pforge :forge-1.21.1:jar
```

Le jar est créé dans `build/libs`. Pour vérifier la compilation avec chaque version de Minecraft :

```powershell
.\gradlew compareFamilies -Pmc=all
```

| Dossier | Contenu |
| --- | --- |
| `core` | Réseau (invitations, chiffrement, tunnel) et serveurs (installation, lancement, plugins, mondes). Aucun lien avec Minecraft. |
| `mod/src/main` | Boutons et écrans, communs à toutes les versions |
| `mod/src/fabric`, `mod/src/neoforge`, `mod/src/forge` | Ce qui dépend du chargeur de mods |
| `mod/src/versions` | Code propre à certaines versions, rangé par sujet et par plage de versions |
| `mod/src/universal` | Description du jar unique, qui contient ceux de chaque version |

## Intelligence artificielle

Des outils d'IA ont beaucoup servi à écrire le code de ce mod et cette page.

## Licence

Tous droits réservés. Le code est public pour que chacun puisse le lire et vérifier ce que fait le mod.
