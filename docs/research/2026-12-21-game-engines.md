# What do the Java game engines need from us?

Written 2026-12-21 on branch `engines-172` from `main` at `1121897`, for issue #172. Nothing here is implemented, and no code from an engine was run. `brolgac --check` read class files on a build host. Words in square brackets name sources in section 8. **unchecked** marks a claim with no primary source. Every size is an estimate.

## Question

- What do libGDX, jMonkeyEngine and LittleKt need before a small game on each compiles and runs?
- What native code do they call, and how?
- Does decision 0092's reopening condition hold for libGDX?
- In what order does the work pay off?

## Summary

- **None of the three builds today**, and `java.lang.foreign` (#379) alone changes that for none of them.
- **All three draw through LWJGL**, and LWJGL's OpenGL functions are `native` methods in every release read, so each needs some JNI.
- **LWJGL 3.4 on JDK 25 generates its foreign function bindings at run time.** Defining a class at run time is not planned.
- **Decision 0092's reopening condition does not hold for libGDX** (section 4).
- **Each engine reaches reflective calls that decision 0154 declines.**
- **Recommendation** (section 7). Build #379 and prove it with SDL3 in a game with no engine. Then aim at libGDX's next release, after deciding on a JNI subset.

## 1. What was checked

### 1.1 Releases

Dates are those of the releases on GitHub.

| Engine | Release | Date | Tag commit | Licence | Native route |
| --- | --- | --- | --- | --- | --- |
| libGDX | 1.14.2 | 2026-06-05 | `6b1646726` [gdx] | Apache-2.0 | LWJGL 3.3.3 (JNI), own JNI library |
| jMonkeyEngine | 3.10.0-stable | 2026-12-02 | `e8330670a` [jme] | BSD-3-Clause | LWJGL 3.4.3 |
| LittleKt | 0.12.0 | 2026-11-21 | `84489174f` [littlekt] | Apache-2.0 | LWJGL 3.3.6 (JNI) for window and audio, wgpu4k 27.0.4 (foreign function API) for graphics |
| LWJGL | 3.4.3 | 2026-08-23 | `30fac9b95` [lwjgl] | BSD-3-Clause | see section 3 |

Section 9 lists every jar with its checksum. Some class paths also hold LGPL jars (`jlayer`, `jorbis`, JNA's dual licence).

### 1.2 Programs

| Name | Program | Main class |
| --- | --- | --- |
| LWJGL | The hello-window sample of lwjgl.org [www] | `HelloWorld` |
| libGDX tutorial | "A simple game" from the wiki [gdxwiki], with its desktop launcher | `com.badlogic.drop.DropLauncher` |
| libGDX liftoff | The project gdx-liftoff generates [liftoff] | `com.example.lwjgl3.Lwjgl3Launcher` |
| libGDX headless | An `ApplicationAdapter` under `HeadlessApplication` that exits after 60 frames, written for this survey | `HeadlessMain` |
| jME | The blue cube tutorial [jmewiki] | `jme3test.helloworld.HelloJME3` |
| jME headless | The same, started with `JmeContext.Type.Headless` [jmewiki] | `jme3test.helloworld.HelloJME3` |
| LittleKt window, sprite | "First Application" and "First Render" [littlektdocs] | `my.game.MainKt` |

- The LittleKt pages do not compile as printed. `main` needed `runBlocking`, one duplicate `val` was removed, and `resourceVfs` became `resourcesVfs`.
- The libGDX tutorial launcher leaves out liftoff's `StartupHelper`. The liftoff row includes it.
- Java sources were compiled with `javac -proc:none` (JDK 25). Kotlin sources were compiled with `kotlinc` 2.3.0 in a container with no network.

### 1.3 Command

```
brolgac --check --main=<main class> -cp <program classes>:<the set's jars, sorted by file name>
```

`--format=json` gives the counts. Without `--main`, the same command checks every method of the jars.

### 1.4 What the counts mean

- **The check is static.** It counts code a program can reach, including branches for other platforms that never run. A build is refused for them too.
- **It stops at a class loaded by name.** jME reports 45 classes as written, because it finds its system class, window, renderer and asset loaders by name.
- **A second jME program names those classes** (`JmeDesktopSystem`, `LwjglDisplay`, the OpenAL classes, the loaders the cube needs, the buffer allocator and LWJGL's foreign function memory backend). The jME table below comes from it.
- **LWJGL also picks its memory backend by name.** A variant names the foreign function backend. Every other LWJGL count includes no memory backend of LWJGL 3.4.3, so it is low.

| Program | Classes reached | With findings | Findings | `native` methods reached | On Linux |
| --- | ---: | ---: | ---: | ---: | ---: |
| LWJGL hello window | 139 | 61 | 1094 | 86 | 62 |
| LWJGL, memory backend named | 144 | 62 | 1171 | 86 | 62 |
| LWJGL, `unsafe` core jar | 98 | 44 | 274 | 114 | 90 |
| libGDX tutorial | 431 | 79 | 527 | 196 | 174 |
| libGDX liftoff | 331 | 75 | 525 | 194 | 172 |
| libGDX headless | 35 | 1 | 11 | 0 | 0 |
| jME as written | 45 | 3 | 7 | 0 | 0 |
| jME headless as written | 43 | 3 | 7 | 0 | 0 |
| jME, classes named | 729 | 125 | 1647 | 298 | 274 |
| LittleKt window | 1468 | 279 | 2797 | 133 | 109 |
| LittleKt sprite | 1569 | 287 | 2878 | 134 | 110 |

- **libGDX headless is close.** All 11 findings are in the library loader, `SharedLibraryLoader`. It needs `java.util.zip` (#398), `System.load` and `System.loadLibrary`.
- **The jME headless count says nothing about headless jME**, because it stops at the first class loaded by name.

## 2. Gaps

Each table counts program classes and call sites by area. "No issue" marks an area no open issue covers.

### 2.1 LWJGL (hello window)

The `unsafe` columns use `org.lwjgl:lwjgl:3.4.3:unsafe`, a core jar LWJGL publishes without the foreign function backend [ffm].

| Area | Classes | Sites | `unsafe` classes | `unsafe` sites | Covered by |
| --- | ---: | ---: | ---: | ---: | --- |
| `java.lang.constant` | 5 | 414 | | | **no issue** |
| `native` methods | 14 | 87 | 24 | 133 | not planned, 0092 |
| `java.lang.foreign` | 24 | 167 | | | #379 |
| `java.lang.classfile` | 3 | 138 | | | #469 |
| Reflective calls, construction, member lookup | 12 | 92 | 8 | 23 | not planned, 0154 |
| `StackWalker` | 1 | 27 | 1 | 27 | #425 |
| `java.lang.invoke` | 10 | 37 | 5 | 5 | #437 |
| Channels and direct buffers | 3 | 20 | 3 | 20 | #51 |
| `java.util.jar` | 2 | 16 | 2 | 16 | #423 |
| Annotations read at run time | 5 | 29 | | | not planned, 0154 |
| `java.net.URI`, `URL` | 3 | 10 | 3 | 10 | #438 |
| `Class` metadata, `reflect.Array` | 4 | 14 | 1 | 3 | #448, #451 |
| `System.load`, `loadLibrary`, `mapLibraryName` | 6 | 8 | 6 | 8 | **no issue** |
| `getResource` URLs | 2 | 7 | 2 | 7 | #416 |
| `Class.forName` | 6 | 7 | 5 | 6 | #104 |
| `Module` | 1 | 6 | 1 | 6 | #472 |
| Opening a URL | 3 | 5 | 3 | 5 | #51 (#438 leaves it out) |
| `java.util.zip` | 1 | 4 | 1 | 4 | #398 |
| `ScopedValue` | 2 | 3 | | | #473 |
| Defining a class at run time | 2 | 2 | | | not planned, 0003 |
| `File.toURI` and similar | 1 | 1 | 1 | 1 | #438 |

### 2.2 libGDX (tutorial game)

| Area | Classes | Sites | Covered by |
| --- | ---: | ---: | --- |
| `native` methods | 55 | 286 | not planned, 0092 |
| `sun.misc.Unsafe` | 5 | 47 | not planned, 0003 |
| Reflective calls, construction, member lookup | 10 | 44 | not planned, 0154 |
| Channels and direct buffers | 7 | 29 | #51 |
| `StackWalker` | 1 | 27 | #425 |
| `java.util.zip` | 5 | 18 | #398 |
| `java.util.jar` | 2 | 16 | #423 |
| `System.load`, `loadLibrary`, `mapLibraryName` | 7 | 12 | **no issue** |
| `java.net.URI`, `URL` | 3 | 10 | #438 |
| `Class.forName` | 5 | 9 | #104 |
| `Class` metadata, `reflect.Array` | 3 | 7 | #448, #451 |
| `getResource` URLs | 2 | 7 | #416 |
| `Module` | 1 | 6 | #472 |
| Opening a URL | 3 | 5 | #51 (#438 leaves it out) |
| Java serialization | 1 | 3 | not planned, 0003 |
| `File.toURI` and similar | 1 | 1 | #438 |

### 2.3 jMonkeyEngine (classes named)

| Area | Classes | Sites | Covered by |
| --- | ---: | ---: | --- |
| `java.lang.constant` | 5 | 414 | **no issue** |
| `native` methods | 44 | 311 | not planned, 0092 |
| `java.lang.foreign` | 25 | 281 | #379 |
| `java.lang.classfile` | 3 | 138 | #469 |
| Reflective calls, construction, member lookup | 23 | 134 | not planned, 0154 |
| `java.lang.invoke` | 10 | 71 | #437 |
| Weak and phantom references, `Cleaner` | 8 | 33 | #127 |
| Annotations read at run time | 5 | 29 | not planned, 0154 |
| `StackWalker` | 1 | 27 | #425 |
| `Class.forName` | 14 | 23 | #104 |
| Channels and direct buffers | 4 | 21 | #51 |
| `Class` metadata, `reflect.Array` | 6 | 19 | #448, #451 |
| `java.awt` (window icons) | 1 | 19 | not planned, 0003 |
| `ProcessBuilder` | 1 | 17 | #424 |
| `java.net.URI`, `URL` | 6 | 17 | #438 |
| `java.util.jar` | 2 | 16 | #423 |
| `java.util.zip` | 2 | 16 | #398 |
| ACL file attributes | 1 | 15 | #429 |
| Opening a URL | 7 | 14 | #51 (#438 leaves it out) |
| `System.load`, `loadLibrary`, `mapLibraryName` | 8 | 11 | **no issue** |
| `getResource` URLs | 2 | 7 | #416 |
| `Module` | 1 | 6 | #472 |
| `ScopedValue` | 2 | 3 | #473 |
| Defining a class at run time | 2 | 2 | not planned, 0003 |
| `File.toURI` and similar | 2 | 2 | #438 |
| A member inherited from a missing interface, reported as a version mismatch | 1 | 1 | **no issue** |

### 2.4 LittleKt (sprite)

| Area | Classes | Sites | Covered by |
| --- | ---: | ---: | --- |
| `java.lang.foreign` | 106 | 1732 | #379 |
| Atomic field updaters | 27 | 349 | #449 |
| `native` methods | 41 | 199 | not planned, 0092 |
| Reflective calls, construction, member lookup | 44 | 169 | not planned, 0154 |
| `java.lang.invoke` | 5 | 58 | #437 |
| `sun.misc.Unsafe` | 2 | 58 | not planned, 0003 |
| Weak and phantom references, `Cleaner` | 10 | 47 | #127 |
| `clone()` on an array, as Kotlin calls it | 39 | 39 | #452 |
| Channels and direct buffers | 9 | 35 | #51 |
| `StackWalker` | 1 | 27 | #425 |
| `java.net.URI`, `URL` | 5 | 25 | #438 |
| `System.load`, `loadLibrary`, `mapLibraryName` | 9 | 20 | **no issue** |
| `Class.forName` | 14 | 19 | #104 |
| `Class` metadata, `reflect.Array` | 10 | 18 | #448, #451 |
| `java.util.jar` | 2 | 16 | #423 |
| Opening a URL | 5 | 13 | #51 (#438 leaves it out) |
| `getResource` URLs | 3 | 12 | #416 |
| Class loaders and protection domains | 6 | 10 | not planned, 0003 |
| Java serialization | 1 | 8 | not planned, 0003 |
| `Module` | 1 | 6 | #472 |
| `ProcessBuilder` | 1 | 5 | #424 |
| `java.util.zip` | 1 | 4 | #398 |
| Annotations read at run time | 3 | 3 | not planned, 0154 |
| A member inherited from a missing interface, reported as a version mismatch | 2 | 2 | **no issue** |
| `File.toURI` and similar | 2 | 2 | #438 |
| `ServiceLoader` with a computed class | 1 | 1 | #460 |
| `Thread.setContextClassLoader` | 1 | 1 | **no issue** |

### 2.5 By JDK package

Cells are classes/sites. `native` methods are left out.

| Package | LWJGL | libGDX | jME | LittleKt |
| --- | ---: | ---: | ---: | ---: |
| `java.lang.foreign` | 24/167 | | 25/281 | 106/1732 |
| `java.lang.constant` | 5/370 | | 5/370 | |
| `java.lang` | 22/127 | 18/81 | 39/178 | 83/187 |
| `java.lang.reflect` | 12/94 | 8/28 | 24/126 | 40/130 |
| `java.util.concurrent.atomic` | | | | 27/349 |
| `java.lang.classfile` | 3/137 | | 3/137 | |
| `java.lang.invoke` | 10/40 | | 10/74 | 5/58 |
| `java.net` | 3/15 | 3/15 | 9/31 | 5/41 |
| `sun.misc` | | 5/47 | | 2/58 |
| `java.nio.channels` | 2/19 | 2/19 | 2/19 | 4/24 |
| `java.util.jar` | 2/16 | 2/16 | 2/16 | 2/16 |
| `java.lang.ref` | | | 7/22 | 8/25 |
| `java.util.zip` | 1/4 | 5/18 | 2/16 | 1/4 |
| `java.lang.annotation` | 3/12 | | 3/12 | 2/2 |
| `java.util` | | | 1/2 | 4/20 |
| `java.nio` | 1/1 | 5/10 | 2/2 | 5/6 |
| `java.io` | | 1/3 | 1/1 | 4/14 |
| `java.awt`, `java.awt.image` | | | 1/19 | |
| `java.lang.module` | 1/3 | 1/3 | 1/3 | 1/3 |
| `java.nio.file`, `.attribute` | 1/1 | 1/1 | 2/16 | 1/1 |
| `java.security` | | | | 2/3 |
| `java.lang.classfile.constantpool` | 1/1 | | 1/1 | |

## 3. Native code

### 3.1 Libraries

| Library | `native` methods in the jar, as JDK 25 sees it | How Java finds it |
| --- | ---: | --- |
| libGDX (`gdx` 1.14.2) | 59 in 4 classes (`BufferUtils`, `Gdx2DPixmap`, `ETC1`, `Matrix4`) | `gdx-jnigen-loader` copies it out of the jar and calls `System.load` |
| LWJGL core 3.3.3, 3.3.6, 3.4.3 | 2027, 2118, 991 | LWJGL's loader reads it as a resource, copies it out and calls `System.load`. Other libraries are opened with its own `native` `dlopen` |
| LWJGL OpenGL 3.3.3, 3.4.3 | 2237, 2278 | the same |
| LWJGL OpenGL ES 3.4.3 (jME) | 877 | the same |
| LWJGL stb 3.3.3, 3.3.6 | 215, 224 | the same |
| JNA 5.18.1 (LittleKt) | 69 | its own loader |
| wgpu (LittleKt) | 0 | `wgpu4k` copies it to a temporary file and calls `System.load`, then uses `Linker` |
| jMonkeyEngine jars | 0 | `NativeLibraryLoader` and LWJGL's loader |

- Some gaps in section 2 serve only this unpacking. They include `java.util.zip`, `java.util.jar`, `URL.openStream`, `getResource` and jME's ACL calls.
- A native image that names its libraries another way would not need them.

### 3.2 What the C side asks of `JNIEnv`

| Code | What it uses | Calls into Java |
| --- | --- | --- |
| libGDX's own [gdx] [jnigen] | array and string access, direct buffer addresses, `NewDirectByteBuffer`, `NewStringUTF` | No |
| LWJGL OpenGL, every release read [lwjgl] | function pointers read from the `reserved3` slot of the `JNIEnv` table, array access | No |
| LWJGL core 3.3.3 callbacks [lwjgl] | `CallVoidMethod`, `FromReflectedMethod` (`Callback.c`) | **Yes**, for every GLFW callback |
| LWJGL core 3.4.3 on JDK 25 | callbacks use the foreign function API. `ThreadLocalUtil.c` copies the `JNIEnv` table and installs the copy | Only to build the message before it aborts on a missing GL function |

- LWJGL sets `reserved3` per thread. A `JNIEnv` for it must therefore be a table the library can copy, extend and swap, with a working `GetVersion`.
- The `ios` sources of libGDX call more of `JNIEnv`. They are not part of the desktop library.

### 3.3 Foreign function versions

- **LWJGL** has one since 3.4.0 [ffm]. It is on by default on JDK 25.
  - Since 3.4.2 the default is foreign function calls and callbacks, with memory read through `Unsafe` [notes].
  - `org.lwjgl.system.memoryBackend` selects the memory backend. The choice is made with `Class.forName` on a computed name.
  - `JNI`'s static initializer calls `FFM.ffmGenerate`, which builds a class with the Class-File API and defines it with `defineHiddenClassWithClassData`. Callbacks and structs have the same kind of generator.
  - Module functions stay `native`. On JDK 25, LWJGL's core and OpenGL 3.4.3 jars still hold 3,269 `native` methods together. The GLFW jar holds none, because it calls through the core.
  - A search of LWJGL's issues found nothing on generating bindings ahead of time.
- **libGDX** 1.14.2 uses LWJGL 3.3.3. Its main branch uses 3.4.3 since 2026-08-25 (libgdx/libgdx#7857), after the release.
  - No foreign function version of libGDX's own natives was found. A search of the libgdx and gdx-jnigen issues and the jnigen sources showed none.
- **jMonkeyEngine** already uses LWJGL 3.4.3 and has no natives of its own.
- **LittleKt** calls wgpu through the foreign function API, with `invokeExact` on method handles and upcalls bound with `bindTo`. Its main branch (`25999cbe6`, 2026-12-15) still uses LWJGL 3.3.6 for the window.

### 3.4 `Unsafe`

- libGDX reaches `sun.misc.Unsafe` through LWJGL 3.3.3, with 47 sites for reads, writes, `copyMemory`, `allocateInstance` and `objectFieldOffset`.
- LWJGL 3.3.3 also finds the address field of `java.nio.Buffer` by listing its fields with reflection and comparing values read through `Unsafe` (`MemoryUtil`). Decision 0154 declines the listing, so a JNI subset and an `Unsafe` subset together would still not run libGDX 1.14.2.
- LWJGL 3.4.3's default backend on JDK 25 wraps buffers with `MemorySegment` and does not list fields. Its foreign function backend uses no `Unsafe`.

## 4. Decision 0092's reopening condition

The condition is "a library the games or serverless target needs that binds only through thin JNI stubs, taking and returning primitives and never calling back through `JNIEnv`".

**It does not hold for libGDX.**

| Part | libGDX 1.14.2 | libGDX on LWJGL 3.4.3, JDK 25 |
| --- | --- | --- |
| Primitives only | No. Arrays, strings, direct buffers, the OpenGL table slot | No. The same |
| Never calls back into Java | No. GLFW callbacks do | Yes, apart from one abort path |
| Binds only through JNI | Yes | No. Core calls have a foreign function version, OpenGL does not |

A wider subset would cover the right-hand column. It holds primitives, arrays, strings, direct buffers and a replaceable function table, with no calls into Java. Its size is L once #379 has built the shared layers. Decision 0092 put the narrower subset at M.

## 5. What `--check` does not see

| Area | libGDX | jMonkeyEngine | LittleKt |
| --- | --- | --- | --- |
| Assets | `Gdx.files.internal` reads the file system first, then a resource by a computed name | `ClasspathLocator` asks for a resource URL by a computed name | `resourcesVfs` asks for a resource by a computed name, then opens a file |
| Reflection by name | In `gdx`, all of it goes through `com.badlogic.gdx.utils.reflect`. The desktop backend calls `Class.forName` for ANGLE and GLES | Spread over the system class, window, renderer, allocator, asset loaders and cloning. No single wrapper | None in LittleKt's own classes. cglib, JNA, rococoa, kotlinx.coroutines and LWJGL reflect |
| Service files | none in any pinned jar | none | none |
| Threads | The loop runs on the main thread. `AssetManager` loads on an executor and polls `isDone`. Headless runs its own thread | A render thread (not on macOS), an audio decoder thread and a buffer cleaner thread | Coroutine dispatchers |
| Frame pacing | vsync, and `Thread.sleep` and `yield` when a frame cap is set | vsync by default, no frame cap | `Thread.sleep` and `onSpinWait` when a frame cap is set |

- **Resources.** Decision 0095 embeds only resources named by a constant. Each engine needs `--resources=all`.
- **Threads.** Until #49 and its second half, one thread runs until it blocks, sleeps or yields.
  - A loop that waits for vsync inside native code never gives up the thread, and `FutureTask.isDone` does not either. From the source, jME's audio decoder would not run on default settings, and a libGDX loading screen that polls `AssetManager` would not finish. Neither was run.
- **Frame time.** No frame was timed and no collector pause was measured. #378 covers pauses.
- **Native Image configurations** list what each project expects a closed-world build to keep.

| Jar | Reflection entries | Other |
| --- | ---: | --- |
| LWJGL 3.4.3 core | 50 | 1 JNI entry |
| LWJGL 3.3.3 core | 11 (`java.nio` buffers) | 2 JNI entries |
| jme3-core | 372 | 218 resources |
| jme3-desktop, jme3-lwjgl3 | 51, 52 | 5 resources (desktop) |
| jme3-plugins, -json, -json-gson | 120, 26, 27 | |
| libGDX, LittleKt | none shipped | |

## 6. Steps to a first frame

"First frame" means a window that draws once per refresh. Sizes are estimates.

### 6.1 Without an engine

| Step | Size | Also helps |
| --- | --- | --- |
| #379: `java.lang.foreign`, with calls through a constant method handle compiled to direct calls. That is part of #437 | XL | Every C library, flat data off the heap, shorter pauses (#378) |
| A game loop over SDL3 with bindings written by hand, as the proof #379 asks for | S | Release testing on real hardware |

This route needs no JNI, no `Unsafe` and no reflection. **unchecked** that SDL3 is the best library for it (#379 says the same).

### 6.2 Bare LWJGL 3.4, then libGDX

| Step | Size | Also helps |
| --- | --- | --- |
| #379 and its method handles | XL | as above |
| Direct `ByteBuffer`, split out of #51 | M | Any library that takes buffers |
| `System.load` and `loadLibrary`, and finding the library in the jar | S | Any native library |
| JNI subset (section 4). Needs a new decision that widens 0092 | L | JNI libraries that do not call into Java |
| Bindings generated ahead of time. LWJGL has to ship them, or offer a build step that writes them (**unchecked** that it would) | L | GraalVM users of LWJGL, so LWJGL may want it (**unchecked**) |
| Reflection in LWJGL (`APIUtil`, `Library`, `MemoryBackend`, `MemoryManage`, `Platform`) changed upstream | S | Native Image builds of LWJGL |
| The remaining reached members: #425, #423, #438, #416, #398, #472, #448, #451, #104, #51 | L in all | Common in the library corpus |
| **First frame on bare LWJGL** | | |
| A libGDX release on LWJGL 3.4 | none here | |
| Desktop backend reflection (the ANGLE and GLES loaders) changed upstream | S | |
| **First frame on libGDX** | | |
| #49 and real threads, for games that load on another thread | XL | Servers, audio |

The members that only the generator reaches drop out if the bindings arrive ready made. They are `java.lang.constant`, `java.lang.classfile` and most of the annotation and reflection sites in `org.lwjgl.system.ffm`.

### 6.3 jMonkeyEngine, after the LWJGL steps

| Step | Size | Also helps |
| --- | --- | --- |
| Construction by class name removed from jME's system, window, allocator and asset loader code | L, in jME's source | Native Image builds of jME |
| Weak and phantom references (#127) | M | jsoup, commons-io and others |
| Window icons without `java.awt` | S, in jME's source | |
| #424, #429 or a way past jME's library extraction | S to M | |
| A yield in the render loop, or #49 | S or XL | |

### 6.4 LittleKt, after the LWJGL steps

| Step | Size | Also helps |
| --- | --- | --- |
| LittleKt moves to LWJGL 3.4 | none here | |
| Upcalls and `bindTo` on method handles | M | Any foreign callback |
| Atomic field updaters (#449) | M | Netty, kotlinx.coroutines |
| Kotlin support (#154, #452) | unknown until #154 reports | Every Kotlin program |
| #127, and the cglib, JNA and rococoa paths made unreachable | M | |

## 7. Recommendation

1. **Start the games work with #379 and SDL3, with no engine.** It is the only route that needs no declined feature, and the engine route below builds on it.
2. **Then aim at libGDX**, at its first release on LWJGL 3.4. It is the largest of the three (**unchecked**), its core reflects through one package, and its own natives never call into Java.
3. **Decide two things before the engine work.**
   - Widen 0092's reopening condition to the subset in section 4. Without it no LWJGL program draws with OpenGL.
   - Ask LWJGL for bindings generated ahead of time. Without them LWJGL's foreign function path cannot build.

**Dropped:**

- **libGDX 1.14.2 as released.** It needs JNI with calls into Java, `Unsafe` and a listing of `java.nio.Buffer`'s fields.
- **jMonkeyEngine.** Its asset system builds classes from names in text files, which 0154 declines, so jME itself would have to change.
- **LittleKt.** It needs everything libGDX needs, plus Kotlin and upcalls.

**The other route** is LWJGL's `unsafe` jar. It reaches far less (274 findings against 1,094) and needs no generator. It needs JNI with calls into Java and `sun.misc.Unsafe`, which principle 12 declines and the JDK is retiring. Its default memory backend on JDK 25 still uses `MemorySegment`. It is not recommended.

## 8. Sources

| Name | Source |
| --- | --- |
| [gdx] | libgdx/libgdx at `6b1646726` (1.14.2) and main at `4cac8d938` |
| [jnigen] | libgdx/gdx-jnigen at `be2153220` (2.5.2) |
| [lwjgl] | LWJGL/lwjgl3 at `30fac9b95` (3.4.3) and `f0ec1437a` (3.3.3) |
| [ffm] | `doc/FFM.md` in [lwjgl] |
| [notes] | LWJGL's 3.4.0 and 3.4.2 release notes on GitHub |
| [jme] | jMonkeyEngine/jmonkeyengine at `e8330670a` |
| [littlekt] | littlektframework/littlekt at `84489174f` (0.12.0) |
| [gdxwiki], [jmewiki] | libGDX wiki at `c3c1b84df`, jMonkeyEngine/wiki at `9dbd2f452` |
| [littlektdocs] | littlektframework.github.io at `caa1c4c1c`, `_docs/0.12.0/starting/` |
| [www] | LWJGL/lwjgl3-www at `a03037fdc`, `client/routes/guide/sample.java` |
| [liftoff] | libgdx/gdx-liftoff at `929cada4a` |

## 9. Pinned jars

All from Maven Central (`repo1.maven.org`). Each download matched Central's SHA-1. "Sets" names the class paths that hold the jar. `jme` also serves jME headless, and `gdx` serves both libGDX desktop programs.

| Coordinates | Licence | Sets | sha256 |
| --- | --- | --- | --- |
| `cglib:cglib:3.3.0` | ASF 2.0 | littlekt | `9fe0c26d7464140ccdfe019ac687be1fb906122b508ab54beb810db0f09a9212` |
| `com.badlogicgames.gdx:gdx-backend-headless:1.14.2` | Apache-2.0 | gdx-headless | `0e503f992ad8d10c4ad19fe336af03b8493a8973ba7ba9048f875f638764cc1e` |
| `com.badlogicgames.gdx:gdx-backend-lwjgl3:1.14.2` | Apache-2.0 | gdx | `86a046655217882372381b285728e14b17e2020abbc63bf019847b6eb21cf56a` |
| `com.badlogicgames.gdx:gdx-jnigen-loader:2.5.2` | Apache-2.0 | gdx, gdx-headless | `df81f23cfd6785c52d35e108eeaa3930f559d4d2770a6102e75ca7bfa6f9f27a` |
| `com.badlogicgames.gdx:gdx-platform:1.14.2:natives-desktop` | Apache-2.0 | gdx, gdx-headless | `f4847981d27c6524a30f5665036ec8c11f48c8eda7610bb63f742de95ffe1970` |
| `com.badlogicgames.gdx:gdx:1.14.2` | Apache-2.0 | gdx, gdx-headless | `a835710bb135c2c687723b9474d5620f8158af90a96e07ce492f6169d7eee8cc` |
| `com.badlogicgames.jlayer:jlayer:1.0.1-gdx` | LGPL-2.1 | gdx | `aabcdedc2e3fa41c4e138870523d743337f189931080630ba1a2285538cd00fb` |
| `com.google.code.gson:gson:2.14.0` | Apache-2.0 | jme | `2cbd119bf1961c28788310963dc80ba65f58cdeec1dd139c8bdb1240faa2c36f` |
| `com.google.errorprone:error_prone_annotations:2.48.0` | Apache 2.0 | jme | `b49c5c958316ed67a09c699dda9aa749caf434d51d863dea599ef36a49b9c855` |
| `com.littlekt:core-jvm:0.12.0` | Apache 2.0 | littlekt | `9bdbe670da2236aadcd24a964bd41ae3d604a9eea71cc39e972ad3b3f7788bf0` |
| `fr.delthas:javamp3:1.0.1` | MIT License | littlekt | `ee259df947a4242fd03d164b2fb4c61cc42e167a0af483cc18ce0c0bfa13b1ac` |
| `io.ygdrasil:rococoa:0.0.1` | MIT | littlekt | `a691a8fcd79335dff371d9b8c6f2a78e4d3b72777c684c77e8c5b661a1078b8c` |
| `io.ygdrasil:wgpu4k-native-jvm:v27.0.4` | MIT | littlekt | `27559749c335eec963072638994f50aec1e4bfb35de2b127e3ebed3a501041b3` |
| `junit:junit:4.12` | Eclipse Public License 1.0 | littlekt | `59721f0805e223d84b90677887d9ff567dc534d7c502ca903c0c2b17f05c116a` |
| `net.java.dev.jna:jna-platform:5.18.1` | LGPL-2.1-or-later, Apache-2.0 | littlekt | `ad14c1b1ec4f43d396231219dfa635ebf828f738eac9f890ea1bc07795892d9a` |
| `net.java.dev.jna:jna:5.18.1` | LGPL-2.1-or-later, Apache-2.0 | littlekt | `260c4b1e22b1db9e110ee441c4f13ce115f841fa48c41d78750986214b395557` |
| `org.hamcrest:hamcrest-core:1.3` | New BSD License | littlekt | `66fdef91e9739348df7a096aa384a5685f4e875584cce89386a7a47251c4d8e9` |
| `org.jcraft:jorbis:0.0.17` | GNU Lesser General Public License | gdx | `e067f29a3701426b67ed973036949c6e58ca5bb53eef7240b2e71e286d252a9e` |
| `org.jetbrains.kotlin:kotlin-stdlib:2.3.0` | Apache-2.0 | littlekt | `887587c91713250ad52fe14ad9166d042c33835049890e9437f355ffc5a195b1` |
| `org.jetbrains.kotlinx:atomicfu-jvm:0.29.0` | Apache-2.0 | littlekt | `97cd462f8e8ab92571ab8805070e4450c52cb1ad63c224208f71a10943a01e46` |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.10.2` | Apache-2.0 | littlekt | `5ca175b38df331fd64155b35cd8cae1251fa9ee369709b36d42e0a288ccce3fd` |
| `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.9.0` | Apache-2.0 | littlekt | `1f0afa172110e45a7231ef1b44ae8fd84c1ebaff96f3fc3ad68ef8c48120b59c` |
| `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.9.0` | Apache-2.0 | littlekt | `d94cc34cae39246a1af74fda63f9c4812ce12216ef641d5fa3bbbb539a6922d8` |
| `org.jetbrains:annotations:23.0.0` | Apache-2.0 | littlekt | `7b0f19724082cbfcbc66e5abea2b9bc92cf08a1ea11e191933ed43801eb3cd05` |
| `org.jmonkeyengine:drako:1.4.5-jme` | MIT License | jme | `3bcd8a072ec96c106154acb5ac2e46ee3008619f391f00f30e523ad0bf361353` |
| `org.jmonkeyengine:jme3-core:3.10.0-stable` | New BSD (3-clause) License | jme | `5f3ada5222fe937f37f1611ed90c2fb3089801dada72c01e7ef23a8b51e08de5` |
| `org.jmonkeyengine:jme3-desktop:3.10.0-stable` | New BSD (3-clause) License | jme | `eb5aab4fd3804b66066e892388ec88d79503ad6739050c2c7fa04ec2b15c3a54` |
| `org.jmonkeyengine:jme3-lwjgl3:3.10.0-stable` | New BSD (3-clause) License | jme | `2e262eeb20852c5f539dc2180d9de725b96286f0d70a7ceb55900ee2a159fd25` |
| `org.jmonkeyengine:jme3-plugins-json-gson:3.10.0-stable` | New BSD (3-clause) License | jme | `fc3f78da570f8d7642a38a504902875243a3b4bdbbd2cba8848538a39662b31e` |
| `org.jmonkeyengine:jme3-plugins-json:3.10.0-stable` | New BSD (3-clause) License | jme | `13d478d6a0ca1cbbf2d23bcc3cc2d2cea05a4b6ae7d6843b76fb10d0ff6af3bc` |
| `org.jmonkeyengine:jme3-plugins:3.10.0-stable` | New BSD (3-clause) License | jme | `a69c05ddae2ceaee1935ffeca1b48a160d70ae71bfba3aec94d585fdb03a96ba` |
| `org.jmonkeyengine:native-common:0.1.5` | MIT | jme | `fdd0672feea986bf3440e961be44562bc493b919c948ed7febc3b9be463fe9c4` |
| `org.jmonkeyengine:native-directories:0.1.5` | MIT | jme | `59096ba7f64d2cab59c5263eee3611693433df1f21f692a8df1ba1e847940e1f` |
| `org.lwjgl:lwjgl-egl:3.4.3` | BSD-3-Clause | jme | `a5736907eaae84cca2a20881bc81c32463538dbb1ba5a0d0161a24f3d8399213` |
| `org.lwjgl:lwjgl-glfw:3.3.3` | BSD-3-Clause | gdx | `bedc757fd2b1b255146db26b74b9cbd1fcf5644b89b47b104fa721c741604259` |
| `org.lwjgl:lwjgl-glfw:3.3.3:natives-linux` | BSD-3-Clause | gdx | `b8306062b17741f34269088751421f1ac21a597bfbbd0c6c61226301cde744b8` |
| `org.lwjgl:lwjgl-glfw:3.3.6` | BSD-3-Clause | littlekt | `b29c938ecc4997ce256a831aeca2033dab9829b5c21e72ebeb64aecd9e08450c` |
| `org.lwjgl:lwjgl-glfw:3.3.6:natives-linux` | BSD-3-Clause | littlekt | `a1b60014597bc0e45bf39089f4d838c3aa87fd668f6fe4e7326aa314d2ec87c0` |
| `org.lwjgl:lwjgl-glfw:3.4.3` | BSD-3-Clause | lwjgl, lwjgl-unsafe | `2a60dbe93711632129a2ce6aa7e073aa58fa5450a88cde48a6af0a4dfeed606d` |
| `org.lwjgl:lwjgl-glfw:3.4.3:natives-linux` | BSD-3-Clause | lwjgl, lwjgl-unsafe | `aa25296d8fc96355acf0b69eb39083e98c881a204950a708a0c47ab1be34a5d4` |
| `org.lwjgl:lwjgl-jawt:3.4.3` | BSD-3-Clause | jme | `b8f2d00ecb2793881240cd911cf3253814ebe3488d8c159813202bdbd73cd264` |
| `org.lwjgl:lwjgl-jemalloc:3.3.3` | BSD-3-Clause | gdx | `e99e31269e6678a4bfc62ef24c50a481c01cbdd004861ece9a59ba12768c6516` |
| `org.lwjgl:lwjgl-jemalloc:3.3.3:natives-linux` | BSD-3-Clause | gdx | `4e4a13d7015d42605bbcf7ef9faead46deac6409e4377a8ed4aea815f14634b3` |
| `org.lwjgl:lwjgl-jemalloc:3.4.3` | BSD-3-Clause | jme | `f34062b6489454f7e2c3bf5979e37667e62c7c85cd00f73760f441557cb1978a` |
| `org.lwjgl:lwjgl-jemalloc:3.4.3:natives-linux` | BSD-3-Clause | jme | `1c7fc271f132e3d606d3044b2520fcb663481e55e5783c6ef4272e3bae73a7d9` |
| `org.lwjgl:lwjgl-openal:3.3.3` | BSD-3-Clause | gdx | `ae0e82767cacf08921f578fba9d84753ddeb00ceada0510a2b4a882be28fbf95` |
| `org.lwjgl:lwjgl-openal:3.3.3:natives-linux` | BSD-3-Clause | gdx | `9030fed928a71eac2fdf4ce1643cc4ec724d8710e3b437bdce750bdc9e982b2a` |
| `org.lwjgl:lwjgl-openal:3.3.6` | BSD-3-Clause | littlekt | `5d8669ee52325080f500cf0060785a13135a10c602286cefc8ba285805fa8468` |
| `org.lwjgl:lwjgl-openal:3.3.6:natives-linux` | BSD-3-Clause | littlekt | `d30c407c1182f507c70ad12e21bac98189c767bf5c7a592dbfaa4f11d139545c` |
| `org.lwjgl:lwjgl-openal:3.4.3` | BSD-3-Clause | jme | `4a0049c8554d6890718fee76507572f2f9f8f3f6144d25d7d2ea76bccc2d9605` |
| `org.lwjgl:lwjgl-openal:3.4.3:natives-linux` | BSD-3-Clause | jme | `433cbf19b16b177dd12897ef24c37117d9ffff48736b6c81616efc72ad4691f9` |
| `org.lwjgl:lwjgl-opengl:3.3.3` | BSD-3-Clause | gdx | `5062da750e5f7ec89e27e8b67b7d40fa8c4b16890159e35f828116ce6c8eca1e` |
| `org.lwjgl:lwjgl-opengl:3.3.3:natives-linux` | BSD-3-Clause | gdx | `d823a92c6a2810b5112da304dcc6abcd4cb102706f74f7e934a223cea2051250` |
| `org.lwjgl:lwjgl-opengl:3.4.3` | BSD-3-Clause | jme, lwjgl, lwjgl-unsafe | `a92cf30f25b6fb6066f3508511f83c5c4fe2a0cff14fc2e7373bc1f6c726374f` |
| `org.lwjgl:lwjgl-opengl:3.4.3:natives-linux` | BSD-3-Clause | jme, lwjgl, lwjgl-unsafe | `4056e81c1174201f63e980f76b9955746c0f13d712e4d30ee02c38ae6bccd4ce` |
| `org.lwjgl:lwjgl-opengles:3.4.3` | BSD-3-Clause | jme | `b04d19ca16c17f9a9083294a398aef904e69ca9fc41ffaa1087f5d1b2c5e4318` |
| `org.lwjgl:lwjgl-opengles:3.4.3:natives-linux` | BSD-3-Clause | jme | `90430b8e22535f24744bad907c9dbaa86ac1122daa43d642c7bcb32e18ea8255` |
| `org.lwjgl:lwjgl-sdl:3.4.3` | BSD-3-Clause | jme | `dcb33abcbd946553176bb668be80d7adc60cb9d919ab5c71fb01fc51cacc4c8f` |
| `org.lwjgl:lwjgl-sdl:3.4.3:natives-linux` | BSD-3-Clause | jme | `e1880683a4af33299e9a1b8d7ec1799bed8fb709064ea08dcc2a15cd1101c0b3` |
| `org.lwjgl:lwjgl-stb:3.3.3` | BSD-3-Clause | gdx | `0cff7aa46ea9d70fcc20857015293ea80fbf21adcac34600c84da9b81a44ca93` |
| `org.lwjgl:lwjgl-stb:3.3.3:natives-linux` | BSD-3-Clause | gdx | `c4489068ddc6dc44b103071943f801a2d076634d4b74db470927f84a308219e1` |
| `org.lwjgl:lwjgl-stb:3.3.6` | BSD-3-Clause | littlekt | `ae658e15933e691b2ddba940a6e24b41a38ad6f02fd458e5e3b3ea91e222a6ab` |
| `org.lwjgl:lwjgl-stb:3.3.6:natives-linux` | BSD-3-Clause | littlekt | `6a57b3b14d55194e6a326228fd7d24d1ee0c9b2b969f2cad7b3d503844961dd2` |
| `org.lwjgl:lwjgl:3.3.3` | BSD-3-Clause | gdx | `dc9c7b2d48e8396d68895f8902ffa01e46253de44dfe927533ff09457ebfeec4` |
| `org.lwjgl:lwjgl:3.3.3:natives-linux` | BSD-3-Clause | gdx | `e663738c519a06f6d659882fa8e4e09af7f10e921929ee5cc54a7587f62ed4c9` |
| `org.lwjgl:lwjgl:3.3.6` | BSD-3-Clause | littlekt | `b00e2781b74cc829db9d39fb68746b25bb7b94ce61d46293457dbccddabd999c` |
| `org.lwjgl:lwjgl:3.3.6:natives-linux` | BSD-3-Clause | littlekt | `2f0e65d6985d602c0e5e5aab6576db113a9a378a36f8144ec93b77a4fde5876c` |
| `org.lwjgl:lwjgl:3.4.3` | BSD-3-Clause | jme, lwjgl | `46eeca5471833c3cf5da3c1da015b41e3bb3eb16dd3da03f366886da10096751` |
| `org.lwjgl:lwjgl:3.4.3:natives-linux` | BSD-3-Clause | jme, lwjgl, lwjgl-unsafe | `d719e545a6db4ea87eb64d55630ba628755572bb5b56d51a1548347b5354cadb` |
| `org.lwjgl:lwjgl:3.4.3:unsafe` | BSD-3-Clause | lwjgl-unsafe | `8223ef3fd79695a152df9d2dac9811dfe0d2f48f91a4ba2bfd03dfda192f2f9d` |
| `org.lwjglx:lwjgl3-awt:0.2.5` | MIT License | jme | `f3b6495ada29ac226832820ec4f9ef7f7b854f22cb6bb38ee57789059ba63d1a` |
| `org.ngengine:angle-natives:2026-05-09` | BSD-3-Clause | jme | `9eb5f8a7611fbf75de402f44e23dcc05bd14c1ee3fe273331a2bcb915b797bc1` |
| `org.ngengine:image-webp-decoder:1.3.0` | MIT License | jme | `c797f4f5b4d1176baa6bd976b0bae74dd827ac69c55702e942e05c12e1c27910` |
| `org.ngengine:stb-image:2.30.5` | Unlicense | jme | `c2f7d0cdf1fc754ffeb3d3e759f1cb52011688afb836b3162e19aaf14051e05f` |
| `org.ow2.asm:asm:7.1` | BSD | littlekt | `4ab2fa2b6d2cc9ccb1eaa05ea329c407b47b13ed2915f62f8c4b8cc96258d4de` |
