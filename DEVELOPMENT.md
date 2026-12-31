# Working on Vorax

The two builds share the encounter logic, navigation, animations, model and sound bank. The NeoForge build uses Minecraft 1.21.1, NeoForge 21.1.268 and JDK 21. The Forge build uses Minecraft 1.20.1, Forge 47.4.8 and JDK 17.

## Build a JAR

From the repository root, use the included Gradle wrapper. The first build needs an internet connection to download Gradle and the development dependencies.

| Target | Windows PowerShell | Linux or macOS |
| --- | --- | --- |
| NeoForge 1.21.1 | `.\gradlew.bat build` | `./gradlew build` |
| Forge 1.20.1 | `.\gradlew.bat -p forge-1.20.1 build` | `./gradlew -p forge-1.20.1 build` |

Set `JAVA_HOME` to the JDK for your target. The distributable JARs go to `build/libs/` and `forge-1.20.1/build/libs/` respectively. For a development client, replace `build` with `runClient`.

Edit shared code in `src/main/java`. The Forge build copies it into its build directory, maps equivalent API names and takes loader-specific files from `forge-1.20.1/src/main/java` in preference to their NeoForge counterparts. Use the output of the full Forge build so the production mappings are applied.

The mod ID is `vorax`. Use `vorax:vorax` for the predator, `vorax:remains` for a carcass and `vorax:stunned` for the status effect. Resource packs can override textures and sounds under `assets/vorax/`.

If you used a build with a different mod ID, back up your world and replace the old JAR on the server and every client. Existing hunters and remains saved under another ID do not migrate automatically. Update entity filters and command blocks, and copy any custom settings from `config/maw-server.toml` into `config/vorax-server.toml`.

## Camera and accessibility

- Set **Screen Effects** to zero in Minecraft to turn off the tremor from screams and impacts. Its strength scales with the slider and distance.
- Set **Particles** to **Minimal** to skip the extra block fragments and mouth drips.
- Lower **Hostile Creatures** to reduce the volume of the calls and footsteps. Subtitles are available for the warning sounds and attacks.
- Set `grabLookPercent` to `0` in the server configuration to keep first-person camera control during every pickup.
- The feeding view uses Ragdollified's first-person death camera. Turning that camera off also disables the turn toward Vorax. Respawn, spectate and exit remain available after a head bite.

## Server configuration

On NeoForge, open a single-player world and choose **Mods → Vorax → Config** in the pause menu. On Forge, edit `serverconfig/vorax-server.toml` inside the world folder. On a dedicated server, edit the server's copy. These values apply to the whole server.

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
| `breakBarricades` | true | true / false | Allow strikes to break recent obstructions and closed doors. Vorax rolls a 25% chance of a vocal reaction once per barricade. Strikes respect `mobGriefing` and the loader’s block protection events. |
| `grabPercent` | 27 | 0–100 | Chance of an ordinary grab when a standing attack can become one. The execution has its own conditions. |
| `grabLookPercent` | 60 | 0–100 | Chance of turning the view during a regular grab. Zero also disables the execution camera turn. |
| `feedOnZombies` | true | true / false | Allow hunting an ordinary adult zombie in darkness while roaming or stalking. |
| `feedOnRagdolls` | true | true / false | Allow Vorax to feed on a player it killed. Requires Ragdollified. |
| `impactRagdoll` | true | true / false | Allow Ragdollified to handle the tumble after a throw. |

### Natural encounters

The clock runs once per second for a living Survival or Adventure player in the Overworld with monster spawning enabled. At default settings, the player must be at or below Y 40 with no direct view of the sky and skylight at most 8. A torch beside the player is fine. The arrival site needs its own cover, light and route checks.

The first warning takes 300 to 600 eligible seconds. Returning within 30 seconds outside the cave resumes the clock. A longer absence clears it. A single warning gives a one-in-three chance of trying to place Vorax immediately. Otherwise the first attempt follows 3 to 36 seconds later. Failed attempts retry silently at three-second intervals. If no suitable route exists the warning can pass without an arrival. A successful arrival rolls a new wait of 450 to 750 seconds, paused while the local area is occupied or the dimension is at its cap.

## Navigation

A hunter keeps observations for up to four players during an encounter. A last sighting, audible contact or footprint can move the search. Predicted intercepts and possible exits do not replace that evidence. Turn memory applies only to the same approach on the same floor and expires after 30 seconds.

Across encounters the server remembers five outcomes per player. Vorax may have withdrawn from a shared stare at a corner, matched a stop, drawn the player into following a retreat, lost a chase, or caught a player returning to a passage. Each outcome has a count capped at three and a world time in the player's persistent `vorax:encounters` data. Each count fades by one every four Minecraft days. Stepping out instead of hiding or continuing past a stop spends that memory. These records contain no coordinates or movement history.

The planner checks an open floor first. At a difficult bend it can work back from the destination while keeping the original search available for a climb. Both directions share the expansion limit. Each movement checks current clearance, and an obstructed approach is temporarily avoided.

During an encounter, each nearby player has a short history of up to 48 block changes. Records expire after 30 seconds or the configured trail lifetime, whichever is shorter. Within 24 blocks of Vorax, a player breaking or placing a block is audible through stone. At longer ranges the existing obstruction and passage checks apply. The search starts at the block, and reaching it gives no new information about the player. An event records the impact once, so no volume of blocks needs scanning. Vorax can also inspect nearby changes along a clear sightline. Successive cuts suggest which branch to search. A barricade becomes an intermediate destination, so the hunter can keep track of digging beyond it while striking the obstruction.

The hunter watches for sprints, shoulder checks and repeated head turns. Once a player appears to relax, leaving their back exposed or settling into a mining rhythm can prompt a charge. During an open standoff, three ticks outside the player's gaze give Vorax a chance to advance. Each break in eye contact has a one-in-four chance to become a full hunt. Otherwise a glance back stops Vorax, even if it crossed the six-block boundary itself. Losing line of sight behind stone gives Vorax a trail to investigate and never counts as a player turning away.

A single column leaves two edges exposed. Vorax projects its last sighting through the middle of the column to place its feet and keeps the crouch centred. A withdrawal counts toward a later surprise only after it loses sight. If both parties finish an open standoff and lock eyes again in the same place within 24 seconds, Vorax tries to withdraw or commits to the hunt. A watcher that had already passed up the attack can walk away.

### Reading the cave

While stalking a visible player, Vorax checks up to two steps in each horizontal direction and looks for open space below a ledge. It samples at most once every 12 ticks, less often at the same spot. A change from open ground into a narrow passage can mark a way back. The hunter still needs an actual route with cover before leaving to guard it. The last windup at a barricade can use its existing route check to look for a climb over the obstruction.

A natural encounter can end with Vorax walking away after it had a chance to attack. Getting within reach or hitting it can still start a fight. Chips and dust come from a loaded ceiling grip with a clear fall overhead or in front of the player. Reduced particles lower the count and Minimal disables them. With Simple Blood installed, a successful feeding briefly increases the rate of drips from the jaw.

At a corner, compare a distant stare to a sprint at the opening. During a cautious withdrawal the head retreats first and the braced hand rolls free. A visible shield, drawn bow, loaded crossbow, nearby ally or injury can make Vorax concede the angle. Check the second step on a narrow pillar and against a wall with an obstructed floor. The step needs support and cover at both shoulders. A rush or hit can interrupt the withdrawal.

To check feeding, enable Ragdollified's death camera and stay on the death screen. The body must settle within reach before the first bite. Respawning, losing the body or taking a hit interrupts feeding. With Amputation enabled for dead players, the second bite can remove an arm. If the head is still within reach and decapitation is allowed, the last bite can remove it. Repeat without Amputation and verify that an ordinary kill leaves the body, view and audio intact.

Check both an execution and a successful head bite during feeding. The world goes black behind Minecraft's normal death screen. The death message, score and buttons stay in place. Only the final crunch should be audible before silence. Muting hostile creatures should silence that bite too. A nearby observer should hear one positional bite and keep their view and sound. Try respawning both during the crunch and after it. Respawning or leaving the world must restore normal audio without changing the master volume setting.

If there is no usable wall corner, Vorax can look over a rock shelf, through a low opening or down from an overhang. The planner checks the exposed eye, the stone screening the body and the actual approach. Taking the cover away or moving far enough around it invalidates the pose.

A short trail holds up to 32 observations for each quarry. It can include a visible step or an audible footfall. A route back toward a witnessed entrance must keep its distance and offer cover. Vorax can also recognize another lap around a pillar, listen and run the opposite way. A straight trip out and back, a change of floor or a gap in the evidence can disqualify a loop. The trail gives no information about a hidden player's current location. Two sightings near cover can trigger a confrontation only if the caver has moved at least 2.5 blocks horizontally between the recorded passes. Direct pursuit of a bluff has its own response.

After a bluff, Vorax can keep quiet while it follows from cover. A pause in regular mining can make it stop and listen. Following it into hiding or provoking it can bring the hunt forward.

### Wall climbing

On a vertical ascent, actual distance up the wall controls the limb cycle. Each pull speeds up after the hand loads, then eases off for the next catch. On a full ledge the first palm takes weight before the other reaches over the edge. The second hand and the trailing foot lift the hips, then a knee comes over before the first hand releases. The server moves the body up before it crosses the edge. A slab, ordinary step or low tunnel exit uses its own movement.

The two hands check the stone independently. A broad shelf lets both arms reach outside the shoulders. A missing or obstructed side brings that palm onto the central block. The grip is checked again throughout the pull. A newly blocked landing cancels the move. Regaining sight alone no longer drops the route halfway up the wall.

The server owns the full 53-tick mantle. The first palm lands on tick 5 and the second on tick 14. After a brief pause under load the second push clears the lip on tick 27. The knee comes over on tick 33 and the heel lands on tick 40. Vorax stays braced until the final push. It can follow a moving player with its eyes during recovery, but the next chase step or attack waits until tick 53. Keep these timings in `Mantle` so the collision hull, wrist positions and stone sounds agree.

The renderer follows visible prey from the fitted eye sockets. On losing sight it holds a previously seen point briefly. The neck connects to the back of the fitted skull, and the mouth clearance check follows the actual opening between the palate and the lower jaw. To check changes, run the pose sweep below and test both an open shelf and a broken edge in a generated cave. Try standing one block back and placing a block on the landing during the pull.

### Sound

Warnings, long calls, contact sounds and injuries have separate timing. A grunt cannot stop a scream. An urgent call can take over from quiet breathing with a short fade. Impacts play at contact, and a short injury response briefly lowers the ongoing voice. The client follows the selected recording for jaw movement. Sound stays positional under **Hostile Creatures**.

A hit uses one 390 ms take with a constant pitch chosen from 0.86 to 0.96. The first five ticks of a hit have priority over a new chase cry. Contact and pounce cues keep their original timing. The server allows another hit after ten ticks and environmental damage after 24 ticks. If ticks arrive in a burst, the client also checks the duration of the previous take against elapsed time.

When editing a recording, preserve mono playback, check true peaks after Vorbis encoding and run `python jaw.py` with NumPy and SoundFile installed. Check the longest variant and its lowest pitch against `VocalTiming`.

## Test an encounter

Both commands require a player with permission level 2. The old `/maw` prefix still works.

1. Enter a covered Overworld cave at or below the height limit. Use Survival with hostile spawning enabled. Leave a connected, dark passage beyond the nearest bend.
2. Run `/vorax omen`. One warning is due on the next check. The first spawn attempt can fall on that same check or one to seven seconds later.
3. Run `/vorax status` for the countdown, loaded hunters, current phase, stance and recent route information. If the command exhausts its three attempts, try another passage.

On a retry, the command also looks along connected dry passages. It can use an exposed entrance when a concealed one is unavailable. Natural encounters keep their light and cover checks.

For a direct summon use `/summon vorax:vorax ~ ~ ~12` or the **Vorax Spawn Egg** (`vorax:vorax_spawn_egg`). Both skip the warning. Leave at least four blocks of headroom for its standing pose.

Summoned hunters patrol without a Survival player. To see a feeding, try an ordinary unarmed adult zombie on a dry floor in a dark cave. Named, persistent, baby and equipped zombies are protected. A player entering Survival can interrupt the feeding.

Creative players can watch safely. Hitting a hunter that has no active Survival or Adventure quarry prompts a brief response. Creative players take no damage and cannot be grabbed. Spectators are ignored.

## Verification

The Gradle `check` task runs as part of `build`.

- `checkAtlas` reads the skin from the finished JAR and checks coverage, tooth length, eye sockets and nail placement.
- `checkPulls` compares tunnel movement with the planted wrist across 71,680 steps, including turns, different speeds and negative coordinates.
- `checkSounds` checks the packaged event definitions, subtitle keys and sound files.
- `checkVoice` reads Ogg sample counts, checks pitch-adjusted durations and tests overlapping calls and short effects.
- `checkPursuit` tests warning intervals, repeated sightings, gaze, alarm, reversals, grouped sprint updates, learned turns, mining rhythms, recorded pillar circuits, return paths, excavation direction, stale sounds and separation of player memories.

Use these JVM options one at a time in the test client.

- `-Dvorax.encounterTrial=true` checks direct summons, zombie feeding, retaliation, all four standing attacks, cover, the egg's model and Creative tab, using the egg and changing game modes.
- `-Dvorax.strikeTrial=true` checks bite timing under low ceilings, the four standing impacts against Netherite armor, a late sidestep, leaving reach and placing a block during the windup.
- `-Dvorax.perceptionTrial=true` runs Survival block breaks and placements behind a bend, a sealed control, two sight checks and twelve seeded standoffs. The player turns away, looks back and turns away again. The trial samples both outcomes without writing suspicion or choosing a reaction. A committed rush must acquire a permitted target within 15 ticks of reaching the player.
- `-Dvorax.cornerTrial=true` checks both hands, thin and thick walls, and two viewing angles per corner. It measures palm contact throughout the lean and casts rays from the camera to both pupils and the planted palm. Four approaches check a continuous running takeoff and head travel. Four controls stop short. Two more trials block the opening during the turn or cancel the combat target and check that no leap gets through. The trial supplies a remembered location and keeps HnS suspicion high if installed. Use the separate stealth trial to check detection.
- `-Dvorax.combatTrial=true` checks alternating hands, shield breaks, grab spacing, camera capture and release, the pursuit after a solo throw, and interrupted executions. Run once without combat mods to check vanilla shields.
- `-Dvorax.poses=true` checks both claw arcs at windup, contact and follow-through, including arm and jaw clearance. It also exercises retreat against delayed block updates and head tracking at three render rates.
- Add `-Dvorax.headTrial=true` to the pose run for head and neck checks near blocks. It measures motion at 20, 60 and 120 FPS, checks jaw and neck clearance and repeats each render at the same timestamp.
- `-Dvorax.duelTrial=true` runs twelve provoked fights against moving players. The hunter chooses its own target, attacks and timing.
- `-Dvorax.playTrial=true` holds the client's movement keys after simulated melee and arrow hits. It checks reaction time at close range and requires over five blocks of walking or sprinting after a ranged hit. It also checks Creative retaliation expiry, mixed-mode target priority and the feeding toggle.
- `-Dvorax.stealthTrial=true` tests a dark approach, a player disappearing during the roar, a canceled target request, eye contact, an uninterrupted stalking opportunity, and walking versus sneaking around a corner. Use the default stalking time. Run once with Vorax alone and again with Hackers & Slashers stealth enabled and Presence Footsteps installed. The gaze case selects the quiet outcome so arresting the approach can be checked on every run. Suspicion, AI phases, attacks and cooldowns stay under game control.
- `-Dvorax.routeTrial=true` tests 44 courses in both directions. It checks the movement envelope between steps, including continuous and mixed slabs, carpets, paths, water, sharp turns, both door hinges and the underside of a ceiling. A sealed route and a shut door must fail within the search budget.
- `-Dvorax.pursuitTrial=true` checks pursuit, winding tunnels, stairs, ledges and encounter lifetime.
- `-Dvorax.passageTrial=true` checks whether a hunting Vorax uses side openings, ignores a dead end and changes course when a gap opens after the first hit.
- `-Dvorax.caveTrial=true` checks dripstone, sight and sound, and records head movement frame by frame.

Run the client checks with `-Dvorax.registryTrial=true` for a short test of the mod ID, entities, stun effect, skin, translated name and sound events in Minecraft.

The optional [client checks](verification/client/Check.java) create a test world, move the player, construct rooms and close the game when finished. Use a disposable instance. Compile **only** the sources in `verification/client/` on the NeoForge development classpath with the Vorax JAR. Package the compiled classes and that directory's `META-INF` in a separate test mod. Launch it alongside Vorax. Results go to `result.txt` in the test instance. Neither test mod nor test world ships in the regular JAR.

### Dedicated throw checks

Run these commands from the repository root with the JDK for that loader.

- **NeoForge** — Build first, then run `./gradlew -p verification/server runGameTestServer`. The test project copies the single release JAR in `build/libs/` into a disposable server.
- **Forge** — Run `./gradlew -p forge-1.20.1 runGameTestServer`. ForgeGradle starts the development server with the same scenarios and a separate test mod.

[ThrowChecks](verification/server/src/main/java/check/ThrowChecks.java) uses four simulated connections. The ten cases cover solo pursuit, a watcher, a runner, a hidden player, a departing witness, a blocked lift, a blocked release, a changed throw direction, a group and the eight-second reprieve. Look for ten `VORAX_SERVER PASS` lines and a successful GameTest result.

The test checks launch velocity on the server. Use the client checks for the player's actual flight, impact and camera release.

## Assets

The skin and audio are already in the source tree. The build requires no additional downloads for these assets.

- Run `java Hide.java` from the repository root to rebuild the 128 × 64 skin atlas.
- The [sound credits](src/main/resources/SOUND-CREDITS.txt) identify the recordings from Schizo Cave Dweller, Pixabay and Freesound. Vorax bundles all 37 mono Vorbis clips across 24 events. No separate audio pack is required.
- After replacing voice recordings, run `python jaw.py` with NumPy and SoundFile installed. It measures levels at 20 Hz and updates `VoiceLevels.java` so the jaw follows the sound.

## Release notes

Keep player-facing changes in the Unreleased section of CHANGELOG.md. Before tagging, compare the changes to the previous shipped tag and move them into a section for the new version. Title the release with the mod name and version, such as Vorax 1.1. Start with what changed. Keep Minecraft and loader requirements and routine installation steps in the mod description. Mention a migration only when players need to take specific action to preserve a world or setting.

Use only `### Features` and `### Bug Fixes`, in that order. Omit empty sections. Group additions and changes under Features, including balance, performance and compatibility. Put corrections in Bug Fixes regardless of the system affected. Write short, factual bullets. Give old and new values when available and name the trigger for each bug.

Run `./gradlew check` with Python 3.10 or newer available. The releaseNotes task checks the version against the mod metadata and writes the release body to `build/release-notes/Vorax-<version>.md`. Use the same body on GitHub and CurseForge. Verify the published text and the attached JAR against the build.
