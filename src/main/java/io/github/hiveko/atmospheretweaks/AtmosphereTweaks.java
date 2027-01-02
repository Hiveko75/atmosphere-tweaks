package io.github.hiveko.atmospheretweaks;

import io.github.hiveko.atmospheretweaks.api.Parts;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * Atmosphere effects without Polytone. Dust and sandstorms in deserts, badlands and savannas: light in clear
 * weather, a storm in rain, stronger in thunder. Rain rings on water, rain and bubbles in the colour of their
 * biome, an animated End sky. Client-only. The grains that collide and the tumbleweeds are ordinary particles of
 * the game; the dust in the air, the haze and the rain rings are drawn by this mod. Five small mixins give the game's
 * rain drops and bubbles a grey picture and their colour as they are made; nothing hooks the particle engine. No
 * calls into AsyncParticles. The search for places where they start runs on the game's background threads
 * ({@link SpawnWork}), no threads of the mod's own. Every part is a setting of the mod; the only resource
 * pack inside it holds the settings for the mod Atmospherics, which reads them from resource packs.
 */
public final class AtmosphereTweaks implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("Atmosphere Tweaks");
    /** Present when the Atmosphere resource pack draws the same dust through Polytone. */
    private static final Identifier PACK_DUST = Identifier.parse("vf_atmosphere:polytone/custom_particles/storm_grain.json");

    private static final Identifier GRAIN = Identifier.parse("atmosphere-tweaks:dust");
    private static final Identifier DEAD_BUSH = Identifier.withDefaultNamespace("block/dead_bush");

    /** A resource pack inside the mod that holds Atmosphere's settings for the mod Atmospherics. Off at first. */
    static final String ATMOSPHERICS_PRESET = "atmosphere-tweaks:atmospherics_preset";

    record Frame(SpawnStore.Packet spawns, Benchmark.Sample sample) {}

    private static volatile Air air = Air.CALM_AIR;
    private static volatile Vec3 viewer = Vec3.ZERO;
    private static volatile boolean packsLoaded = true;
    /** Drawing failed once: dust, haze and rain rings stay off. */
    private static volatile boolean failed;

    private static final Settings settings = new Settings();
    private final SpawnWork work = new SpawnWork();
    private SpawnStore store = new SpawnStore();
    /** Counts the ticks in which the world ran: not paused and not held by /tick freeze. */
    private long ticks;
    private long background;
    private boolean missingWarned;
    private ClientLevel world;
    private volatile Frame frame;
    private boolean packDraws;
    private boolean atmosphericsClouds;
    private Benchmark benchmark;
    private boolean openSettings;

    /** The wind and storm strength of the current tick. */
    static Air air() {
        return air;
    }

    static Settings settings() {
        return settings;
    }

    /**
     * True while the mod Atmospherics is installed: it has its own sky, fog and haze for the same biomes, and two
     * of each are never wanted.
     */
    static boolean atmosphericsInstalled() {
        return FabricLoader.getInstance().isModLoaded("atmospherics");
    }

    private static final class Presentation {
        static final boolean LEGACY = detect();

        private static boolean detect() {
            if (!FabricLoader.getInstance().isModLoaded("presentation-tweaks")) return false;
            try {
                Class.forName("io.github.hiveko.presentationtweaks.sky.SunInRain", false, AtmosphereTweaks.class.getClassLoader());
                LOG.info("An older Presentation Tweaks is installed: the haze ring, black rain and the sun in the rain are left to it");
                return true;
            } catch (ClassNotFoundException | LinkageError e) {
                return false;
            }
        }
    }

    /**
     * True beside a Presentation Tweaks from before 25 December 2026, which still draws the haze ring, colours the
     * rain of the pale garden and keeps the sun in the rain itself. The mod leaves those three to it then.
     */
    static boolean olderPresentationTweaks() {
        return Presentation.LEGACY;
    }

    static boolean failed() {
        // skipcq: JAVA-W1060
        return failed;
    }

    /** Where the own player stood at the current tick. */
    static Vec3 viewer() {
        return viewer;
    }

    @Override
    public void onInitializeClient() {
        settings.load();
        LOG.info("Atmosphere Tweaks 1.0.0, dust and sandstorms {}, AsyncParticles {}", settings.sandstorm ? "on" : "off",
            FabricLoader.getInstance().getModContainer("asyncparticles")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
        // The one resource pack inside the mod: Atmospherics takes its settings from resource packs only.
        FabricLoader.getInstance().getModContainer("atmosphere-tweaks").ifPresent(mod ->
            Compat.pack(mod, Identifier.parse(ATMOSPHERICS_PRESET), Component.translatable("config.atmosphere-tweaks.atmospherics_preset")));
        Compat.reloads(Identifier.parse("atmosphere-tweaks:settings"), manager -> {
            EndVeilRenderer.reload(manager);
            SkyHalo.tryAgain();
            HazeRenderer.RENDERER.reload(manager);
            RainRingRenderer.RENDERER.reload(manager);
            Sky.reload(manager);
            packsLoaded = true;
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
            literal("atmosphere-tweaks").executes(c -> {
                settings.load();
                // The file may have been changed by hand: work out again which parts are on.
                settingsChanged();
                c.getSource().sendFeedback(status());
                return 1;
            }).then(literal("on").executes(c -> {
                c.getSource().sendFeedback(turn(true));
                return 1;
            })).then(literal("off").executes(c -> {
                c.getSource().sendFeedback(turn(false));
                return 1;
            })).then(literal("settings").executes(c -> {
                // The chat screen closes after the command, so the settings screen opens on the next tick.
                openSettings = true;
                return 1;
            })).then(literal("test").executes(c -> {
                if (failed || packDraws) {
                    c.getSource().sendError(status());
                    return 0;
                }
                benchmark = new Benchmark();
                LOG.info("Atmosphere Tweaks test started");
                c.getSource().sendFeedback(Component.translatable("atmosphere-tweaks.test.start"));
                return 1;
            }))));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        Compat.frames(() -> frame);
    }

    /**
     * Draws the rain rings, the haze and the dust. Called at the end of the game's main stage of a frame: after water
     * and everything else that is see-through, also with the game's improved transparency, which draws those in a
     * pass of its own. That is where the resource pack's particles are drawn too.
     */
    public static void afterMainStage() {
        Scene scene = Compat.scene();
        // skipcq: JAVA-W1060
        if (scene == null || failed) return;
        if (drawsAfterShaderPack() && EndVeilRenderer.shaderPackInUse()) {
            keptScene = scene;
            Compat.keepFog();
            return;
        }
        draw(scene);
    }

    /**
     * The frame kept while an Iris shader pack is on. Iris builds its picture in targets of its own and writes the
     * finished one over the game's main target when the level is done, so what is drawn at the end of the main stage
     * would be gone. The draw waits for that moment instead (afterShaderPack).
     */
    private static Scene keptScene;

    /** The start of a level's frame: nothing is kept from a frame that did not end. */
    public static void levelFrameBegins() {
        keptScene = null;
    }

    /**
     * Just after an Iris shader pack's last pass: draws what afterMainStage kept, on the finished picture, with the
     * fog of the main stage. The depth of the world is still in the main target, so walls hide what is behind them.
     * The shader pack does not light or colour these draws; they look as they do without one.
     */
    public static void afterShaderPack() {
        Scene scene = keptScene;
        keptScene = null;
        // skipcq: JAVA-W1060
        if (scene == null || failed) return;
        Compat.withKeptFog(() -> draw(scene));
    }

    /** The end of a level's frame, after the clouds and the rain and before the hand, with the level's projection still set. */
    public static void levelEnds() {
        SkyHalo.draw();
    }

    /** True in the versions where the dust, the haze and the rain rings are drawn after an Iris shader pack's last pass. */
    public static boolean drawsAfterShaderPack() {
        return Compat.AFTER_SHADER_PACK;
    }

    private static void draw(Scene scene) {
        try {
            SpawnStore.Packet spawns = scene.frame().spawns;
            if (spawns != null) {
                if (spawns.hasRings()) RainRingRenderer.draw(scene, spawns);
                if (spawns.hasHaze()) HazeRenderer.draw(scene, spawns);
                if (spawns.hasDust()) DustRenderer.draw(scene, spawns);
            }
            if (scene.frame().sample != null) scene.frame().sample.frame(System.nanoTime());
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            packsLoaded = true;   // without rings the rain drops on water come back
            LOG.error("Drawing the dust, the haze or the rain rings failed. They are off until the game is restarted", e);
        }
    }

    /** Works out again which effects are on: after resource packs were loaded and after a setting changed. */
    static void settingsChanged() {
        packsLoaded = true;
        HazeRing.settingsChanged();
        SkyHalo.tryAgain();
    }

    private Component status() {
        if (failed) return Component.translatable("atmosphere-tweaks.dust.failed");
        if (packDraws) return Component.translatable("atmosphere-tweaks.dust.pack");
        // "Dust and sandstorms: ON", with the game's own words for on and off.
        return Component.translatable("options.generic_value", Component.translatable("config.atmosphere-tweaks.sandstorm"),
            Component.translatable(settings.sandstorm ? "options.on" : "options.off"));
    }

    private Component turn(boolean on) {
        if (benchmark != null) {
            // During a test, on and off only end the test.
            benchmark = null;
            LOG.info("Atmosphere Tweaks test ended early");
            return status();
        }
        settings.sandstorm = on;
        settings.save();
        return status();
    }

    private void tick(Minecraft client) {
        if (openSettings) {
            openSettings = false;
            Compat.open(new SettingsScreen(null));
        }
        ClientLevel level = client.level;
        if (level != world) changeWorld(client, level);
        boolean refresh = refreshEffects(level);
        // In a world only: before the first resource load has finished there is no particle atlas to ask.
        if (level != null) {
            Water.tick(client);
            SkyHalo.tick();
        }
        if (level == null || client.player == null || failed) {
            frame = null;
            return;
        }
        boolean paused = client.isPaused();
        if (paused && !refresh) return;
        if (benchmark != null && benchmark.done()) {
            for (String line : benchmark.results()) LOG.info("{}", line);
            Compat.tell(client.player, Component.translatable("atmosphere-tweaks.test.done"));
            benchmark = null;
        }
        updateFrame(client, level, paused);
    }

    private void changeWorld(Minecraft client, ClientLevel level) {
        world = level;
        benchmark = null;
        frame = null;
        store = new SpawnStore();
        work.reset();
        Sky.forget();
        HazeRing.worldChanged();
        SkyHalo.worldChanged();
        BlackRain.worldChanged();
        Tumbleweed.worldChanged();
        // The buffers that keep the dust, the haze and the rings on the graphics card are made again when needed.
        DustRenderer.BUFFER.close();
        HazeRenderer.RENDERER.buffer.close();
        RainRingRenderer.RENDERER.buffer.close();
        // Never two storms at once: where the resource pack draws the dust with Polytone, this mod leaves it alone.
        packDraws = level != null && FabricLoader.getInstance().isModLoaded("polytone")
            && client.getResourceManager().getResource(PACK_DUST).isPresent();
        packsLoaded = true;
        if (packDraws) LOG.info("The Atmosphere resource pack draws the dust and sandstorms through Polytone; the mod's dust stays off");
    }

    private boolean refreshEffects(ClientLevel level) {
        boolean refresh = packsLoaded;
        if (refresh) {
            packsLoaded = false;
            Water.refresh(packDraws);
        }
        // Atmospherics can change its cloud setting without a resource reload or a change to our settings.
        boolean otherClouds = level != null && !packDraws && (settings.softClouds || settings.cloudLight)
            && AtmosphericsCompat.cloudsEnabled();
        if (refresh || otherClouds != atmosphericsClouds) {
            atmosphericsClouds = otherClouds;
            boolean sky = configureClouds(otherClouds);
            if (refresh) {
                SkyBand.set(sky);
                Stars.set(sky);
            }
        }
        return refresh;
    }

    private boolean configureClouds(boolean otherClouds) {
        boolean clouds = !packDraws && !otherClouds;
        boolean light = settings.cloudLight && clouds;
        Clouds.set(settings.softClouds && clouds, light);
        boolean atmospherics = atmosphericsInstalled();
        boolean sky = settings.skyAndFog && !packDraws && !atmospherics;
        // Even unlit soft clouds need the biome opacity when Atmospherics replaces their alpha.
        Sky.choose(sky, Clouds.inUse(), light || atmospherics);
        return sky;
    }

    private SpawnWork.HazeKinds hazeKinds() {
        // Not where the resource pack draws all this through Polytone, and no haze beside Atmospherics' own. Another
        // mod may leave a kind out for now (api.Parts), for example while a shader pack has its own haze.
        return packDraws || atmosphericsInstalled() || !HazeRenderer.RENDERER.ready() ? NO_HAZE
            : new SpawnWork.HazeKinds(settings.netherHaze && !Parts.leftOut(Parts.NETHER_HAZE),
                settings.endHaze && !Parts.leftOut(Parts.END_HAZE),
                settings.overworldHaze && !Parts.leftOut(Parts.OVERWORLD_HAZE));
    }

    private void updateFrame(Minecraft client, ClientLevel level, boolean paused) {
        boolean on = !packDraws && (benchmark != null ? benchmark.dust() : settings.sandstorm);
        // While /tick freeze holds the world, the game's rain and particles stand still; so does all this. The count of
        // ticks stands, nothing starts, and a finished search waits. /tick step lets single ticks through.
        boolean runs = !paused && level.tickRateManager().runsNormally();
        long begin = System.nanoTime();
        if (runs) ticks++;
        Air now = Air.at(level.getGameTime(), level.getRainLevel(1f), level.getThunderLevel(1f));
        air = now;
        viewer = client.player.position();
        SpawnWork.HazeKinds haze = hazeKinds();
        SpawnStore.Packet spawns = packDraws ? null : spawns(client, level, now, on, haze, runs);
        if (benchmark != null && !runs) benchmark.hold();
        Benchmark.Sample sample = benchmark == null || !runs ? null
            : benchmark.record(System.nanoTime() - begin, background, spawns == null ? 0 : spawns.open().count() + spawns.sheltered().count());
        frame = spawns == null && sample == null ? null : new Frame(spawns, sample);
    }

    private static final SpawnWork.HazeKinds NO_HAZE = new SpawnWork.HazeKinds(false, false, false);

    /**
     * What there is to draw in this tick, or null. While the world is held (runs is false) that is what was there
     * before, at the same moment of its flight.
     */
    private SpawnStore.Packet spawns(Minecraft client, ClientLevel level, Air now, boolean dust, SpawnWork.HazeKinds haze, boolean runs) {
        // What is switched off is gone at once. Grains already handed to the game's particle engine run out by themselves.
        if (!dust) {
            store.open.clear();
            store.sheltered.clear();
        }
        store.retainHaze(haze);
        boolean rings = Water.rainRings();
        if (!rings) store.rings.clear();
        work.checkSettings(dust, haze, rings, settings.groundGrains, settings.stormGrains, settings.floatingDust);
        if (runs) advance(client, level, now, dust, haze, rings);
        SpawnStore.Packet packet = store.packet(ticks);
        return packet.isEmpty() ? null : packet;
    }

    /**
     * A tick's share of the work: takes what the background search has found, makes the game's particles from it,
     * hands the rest to the store, and starts the next search.
     */
    private void advance(Minecraft client, ClientLevel level, Air now, boolean dust, SpawnWork.HazeKinds haze, boolean allowRings) {
        SpawnWork.Result result = work.take();
        background = result == null ? 0 : result.nanos;
        if (result != null) accept(client, level, result, dust, haze, allowRings);
        boolean rings = allowRings && now.storm() > 0;
        if ((dust || haze.any() || rings) && work.free(ticks, rings)) {
            LocalPlayer player = client.player;
            Vec3 eye = Compat.place(Compat.camera());
            // Only while no search runs: the places in a result are relative to the store's block.
            store.follow(Mth.floor(eye.x), Mth.floor(eye.y), Mth.floor(eye.z), ticks);
            work.start(new SpawnWork.Look(level, now, ticks, dust, haze, rings, settings.groundGrains, settings.stormGrains,
                settings.floatingDust, player.position(), player.getBlockX(), player.getBlockY(), player.getBlockZ(),
                player.getDeltaMovement(), player.onGround(), eye, store.x, store.y, store.z, client.options.particles().get(),
                now.thunder() > 0.5f, client.getSoundManager().getSoundEvent(GroundEmitter.SOFT_WIND) != null
                    && client.getSoundManager().getSoundEvent(GroundEmitter.STRONG_WIND) != null));
        }
    }

    private void accept(Minecraft client, ClientLevel level, SpawnWork.Result result, boolean dust,
                        SpawnWork.HazeKinds haze, boolean allowRings) {
        if (dust && (!result.starts.isEmpty() || !result.sounds.isEmpty())) {
            SpawnWork.Pictures pictures = pictures(client);
            if (pictures != null) SpawnWork.apply(client, level, result, pictures);
        }
        float born = store.time(result.tick);
        if (dust) {
            store.open.add(result.open, born);
            store.sheltered.add(result.sheltered, born);
            if (result.near) store.updateHeights(result.heights, result.bands, result.heightBase, result.heightX, result.heightZ);
        }
        if (haze.any()) {
            store.deep.add(result.deep, born);
            store.haze.add(result.haze, born);
            store.mist.add(result.mist, born);
        }
        if (allowRings) store.rings.add(result.rings, born);
    }

    /** The pictures for new particles from the game's atlases, or null while the atlas lacks the mod's. */
    private SpawnWork.Pictures pictures(Minecraft client) {
        TextureAtlas atlas = Compat.particlePictures();
        TextureAtlasSprite grain = atlas.getSprite(GRAIN);
        if (grain == Compat.missing(atlas)) {
            if (!missingWarned) LOG.warn("Particle texture {} is missing: no grains", GRAIN);
            missingWarned = true;
            return null;
        }
        return new SpawnWork.Pictures(grain, Compat.blockPictures().getSprite(DEAD_BUSH));
    }
}
