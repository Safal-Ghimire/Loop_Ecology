# Loop World (ecology + bridge + glue)

Meant to sit on top of a wrap-around mod (Toroidal World / Wraparound), Tectonic, Serene Seasons,
Realistic Wildlife, Naturalist, Villager Settlements, Moog's Paths, Forest Growth, Wireless Redstone Lite.

- sim/EcologyGrid      coarse torus ecology: vegetation, herbivores, predators (wolves), migratory birds
- sim/Climate, SeasonClock  periodic climate + year clock (set yearLengthDays = Serene Seasons' year, 108)
- sim/Materializer     activate cells near players (hysteresis, count-conserving write-back)
- sim/EcologyApi       read-only API: density(species,x,z), vegetation, season, temperature
- LoopConfig           config/loopworld.properties
- EntityAdapter        STILL A STUB: needs Minecraft entity code (see its comment)
- LoopWorld            Fabric entrypoint: loads/saves grid, ticks sim, logs population summary

Not compiled against Minecraft (sandbox cannot reach Fabric's servers). Lines marked VERIFY may need renaming in 26.3.
The sim/ package is plain Java and was tested standalone.
