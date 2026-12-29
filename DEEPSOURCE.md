# Java review notes

These findings were checked against the six source sets at c3a2208 and the batch 5 changes. Keep the checks enabled. Revisit these conclusions if a caller, thread or test runner changes.

## Calls and tests that the scanner misses

* **W0324**. All 31 private handlers in the report carry injection annotations. Mixin invokes them through transformed game classes. They cover sky, fog, rain, water, bubbles, client and level rendering, the main stage and shader loading. Removing a handler because it has no direct Java caller breaks its injection. TestHooks checks target bytecode and fails on an empty run. TestSky also checks the sky hooks.
* **W1035**. SpawnStore.Span is a record. Each instance captures a ring, its first entry and its count. The compiler supplies the instance fields and accessors.
* **W1088**. TestDust, TestWater and TestEndVeil are Java assertion programs with main methods. The analysis runner uses -ea and skips TestResources and TestWorld, which supply fixtures.
* **S1049**. TestClouds.Client deliberately returns the same mutable config. The test changes nested options in place and then replaces them to catch stale references in cloud compatibility code.
* **W1066**. HazeRing.horizonColor returns null when no recent ring can supply a colour. A present value has three channels. TestStorm checks both states across invalidation.

## State and thread ownership

* **E1053**. Sky sample, source and fade caches are reached through synchronized entry points. Comparing world, table and row identities selects or invalidates cached data. The render path owns the Stars and SkyColours buffers, EndVeilRenderer texture cleanup and HazeRing frame state. BlackRain builds its cell grid for drawing columns. Keep GPU calls on their owning thread. Recheck ownership before moving any of these operations to a worker.
* **W1060**. Water publishes a volatile sprite reference that starts absent. RenderPass has no previous pipeline at startup. Renderer failure flags start false and HazeRing uses zero for its first frame. Ring buffers are prepared before drawing. BlackRain starts with an empty grid and invalidates its size on world changes. TestClouds exercises the absent config explicitly.

## Remaining test dependency

**E1030** is a genuine portability risk. TestWorld.blank uses sun.misc.Unsafe.allocateInstance so headless tests can create game objects without starting a client or GPU. TestSky now shares that helper. The offline test runner has no separate constructor bypass library. Keep this dependency in tests and check it on each JDK upgrade.
