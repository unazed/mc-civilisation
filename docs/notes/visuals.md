# Visuals: the optional addon (`src/visuals`)

Concord Visuals (`concord_visuals`) is a second, client-only mod built from this repo as its own jar
(`gradlew assemble` or `visualsJar`: `build/libs/concord_visuals-<version>.jar`). It draws what
Concord's simulations work out; Concord runs the same without it. Dev runs load both
(`-Pvisuals=false` leaves it out). Its settings: `config/concord_visuals-client.toml`.

It also brings music round sooner (`MusicGaps`; the owner's ask, 2026-12-27): 5 to 10 minutes after the last piece, not vanilla's
10 to 20 (`musicGapLeast`, `musicGapMost`). Which pieces is the pack's `beta_music` (dev.md).

## How it gets its data

- Joining a world, the addon sends `VisualsHelloPayload`; only then does the server send it
  anything (`Flues.wantPlumes`, forgotten on logout and server stop). A client without the addon
  asks for nothing and is sent nothing.
- `PlumesPayload`, once a second after the flues step: every vent breathing out within 128 blocks
  (the open cell, the side, g/s, °C, smoke share, bore, and the wind there from `Winds`: none
  breathing into a room), and every hot body whose outside is over 60 °C (a firebox's shell, an
  oven: `Haze`). Plume has its own codec (eight fields; composite takes six). Concord's client keeps the last one in
  `client/ClientPlumes` (empty 2.5 s after the server stops sending), which the addon reads.
- New things to draw go the same way: the core sends only what's asked for, the addon draws it.

## Plumes (`visuals/Plumes`)

- A box over each vent (not one breathing down), drawn after particles as its own geometry: never
  into the terrain, so Sodium leaves it alone. The shader (`shaders/core/plume.*`) marches rays
  through the box, through a column of noise drifting up that widens and thins as it rises:
  smoke share sets how thick and dark (under 0.2% it's clean air: no column, only its shimmer), flow sets how tall, wide and fast, the gas's heat a warm
  glow at the mouth, only past 525 °C (the Draper point: from 80 °C, an ordinary 300 °C flue's
  smoke glowed orange all the way up at night). The light where it stands dims it at night.
- The numbers that turn a vent into a look are `Plumes.Look` (placeholders: tuned by eye). Each
  frame what's shown eases toward the latest reading (1.5 s), and the smoke's rise is added up per
  vent on the client: scrolling the noise by time × speed jumped the whole column every time a
  reading changed the speed.
- Wind bends it: it rises at its exit speed (mass flow over density 353/T × bore area) plus its
  buoyancy (√(g·bore·ΔT/T)), and leans about wind / (rise + 1.5) across per block up (at most 3).
  The path keeps its length; the column rises, then curves downwind (h^1.5), and its billows
  stream along the path. Wind also thins it (1 / (1 + wind/10)). The box is drawn to hold it bent.
- Lit by the sun (by night the moon, dim and cool; rain takes most of it): shaded by the smoke
  toward the light (two cheap samples), a silver lining when the eye looks toward it, warm and
  orange near the horizon. Direct light goes by the vent's open sky, not by the hour (the sky's
  light is dimmed at dawn, which left the low sun nothing to tint); the moon and sun both fade to
  nothing just under the horizon so the hand-over is smooth. All-round sky light by the light a
  few blocks over the mouth (a lit firebox floods its own chimney's mouth). Shaded smoke keeps
  some of the direct light (scattered on through it), so backlit it's dark grey, not black.
- The box is drawn with every face and no culling; the shader keeps only the face each ray leaves
  by (farther than the middle of the ray's run through the box). Choosing faces by winding and an
  inside-the-box test left wedges undrawn from some places.
- With an Iris shaderpack on (asked through Iris's API by reflection, once a second), or
  `particlesOnly` set, it spawns campfire smoke particles instead (bent by the wind too), and
  there's no shimmer: a pack draws the world into its own buffers, which differ pack to pack.
- A core shader's json sets no blending in 1.21 (only post effects' do; a "blend" there is
  ignored): `Plumes.render` sets it, alpha as coverage, since under Fabulous the particle layer it
  draws into is laid over the scene as premultiplied. Left to chance it drew additively, pure white.
- Drawn at half the screen's size (`plumeResolution`, 0.25 to 1, 0.5) into its own target with no
  depth, and stretched back over the scene (`plume_blit`): close up a plume fills the screen, and
  raymarching every pixel took a 600 fps game to 200. With no depth test, the shader stops each ray at
  the scene's depth (read from the main target, turned back into a distance through the inverse
  projection). Where to read the depth comes from the box's own clip position (gl_FragCoord over
  the target's size read it from half as far across). The draw binds its sampler by hand past
  GlStateManager's cache: the cache believed a binding that wasn't real, and the shader read
  another texture as depth (seen while Sodium was thought to be running; it wasn't, see below, so
  something else leaves the cache stale). Plumes are drawn farthest first, premultiplied, so several overlap properly. It goes
  back onto the particles' target under Fabulous, else the main one.
- `plumeSteps` (12 to 96, 24) trades smoothness for cost.

## Heat shimmer (`visuals/Haze`)

- Over each hot body (strength from its outside's °C, full at 320) and each hot chimney mouth (the
  gas's °C, full at 430), a soft column of warm air. The scene drawn so far is copied (a blit of
  the main target), and each column draws that copy back, nudged by noise rising with the air: by
  how much hot air the eye looks through, and less with distance. It never pulls in what stands in
  front of the column. Full size; drawn before the plumes so smoke lies over it. `heatHaze` turns
  it off. Shares the plume's vertex shader, ray-box and depth reading.

## Still to come

- Pipes shimmering with flow, firebox glow, windmill blur.

## Trying it under Sodium and Iris

- The dev client gets Sodium and Iris from Modrinth's maven (`devMods` in `build.gradle`), synced
  into `run/mods`: `-Psodium=false` leaves both out, `-Piris=false` just Iris. They have to be in
  the mods folder: Sodium's jar is a wrapper with the real mod as a jar inside it, which FML only
  unpacks from there. On the classpath (`localRuntime`) it's listed as loaded and never runs.
- Shaderpacks go in `run/shaderpacks` (Complementary Reimagined and Unbound were put there by hand;
  `run/` isn't tracked). Complementary's "Unknown variable: BIOME_PALE_GARDEN" on applying is
  harmless: it asks for a 1.21.4 biome.
- Westeros Continuity (in the pack, through Sinytra Connector: dev.md) joins textures for resource packs built on
  OptiFine's connected and repeating textures (Patrix: without it blocks read "enable connect texture"). Patrix 32x (in `run/resourcepacks`) has
  normal maps but no heights, so no parallax.
