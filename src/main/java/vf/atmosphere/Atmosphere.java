package vf.atmosphere;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * Atmosphere effects without Polytone. Dust and sandstorms in deserts, badlands and savannas: light in clear
 * weather, a storm in rain, stronger in thunder. Rain rings on water, rain and bubbles in the colour of their
 * biome, an animated End sky. Client-only. The grains that collide, the tumbleweeds and the rain rings are
 * ordinary particles of the game; the dust in the air is drawn by this mod. Five small mixins give the game's
 * rain drops and bubbles a grey picture and their colour as they are made; nothing hooks the particle engine. No
 * calls into AsyncParticles. The search for places where dust starts runs on the game's background threads
 * ({@link StormWork}), no threads of the mod's own. Every part is a setting of the mod; the only resource
 * pack inside it holds the settings for the mod Atmospherics, which reads them from resource packs.
 */
public final class Atmosphere implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("Atmosphere");
    /** Present when the Atmosphere resource pack draws the same dust through Polytone. */
    private static final Identifier PACK_DUST = Identifier.parse("vf_atmosphere:polytone/custom_particles/storm_grain.json");

    private static final Identifier GRAIN = Identifier.parse("vf_atmosphere:dust");
    private static final Identifier DEAD_BUSH = Identifier.withDefaultNamespace("block/dead_bush");
    private static final Identifier[] RING = new Identifier[RainRing.FRAMES];

    static {
        for (int i = 0; i < RING.length; i++) RING[i] = Identifier.parse("vf_atmosphere:rain_ring_" + i);
    }

    /** A resource pack inside the mod that holds Atmosphere's settings for the mod Atmospherics. Off at first. */
    static final String ATMOSPHERICS_PRESET = "vf_atmosphere:atmospherics_preset";

    private record Frame(DustStore.Packet dust, Haze.Packet haze, Benchmark.Sample sample) {}

    private static final RenderStateDataKey<Frame> KEY = RenderStateDataKey.create(() -> "vf_atmosphere:dust");
    private static volatile Air air = Air.CALM;
    private static volatile Vec3 viewer = Vec3.ZERO;
    private static volatile boolean packsLoaded = true;

    private static final Settings settings = new Settings();
    private final StormWork work = new StormWork();
    private DustStore store = new DustStore();
    private final Haze haze = new Haze();
    /** Counts the ticks that were not paused. */
    private long ticks;
    private Vec3 lastPlace;
    private long background;
    private boolean missingWarned;
    private boolean hazing;
    private ClientLevel world;
    private volatile Frame frame;
    private volatile boolean failed;
    private boolean packDraws;
    private boolean drawing;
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

    private static Boolean olderPresentationTweaks;

    /**
     * True beside a Presentation Tweaks from before 25 December 2026, which still draws the haze ring, colours the
     * rain of the pale garden and keeps the sun in the rain itself. The mod leaves those three to it then.
     */
    static boolean olderPresentationTweaks() {
        Boolean known = olderPresentationTweaks;
        if (known == null) {
            boolean found = false;
            if (FabricLoader.getInstance().isModLoaded("presentation-tweaks")) {
                try {
                    Class.forName("io.github.hiveko.presentationtweaks.sky.SunInRain", false, Atmosphere.class.getClassLoader());
                    found = true;
                } catch (ClassNotFoundException | LinkageError e) {
                    found = false;
                }
            }
            if (found) LOG.info("An older Presentation Tweaks is installed: the haze ring, black rain and the sun in the rain are left to it");
            olderPresentationTweaks = known = found;
        }
        return known;
    }

    /** Where the own player stood at the current tick. */
    static Vec3 viewer() {
        return viewer;
    }

    @Override
    public void onInitializeClient() {
        settings.load();
        LOG.info("Atmosphere 0.1.0, dust and sandstorms {}, AsyncParticles {}", settings.sandstorm ? "on" : "off",
            FabricLoader.getInstance().getModContainer("asyncparticles")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
        // The one resource pack inside the mod: Atmospherics takes its settings from resource packs only.
        FabricLoader.getInstance().getModContainer("vf_atmosphere").ifPresent(mod ->
            pack(mod, ATMOSPHERICS_PRESET, "atmospherics_preset", PackActivationType.NORMAL));
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(Identifier.parse("vf_atmosphere:settings"),
            (ResourceManagerReloadListener) manager -> {
                EndVeilRenderer.reload(manager);
                HazeRenderer.reload(manager);
                Sky.reload(manager);
                packsLoaded = true;
            });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
            literal("atmosphere").executes(c -> {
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
                LOG.info("Atmosphere test started");
                c.getSource().sendFeedback(Component.translatable("vf_atmosphere.test.start"));
                return 1;
            }))));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        LevelExtractionEvents.END_EXTRACTION.register(ctx -> ((FabricRenderState) ctx.levelState()).setData(KEY, frame));
        LevelRenderEvents.AFTER_RENDER_PASS.register(ctx -> {
            Frame current = ((FabricRenderState) ctx.levelState()).getData(KEY);
            if (failed || current == null) return;
            try {
                if (current.haze != null) HazeRenderer.draw(ctx, current.haze);
                if (current.dust != null && !current.dust.isEmpty()) DustRenderer.draw(ctx, current.dust);
                if (current.sample != null) current.sample.frame(System.nanoTime());
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                LOG.error("Drawing the dust or the haze failed. Both are off until the game is restarted", e);
            }
        });
    }

    private static void pack(ModContainer mod, String id, String name, PackActivationType type) {
        ResourceLoader.registerBuiltinPack(Identifier.parse(id), mod,
            Component.translatable("config.vf_atmosphere." + name), type);
    }

    /** Works out again which effects are on: after resource packs were loaded and after a setting changed. */
    static void settingsChanged() {
        packsLoaded = true;
        HazeRing.settingsChanged();
    }

    private Component status() {
        if (failed) return Component.translatable("vf_atmosphere.dust.failed");
        if (packDraws) return Component.translatable("vf_atmosphere.dust.pack");
        // "Dust and sandstorms: ON", with the game's own words for on and off.
        return Component.translatable("options.generic_value", Component.translatable("config.vf_atmosphere.sandstorm"),
            Component.translatable(settings.sandstorm ? "options.on" : "options.off"));
    }

    private Component turn(boolean on) {
        if (benchmark != null) {
            // During a test, on and off only end the test.
            benchmark = null;
            LOG.info("Atmosphere test ended early");
            return status();
        }
        settings.sandstorm = on;
        settings.save();
        return status();
    }

    private void tick(Minecraft client) {
        if (openSettings) {
            openSettings = false;
            client.gui.setScreen(new SettingsScreen(null));
        }
        ClientLevel level = client.level;
        if (level != world) {
            world = level;
            benchmark = null;
            stop();
            lastPlace = null;
            haze.reset();
            hazing = false;
            // The buffers that keep a tick's dust and haze on the graphics card are made again when needed.
            DustRenderer.close();
            HazeRenderer.closeBuffers();
            // Never two storms at once: where the resource pack draws the dust with Polytone, this mod leaves it alone.
            packDraws = level != null && FabricLoader.getInstance().isModLoaded("polytone")
                && client.getResourceManager().getResource(PACK_DUST).isPresent();
            packsLoaded = true;
            if (packDraws) LOG.info("The Atmosphere resource pack draws the dust and sandstorms through Polytone; the mod's dust stays off");
        }
        if (packsLoaded) {
            packsLoaded = false;
            Water.refresh(packDraws);
            // Sky, fog and colours: not where the resource pack sets them through Polytone, and not beside Atmospherics.
            // The clouds: not where the resource pack replaces the game's cloud shaders for Polytone.
            Clouds.set(settings.softClouds && !packDraws, settings.cloudLight && !packDraws);
            boolean sky = settings.skyAndFog && !packDraws && !atmosphericsInstalled();
            Sky.choose(sky, Clouds.inUse(), settings.cloudLight && !packDraws);
            SkyBand.set(sky);
            Stars.set(sky);
        }
        // In a world only: before the first resource load has finished there is no particle atlas to ask.
        if (level != null) Water.tick(client);
        if (level == null || client.player == null || failed) {
            frame = null;
            return;
        }
        if (client.isPaused()) return;
        if (benchmark != null && benchmark.done()) {
            for (String line : benchmark.results()) LOG.info("{}", line);
            client.player.sendSystemMessage(Component.translatable("vf_atmosphere.test.done"));
            benchmark = null;
        }
        boolean on = !packDraws && (benchmark != null ? benchmark.dust() : settings.sandstorm);
        long begin = System.nanoTime();
        ticks++;
        DustStore.Packet dust = null;
        Air now = Air.at(level.getGameTime(), level.getRainLevel(1f), level.getThunderLevel(1f));
        air = now;
        viewer = client.player.position();
        if (!on && drawing) stop();
        drawing = on;
        if (!packDraws) dust = storm(client, level, now, on);
        // The haze: not where the resource pack draws it through Polytone, and not beside Atmospherics' own.
        Haze.Packet puffs = null;
        if (!packDraws && !atmosphericsInstalled() && HazeRenderer.ready()
                && (settings.netherHaze || settings.endHaze || settings.overworldHaze)) {
            puffs = haze.tick(client, level, settings);
            hazing = true;
        } else if (hazing) {
            haze.reset();
            hazing = false;
        }
        Benchmark.Sample sample = benchmark == null ? null
            : benchmark.record(System.nanoTime() - begin, background, dust == null ? 0 : dust.openCount() + dust.shelteredCount());
        frame = dust == null && puffs == null && sample == null ? null : new Frame(dust, puffs, sample);
    }

    /**
     * The storm's share of a tick: takes what the background search has found since the last tick, makes the game's
     * particles from it, and starts the next search. Returns the dust in the air to draw, or null when there is none.
     */
    private DustStore.Packet storm(Minecraft client, ClientLevel level, Air now, boolean dust) {
        LocalPlayer player = client.player;
        Vec3 place = player.position();
        Vec3 motion = lastPlace == null ? Vec3.ZERO : place.subtract(lastPlace);
        if (motion.lengthSqr() > 4096) motion = Vec3.ZERO;   // a teleport
        lastPlace = place;

        StormWork.Result result = work.take();
        background = result == null ? 0 : result.nanos;
        if (result != null) {
            if (!result.starts.isEmpty() || !result.sounds.isEmpty()) {
                StormWork.Pictures pictures = pictures(client);
                if (pictures != null) StormWork.apply(client, level, result, pictures);
            }
            if (dust) {
                store.open.add(result.open, result.openCount, store.time(ticks));
                store.sheltered.add(result.sheltered, result.shelteredCount, store.time(ticks));
                if (result.bands != 0) store.heights(result.heights, result.bands, result.heightBase);
            }
        }
        boolean rings = Water.rainRings() && now.storm() > 0;
        if ((dust || rings) && work.free(ticks, rings)) {
            Vec3 eye = client.gameRenderer.mainCamera().position();
            // Only while no search runs: the places in a result are relative to the store's block.
            store.follow(Mth.floor(eye.x), Mth.floor(eye.y), Mth.floor(eye.z), ticks);
            work.start(new StormWork.Look(level, now, ticks, dust, rings, settings.groundGrains, settings.stormGrains,
                settings.floatingDust, place, player.getBlockX(), player.getBlockY(), player.getBlockZ(), motion, player.onGround(),
                eye, store.x, store.y, store.z, client.options.particles().get(), now.thunder() > 0.5f,
                client.getSoundManager().getSoundEvent(GroundEmitter.SOFT_WIND) != null
                    && client.getSoundManager().getSoundEvent(GroundEmitter.STRONG_WIND) != null));
        }
        if (!dust) return null;
        DustStore.Packet packet = store.packet(ticks);
        return packet.isEmpty() ? null : packet;
    }

    /** The pictures for new particles from the game's atlases, or null while the atlas lacks the mod's. */
    private StormWork.Pictures pictures(Minecraft client) {
        TextureAtlas atlas = client.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES);
        TextureAtlasSprite grain = atlas.getSprite(GRAIN);
        TextureAtlasSprite[] ring = new TextureAtlasSprite[RainRing.FRAMES];
        for (int i = 0; i < ring.length; i++) ring[i] = atlas.getSprite(RING[i]);
        if (grain == atlas.missingSprite() || ring[0] == atlas.missingSprite()) {
            if (!missingWarned) LOG.warn("Particle textures {} or {} are missing: no grains and no rain rings", GRAIN, RING[0]);
            missingWarned = true;
            return null;
        }
        return new StormWork.Pictures(grain, client.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).getSprite(DEAD_BUSH), ring);
    }

    /** Drops the dust in the air. Grains already handed to the game's particle engine run out by themselves. */
    private void stop() {
        frame = null;
        drawing = false;
        store = new DustStore();
        work.reset();
    }
}
