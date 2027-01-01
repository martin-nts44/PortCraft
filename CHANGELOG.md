# Changelog

The files to install are in the [Releases](https://github.com/martin-nts44/PortCraft/releases).

## 1.5.0 (2027-01-01)

**Ping in the player list (Tab key)**

- The host finally sees their real ping, between their PC and Cloudflare, instead of 0.
- Your friends' ping shows as soon as they arrive, and changes every second. Before, it could take up to 20 seconds.
- The list also opens when you are alone in your world.

**Automatic updates**

- When a new version comes out here, Portcraft downloads it while you play, checks it, and installs it when you quit the game.
- You can turn this off in the Portcraft menu. 1.4.0 and older can't do this: install 1.5.0 by hand one last time.

**Distant Horizons uses your processor better**

- When you prepare the map in singleplayer, **in the background** and **medium** now adapt to your PC: on a processor with 16 threads, up to 8 and 12 instead of 2 and 4. They slow down as soon as the game struggles.
- The same goes for the limit that applies while a friend is there.

**Fixed**

- A NeoForge or Arclight server created with your mods crashed on startup if you had Sodium. It is no longer copied. On a server you already created, remove Sodium from its `mods` folder.

Tried in game on NeoForge 1.21.1, with an Arclight server. On Fabric, on Forge and on other versions of Minecraft, this version has only been compiled and checked outside the game. The automatic update was also tried outside the game, with real files.

It can play with 1.3.0 and newer. Your friends need 1.5.0 to see their own ping when they play alone, and for automatic updates.

## 1.4.0 (2027-01-01)

**Prepare the map, in singleplayer too**

- If you have Distant Horizons (3.0 or newer) or Chunky, Portcraft can create the land ahead of time: before you create a world, or in game from the pause menu.
- Choose the size, from 1024 to 8192 blocks on each side, and how much of the processor to use: in the background, medium or full speed. You can change it along the way.
- At full speed, a new world waits on a screen that shows how far it is. **Play meanwhile** starts the game, and the map goes on in the background.
- It goes on while the game is paused, and picks up again if you leave the world.
- Minecraft itself creates the chunks, so mods that add biomes and structures are taken into account.
- Servers started by Portcraft can now use Chunky as well, including on Paper, with the same choices. Chunky only follows the processor choice from its version 1.5.

**Smoother with friends**

- When the host's connection falls behind, the far landscapes of Distant Horizons slow down to let the game through.
- While a friend is there, Distant Horizons uses at most a quarter of the host's processor.
- The world loads faster for a friend whose connection can keep up.

**Fixed**

- A friend who was missing Kotlin for Forge, or another mod delivered inside another file, couldn't install anything. JEI and Iris were also refused by mistake on NeoForge 1.21.1. The friend needs 1.4.0 for this.
- A friend could change the host's settings in mods that use Fzzy Config.
- On Minecraft 1.21 and 1.21.1, the game could stay stuck on "Saving world" when chunks were still being created.

Tried in game on Fabric 1.21 and NeoForge 1.21.1. Only checked outside the game: Forge, newer versions of Minecraft, the new choices on a server, and the slowdown of far landscapes on a slow connection.

Only the host needs 1.4.0, except where noted. It can play with 1.3.0 and newer.

## 1.3.3 (2026-12-27)

**Your friends' inventory**

- A friend keeps their inventory as long as they keep the same name, even if you switch from an offline account to your Microsoft account. Before, Minecraft treated them as a new player and they came back empty-handed.
- Once their account has been verified in your world, nobody else can take their belongings by using their name.
- If they change PC or reinstall while you play offline, they may be refused: forget them in the player list, and they can come back. Their belongings stay in the world.
- When you copy a singleplayer world to a server, friends who have already visited find their belongings there, if the server can recognize their account.

Only the host needs 1.3.3. It can play with 1.3.0 and newer.

## 1.3.2 (2026-12-27)

**Skins**

- Players with an offline account finally have a skin that everyone can see: the one of the Mojang account with their name, if it exists.
- Anyone can choose another one with the `/skin set` command.
- Nothing to install: the free mod SkinRestorer, by Lionarius, is included. Only the host needs 1.3.2. Not available for Minecraft 26.4.1 yet.

**Your servers**

- **Prepare the map**: creates the land ahead of time on a Fabric or NeoForge server, with Distant Horizons instead of Chunky, because the two get in each other's way.
- Distant Horizons can be added when you create the server.
- New option **Don't check accounts, and restore skins**, never ticked in advance.
- If your game runs on an offline account, Portcraft warns you before creating a server that would refuse you.

**Fixed**

- With an offline account, the address of the host's skin could contain a file path from their PC. It is no longer sent to their friends.

1.3.2 can play with 1.3.0 and 1.3.1.

## 1.3.1 (2026-12-27)

**New**

- Ping is shown in milliseconds in the player list (Tab key), with a color, instead of bars.
- In a shared singleplayer world, it is sent every 5 seconds instead of 30, and it is accurate from the first measurement. The host needs 1.3.1.
- If your game runs on an offline account, Portcraft warns you before sharing: it can't verify your friends' accounts.

**Fixed**

- "Failed to verify username!": a friend couldn't join when the host had an offline account and the Essential mod.

1.3.1 and 1.3.0 can play together.

## 1.3.0 (2026-12-26)

**Your servers and plugins**

- **My servers**: add your own server (folder or `.jar`), or create one (Paper, Fabric, NeoForge, Vanilla), then start it in one click.
- Your friends join your server with an invite code, just like a singleplayer world.
- A survival world can move to plugins: Portcraft copies the save to a server, and the original never changes. The server's world can also be copied to your singleplayer worlds.
- Mods and plugins together, with an Arclight or Youer server that you download yourself.
- Search for plugins in the game with Modrinth, and add LuckPerms by ticking a box.
- All of `server.properties` can be edited in the game, with an explanation for each setting.
- Portcraft warns you before starting if there isn't enough memory.

**Your singleplayer worlds**

- Settings for the shared world: difficulty, PvP, number of players (20 at most), your friends' view distance, game rules.

**Different mods**

- Portcraft compares your friend's mods with yours and offers to install, enable, disable or switch versions.
- Files come from Modrinth or the CurseForge website, never from the host's PC. Everything can be put back as before.
- If there are many differences, it offers to create a separate installation (`.mrpack`).

**Compatibility**

- New file for Forge 1.21.1.
- Fabric, NeoForge and Forge play together on 1.21.1, if neither side requires any mod.
- Friends on another Minecraft version can join, thanks to ViaVersion: on a Paper server or, from 1.21.11, on a Fabric server or singleplayer world.

Versions older than 1.3.0 can't connect to this one.

## 1.2.0 (2026-12-23)

- NeoForge 1.21.1, in the same file as Fabric.
- Works better with large modpacks. Portcraft also keeps the Sable and Armourer's Workshop mods from revealing IP addresses.
- Can't connect to 1.1.0.

## 1.1.0 (2026-12-23)

- Portcraft menu next to **Multiplayer**, to host or join a world.
- **Ask before letting in**: you accept or refuse each new player.
- Visitor, Player and Admin roles, and your own roles.
- Kick and ban a player.
- The invite link opens a page that explains what to do and gives the mod.
- The e4mc mod no longer makes a world opened by Portcraft public.

## 1.0.0 (2026-12-23)

- First version, for Fabric: open your singleplayer world to your friends with an invite code, without opening a port and without showing your IP address.
