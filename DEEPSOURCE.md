# Java review notes

The review at 5eb7982 covered 67 occurrences across the six source sets. Each skipcq comment names the rule for the following line. Keep all other lines and rules enabled. Recheck the comment whenever the associated handler, thread ownership or contract changes.

| Classification | Occurrences | Decision |
| --- | ---: | --- |
| Test dependency | 4 | Replace direct internal JDK access in TestWorld |
| Test discovery | 2 | Name the checks in TestWater and TestEndVeil and fail if assertions are disabled |
| False positives | 59 | 31 injected callbacks, 10 initialization reports, 16 static field reads, one record and one test helper |
| Intentional contracts | 2 | Nullable horizon colour and a mutable cloud configuration fixture |

Two sky-cache comparisons on one line share a single E1053 directive. The star-buffer condition and the test config accessor each have two distinct rules on one line.

## Calls and tests that the scanner misses

* **W0324**. All 31 private handlers in the report carry injection annotations. Mixin invokes them through transformed game classes. They cover sky, fog, rain, water, bubbles, client and level rendering, the main stage and shader loading. Removing a handler because it has no direct Java caller breaks its injection. TestHooks checks target bytecode and fails on an empty run. TestSky also checks the sky hooks.
* **W1035**. SpawnStore.Span is a record. Each instance captures a ring, its first entry and its count. The compiler supplies the instance fields and accessors.
* **W1088**. TestDust, TestWater and TestEndVeil are Java assertion programs with main methods. The analysis runner uses -ea and skips TestResources and TestWorld, which supply fixtures.
* **S1049**. TestClouds.Client deliberately returns the same mutable config. The test changes nested options in place and then replaces them to catch stale references in cloud compatibility code.
* **W1066**. HazeRing.horizonColor returns null when no recent ring can supply a colour. A present value has three channels. TestStorm checks both states across invalidation.

## State and thread ownership

* **E1053**. Sky sample, source and fade caches are reached through synchronized entry points. Comparing world, table and row identities selects or invalidates cached data. The render path owns the Stars and SkyColours buffers, EndVeilRenderer texture cleanup and HazeRing frame state. BlackRain builds its cell grid for drawing columns. Keep GPU calls on their owning thread. Recheck ownership before moving any of these operations to a worker.
* **W1060**. Water publishes a volatile sprite reference that starts absent. RenderPass has no previous pipeline at startup. Renderer failure flags start false and HazeRing uses zero for its first frame. Ring buffers are prepared before drawing. BlackRain starts with an empty grid and invalidates its size on world changes. TestClouds exercises the absent config explicitly.

## Constructor-free fixtures

TestWorld.blank delegates to Objenesis 3.5. TestStorm checks that two instances have independent state and skip field initializers. The analysis configuration and the offline runner add the library to test compilation and execution only. See the [offline setup](README.md#build-from-a-local-modrinth-installation).
