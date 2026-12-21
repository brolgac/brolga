# Objective: Java programs that hold a frame rate

Written 2026-12-06 from a discussion with the owner. It is an objective with the unplanned work that would reach it, kept so the reasoning is not lost. Nothing here is scheduled. The owner places it after 1.0, behind several prerequisites.

Console targets are out of scope by the owner's choice.

## Status of each claim

| Kind | Claims |
| --- | --- |
| Measured today | The `Orbit` demo below |
| Read from the code today | What compiled code knows about the collector; that no native interop, pause measurement or store check exists |
| Recalled, not checked | Minecraft's allocation behaviour; Unity's incremental non-moving collector as a precedent |
| Estimated | Every size in this note |

## Why Java is hard for games

Throughput stopped being the problem long ago. A game cares about its worst frame, and four things hurt there.

- **Allocation churn.** Java has no value types, so each small vector, position or colour is a heap object.
- **Collector pauses.** A 20 ms pause is a dropped frame at 60 frames per second.
- **Warm-up.** A JIT compiles while the game runs, so the first minutes stutter.
- **Calling native code.** Graphics, audio and input are C libraries, and JNI calls are slow and awkward.

The owner's two requirements for the collector are a small heap and a pause shorter than a frame, ideally under a millisecond.

## What the compiler has today

- **No warm-up.** Code is compiled ahead of time.
- **A small footprint.** No JIT and no class metadata loaded at run time.
- **Allocation removal for temporaries.** Since decision 0038 an object made in an inlined method and returned from it can be scalar-replaced.

### The `Orbit` demo

Five short-lived records per iteration through a factory method, 300 million iterations, on the rented 32-core build machine. All three builds print the same value.

```java
record Vec(double x, double y) {
    static Vec of(double x, double y) { return new Vec(x, y); }
    Vec plus(Vec o) { return of(x + o.x, y + o.y); }
    Vec scale(double k) { return of(x * k, y * k); }
}

for (int i = 0; i < 300_000_000; i++) {
    Vec pull = Vec.of(px, py).scale(-0.001);
    Vec vel = Vec.of(vx, vy).plus(pull.scale(0.01));
    Vec pos = Vec.of(px, py).plus(vel.scale(0.01));
    vx = vel.x(); vy = vel.y();
    px = pos.x(); py = pos.y();
}
```

| Build | Time | Peak memory | Allocations scalar-replaced |
| --- | ---: | ---: | ---: |
| brolgac at `fe142e8`, before decision 0038 | 9.7 s | 4.8 MB | 0 |
| brolgac at `6571e85` | 1.6 s | 3.6 MB | 8 |
| OpenJDK 25 | 1.1 s | 80 MB | not applicable |

- Three runs each for brolgac, two for the JVM, spread under 0.1 s.
- The JVM is still 0.5 s ahead. The cause was not looked at. With the objects gone the loop is floating-point arithmetic, so the generated arithmetic is the first place to look.
- This program was chosen to show the effect. Across the 164 corpus programs the same change added 136 scalar-replaced sites.

## What is missing

| # | Item | Why a game needs it | Size | Wanted elsewhere |
| --- | --- | --- | --- | --- |
| 1 | Calling C functions | No window, audio or input without it | L | No. `PROGRESS.md` lists JNI as decided later, not refused |
| 2 | Flattening small immutable classes into fields, arrays and loop-carried values | Removes the churn that scalar replacement cannot reach | XL | Yes, every allocation-heavy program |
| 3 | A collector pause shorter than a frame | See the collector section | S to L | Yes, server tail latency |
| 4 | Real threads | Audio and loading at least | XL | Yes, already on the roadmap for the gateway as a server |
| 5 | SIMD | Vector math | M | Some numeric programs |

- **Item 1 with a closed world.** A call to a C function can be a plain direct call with no JNI layer, which would be an advantage over the JVM. How the collector treats a thread inside C code is the design question.
- **Item 2 with a closed world.** The compiler sees every use of a class, so it can prove that identity is never observed. The JVM needs new language features for the same thing, which the owner expects around JDK 27. Decision 0040 and `2026-12-06-optional-allocations.md` hold the nearest measurements.
- **The smallest useful set.** Item 1 and the cheap half of item 3 are enough for a small 2D game on a library such as SDL or raylib.

## The collector

### Where it stands

- It stops the program and marks every live object in one go, so the pause grows with the live data.
- It never moves an object.
- Nothing records pause times. The project measures throughput and peak memory.

### Path to a short pause

| Step | What | Size |
| --- | --- | --- |
| 1 | A pause histogram in the runtime and a benchmark shaped like a frame loop | S |
| 2 | A collection the program asks for at a point it chooses, such as between frames, with a time budget | S |
| 3 | Incremental marking, with a check emitted at reference stores while marking is under way, and sweeping done a little at a time | L |
| 4 | A young generation that reuses the same store check | L |

- Step 1 comes first under design principle 5.
- A collector that does not move objects needs no read barrier and no relocation pause, which is why steps 3 and 4 are reachable.
- The closed world lets the compiler prove many stores need no check, such as a store into an object allocated just before.
- Step 3 reopens decision 0025, which dropped lazy sweeping on throughput. Pause time is a different measure.
- A non-moving heap can fragment over hours of running. A long-lived game is the workload that would test the size-class slabs.

### Choosing a collector

Design principle 1 already names collector choice as a build setting that may change time and memory and never output.

Compiled code touches the collector in three places:

- **Allocation.** It pops a free-list slot and writes the header inline, so it knows the slab layout (`codegen/emit.rs`).
- **Finding references.** Stack maps, which any collector can read.
- **Reference stores.** Plain writes that tell the collector nothing.

| Tier | Examples | Needs | Size |
| --- | --- | --- | --- |
| Stops the program, does not move objects | Other heap layouts; the mark-region prototype of decision 0011 was one | A runtime interface for allocation, collection and roots, and an inline allocation sequence per collector | M |
| Hears about stores | Incremental marking, a young generation, concurrent marking | The store check, switchable per collector, and safepoints in loops | L |
| Moves objects | Compacting and copying collectors | Every reference compiled code holds must be updatable, and identity hashing changes | XL |

- **Recommended shape.** One boundary between compiled code and the collector, one default, and a second collector only when a workload needs it. A low-pause mode is the likely second.
- **Cost of a menu.** Every selectable collector repeats the stress, sanitizer and differential runs, against design principle 10.
- **MMTk.** A Rust library of collectors. `PROGRESS.md` defers a spike on it until real threads start. It would bring several algorithms at once, with a large dependency whose effect on startup and binary size is what the spike measures.

## Order, if this is ever taken up

1. Collector steps 1 and 2.
2. Native interop.
3. A demo: a small 2D game in one binary with no runtime to install.
4. Flattening, threads, and collector steps 3 and 4, each of which other work also wants.

## What would move it earlier

- A user building something interactive with the compiler.
- Real threads starting, since safepoints in loops serve both threads and incremental marking.
- Server tail latency becoming a measured problem for the gateway, which justifies collector steps 1 to 3 without any game.
