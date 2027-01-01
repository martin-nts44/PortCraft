# Portcraft

A Fabric, NeoForge and Forge mod for Minecraft Java: open your singleplayer world, or your own server with plugins, to your friends with a
single invite code.

- The world stays on your PC. No Realms, no server to rent, no account to create.
- Nothing to set up on your router: no port to open.
- Your friends never see your IP address, and the code doesn't contain it.
- Start your server (Paper, Fabric, NeoForge or your own `.jar`) in one click, from inside the game.

The in-game menu is in English and French.

**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**
You and your friends must have bought Minecraft.

## Install

You and each of your friends need to:

1. Install [Fabric Loader](https://fabricmc.net/use/) for your version of Minecraft or, on 1.21.1, NeoForge or Forge (52.1 or newer) if your modpack
   uses it.
2. Download `portcraft-1.5.0.jar` from the [Releases](https://github.com/martin-nts44/PortCraft/releases) and put it in the `mods` folder, replacing
   the old version if there is one.

The same file works for Fabric, from 1.21 to 26.4.1, and for NeoForge on 1.21.1. Forge 1.21.1 has its own file,
`portcraft-forge-1.21.1-1.5.0.jar`: it only works with Forge, and the other one doesn't work with Forge. Fabric API is not required. Everyone needs
**Portcraft 1.3.0 or newer**: older versions can't connect to this one.

The simplest is for everyone to have the same Minecraft version, the same loader and the same mods. Otherwise, Portcraft looks at what differs and
tells you what to do: see [If your mods don't match](#if-your-mods-dont-match), and [Your servers](#your-servers) for other Minecraft versions.

What changed in each version: [CHANGELOG.md](CHANGELOG.md).

## The Portcraft menu

On the title screen, click the icon to the right of **Multiplayer**.

**Host a world.** Choose your settings, then a save or a new world. It opens to your friends as soon as it has loaded, and the invite link is copied
for you: paste it to them in a private message. You can also open a world you are already playing, from the pause menu.

**Join.** Copy the link or code you received, open the Portcraft menu, then click **Join**.
A friend who doesn't have the mod yet can open the link in a browser: the page explains what to do and gives them the mod.

Opening takes from a few seconds to two or three minutes. You can play in the meantime, and a message tells you when it's ready.
The first time, the mod downloads Cloudflare's connection tool (56 MB at most).

**Updates.** When a new version of Portcraft comes out in the [Releases](https://github.com/martin-nts44/PortCraft/releases), it is downloaded while you
play and installed when you quit the game. The file is checked before it is put in place. To take care of it yourself, set **Automatic updates** to "No" in
the Portcraft menu.

**Ping.** The **Tab** key shows the list of players with their ping, even when you are alone in your world. For you, the host, it is the round trip between
your PC and Cloudflare. For a friend, it is the whole round trip between their game and yours. It shows as soon as they arrive and changes every second.

## If your mods don't match

Once the host has let you in, and before you enter the world, Portcraft compares your mods with theirs. If they work together, you go straight in.
Otherwise it shows you the list, and you choose mod by mod:

| On your side | Portcraft offers to |
| --- | --- |
| A mod is missing | Install it |
| You have it, but it's disabled | Enable it |
| You have an extra one that keeps you out | Disable it |
| The version is different | Switch versions |

- **Where files come from.** From Modrinth, checked against their hash. If the mod is only on CurseForge, Portcraft opens its page in your browser, you
  click the download, and it recognizes the file. Never from your friend's PC.
- **When it changes.** Nothing moves until you have seen the whole list and closed the game. Then start it again as usual.
- **Going back.** Nothing is deleted: use **Put my mods back as before** in the Portcraft menu. Do it before opening your own worlds, because a world
  opened without its mods can lose blocks.
- **If the PC shuts down halfway** and the game no longer starts: double-click **Portcraft - reparer mes mods** ("repair my mods"), next to your `mods`
  folder. This file only exists in that case.
- **Many differences.** Portcraft can create a **separate installation** (`.mrpack`) instead, to open with the Modrinth app or Prism Launcher. Your
  usual game doesn't change.

**Fabric, NeoForge and Forge together.** You can play together, with no slowdown, if neither side requires any mod. A mod that adds blocks or items only
exists for its own loader, and nothing translates it: Portcraft then offers the separate installation.

## Skins

With a Microsoft account, there is nothing to do. With an offline account, Minecraft doesn't know which skin to show to others, so everyone gets the
default look. That's why Portcraft includes [SkinRestorer](https://modrinth.com/mod/skinrestorer), a free mod by Lionarius. There is nothing to install,
and only the host needs Portcraft 1.3.2 or newer.

- **When an offline player joins**, the host asks Mojang for the skin of the account with that name. If there is none, the player keeps the default look.
- **To choose another one**, anyone can type `/skin set mojang <name>` in the game, or `/skin set web classic "<image address>"` (`slim` instead of
  `classic` for thin arms). The image goes through the MineSkin website, then through Mojang: anyone who has its address can see it.
- **A skin chosen in an offline launcher** only exists on your PC: your friends can't see it. Put the image online and use its address in the command
  above.
- Not available for Minecraft 26.4.1 yet. Launchers with their own skin system, such as TLauncher, don't show these skins.

## Players and roles

- **Ask before letting in**: when it's on, you accept or refuse each new player. Those you have accepted come back later without waiting.
- **Visitor** looks around without touching anything. **Player** plays normally. **Admin** also gets commands such as `/gamemode`, `/tp` and `/give`,
  including on you.
- **Your own roles**: a name, a game mode, and six permissions (build, chests, doors and buttons, hit players, hit creatures, commands).
- **Kick** removes a player, who can come back. **Ban** keeps them out.

Roles are shared by all your worlds. Each player's role is set separately in each world.

## Your servers

An open singleplayer world can't load plugins: that's a Minecraft limitation. To get them, Portcraft starts a real server on your PC, alongside the
game. Everything happens in the Portcraft menu, under **My servers**.

**Add your server.** Point to its folder or its `.jar` file (you can drop it onto the game window). Then **Play** starts it and takes you in. Portcraft
doesn't change your settings unless you ask. You can have as many servers as you like, but only one runs at a time.

**Create a server.** Choose a type:

| Type | What it loads | Good to know |
| --- | --- | --- |
| Paper (recommended) | Plugins | Your friends only need Portcraft. No mods that add blocks or items. |
| Fabric or NeoForge | Mods | Your friends need the same content mods. |
| Mods and plugins together | Both | You get the file yourself from the publisher's page (Arclight or Youer), then point to it. Less stable, and nothing reliable for some versions: the mod tells you. |
| Vanilla | Nothing | Mojang's server. |

**A survival world you already started.** In **Host a world**, choose **With plugins**. Portcraft copies your save to a server: the original never
changes. The two worlds then go their separate ways. From the server's page, you can copy its world to your singleplayer worlds.

**Memory.** A server uses memory on top of the game: count 2 GB for plugins, 3 GB or more with mods. Portcraft checks what is free and warns you before
starting if it won't fit.

**Plugins.** Search for them in the game (Modrinth catalog), or add a file. A plugin is a program that runs on your PC: only install what you trust.
Whatever you remove goes to a `portcraft-corbeille` ("trash") folder.

**LuckPerms** manages each player's permissions. The box is ticked when you create a server that can load it. It doesn't work in an open singleplayer
world. `/lp editor` sends the list of players and permissions to the LuckPerms website.

**Account checks.** A server asks Mojang whether each player is who they claim to be, and refuses the others, including you if your game runs on an
offline account. The best fix is to choose your Microsoft account in your launcher. The **Don't check accounts, and restore skins** option turns this
check off and installs SkinRestorer (or SkinsRestorer on Paper). It is never ticked in advance: without the check, someone you let in can take another
player's name, even an admin's. Keep "Ask before letting in" on. Your players must have bought Minecraft in any case.

**Preparing the map.** Once the server is running: **More...**, then **Prepare the map**. See [Preparing the map](#preparing-the-map).

**Friends on another version.** On a Paper server: the server's page, **More...**, then **Other versions**. For a singleplayer world, on Fabric from
1.21.11: in **Host a world**. Portcraft installs ViaVersion and ViaBackwards on your side; your friends only need Portcraft. It's still best for
everyone to have the same version: on an older one, new blocks show up as other blocks, and there may be bugs. It can't work with mods that add blocks or
items.

**Settings.** All of `server.properties` can be edited in the game, with an explanation for each setting. Changes apply the next time the server starts.
An open singleplayer world has its own settings too, under **Invite friends**, then **World settings**: difficulty, PvP, number of players (8 by default,
20 at most), your friends' view distance, and every game rule.

**Inviting friends to a server.** Same code, same relay and same entry request as for a singleplayer world. Portcraft roles don't exist there:
permissions are set with LuckPerms or `/op`.

- The server sees all your friends coming from the address `127.0.0.1`. Don't use `/ban-ip`: it would block everyone. Ban from the **Players** screen
  instead. GriefPrevention needs two settings, which the plugins screen shows.
- The server saves and stops when you close the game, or if the game crashes.

**The Minecraft agreement.** Mojang requires you to accept its [agreement](https://aka.ms/MinecraftEULA) to run a server. Portcraft shows it to you and
never accepts it for you. You are responsible for your server.

## Preparing the map

Creating the land ahead of time avoids slowdowns when you explore. You need **Distant Horizons** (3.0 or newer) or **Chunky**: without either of them,
Portcraft shows nothing.

- **Before creating a world**, the **Prepare the map** button is above "Create New World". The work starts when you arrive.
- **In game**, it is in the pause menu, next to "Invite friends". The land is created around you, in the dimension you are in.
- **On a server**, it is under **More...**. The land is created around the center of the world.

You choose the size, from 1024 to 8192 blocks on each side, and how much of the processor to use:

| Processor | What for |
| --- | --- |
| In the background | Playing in the meantime without feeling it. The slowest |
| Medium | Faster, the game may stutter a little |
| Full speed | As fast as possible. When you create a world, the game waits on a screen that shows how far it is |

In singleplayer, with Distant Horizons, the first two adapt to your PC: they start gently, use more of the processor as long as there is room, and slow down
as soon as the game or the connection to your friends struggles.

In singleplayer, the work goes on while the game is paused: you can leave the menu open and walk away. If you leave the world, it picks up again next
time. A big size takes room on the disk: about 1.6 GB for 4096 blocks on each side.

Minecraft itself creates the chunks, so mods that add biomes or structures are taken into account.

If you have both mods, Distant Horizons is the better choice: it also draws the far landscape, and it stops while Chunky runs. However, where it has
already drawn the landscape, it doesn't create the chunks. Chunky does.

## Good to know

**The relay.** Two PCs that are directly connected always see each other's IP address. To avoid that, traffic goes through a free Cloudflare relay (Quick
Tunnels). The mod encrypts it end to end: the relay can't read it. Cloudflare does see the IP addresses that connect to it, like any website.

**Your friends' IP.** The relay passes each friend's IP address to the host's PC. The mod ignores it: it neither shows nor saves it, but a host who
tampers with their own PC could get it. The host's IP is never passed to any friend.

**The code is a key.** Anyone who has it can get in. Don't post it publicly. If in doubt, stop sharing and start again: the old code will no longer work.

**Who is who.** As in a LAN game, Minecraft lets a player in even when it can't verify their account, including when the host has the Essential mod. So
Portcraft recognizes each friend by a key tied to their installation, not by their name. A friend who reinstalls Minecraft becomes a stranger again. A
banned player can do the same: in that case, keep "Ask before letting in" on, or share again to get a new code.

**Offline account.** If your game runs on an offline account, it can't verify any friend's account: they get in anyway, and Portcraft warns you before
sharing. The fix is to restart the game with your Microsoft account.

**Your friends' belongings.** In your world, a friend finds their inventory again on every visit as long as they keep the same name, even if you switch
from an offline account to your Microsoft account in between. Once their account has been verified in your world, nobody else can take their belongings by
using their name. If they change PC while you play offline, forget them in the player list first: their belongings stay in the world.

**What roles don't block.** A few indirect actions still get through: stepping on a pressure plate, shooting an arrow at a wooden button, pushing a player
without hurting them, picking up items from the ground.

**Availability.** Cloudflare intends this service for testing and doesn't guarantee that it always works. It also limits how many times you can start
sharing in a row from the same connection. When that happens, the mod tells you, and you need to wait at least 30 minutes without retrying. Open the share
once for the evening rather than restarting it. This relay isn't meant for a public server that runs day and night.

**Your PC is the server.** It must stay on with the world open, and your upload speed matters.

## What goes over the Internet

Portcraft has no server of its own and sends nothing to its author. It only contacts these services, when you use them:

| Service | When | What it sees |
| --- | --- | --- |
| Cloudflare | Sharing and connecting | IP addresses and traffic volume, never the content, which is encrypted |
| Cloudflare | Tab key in your world or on your server, to measure your ping, and while a friend is in your world | Your IP address, nothing else |
| Google (`8.8.8.8`) | Sharing or connecting, only if Cloudflare's DNS doesn't answer | Your IP address and the relay's name |
| GitHub | First share, and each time the game starts to look for a new version, unless you turned it off | Your IP address and your version of Portcraft |
| Mojang | Creating and starting a server, account checks, an offline player's skin | Players' IP addresses and accounts, the offline player's name |
| MineSkin, Ely.by | Only if a player types `/skin set` with an image or that site | Your IP address, the name or the image |
| PaperMC, Fabric, NeoForged | Creating a server | Your IP address and the requested version |
| Modrinth | Searching for plugins, sorting your mods, mods needed to join a friend | Your IP address, your searches, your mods' hashes |
| CurseForge | In your browser, if you open a mod's page | What any website sees |
| ViaVersion (`update.viaversion.com`) | Starting the server or the game, if you accept other Minecraft versions | Your IP address |

By default, Paper sends anonymous statistics to bStats. Portcraft turns them off on servers it creates, but not on yours. Any plugin can also contact the
Internet. A server's folder keeps your players' names, IDs and chat: don't publish it.

**Your mods and your friends.** A friend you accept receives, over the encrypted connection, the list of mods they need to play with you (name, version,
hash). The comparison happens on their side: they only send you their Minecraft version and their loader.

## Third-party software

Only one program is included in the jars, unmodified: [SkinRestorer](https://github.com/Suiranoil/SkinRestorer), by Lionarius, under the MIT license. The
others are only downloaded if you use them. Each one comes from its publisher or from Modrinth, and is checked against its hash.
The Forge file also contains [MixinExtras](https://github.com/LlamaLad7/MixinExtras), under the MIT license, which Portcraft needs.

| Program | License |
| --- | --- |
| [cloudflared](https://github.com/cloudflare/cloudflared) | Apache 2.0 |
| [Paper](https://papermc.io/) | GPL 3 |
| [Fabric](https://fabricmc.net/) | Apache 2.0 |
| [NeoForge](https://neoforged.net/) | LGPL 2.1 |
| [Minecraft server](https://www.minecraft.net/en-us/download/server) | Mojang's agreement |
| [LuckPerms](https://luckperms.net/) | MIT |
| [ViaVersion, ViaBackwards and ViaFabric](https://viaversion.com/) | GPL 3 |
| [Distant Horizons](https://modrinth.com/mod/distanthorizons) | LGPL 3 |
| [Distant Horizons Support](https://modrinth.com/plugin/distant-horizons-support) and [SkinsRestorer](https://modrinth.com/plugin/skinsrestorer), for Paper | GPL 3 |

## Building

You need a JDK 25, set in the `JAVA_HOME` variable.

```powershell
.\gradlew :core:test universalJar
```

For Forge 1.21.1, in a separate file:

```powershell
.\gradlew -Pforge :forge-1.21.1:jar
```

The jar is created in `build/libs`. To check that it compiles with every Minecraft version:

```powershell
.\gradlew compareFamilies -Pmc=all
```

| Folder | Contents |
| --- | --- |
| `core` | Network (invites, encryption, tunnel) and servers (installation, startup, plugins, worlds). Doesn't depend on Minecraft. |
| `mod/src/main` | Buttons and screens, shared by all versions |
| `mod/src/fabric`, `mod/src/neoforge`, `mod/src/forge` | What depends on the mod loader |
| `mod/src/versions` | Code for specific versions, sorted by topic and version range |
| `mod/src/universal` | Description of the single jar, which contains the ones for each version |
| `mod/src/skins` | Description of the wrappers that contain SkinRestorer |

Comments in the code are in French.

## Artificial intelligence

AI tools were used extensively to write this mod's code and this page.

## License

All rights reserved. The code is public so that anyone can read it and check what the mod does.
