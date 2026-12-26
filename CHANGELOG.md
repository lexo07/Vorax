# Changelog

## [1.2](https://github.com/lexo07/Vorax/releases/tag/v1.2)

### New features

- Vorax can watch you over ledges, through low openings and from beneath an overhang. Catch it peering around a corner and it may slip away. Follow it and it can spring back around the bend.
- Vorax listens for breaks in your mining. You might hear one last footstep after you put the pickaxe away.
- During a standoff, Vorax can close the distance while you look away. Looking back can stop it. Sometimes it commits to the chase.
- Vorax can double back to a passage it saw you use. Circle the same pillar often enough and it may turn around to meet you.
- A retreat can lead to another stretch of stalking. Vorax can keep its distance until you settle back into mining.
- Vorax hunts zombies more often. You can catch it feeding and see it turn to watch you.
- Vorax now pulls itself over tall ledges one hand at a time. It braces a knee, plants a foot and needs a moment to regain its balance.

### Changes

- A single cave sound replaces the sequence of warnings. Vorax can arrive immediately or some time later. The wait between encounters varies, too.
- Vorax sees exposed players more easily in dark caves and through gaps at floor level. It can investigate a block you broke or placed around a bend. Sneaking still muffles footsteps.
- Vorax adjusts its posture to the space around its head and shoulders. It can spread its hands on a wide ledge, narrow its grip on broken stone and abandon a blocked climb.
- Vorax wades through shallow water where it can keep its footing. It still follows the bank of a deep pool.
- Vorax can swipe with either hand. A rising scratch can knock a shield aside. Swipes, hooks and bites land sooner, and Vorax can start running before it finishes screaming.
- Grabs end in a throw or a bite. At 30% health or less, an eligible grab has an equal chance of either. Ground slams are gone.
- Throws carry more force. Vorax follows a lone player after a throw and can switch to another player in a group.
- Reworked the hurt sound and added a short growl for close encounters. Calls carry farther, and jaw movement follows the recording that plays.

### Bug fixes

- Fixed brief glimpses through a gap making Vorax charge as if you had circled back to confront it.
- Fixed Vorax ignoring nearby players after a search and stopping just outside attack range.
- Fixed Vorax failing to fight back in darkness with Hackers & Slashers installed.
- Fixed the bracing hand passing through a corner and Vorax losing its footing when backing past a newly placed block.
- Fixed lost momentum during a running hook and the awkward pause between leaving cover and leaping.
- Fixed Vorax looking away during a climb, its head snapping down during a leap and its neck showing through its mouth. Side bites now leave room for the camera.
- Fixed calls cutting each other off and a chase scream drowning out the first hit. Repeated damage leaves room for each snarl to finish.

## [1.1](https://github.com/lexo07/Vorax/releases/tag/v1.1)

### New features

- Added the Vorax Spawn Egg to the Spawn Eggs tab in Creative.
- Vorax can now pick up your trail from blocks you mine or place. Digging around a corner or sealing a passage can give away which way you went.
- A summoned Vorax can roam on its own and hunt adult zombies in the dark, even when everyone nearby is in Creative.

### Combat and stalking

- Vorax steps into its attacks and leads moving players. Its hook can catch you as you back away. The overhead smash still gives you time to dodge.
- Hit Vorax in Creative and it will fight back briefly. You keep Creative immunity.
- Vorax pays attention to how often you look back. It can wait in cover while you watch a passage, then move when you turn away.
- The default search time after losing your trail increased from 14 to 60 seconds. Existing servers keep their configured `lostTrailSeconds` value.

### Fixed

- Fixed Vorax standing still after a direct summon when no Survival or Adventure player was nearby.
- Fixed quick attacks missing players who simply walked sideways during the windup.
- Fixed Vorax keeping pace with a sprinting player without ever trying to hit them.
- Improved pathfinding around dripstone, slabs and tight bends. Vorax prefers an open floor route when one is available.
- Fixed Vorax dropping a planned ceiling ambush halfway up the wall. It also lets go of low walls when it can safely land beside you.
- Vorax checks for a crawlable gap beside a barricade before trying to break it. It checks again if the passage opens or closes during the chase.
- Fixed Vorax losing the trail when it heard a player place the upper block of a barricade from farther away.
- Smoothed head movement on uneven ground and shortened the hurt sound so repeated hits no longer overlap.

### Performance

- Vorax reuses clear stretches of its route as you move. Straight passages need fewer path searches, and searches around obstacles share a limit on how many blocks they check.

[Server settings](https://github.com/lexo07/Vorax/blob/v1.1/DEVELOPMENT.md) · [Optional mods](https://github.com/lexo07/Vorax#playing-with-other-mods) · [Sound credits](https://github.com/lexo07/Vorax/blob/v1.1/src/main/resources/SOUND-CREDITS.txt)

## [1.0.0](https://github.com/lexo07/Vorax/releases/tag/v1.0.0)

### New features

- Added Vorax, a predator that stalks players in Overworld caves. Three warning sounds precede its arrival.
- Vorax can watch from behind a corner, hold its ground when spotted or fake a retreat and double back.
- Footsteps, mining and scent can give away your position after you break line of sight. In multiplayer, Vorax can switch to an easier target.
- Vorax also hunts zombies and can leave their remains behind.

### Movement and attacks

- Vorax crouches through two-block tunnels, crawls through one-block gaps and can leap from walls and ceilings.
- It avoids water and follows the shoreline while it waits for you to come out.
- Vorax can grab you with both hands, throw you against a wall or slam you into the ground. At close range, a bite can kill you outright.
- It takes four strikes to break through a recently placed barricade or a closed door. Disabling `mobGriefing` prevents this.

### Server settings

- In `vorax-server.toml`, adjust spawn conditions, stalking time, how long Vorax follows a trail and how often it grabs players.
- Set `breakBarricades` to `false` to protect builds independently of `mobGriefing`. Set `grabLookPercent` to `0` to disable forced camera turns.

### Compatibility

- Hackers & Slashers stealth affects how easily Vorax sees you. Presence Footsteps supplies surface sounds for its hands and feet.
- Simple Blood adds blood drips to the jaw. Ragdollified adds impact reactions to throws, with optional support for Amputation and Player Revive.

[Optional mods](https://github.com/lexo07/Vorax#playing-with-other-mods) · [Sound credits](https://github.com/lexo07/Vorax/blob/v1.0.0/src/main/resources/SOUND-CREDITS.txt)
