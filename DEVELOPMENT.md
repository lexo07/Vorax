# Working on Vorax

Vorax targets Minecraft Java Edition 1.21.1 and NeoForge 21.1. The development build uses NeoForge 21.1.268 and JDK 21.

## Build a JAR

From the repository root, use the included Gradle wrapper. The first build needs an internet connection to download Gradle and the development dependencies.

| Platform | Command |
| --- | --- |
| Windows PowerShell | `.\gradlew.bat build` |
| Linux or macOS | `./gradlew build` |

Copy the JAR from `build/libs/` into `mods/` on both sides. Remove the previous version first. For a local development client, run the wrapper with `runClient`.

The mod ID is `vorax`. Use `vorax:vorax` for the predator, `vorax:remains` for a carcass and `vorax:stunned` for the status effect. Resource packs can override textures and sounds under `assets/vorax/`.

If you used a build with a different mod ID, back up your world and replace the old JAR on the server and every client. Existing hunters and remains saved under another ID do not migrate automatically. Update entity filters and command blocks, and copy any custom settings from `config/maw-server.toml` into `config/vorax-server.toml`.

## Camera and accessibility

- Set **Screen Effects** to zero in Minecraft to turn off the tremor from screams and impacts. Its strength scales with the slider and distance.
- Set **Particles** to **Minimal** to skip the extra block fragments and mouth drips.
- Lower **Hostile Creatures** to reduce the volume of the calls and footsteps. Subtitles are available for the warning sounds and attacks.
- Set `grabLookPercent` to `0` in the server configuration to keep first-person camera control during every pickup.

## Server configuration

Open a single-player world, then choose **Mods → Vorax → Config** in the pause menu. NeoForge enables server settings while the world is loaded. On a dedicated server, edit the server's copy. These values apply to the whole server.

| Key | Default | Allowed | Effect |
| --- | ---: | --- | --- |
| `firstWarning` | 300 | 5–86400 | Minimum eligible seconds before a warning. The game adds up to the same amount at random. |
| `maximumSpawnY` | 40 | −64–320 | Highest Y coordinate for players and spawn positions during natural encounters. |
| `maximumHunters` | 3 | 0–16 | Loaded hunter limit per dimension. Zero turns off natural encounters. |
| `maximumBlockLight` | 7 | 0–15 | Highest block light at a potential spawn. |
| `stalkSeconds` | 18 | 3–180 | Minimum observation time before a voluntary ambush. Up to 12 extra seconds are added. Vorax waits for an opening and may stalk much longer. Provoking it can cut the wait short. |
| `shorePatienceSeconds` | 18 | 4–120 | Maximum time spent waiting at the water's edge. |
| `lostTrailSeconds` | 60 | 4–90 | Search time after the last sight, sound or scent. Vorax can take up to five more seconds to finish a route. After withdrawing, it must stay out of sight for 12 seconds before disappearing. New evidence can restart pursuit. |
| `searchBudget` | 256 | 64–768 | Limit on the number of nodes expanded per primary route search. Straight passages also use bounded clearance probes. Higher values can cost more server time. |
| `breakBarricades` | true | true / false | Allow strikes to break recent obstructions and closed doors. Vorax rolls a 25% chance of a vocal reaction once per barricade. Strikes respect `mobGriefing` and NeoForge protection hooks. |
| `grabPercent` | 27 | 0–100 | Chance of an ordinary grab when a standing attack can become one. The execution has its own conditions. |
| `grabLookPercent` | 60 | 0–100 | Chance of turning the view during a regular grab. Zero also disables the execution camera turn. |
| `feedOnZombies` | true | true / false | Allow hunting an ordinary adult zombie in darkness while roaming or stalking. |
| `impactRagdoll` | true | true / false | Allow Ragdollified to handle the tumble after a throw. |

## Navigation

A hunter keeps observations for up to four players during an encounter. A last sighting, audible contact or footprint can move the search. Predicted intercepts and possible exits do not replace that evidence. Turn memory applies only to the same approach on the same floor and expires after 30 seconds. These observations are local to the hunter and do not create a player profile on disk.

The planner checks an open floor first. At a difficult bend it can work back from the destination while keeping the original search available for a climb. Both directions share the expansion limit. Each movement checks current clearance, and an obstructed approach is temporarily avoided.

During an encounter, each nearby player has a short history of up to 48 block changes. Records expire after 30 seconds or the configured trail lifetime, whichever is shorter. Vorax can hear impacts or inspect nearby changes along a clear sightline. Successive cuts suggest which branch to search. A barricade becomes an intermediate destination, so the hunter can keep track of digging beyond it while striking the obstruction.

The hunter watches for sprints, shoulder checks and repeated head turns. Once a player appears to relax, leaving their back exposed or settling into a mining rhythm can prompt a charge. Looking away for a moment during a standoff gives the hunter time to reposition.

## Test an encounter

Both commands require a player with permission level 2. The old `/maw` prefix still works.

1. Enter a covered Overworld cave at or below the height limit. Use Survival with hostile spawning enabled. Leave a connected, dark passage beyond the nearest bend.
2. Run `/vorax omen`. The first warning is due on the next check. The following two and the first spawn attempt are four seconds apart.
3. Run `/vorax status` for the countdown, loaded hunters, current phase, stance and recent route information. If the game can't find a valid location after ten tries, move to a different passage.

On a retry, the command also looks along connected dry passages. It can use an exposed entrance when a concealed one is unavailable. Natural encounters keep their light and cover checks.

For a direct summon use `/summon vorax:vorax ~ ~ ~12` or the **Vorax Spawn Egg** (`vorax:vorax_spawn_egg`). Both skip the warnings. Leave at least four blocks of headroom for its standing pose.

Summoned hunters patrol without a Survival player. To see a feeding, try an ordinary unarmed adult zombie on a dry floor in a dark cave. Named, persistent, baby and equipped zombies are protected. A player entering Survival can interrupt the feeding.

Creative players can watch safely. Hitting a hunter that has no active Survival or Adventure quarry prompts a brief response. Creative players take no damage and cannot be grabbed. Spectators are ignored.

## Verification

The Gradle `check` task runs as part of `build`.

- `checkAtlas` reads the skin from the finished JAR and checks coverage, tooth length, eye sockets and nail placement.
- `checkPulls` compares tunnel movement with the planted wrist across 71,680 steps, including turns, different speeds and negative coordinates.
- `checkSounds` checks the packaged event definitions, subtitle keys and sound files.
- `checkPursuit` tests gaze, signs of alarm, reversals, prediction limits, learned turns, mining rhythms, excavation direction, stale sounds and separation of player memories.

Use these JVM options one at a time in the test client.

- `-Dvorax.encounterTrial=true` checks direct summons, zombie feeding, retaliation, all four standing attacks, cover, the egg's model and Creative tab, using the egg and changing game modes.
- `-Dvorax.duelTrial=true` runs twelve provoked fights against moving players. The hunter chooses its own target, attacks and timing.
- `-Dvorax.playTrial=true` holds the client's movement keys during two chases. It also checks Creative retaliation expiry, mixed-mode target priority and the feeding toggle.
- `-Dvorax.routeTrial=true` tests 44 courses in both directions. It checks the movement envelope between steps, including continuous and mixed slabs, carpets, paths, water, sharp turns, both door hinges and the underside of a ceiling. A sealed route and a shut door must fail within the search budget.
- `-Dvorax.pursuitTrial=true` checks pursuit, winding tunnels, stairs, ledges and encounter lifetime.
- `-Dvorax.passageTrial=true` checks whether a hunting Vorax uses side openings, ignores a dead end and changes course when a gap opens after the first hit.
- `-Dvorax.caveTrial=true` checks dripstone, sight and sound, and records head movement frame by frame.

Run the client checks with `-Dvorax.registryTrial=true` for a short test of the mod ID, entities, stun effect, skin, translated name and sound events in Minecraft.

The optional [client checks](verification/client/Check.java) create a test world, move the player, construct rooms and close the game when finished. Use a disposable instance. Compile **only** the sources in `verification/client/` on the NeoForge development classpath with the Vorax JAR. Package the compiled classes and that directory's `META-INF` in a separate test mod. Launch it alongside Vorax. Results go to `result.txt` in the test instance. Add `-Dvorax.poses=true` to the JVM arguments for the pose sweep. Neither test mod nor test world ships in the regular JAR.

## Assets

The skin and audio are already in the source tree. The build requires no additional downloads for these assets.

- Run `java Hide.java` from the repository root to rebuild the 128 × 64 skin atlas.
- The [sound credits](src/main/resources/SOUND-CREDITS.txt) identify the recordings from Schizo Cave Dweller, Pixabay and Freesound. Vorax bundles all 36 mono Vorbis clips across 24 events. No separate audio pack is required.
- After replacing voice recordings, run `python jaw.py` with NumPy and SoundFile installed. It measures levels at 20 Hz and updates `VoiceLevels.java` so the jaw follows the sound.

## Release notes

Keep player-facing changes in the Unreleased section of CHANGELOG.md. Before tagging, compare the changes to the previous shipped tag and move them into a section for the new version. Title the release with the mod name and version, such as Vorax 1.1. Start with what changed. Keep Minecraft and loader requirements and routine installation steps in the mod description. Mention a migration only when players need to take specific action to preserve a world or setting.

Group new features, changes, fixes, performance and compatibility when applicable. For fixes, describe what triggered the problem and what happens now. Give old and new values for balance changes. Leave empty categories out.

Run `./gradlew check` with Python 3.10 or newer available. The releaseNotes task checks the version against the mod metadata and writes the release body to `build/release-notes/Vorax-<version>.md`. Use the same body on GitHub and CurseForge. Verify the published text and the attached JAR against the build.
