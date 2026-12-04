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
  (the open cell, the side, g/s, °C, smoke share, bore). Concord's client keeps the last one in
  `client/ClientPlumes` (empty 2.5 s after the server stops sending), which the addon reads.
- New things to draw go the same way: the core sends only what's asked for, the addon draws it.

## Plumes (`visuals/Plumes`)

- A box over each vent (not one breathing down), drawn after particles as its own geometry: never
  into the terrain, so Sodium leaves it alone. The shader (`shaders/core/plume.*`) marches rays
  through the box, through a column of noise drifting up that widens and thins as it rises:
  smoke share sets how thick and dark, flow sets how tall, wide and fast, the gas's heat a warm
  glow at the mouth. The light where it stands dims it at night.
- The numbers that turn a vent into a look are `Plumes.Look` (placeholders: tuned by eye). Each
  frame what's shown eases toward the latest reading (1.5 s), and the smoke's rise is added up per
  vent on the client: scrolling the noise by time × speed jumped the whole column every time a
  reading changed the speed.
- Lit by the light a few blocks over the mouth, sky mostly (a lit firebox floods its own chimney
  with block light, which made the smoke glow at night), and shaded by the smoke just above each
  point (one extra sample), so it's darker underneath.
- With an Iris shaderpack on (asked through Iris's API by reflection, once a second), or
  `particlesOnly` set, it spawns campfire smoke particles instead.
- A core shader's json sets no blending in 1.21 (only post effects' do; a "blend" there is
  ignored): `Plumes.render` sets it, alpha as coverage, since under Fabulous the particle layer it
  draws into is laid over the scene as premultiplied. Left to chance it drew additively, pure white.
- Drawn at half the screen's size (`plumeResolution`, 0.25 to 1, 0.5) into its own target with no
  depth, and stretched back over the scene (`plume_blit`): close up a plume fills the screen, and
  raymarching every pixel took a 600 fps game to 200. With no depth test, the shader stops each ray at
  the scene's depth (read from the main target, turned back into a distance through the inverse
  projection). Where to read the depth comes from the box's own clip position (gl_FragCoord over
  the target's size read it from half as far across). The draw binds its sampler by hand past
  GlStateManager's cache: under Sodium the cache believed a binding that wasn't real, and the
  shader read another texture as depth. Plumes are drawn farthest first, premultiplied, so several overlap properly. It goes
  back onto the particles' target under Fabulous, else the main one.
- `plumeSteps` (12 to 96, 24) trades smoothness for cost.

## Still to come

- Heat shimmer over a hot chimney (a screen-space distortion: needs the scene's colour).
- Pipes shimmering with flow, firebox glow, windmill blur.
