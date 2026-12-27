# Changelog

Les fichiers à installer sont dans les [Releases](https://github.com/martin-nts44/PortCraft/releases).

## 1.3.3 (27/12/2026)

**L'inventaire de tes amis**

- Un ami garde son inventaire tant qu'il garde le même pseudo, même si tu passes d'un compte hors ligne à ton compte Microsoft. Avant, Minecraft le prenait pour un nouveau joueur et il revenait les mains vides.
- Une fois son compte vérifié chez toi, personne d'autre ne peut reprendre ses affaires sous son pseudo.
- S'il change de PC ou réinstalle pendant que tu joues hors ligne, il peut être refusé : oublie-le dans la liste des joueurs, et il pourra revenir. Ses affaires restent dans le monde.
- Quand tu copies un monde solo vers un serveur, les amis déjà venus y retrouvent leurs affaires, si le serveur peut reconnaître leur compte.

Seul l'hôte a besoin de la 1.3.3. Elle peut jouer avec la 1.3.0 et les suivantes.

## 1.3.2 (27/12/2026)

**Les skins**

- Les joueurs avec un compte hors ligne ont enfin un skin que tout le monde voit : celui du compte Mojang qui porte leur pseudo, s'il existe.
- Chacun peut en choisir un autre avec la commande `/skin set`.
- Rien à installer : le mod libre SkinRestorer, de Lionarius, est inclus. Seul l'hôte doit avoir la 1.3.2. Pas encore pour Minecraft 26.4.1.

**Tes serveurs**

- **Préparer la carte** : crée le terrain d'avance sur un serveur Fabric ou NeoForge, avec Distant Horizons à la place de Chunky, car les deux se gênent.
- Distant Horizons peut être ajouté dès la création du serveur.
- Nouvelle option **Ne pas vérifier les comptes, et rendre les skins**, jamais cochée d'avance.
- Si ton jeu est lancé avec un compte hors ligne, Portcraft te prévient avant de créer un serveur qui te refuserait.

**Corrigé**

- Avec un compte hors ligne, l'adresse du skin de l'hôte pouvait contenir un chemin de fichier de son PC. Elle n'est plus envoyée à ses amis.

La 1.3.2 peut jouer avec la 1.3.0 et la 1.3.1.

## 1.3.1 (27/12/2026)

**Nouveau**

- Le ping s'affiche en millisecondes dans la liste des joueurs (touche Tab), avec une couleur, à la place des barres.
- Dans un monde solo partagé, il est envoyé toutes les 5 secondes au lieu de 30, et il est juste dès la première mesure. Il faut que l'hôte ait la 1.3.1.
- Si ton jeu est lancé avec un compte hors ligne, Portcraft te prévient avant le partage : il ne peut pas vérifier le compte de tes amis.

**Corrigé**

- « Failed to verify username! » : un ami ne pouvait pas entrer quand l'hôte avait un compte hors ligne et le mod Essential.

La 1.3.1 et la 1.3.0 peuvent jouer ensemble.

## 1.3.0 (26/12/2026)

**Tes serveurs et des plugins**

- **Mes serveurs** : ajoute ton propre serveur (dossier ou `.jar`), ou crée-en un (Paper, Fabric, NeoForge, Vanilla), puis lance-le d'un clic.
- Tes amis entrent sur ton serveur avec un code d'invitation, comme dans un monde solo.
- Une survie peut passer aux plugins : Portcraft copie la sauvegarde vers un serveur, et l'originale ne change jamais. Le monde du serveur peut aussi être copié vers tes mondes solo.
- Mods et plugins ensemble, avec un serveur Arclight ou Youer que tu télécharges toi-même.
- Recherche de plugins dans le jeu avec Modrinth, et LuckPerms en case à cocher.
- Tout `server.properties` se modifie dans le jeu, avec une explication pour chaque réglage.
- Portcraft te prévient avant de démarrer s'il n'y a pas assez de mémoire.

**Tes mondes solo**

- Réglages du monde partagé : difficulté, PvP, nombre de joueurs (20 au plus), distance de vue des amis, règles du jeu.

**Des mods différents**

- Portcraft compare les mods de ton ami aux tiens et lui propose d'en installer, activer, désactiver ou changer de version.
- Les fichiers viennent de Modrinth ou du site de CurseForge, jamais du PC de l'hôte. Tout peut être remis comme avant.
- S'il y a beaucoup de différences, il propose de créer une installation à part (`.mrpack`).

**Compatibilité**

- Nouveau fichier pour Forge 1.21.1.
- Fabric, NeoForge et Forge jouent ensemble en 1.21.1, si aucun mod n'est exigé des deux côtés.
- Des amis dans une autre version de Minecraft peuvent entrer, grâce à ViaVersion : sur un serveur Paper, ou, à partir de 1.21.11, sur un serveur ou dans un monde solo Fabric.

Une version plus ancienne que la 1.3.0 ne peut pas se connecter à celle-ci.

## 1.2.0 (23/12/2026)

- NeoForge 1.21.1, dans le même fichier que Fabric.
- Meilleure entente avec les gros modpacks. Portcraft empêche aussi les mods Sable et Armourer's Workshop de montrer les adresses IP.
- Ne se connecte pas à la 1.1.0.

## 1.1.0 (23/12/2026)

- Menu Portcraft à côté de **Multijoueur**, pour héberger ou rejoindre un monde.
- **Demander avant l'entrée** : tu acceptes ou refuses chaque nouveau joueur.
- Rôles Visiteur, Joueur et Admin, et tes propres rôles.
- Expulser et bannir un joueur.
- Le lien d'invitation ouvre une page qui explique quoi faire et donne le mod.
- Le mod e4mc ne rend plus public un monde ouvert par Portcraft.

## 1.0.0 (23/12/2026)

- Première version, pour Fabric : ouvre ton monde solo à tes amis avec un code d'invitation, sans ouvrir de port et sans montrer ton adresse IP.
