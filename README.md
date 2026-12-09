# Loop World (ecology + bridge + glue)

Meant to sit on top of a wrap-around mod (Toroidal World / Wraparound), Tectonic, Serene Seasons,
Realistic Wildlife, Naturalist, Villager Settlements, Moog's Paths, Forest Growth, Wireless Redstone Lite.

- sim/EcologyGrid      coarse torus ecology: vegetation, herbivores, predators (wolves), migratory birds
- sim/Climate, SeasonClock  periodic climate + year clock (set yearLengthDays = Serene Seasons' year, 108)
- sim/Materializer     activate cells near players (hysteresis, count-conserving write-back)
- sim/EcologyApi       read-only API: density(species,x,z), vegetation, season, temperature
- LoopConfig           config/loopworld.properties (world size, sim.* tuning, entity mapping)
- EntityAdapter        real-entity bridge: live counts, surface spawning, safe despawning (VERIFY markers)
- LoopWorld            Fabric entrypoint: loads/saves grid, ticks sim, wires kills into the grid, logs population

Not compiled against Minecraft (sandbox cannot reach Fabric's servers). Lines marked VERIFY may need renaming in 26.3.
The sim/ package is plain Java and is tested standalone — see **Tests** below.

## World size

Default **20480 x 20480 blocks** (20k), settable via `worldSizeBlocks` in `config/loopworld.properties`.
Set it to the same value as your wrap mod's world size. The size is validated on load: it is rounded up
to a whole number of ecology cells (`cellChunks * 16` blocks) and clamped so the grid stays between
2x2 and 1024x1024 cells. With the default 16-chunk cells a 20k world is an 80x80 ecology grid;
the whole sim costs ~2.5 ms per in-game day at that size.

## Bird demography (births + deaths)

Birds are no longer just moved around by the seasons:

- **Breeding** happens in local spring/summer (`Climate.breedingSeason`, hemisphere-aware), gated by
  comfortable temperature and vegetation, logistically capped at a per-cell carrying capacity
  `K = sim.birdCapacity * fertility`.
- **Deaths** run year-round: baseline old-age/crowding mortality plus extra cold mortality below 0 C.
- **Migration** still follows comfortable climate + food, so an emptied cell refills *gradually*
  from neighbours while local breeding regrows it over seasons.

Hunt a cell hard and its population dents for seasons, then recovers — locally from births and
neighbour inflow, globally from births. Standalone test results (24x24 grid, 108-day years):
hunt a quarter-world from ~214 birds to 0 → 2.4 birds after 1 day (gradual), ~210 after 3 years;
world total 1467 → 1252 → 1429. No cell ever breeds above its carrying capacity.

Herbivores and wolves keep the existing pattern: they breed in the grid only in cells where no real
entities are loaded; near players the cell is "active" (frozen) and breeding is left to vanilla or
animal mods (Realistic Wildlife, Naturalist, ...).

## Composition memory & biased spawns

Each cell remembers **which entity types** make up its pools (fractions per registry id, e.g. 90% sheep / 10% cow):

- A death removes that type's share (`EcologyGrid.recordDeath`); a cell hunted to zero **keeps its last mix as memory**.
- While a cell is active, the Materializer mirrors the live per-type counts into the memory.
- Migrants carry their home mix with them, so neighbouring cells blend gradually; abstract births keep the mix.
- Materialization spawns sample from the memory (`SpawnBias`), so a hunted sheep pasture comes back as **sheep**,
  not random cows. No memory (or the remembered mod is uninstalled) falls back to uniform over mapped types.

Memory survives saves (format `LWE2`; older saves are rejected and start fresh). Changing the id mapping between
saves remaps what still exists and renormalizes. At the default 20k world size the whole sim including composition
mixing costs ~7 ms per in-game day.

## Herding (animals that actually herd)

`HerdingGoal` is a gentle "rejoin the herd" AI goal injected on entity load into the configured herding types only
(`herdingEntityIds`: cows, sheep, goats, horses + Naturalist deer/boar/zebra/giraffe/elephant/hippo/rhino by default).
An adult that has drifted from its herd-mates' centroid walks back; once close it stops and grazes. It is deliberately
polite to existing AI: MOVE-flag only, never runs while the mob has an attack target, babies keep following parents,
and panic/breeding/temptation goals always override it. Lone animals keep vanilla wandering. Hostiles are untouched.

## Kills reach the grid

`LoopWorld` registers Fabric's `ServerLivingEntityEvents.AFTER_DEATH`: when a mapped **wild** animal
dies in an unfrozen cell, that cell's grid population is decremented. This works even with
`materializeEntities=false`. Tamed, named, leashed and persistence-required animals are ignored.
In frozen (active) cells the Materializer mirrors the live entity count instead, so nothing is
double-counted.

`EntityAdapter` is implemented (no longer a stub): it counts, spawns and despawns real entities per
cell using the species mapping from the config. It is written against the Minecraft API but could not
be compiled in the sandbox — lines marked VERIFY may need renaming in 26.3. Keep
`materializeEntities=false` until you have verified it in-game; the death hook above works regardless.

Known asymmetry: with materialization off, vanilla *births* near players are not counted into the grid
(only deaths are). The grid regrows those cells via its own demography once they are unfrozen.

## Config (config/loopworld.properties)

| key | default | meaning |
| --- | --- | --- |
| worldSizeBlocks | 20480 | torus world side in blocks; match your wrap mod |
| cellChunks | 16 | ecology cell = this many chunks per side |
| yearLengthDays | 108 | match Serene Seasons |
| stepTicks | 1200 | coarse sim cadence |
| activateRadiusCells / deactivateMarginCells | 1 / 1 | materialization hysteresis |
| materializeEntities | false | spawn/despawn real entities around players |
| herbivoreEntityIds | cow, sheep, pig, goat, rabbit | comma-separated registry ids |
| predatorEntityIds | minecraft:wolf | " |
| birdEntityIds | parrot + Naturalist birds | ids from missing mods are skipped |
| sim.\<field\> | see EcologyParams | override any sim constant, e.g. `sim.birdBirth=0.3`, `sim.birdCapacity=30` |
| herdingEnabled | true | inject the herding goal into herdingEntityIds |
| herdingEntityIds | cow, sheep, goat, horse + Naturalist herd animals | which species herd |
| herdingRadiusBlocks | 24 | herd-mate search radius (clamped 8..64) |

Bird defaults: `sim.birdBirth=0.25`, `sim.birdDeath=0.012`, `sim.birdColdDeath=0.035`,
`sim.birdCapacity=24`, `sim.birdMove=0.25`, `sim.birdIdealTemp=15`, `sim.birdTempRange=20`.

## Tests

The plain-Java part (sim/, world/, LoopConfig) compiles and tests without Minecraft:

```sh
javac -d out $(find src/main/java/net/loopworld/sim src/main/java/net/loopworld/world -name '*.java') \
      src/main/java/net/loopworld/LoopConfig.java src/test/java/net/loopworld/sim/SimTest.java
java -cp out net.loopworld.sim.SimTest
```

Covers: hemisphere-aware breeding season, migration conservation, hunt-and-recover (gradual refill,
multi-season recovery, no explosion), carrying-capacity ceiling, config defaults/overrides/validation,
save round-trip, composition memory (deaths, wipeout memory, migration mixing), biased spawn sampling,
id-list parsing. All pass on JDK 17+ (the mod itself targets Java 25).
