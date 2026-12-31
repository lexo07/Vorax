<h1 align="center"><strong>Vorax</strong> (<em>VOR-aks</em>)</h1>
<p align="center"><em>Latin, adj. — ravenous, devouring, consuming.</em></p>

<p align="center">
  <a href="https://github.com/lexo07"><picture><source media="(max-width: 1199px)" srcset="docs/buttons/github-compact.png"><img src="docs/buttons/github.png" alt="GitHub" height="40"></picture></a>
  <a href="https://discord.gg/CzkPEhrVDC"><picture><source media="(max-width: 1199px)" srcset="docs/buttons/discord-compact.png"><img src="docs/buttons/discord.png" alt="Discord" height="40"></picture>&#8288;<picture><source media="(max-width: 559px)" srcset="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fdiscord.com%2Fapi%2Fv10%2Finvites%2FCzkPEhrVDC%3Fwith_counts%3Dtrue&amp;query=%24.approximate_presence_count&amp;label=&amp;style=flat-square&amp;color=5865c5"><img src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fdiscord.com%2Fapi%2Fv10%2Finvites%2FCzkPEhrVDC%3Fwith_counts%3Dtrue&amp;query=%24.approximate_presence_count&amp;suffix=%20online&amp;label=&amp;style=for-the-badge&amp;color=5865c5" alt="Online members" height="40"></picture></a>
  <a href="https://github.com/lexo07/Vorax/releases"><picture><source media="(max-width: 1199px)" srcset="docs/buttons/minecraft-1.21.1-compact.png"><img src="docs/buttons/minecraft-1.21.1.png" alt="Minecraft 1.21.1 on NeoForge" height="40"></picture></a>
  <a href="https://github.com/lexo07/Vorax/issues?q=is%3Aissue+is%3Aopen"><picture><source media="(max-width: 1199px)" srcset="docs/buttons/issues-compact.png"><img src="docs/buttons/issues.png" alt="Issues" height="40"></picture>&#8288;<picture><source media="(max-width: 559px)" srcset="https://img.shields.io/github/issues-raw/lexo07/Vorax?style=flat-square&amp;label=&amp;color=b04a59"><img src="https://img.shields.io/github/issues/lexo07/Vorax?style=for-the-badge&amp;label=&amp;color=b04a59" alt="Open issues" height="40"></picture></a>
</p>

<p align="center">
  <strong>NeoForge 1.21.1 &nbsp;·&nbsp; Forge 1.20.1 &nbsp;·&nbsp; Singleplayer and multiplayer</strong><br>
  <a href="https://github.com/lexo07/Vorax/releases/latest"><strong>Download Vorax</strong></a> &nbsp;·&nbsp;
  <a href="DEVELOPMENT.md">Settings and setup</a> &nbsp;·&nbsp;
  <a href="#playing-with-other-mods">Optional mods</a>
</p>

> For twenty blocks, a zombie kept pace with me on the other side of the wall. I could hear it dragging its feet every time I stopped to put up a torch.
>
> Halfway through a groan, it went quiet.
>
> I took out one block at floor level and waited to see its feet.
>
> It saw me.

<p align="center">
  <img src="docs/vorax.png" width="800" alt="Vorax peeking around a deepslate wall in the dark.">
</p>

**Vorax** adds a predator to the caves of the Overworld. It hunts zombies and stalks players, sometimes watching from around a corner or pretending to retreat before a chase.

If Vorax loses sight of you, it can follow your scent, listen for footsteps or investigate blocks you break and place. In multiplayer, it may switch targets if another player is easier to reach.

Despite standing nearly four blocks tall, Vorax can crouch through a two-block tunnel and crawl through gaps just one block high. It can also climb walls, leap from ceilings and break through barricades. Vorax can wade through shallow water. In deeper pools, it may follow you along the shore until you climb out.

<p align="center">
  <img src="docs/lava.png" width="800" alt="The silhouette of Vorax at the edge of a lava pool.">
</p>

## Getting started

Choose the file for your Minecraft version. Install it on the server and each player’s client. Neither version needs any other mods.

| Minecraft Java | Mod loader |
| --- | --- |
| 1.21.1 | NeoForge 21.1.200 or later in the 21.1 series |
| 1.20.1 | Forge 47.4.8 or later in the 47 series |

To try it in Creative, look for the **Vorax Spawn Egg** under Spawn Eggs. Use it in a cave with room to move. For the full encounter, switch to Survival and run `/vorax omen` with cheats enabled.

## Playing with other mods

These integrations are optional on both versions.

- **Sound Physics Perfected** adds cave echoes and muffles sounds behind walls.
- **Ragdollified** lets players tumble after a throw. Stay on the death screen and you may see Vorax return to feed.
- **Ragdollified Amputation** lets Vorax tear off an arm or bite off your head, subject to your amputation settings.
- **Ragdollified Player Revive** keeps downed players out of ordinary hunts.

### Additional NeoForge integrations

- **Presence Footsteps** matches each footfall and handhold to the block Vorax touches, even on walls and ceilings.
- **Hackers & Slashers** lets Vorax use the stealth system to judge how well it can see you.
- **Simple Blood** adds drops of blood to the lower jaw.

[Changelog](CHANGELOG.md) · [Settings and build guide](DEVELOPMENT.md) · [Sound credits](src/main/resources/SOUND-CREDITS.txt) · [License](LICENSE)
