# Textures

All drawn by scripts with Pillow; run one with an output folder, look at its sheet, and copy what
changed into `src/main/resources/assets/concord/textures`.

- `tools/textures/blocks.py`: controllers and accessories. Controllers share one signature (a dark
  oak frame, iron corner brackets, a brass plaque with the structure's emblem on all four sides
  and the top; no facing). The quern animates while it turns, the oven shows fire while baking,
  the study desk's candle flickers. Animated textures are vertical strips with a `.mcmeta`.
  The kneading trough is a model of elements (`models/block/kneading_trough.json`: a tub of oak
  boards on four legs, iron corner straps, a handle at each end, a lump of dough on a floury floor;
  long along x, 9 px tall). Its textures are drawn in block space, each face reading the part of
  its texture where it sits, so the model and the script's layout comment must agree. The sheet
  `_kneading_trough.png` ray traces the model from the repo (numpy) to check them together.
- `tools/textures/food.py`: food icons. Dough: a slumped cream ball, lit from the top left, a fold
  low on the right and a dusting of flour.
- `tools/textures/minerals.py`: the 46 minerals, 16 × 16.
- `tools/textures/crushed.py`: the stamp battery's products.
- `tools/textures/gears.py`: the shaft's and cogwheels' flat item icons.
- `tools/textures/pump.py`: the pump's faces (green in, orange out, an arrow along the sides).
- `tools/textures/test_gear.py`: the creative test blocks' one texture for all faces (liquid and gas
  sources and sinks, the heat source, the test engine and test load). One iron frame with a sunk
  well; sources have orange arrows out of every edge, sinks green arrows in and a grate; the heater
  a glowing element. The engine is a drive gear on the shaft's end (orange, out), the load a brake
  drum with a wooden block clamped on each side (green, in). Those two are their shaft face only
  (`north` in the model, turned by `facing` in the blockstate); their other faces are `*_side`, a
  shut plate with an orange or green band.
- `tools/textures/wrench.py`: the wrench's icon, a plain iron spanner (a placeholder: drawn from a pixel map).
- `tools/textures/soil_probe.py`: the soil probe's icon, a moisture meter held like a tool: a brass-rimmed
  dial at the top right, its needle in the blue (wet) arc, and a pointed steel rod down to the bottom
  left with soil on its tip. A pixel map; the rim is shaded by its angle to the light.

Still vanilla placeholders: kinetic parts, the firebox, flues, pipes, tanks, the well head, the
mine, the stamp battery, the irrigation channel, table legs. Farmland's in-between looks are
vanilla's own texture tinted (farming.md).
