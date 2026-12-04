# Textures

All drawn by scripts with Pillow; run one with an output folder, look at its sheet, and copy what
changed into `src/main/resources/assets/concord/textures`.

- `tools/textures/blocks.py`: controllers and accessories. Controllers share one signature (a dark
  oak frame, iron corner brackets, a brass plaque with the structure's emblem on all four sides
  and the top; no facing). The quern animates while it turns, the oven shows fire while baking,
  the study desk's candle flickers. Animated textures are vertical strips with a `.mcmeta`.
- `tools/textures/minerals.py`: the 46 minerals, 16 × 16.
- `tools/textures/crushed.py`: the stamp battery's products.
- `tools/textures/gears.py`: the shaft's and cogwheels' flat item icons.
- `tools/textures/pump.py`: the pump's faces (green in, orange out, an arrow along the sides).
- `tools/textures/test_gear.py`: the creative test blocks' one texture for all faces (liquid and gas
  sources and sinks, the heat source). One iron frame with a sunk well; sources have orange arrows
  out of every edge, sinks green arrows in and a grate; the heater a glowing element.
- `tools/textures/wrench.py`: the wrench's icon, a plain iron spanner (a placeholder: drawn from a pixel map).

Still vanilla placeholders: kinetic parts, the firebox, flues, pipes, tanks, the well head, the
mine, the stamp battery, the irrigation channel, table legs, the test engine and test load (vanilla
copper; `test_gear.py` is where theirs would go). Farmland's in-between looks are
vanilla's own texture tinted (farming.md).
