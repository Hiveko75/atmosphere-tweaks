package io.github.hiveko.atmospheretweaks;

/** Part of TestStorm: in 26.2 and older the graphics card cannot be stood in for; the same code is checked in newer ones. */
final class Sending {
    private Sending() {}

    static void check(TestWorld.Level world) {
        System.out.println("What goes to the graphics card is checked with 26.3 and newer only");
    }
}
