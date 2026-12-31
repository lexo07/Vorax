# Changelog

## [1.4](https://github.com/lexo07/Vorax/releases/tag/v1.4)

### Features

- Added Forge 1.20.1 support, including Ragdollified, Amputation and Player Revive.
- With Ragdollified, you can see and hear Vorax feeding on your body in first person. Amputation lets it tear off an arm or bite off your head.
- If Vorax bites off your head, the world goes dark. You hear one last crunch before the game falls silent.
- Vorax remembers how you reacted in earlier encounters. Catch it peeking often enough and it may step out to face you.
- Vorax keeps its distance in open caves, closes in through narrow passages and can wait for you to double back at a tunnel entrance.
- A raised shield, a drawn bow or another player covering the opening can make Vorax back out of an ambush. It may also leave without attacking.
- Added new stalking poses and a slower retreat from corners. Vorax lets go of the wall as it slips out of sight.
- Vorax can climb over a barricade before its final strike if a route opens up.
- Added falling stone and dust below ceiling grips, breathing behind cover and extra blood drips after feeding with Simple Blood.
- Increased the volume of footsteps, attacks, growls and screams. Breathing and sniffing are unchanged.

### Bug Fixes

- Fixed Vorax sliding sideways or snapping its hand across the wall while peeking.
- Fixed Vorax stepping out on the opposite side of a narrow pillar when trying to hide.
- Fixed Vorax clipping through pointed dripstone while hiding.
- Fixed some cave spawns favoring exposed ground over nearby cover.
- Fixed Vorax waiting in plain sight or facing away from the entrance during an ambush.
- Fixed Vorax walking past usable cover while investigating a sound.
- Fixed repeated standoffs when neither side changed position.
- Restored the default death message, score and button layout while Vorax feeds.

## [1.3](https://github.com/lexo07/Vorax/releases/tag/v1.3)

### Features

- Arrows now stick in Vorax and move with the body part they hit.
- Added directional hit reactions for melee attacks and projectiles.
- Vorax starts ducking before reaching low ceilings and shortens its stride as it enters a tunnel.
- Reworked the transition out of a crawl. Vorax plants one hand, steps forward with the opposite foot and pushes off into a run.

### Bug Fixes

- Fixed Vorax's head snapping away from its neck near walls and ledges.
- Fixed Vorax stopping mid-chase to switch between running, crouching and crawling.
- Fixed the head clipping through low ceilings and the torso jerking up or down around corners.
- Fixed hands sliding across the floor during a push-off and feet snapping forward before clearing a tunnel.
- Fixed a gap between the chest and hips when turning in tight spaces.

## [1.2](https://github.com/lexo07/Vorax/releases/tag/v1.2)

### Features

- Reduced spawn warnings from three to one. The first spawn attempt occurs immediately or 3-36 seconds later.
- Randomized the cooldown between encounters.
- Added corner ambushes and peeking over ledges, under overhangs and through gaps.
- Vorax can resume stalking after a retreat and intercept players who backtrack or circle a pillar.
- Looking away during a standoff can trigger an advance or a chase.
- Improved sight in dark caves and tracking of mining and block placement sounds.
- Vorax hunts zombies more often and can pause feeding to watch players.
- Vorax can now cross shallow water.
- Added left and right swipes and an upward scratch that disables shields.
- Shortened attack windups. Vorax can charge mid-scream.
- Removed ground slams. Grabs on players at 30% health or less now split 50/50 between bites and throws.
- Increased throw distance. Vorax pursues lone players after a throw and can switch targets in groups.
- Added a listening animation and a delayed footstep when mining stops.
- Added a ledge climb with alternating handholds and a short recovery.
- Crawling and crouching now adapt to tunnel size. Hand spacing adjusts to ledge width.
- Replaced the hurt sound and added a growl during grabs.
- Increased call range and synced jaw movement to each call.

### Bug Fixes

- Unintended charges after brief breaks in line of sight.
- Vorax ignoring players after a search or stopping outside melee range.
- Retaliation failing in darkness with Hackers & Slashers installed.
- Hands clipping through corners and feet slipping on newly placed blocks.
- Delayed corner leaps and loss of momentum during running hooks.
- Vorax looking away during climbs and snapping its head down during leaps.
- Neck and camera clipping during bites.
- Overlapping hurt sounds and interrupted chase screams.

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
