package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Looks for the places where dust, haze, grains, tumbleweeds, wind sounds and rain rings start, on one of the game's
 * background threads. The client thread hands over what it knows about the player and the weather, goes on, and
 * takes the result on the next tick: finished records for the graphics card, and plain numbers from which it makes
 * the game's particles. What is drawn on the graphics card carries the time of the tick that asked for it, so the
 * way through the other thread does not show.
 *
 * <p>The search only reads the world. The game may change it meanwhile; a reading that fails because of that
 * is dropped together with that tick's new spawns. Should readings keep failing, the work moves to the client thread.
 */
final class SpawnWork {
    /** Which kinds of haze are on. */
    record HazeKinds(boolean nether, boolean end, boolean overworld) {
        boolean any() {
            return nether || end || overworld;
        }
    }

    /** What the search needs, as it was on the tick that started it. Never changed after it is made. */
    record Look(ClientLevel level, Air air, long tick, boolean dust, HazeKinds haze, boolean rings, float groundGrains,
                float stormGrains, float floatingDust, Vec3 player, int blockX, int blockY, int blockZ, Vec3 motion,
                boolean onGround, Vec3 eye, int storeX, int storeY, int storeZ, ParticleStatus amount, boolean bushes,
                boolean windSounds) {
        /**
         * The game's own rule for particles it calls "always visible", which is how the pack's grains, puffs and
         * rings are added: none more than 32 blocks from the camera; with Particles on Minimal one in ten is treated
         * as Decreased, and Decreased drops one in three.
         */
        boolean allows(RandomSource random, double x, double y, double z) {
            if (eye.distanceToSqr(x, y, z) > 1024) return false;
            ParticleStatus amount = this.amount;
            if (amount == ParticleStatus.MINIMAL && random.nextInt(10) == 0) amount = ParticleStatus.DECREASED;
            if (amount == ParticleStatus.DECREASED && random.nextInt(3) == 0) amount = ParticleStatus.MINIMAL;
            return amount != ParticleStatus.MINIMAL;
        }
    }

    /** The pictures of the particles that are made from a result. */
    record Pictures(TextureAtlasSprite grain, TextureAtlasSprite bush) {}

    enum Kind { GROUND, STORM, TUMBLEWEED }

    /** A particle of the game to be made: its kind, place, speed, colour, first light, and a storm grain's flight. */
    record Start(Kind kind, double x, double y, double z, double xd, double yd, double zd,
                 float red, float green, float blue, int light, float flight) {}

    record Sound(double x, double y, double z, SoundEvent event, SoundSource source, float volume) {}

    static final class Result {
        final List<Start> starts = new ArrayList<>();
        final List<Sound> sounds = new ArrayList<>();
        /** What the mod draws itself, as {@link SpawnStore} keeps it, relative to the store's block. */
        final SpawnStore.Batch open = new SpawnStore.Batch(), sheltered = new SpawnStore.Batch(), deep = new SpawnStore.Batch(),
            haze = new SpawnStore.Batch(), mist = new SpawnStore.Batch(), rings = new SpawnStore.Batch();
        /** The height map where a row of chunks of it changed, otherwise null; and where it lies. */
        int[] heights;
        int bands, heightBase, heightX, heightZ;
        /** Whether a biome where dust blows is near, and one with haze. */
        boolean near, hazeNear;
        /** The tick that asked. */
        long tick;
        long nanos;
    }

    /** What one world's search keeps from tick to tick. Only one search runs at a time. */
    private static final class Search {
        final Heights heights = new Heights();
        final GroundEmitter ground = new GroundEmitter();
        final AirDust air = new AirDust();
        final Haze haze = new Haze();

        Result run(Look look) {
            long begin = System.nanoTime();
            Result result = new Result();
            result.tick = look.tick;
            result.near = look.dust && ground.dustNear(look);
            result.hazeNear = look.haze.any() && haze.near(look);
            if (result.near) {
                heights.update(look.level, (int) Math.floor(look.eye.x), (int) Math.floor(look.eye.y), (int) Math.floor(look.eye.z), look.tick);
                result.bands = heights.pending();
                if (result.bands != 0) result.heights = heights.packedSnapshot();
                result.heightBase = heights.base();
                result.heightX = heights.minX();
                result.heightZ = heights.minZ();
                air.tick(look, result);
            }
            ground.tick(look, result);
            if (result.hazeNear) haze.tick(look, result);
            result.nanos = System.nanoTime() - begin;
            return result;
        }
    }

    /** After so many failures in a row the search stays on the client thread. */
    private static final int ENOUGH_FAILURES = 40;
    /** Where nothing can start (no dust or haze biome near, no rain rings), the search runs once in so many ticks. */
    static final int REST_TICKS = 20;

    private final Executor executor;
    private Search search = new Search();
    private CompletableFuture<Result> running;
    private Look pending;
    private boolean obsolete;
    private int failures;
    private boolean onClientThread;
    private long started, restUntil;

    /** Keep one search in flight. Once invalidated, even an off/on cycle cannot revive it. */
    void checkSettings(boolean dust, HazeKinds haze, boolean rings, float ground, float storm, float floating) {
        if (pending == null) return;
        obsolete |= pending.dust != dust || !pending.haze.equals(haze) || (pending.rings && !rings)
            || pending.groundGrains != ground || pending.stormGrains != storm || pending.floatingDust != floating;
    }

    SpawnWork() {
        this(null);
    }

    /** For the checks: with an executor of their own. */
    SpawnWork(Executor executor) {
        this.executor = executor;
    }

    /** Forgets everything, also a search that is still running. For another world. */
    void reset() {
        search = new Search();
        running = null;
        pending = null;
        restUntil = 0;
        Heights.share(null);
    }

    /** The result of the last search, once. Null while it still runs, when there was none, and when it failed. */
    Result take() {
        if (running == null || !running.isDone()) return null;
        CompletableFuture<Result> done = running;
        running = null;
        pending = null;
        try {
            Result result = done.join();
            failures = 0;
            if (obsolete) {
                restUntil = 0;
                return null;
            }
            // No other search can modify the rows between completion and acceptance.
            if (result.near) search.heights.takeChanged();
            restUntil = result.near || result.hazeNear ? 0 : started + REST_TICKS;
            // Here and not in the search: one that was still running for another world must not share its map.
            Heights.share(result.near ? search.heights : null);
            return result;
        } catch (RuntimeException e) {
            if (++failures == ENOUGH_FAILURES && !onClientThread) {
                onClientThread = true;
                AtmosphereTweaks.LOG.warn("Looking for places where dust, haze and rain rings start kept failing in the background; it is done on the client thread from now on", e);
            }
            return null;
        }
    }

    /** May the next search start? Not while the last one runs: then this tick starts nothing. */
    boolean free(long tick, boolean rings) {
        return running == null && (rings || tick >= restUntil);
    }

    void start(Look look) {
        if (running != null) throw new IllegalStateException("a search is running");
        pending = look;
        obsolete = false;
        started = look.tick;
        Search search = this.search;
        // On the client thread a failure is kept like one in the background, so that it cannot stop the game's tick.
        running = CompletableFuture.supplyAsync(() -> search.run(look),
            onClientThread ? Runnable::run : executor != null ? executor : Util.backgroundExecutor());
    }

    /** Makes the game's particles and plays the sounds of a result. Client thread. */
    static void apply(Minecraft client, ClientLevel level, Result result, Pictures pictures) {
        for (Start s : result.starts) {
            switch (s.kind) {
                case GROUND -> client.particleEngine.add(new Grain.OnGround(level, s.x, s.y, s.z, s.xd, s.yd, s.zd,
                    pictures.grain, s.red, s.green, s.blue, s.light));
                case STORM -> client.particleEngine.add(new Grain.InStorm(level, s.x, s.y, s.z, s.xd, s.yd, s.zd,
                    pictures.grain, s.red, s.green, s.blue, s.light, s.flight));
                case TUMBLEWEED -> {
                    if (pictures.bush != null && !Tumbleweed.near(s.x, s.y, s.z, level.getGameTime())) {
                        client.particleEngine.add(new Tumbleweed(level, s.x, s.y, s.z, pictures.bush));
                    }
                }
            }
        }
        for (Sound s : result.sounds) level.playLocalSound(s.x, s.y, s.z, s.event, s.source, s.volume, 1f, false);
    }

    /**
     * Writes one spawn in the layout all kinds share: place, speed and one number, colour and one number, light and
     * shape. See {@link SpawnStore#RECORD}. The store writes the time of birth.
     */
    static void write(SpawnStore.Batch batch, Look look, double x, double y, double z, double vx, double vy, double vz, float speedW,
                      float red, float green, float blue, float colourW, int light, float aspect, float shapeW) {
        int at = batch.next();
        float[] out = batch.data;
        out[at] = (float) (x - look.storeX);
        out[at + 1] = (float) (y - look.storeY);
        out[at + 2] = (float) (z - look.storeZ);
        out[at + SpawnStore.BORN] = 0;
        out[at + 4] = (float) vx;
        out[at + 5] = (float) vy;
        out[at + 6] = (float) vz;
        out[at + 7] = speedW;
        out[at + 8] = red;
        out[at + 9] = green;
        out[at + 10] = blue;
        out[at + 11] = colourW;
        // The game's light value: block light in the low half, sky light in the high half, each 0 to 240.
        out[at + 12] = light & 0xFFFF;
        out[at + 13] = light >>> 16 & 0xFFFF;
        out[at + 14] = aspect;
        out[at + 15] = shapeW;
    }
}
