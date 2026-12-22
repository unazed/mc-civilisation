# Visuals: the optional addon (`src/visuals`)

Concord Visuals (`concord_visuals`) is a second, client-only mod built from this repo as its own jar
(`gradlew assemble` or `visualsJar`: `build/libs/concord_visuals-<version>.jar`). It draws what
Concord's simulations work out; Concord runs the same without it. Dev runs load both
(`-Pvisuals=false` leaves it out). Its settings: `config/concord_visuals-client.toml`.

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

## The sky (`visuals/Sky`, `SkyLook`)

- The overworld's sky and clouds are the addon's, in place of vanilla's (`sky` in the settings; with a
  shaderpack on, the pack's). `Sky.registerEffects` puts its own `OverworldEffects` over vanilla's
  (`RegisterDimensionSpecialEffectsEvent`): `renderSky` and `renderClouds` say "done" and draw nothing.
- It's drawn after the cutout blocks, as one quad over the screen at the far end of the view (depth 1,
  `LEQUAL`, no depth written): so only pixels the land left empty are worked out. Each pixel's ray comes
  from the inverse of the projection, turned by the camera's (`sky.vsh`).
- `sky.fsh`: bands of sky by height, warmer toward the sun, a few steps between each two colours dithered
  into each other (Bayer, pinned to the screen); thin high streaks that are only ever a dither; stars (one
  to a small square of a cube's face, turning with the sun) and a plain moon; and the clouds, real blocks:
  the ray is walked from cell to cell of a grid (48 wide, half as tall, doubling every 48 steps) until it
  meets a full one. Where cloud is comes from one warped noise map (how tall, by how far inside), eaten
  away in three dimensions toward its outside. A block's tone goes by how high it is in its cloud, whether
  the sun reaches it (three samples toward the sun) and a little by which face; a low sun lights bellies
  and leaves tops dull, and well under the horizon only the high streaks keep any light.
- The shader works in the sketch's lengths, three to a block (`Sky.SCALE`: the eye's place is divided by
  it): a cloud block is 16 blocks wide and 8 tall, the base at 320 (over the build limit), the tallest
  cloud 190 more, the streaks at 800. From the ground it's the sketch's sky; climbing, the clouds come
  nearer and can be flown through (at 900 blocks up they seemed fixed to the player). They're drawn only
  where nothing else was, so a cloud never covers land. They drift east, 0.3 blocks a tick of game time.
- The 2D noise (where cloud is, how tall) is drawn once into a 1024 × 1024 texture, a texel to a cell,
  wrapped (`sky_map`, `Sky.chart`; again when the eye's gone 200 cells from its middle): working it out
  for every cell of every ray took the game to 30 fps.
- The land takes some of the sky's colour: `adjustLightmapColors` multiplies light by `SkyLook.light`
  (the hue of lit cloud and low sky, brightness taken out), by `TINT` (0.7) × how much of the light there
  is the sky's and not a lamp's. Worked out once a frame, in the fog step.
- The colours are `SkyLook`'s (no game in it): ramps written by hand at five heights of the sun, blended
  between; a sunset's family (ember, the usual, and peach, gold, violet, crimson after the owner's
  photographs) swaps the sunset's ramps and pulls dusk's and the golden hour's its way. The ramps are
  lists, which a core shader's json can't name: `Sky` sets every uniform of its own straight through GL
  after `apply()`.
- Each sunrise and each sunset has its own dice (`SkyLook.roll`, by the count of half days): how special
  (mostly not), haze from that, cloud, streaks, a family and a share of a second one. Haze, cloud and
  streaks ease from one roll to the next through the day or night between; the family changes at noon
  and midnight, when it doesn't show. It follows nothing in the simulation on purpose: quiet variety.
- Looking through them: `/sky` says what the sunrise or sunset showing rolled; `/sky next`, `/sky back` and
  `/sky roll <number>` show another's (this client only, until it's closed), `/sky reset` the day's own.
- Weather arrives. Cloud has one amount west of a front and another east of it (`uAmountW`, `uAmountE`,
  `uFrontX`); before rain the front comes in from the west with thick cloud behind it, over 6000 ticks,
  overhead halfway, and after rain a clearing one crosses the same way. A client's only told of rain once
  it's falling, so the core sends the addon how long until it starts (`SkyPayload`, every 100 ticks:
  TickSchedule's forecast step; `client/ClientSky`); with no warning (`/weather rain`) it crosses in 1200,
  and the rain isn't drawn or heard until the cloud's overhead (`renderSnowAndRain`, `tickRain`), though the game has it raining.
  How far the front's gone over the eye (`gloom`) greys and dims the ramps and hides the sun, stars and streaks.
- Clouds shade the land: in the second pass every pixel of land asks the map how much cloud lies between it
  and the sun, and is darkened by up to `SHADE` (0.3): by day only, less under a low sun, none under
  overcast, and by the sky light where the eye is (none in a cave; a room dims as a cloud passes).
- They change shape: the noise that eats at them moves through itself slowly (`MORPH`). The high streaks
  drift their own way, faster.
- Small things: rays in a fan round a low sun that's partly behind cloud (three samples toward it; a
  dither of the sun's colour, not worked out from the gaps); stars twinkle; a shooting star in some quarter
  minutes; the moon by its phase, with a ring on a hazy night; lightning's flash lights the clouds.
- Far land fades into the sky behind it. The fog's colour is the sky's horizon the way the eye's turned
  (`ViewportEvent.ComputeFogColor`), but that's one colour for the whole screen and the horizon isn't (pale
  toward the sun, dark away): land faded to it stood out flat against the sky. So the sky's drawn a second
  time, after the translucent blocks, over the land: each pixel by the game's own fog for how far off the
  scene's depth says it is. (Under Fabulous the translucent layers are put on afterwards, and aren't covered.)
- The sketch all of this was settled in is a web page with dials (kept outside the repo); the numbers at the
  top of `Sky` are its dials.
- Not done: the dark under the horizon when below sea level, clouds from the weather model (humidity,
  wind), shade and far-land fading under Iris and Distant Horizons (both untried with the sky).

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
- With Iris comes Connected (`devMods`), for resource packs built on OptiFine's connected and
  repeating textures (Patrix: without it blocks read "enable connect texture"). Continuity's
  NeoForge build needs Sinytra Connector, so it isn't used. Patrix 32x (in `run/resourcepacks`) has
  normal maps but no heights, so no parallax.
