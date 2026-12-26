package vf.atmosphere;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Looks for the places where dust, grains, tumbleweeds, wind sounds and rain rings start, on one of the game's
 * background threads. The client thread hands over what it knows about the player and the weather, goes on, and
 * takes the result on the next tick: plain numbers, from which it makes the game's particles. So the search costs
 * the client thread nothing, and new dust appears one tick later than it would otherwise.
 *
 * <p>The search only reads the world. The game may change it meanwhile; a reading that fails because of that
 * is dropped together with that tick's new dust. Should readings keep failing, the work moves to the client thread.
 */
final class StormWork {
    /** What the search needs, as it was on the tick that started it. Never changed after it is made. */
    record Look(ClientLevel level, Air air, long tick, boolean dust, boolean rings, float groundGrains, float stormGrains,
                float floatingDust, Vec3 player, int blockX, int blockY, int blockZ, Vec3 motion, boolean onGround,
                Vec3 eye, int storeX, int storeY, int storeZ, ParticleStatus amount, boolean bushes, boolean windSounds) {}

    /** The pictures of the particles that are made from a result. */
    record Pictures(TextureAtlasSprite grain, TextureAtlasSprite bush, TextureAtlasSprite[] ring) {}

    enum Kind { GROUND, STORM, TUMBLEWEED, RING }

    /** A particle to be made: its kind, place, speed, colour, the light where it starts, and a storm grain's flight. */
    record Start(Kind kind, double x, double y, double z, double xd, double yd, double zd,
                 float red, float green, float blue, int light, float flight) {}

    record Sound(double x, double y, double z, SoundEvent event, SoundSource source, float volume) {}

    static final class Result {
        final List<Start> starts = new ArrayList<>();
        final List<Sound> sounds = new ArrayList<>();
        /** New spawns of the dust in the air, as {@link DustStore} keeps them, relative to the store's block. */
        float[] open = new float[64 * DustStore.RECORD], sheltered = new float[64 * DustStore.RECORD];
        int openCount, shelteredCount;
        /** The height map where a row of chunks of it changed, otherwise null. */
        int[] heights;
        int bands, heightBase;
        /** Whether a biome where dust blows is near. */
        boolean near;
        long nanos;
    }

    /** What one world's search keeps from tick to tick. Only one search runs at a time. */
    private static final class Search {
        final Heights heights = new Heights();
        final GroundEmitter ground = new GroundEmitter(heights);
        final AirDust air = new AirDust(heights);

        Result run(Look look) {
            long begin = System.nanoTime();
            Result result = new Result();
            result.near = look.dust && ground.dustNear(look);
            if (result.near) {
                heights.update(look.level, (int) Math.floor(look.eye.x), (int) Math.floor(look.eye.y), (int) Math.floor(look.eye.z), look.tick);
                result.bands = heights.takeChanged();
                if (result.bands != 0) result.heights = heights.packed().clone();
                result.heightBase = heights.base();
            }
            ground.tick(look, result);
            if (result.near) air.tick(look, result);
            result.nanos = System.nanoTime() - begin;
            return result;
        }
    }

    /** After so many failures in a row the search stays on the client thread. */
    private static final int ENOUGH_FAILURES = 40;
    /** Far from every biome with dust, and without rain on water, the search runs once in so many ticks. */
    static final int REST_TICKS = 20;

    private final Executor executor;
    private Search search = new Search();
    private CompletableFuture<Result> running;
    private int failures;
    private boolean onClientThread;
    private long started, restUntil;

    StormWork() {
        this(null);
    }

    /** For the checks: with an executor of their own. */
    StormWork(Executor executor) {
        this.executor = executor;
    }

    /** Forgets everything, also a search that is still running. For another world, or when nothing is wanted. */
    void reset() {
        search = new Search();
        running = null;
        restUntil = 0;
        Heights.share(null);
    }

    /** The result of the last search, once. Null while it still runs, when there was none, and when it failed. */
    Result take() {
        if (running == null || !running.isDone()) return null;
        CompletableFuture<Result> done = running;
        running = null;
        try {
            Result result = done.join();
            failures = 0;
            restUntil = result.near ? 0 : started + REST_TICKS;
            // Here and not in the search: one that was still running for another world must not share its map.
            Heights.share(result.near ? search.heights : null);
            return result;
        } catch (RuntimeException e) {
            if (++failures == ENOUGH_FAILURES && !onClientThread) {
                onClientThread = true;
                Atmosphere.LOG.warn("Looking for places where dust starts kept failing in the background; it is done on the client thread from now on", e);
            }
            return null;
        }
    }

    /** May the next search start? Not while the last one runs: then this tick starts no dust. */
    boolean free(long tick, boolean rings) {
        return running == null && (rings || tick >= restUntil);
    }

    void start(Look look) {
        if (running != null) throw new IllegalStateException("a search is running");
        started = look.tick;
        Search search = this.search;
        if (onClientThread) {
            // A failure is kept like one in the background, so that it cannot stop the game's tick.
            running = CompletableFuture.supplyAsync(() -> search.run(look), Runnable::run);
        } else {
            running = CompletableFuture.supplyAsync(() -> search.run(look), executor != null ? executor : Util.backgroundExecutor());
        }
    }

    /** Makes the particles and plays the sounds of a result. Client thread. */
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
                case RING -> client.particleEngine.add(new RainRing(level, s.x, s.y, s.z, pictures.ring,
                    new float[]{s.red, s.green, s.blue}));
            }
        }
        for (Sound s : result.sounds) level.playLocalSound(s.x, s.y, s.z, s.event, s.source, s.volume, 1f, false);
    }
}
