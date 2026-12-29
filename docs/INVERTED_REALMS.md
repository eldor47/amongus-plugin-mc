# Inverted Realms

An optional match-world generation mode for Speedrun Impostor on Paper 26.3. Off by default.
It automatically bypasses the usual custom generation option for inverted matches only. It does not change gravity, controls,
camera, or require client mods.

## Implementation

- All modified biome, noise-setting, dimension-type, feature and structure definitions live
  under the bundled datapack's `inverted` namespace. The vanilla stronghold retains its
  native placement and eye lookup, with the inverted second-realm biomes added to its
  biome tags so normal-world eligibility is preserved.
- `MatchWorlds` captures the mode in the fresh match's unique `sri_match_inv_...` name,
  using the suffixes according to gameplay progression: `_the_nether` for the open,
  Nether-themed first realm and `_overworld` for the cavern containing the stronghold.
  The End retains `_the_end`. The actual F3+C dimension key now lets Ninjabrain Bot
  identify eye throws in the second realm, without a client mod or clipboard helper.
  The Bukkit environments and dimension types are unchanged; normal mode retains its
  usual naming. Stop any old InvertedRealms-EyeClipboard script before testing.
- `InvertedWorlds` creates per-dimension world-generation settings with the ordinary climate
  parameter positions and the corresponding namespaced biome holders. The normal End stem
  and seed are retained. It only writes settings for a newly named inverted match world.
  The normal preset, lobby and existing worlds are not edited.
- Paper 26.3 reads `data/minecraft/world_gen_settings.dat` before creating a named world.
  The compatibility helper calls the Paper/Minecraft internals lazily via reflection because
  the current Paper API does not provide this generator choice. This is deliberately scoped to
  26.3 and does not add a server-jar build dependency. The GitHub Maven build remains unchanged.
  On unsupported versions or if the datapack cannot be loaded, inverted generation fails rather
  than silently starting an ordinary match. An update to Paper may require adapting this helper.
- Inverted matches do not create a custom-generation plan. This automatically suppresses the
  plugin's extra starting structures, nearby portal-side fortress/bastion, extra iron, vanilla trees,
  open-Nether carving and extra lava pools (including the separate fallback when custom generation
  is off). Normal configuration values and one-shot normal seed-type selections are not changed.
- The first realm has no deliberately generated freshwater or extra iron, and placed water
  evaporates. Nether-type mobs have permissive light limits; ghasts are included in the
  open-land spawn pools. Surface fires appear on exposed netherrack and soul soil/sand,
  and plains use noise to mix open ground with fungus groves.
- The second realm has brighter dimension lighting, natural water, roof and wall springs,
  submerged and shoreline oaks, aquatic spawn entries, outposts, dungeons and exposed diamond
  ore. Its village structures use the normal locate registry IDs but a small original rigid
  layout rather than vanilla villages' terrain-matching road pieces. Those pieces otherwise
  climb to the Nether roof. The dry village templates contain houses, doors, beds, job blocks,
  farms and villagers; their one-piece layouts are placed above water inside the cavern.
  The reproducible template source is `tools/generate-inverted-villages.py` (Python 3).
  Only inverted villages use these layouts; normal-generation vanilla villages are unaffected.
- Safe-start selection searches nearby fungus-bearing land and rejects unsuitable seeds.
  The search retains its progress across ticks, using asynchronous full-chunk requests,
  a 25 ms cooperative slice, 90-second overall deadline and explicit limits on terrain
  requests, candidates and native structure starts. One native structure-start load may
  exceed its slice. A configured match border scales to include verified structures, a
  ruined portal and the natural stronghold. Initial border verification is bounded to
  three seconds between native calls and 256 fortress candidates; failure rejects the
  seed rather than starting an unverified match. If a live eye-target expansion fails,
  the existing borders stay in place and the server logs a warning. Unsuitable seeds
  are retried with up to two further distinct seeds. Failed inverted dimension folders
  are registered for deletion before creation, including partial writes.
  The default compass filters are based on which inverted structures exist in
  each realm, the blind checkpoint opens on entry into the second realm after the fortress
  and bastion, and task stage adjustments are based on matching built-in task IDs.
- The game still uses the physical Overworld, Nether and End environments. V7 gives the
  Nether-themed first realm coordinate scale 8 and the stronghold realm scale 1, matching
  their debug suffixes and the usual Ninjabrain Bot blind-travel calculation. Portal entry
  from first to second multiplies X/Z by 8; returning divides by 8. The adaptive border
  maps to the same geographical area in both realms; the second border is eight times
  wider. Portal search back into the Nether-themed realm respects Paper's usual scaled
  search radius. The End mechanics and ordinary match scales are unchanged.
  Water buckets cannot be used in the first realm, so find obsidian or a ruined portal
  instead of expecting a normal bucket cast.
- The embedded datapack is installed only when custom generation or supported inverted
  mode is requested. Enabling inverted mode with an unloaded pack saves the setting and
  installs the pack for the next startup; restart once before starting an inverted match.
  The fortress-height registry replacement is deferred until the first inverted world
  is prepared. Cave fauna's timer is started only for actual inverted matches and
  stopped when the match ends. On unsupported Minecraft versions the status/menu
  explain the 26.3 requirement; attempting an inverted match is rejected.

## Manual smoke test

1. Use a disposable Paper 26.3 server with a backup of the lobby. Install the built plugin.
   Run once and restart to register the embedded datapack. Remove any earlier standalone global
   Inverted Realms datapack from the world first.
2. Confirm `/impostor inverted status` reports OFF. Confirm the setting appears in the World menu.
3. Leave custom generation and lava-pools-when-off enabled in the saved settings. Use a fixed seed (e.g., `2323234321`) and enable `/impostor inverted on`. Start a fresh match.
   Check that the fresh Overworld contains Nether materials and the fresh Nether contains Overworld
   materials. Confirm that the console says custom generation was bypassed; no plugin-added
   starting structures or extra portal-side bastions/fortresses should be built. Check the
   initial spawn is safe. Locate `inverted:bastion_remnant` and `inverted:fortress` in
   the first realm, and `minecraft:stronghold` and `inverted:village_plains` in the
   second. Test water buckets, ore progression, submerged and shoreline trees, fires,
   cave lighting and flowing springs, village access/trading, and Eyes of Ender in the
   second realm. Verify the End and lobby.
4. Stop the match, run `/impostor inverted off`, and start a fresh match with the same seed.
   Check that Overworld/Nether are back to ordinary generation and that the End and lobby remain
   unchanged, without restarting Paper. Confirm that the normal custom generation plan returns
   and the saved custom-generation values were not changed.
5. For full gameplay testing, complete portal travel, fortress loot/blaze progression, Eyes of
   Ender, stronghold navigation and the End fight. Exercise meeting returns, ghost tasks,
   custom player tasks, different starting seed types, and both custom-generation settings.
   Check that the selected mode survives a server restart and the previous match worlds are removed.

The smoke test does not replace a full multiplayer match. The data and the per-world settings
file format depend on the Minecraft 26.3 world-generation schema.

Review regression checks: with both generation options off on a fresh server, no
plugin datapack should be written and no fortress subclass should be defined. Turn
inverted mode on, verify the pack is installed and the command requests a restart.
After restart, the registry must still be untouched until the first inverted
match. If a seed exceeds the preparation budget, the console should explain the
failure and try at most two further seeds; players should stay in the lobby.
