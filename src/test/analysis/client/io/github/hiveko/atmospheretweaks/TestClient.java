package io.github.hiveko.atmospheretweaks;

import com.beash.atmospherics.AtmosphericsClient;
import java.lang.reflect.Field;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.Vec3;
import static org.mockito.Mockito.*;

/** Run the shared client tick against controlled mod settings, atlas changes and game time. */
public final class TestClient {
    private static Field field(String name) throws Exception {
        Field f = AtmosphereTweaks.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    public static void main(String[] args) throws Exception {
        TestWorld.create(Biomes.DESERT, TestWorld::desert);
        var mod = new AtmosphereTweaks();
        var client = mock(Minecraft.class);
        client.level = mock(ClientLevel.class, RETURNS_DEEP_STUBS);
        client.player = mock(LocalPlayer.class);
        when(client.player.position()).thenReturn(Vec3.ZERO);
        var loader = mock(FabricLoader.class);
        var game = mock(ModContainer.class, RETURNS_DEEP_STUBS);
        when(game.getMetadata().getVersion().getFriendlyString()).thenReturn("26.2");
        when(loader.getModContainer("minecraft")).thenReturn(Optional.of(game));
        when(loader.isModLoaded("atmospherics")).thenReturn(true);
        var atlas = mock(TextureAtlas.class);
        var sprite = mock(TextureAtlasSprite.class);
        var missing = mock(TextureAtlasSprite.class);
        when(atlas.getSprite(any())).thenReturn(sprite);
        var settings = AtmosphereTweaks.settings();
        settings.skyAndFog = false;
        settings.sandstorm = false;
        settings.rainRings = false;
        Water.refresh(false);
        var tick = AtmosphereTweaks.class.getDeclaredMethod("tick", Minecraft.class);
        tick.setAccessible(true);
        try (var fabric = mockStatic(FabricLoader.class); var compat = mockStatic(Compat.class)) {
            fabric.when(FabricLoader::getInstance).thenReturn(loader);
            compat.when(Compat::particlePictures).thenReturn(atlas);
            compat.when(() -> Compat.missing(atlas)).thenReturn(missing);
            assert !AtmosphereTweaks.olderPresentationTweaks();
            assert !EndVeilRenderer.shaderPackInUse();
            tick.invoke(mod, client);
            assert Clouds.inUse() && Water.pops(null) != null;
            var original = Water.pops(null);
            var previous = AtmosphericsClient.getConfig();
            AtmosphericsClient.clouds(true);
            assert !previous.clouds.enabled && AtmosphericsClient.getConfig().clouds.enabled;
            tick.invoke(mod, client);
            assert !Clouds.inUse() && Water.pops(null) == original;
            AtmosphericsClient.clouds(false);
            tick.invoke(mod, client);
            assert Clouds.inUse();
            lensFlare(mod, tick, client);

            for (boolean pack : new boolean[]{true, false}) {
                field("packDraws").setBoolean(mod, pack);
                for (boolean soft : new boolean[]{false, true}) {
                    for (boolean light : new boolean[]{false, true}) {
                        settings.softClouds = soft;
                        settings.cloudLight = light;
                        field("packsLoaded").setBoolean(null, true);
                        tick.invoke(mod, client);
                        assert Clouds.inUse() == (!pack && (soft || light));
                    }
                }
            }

            long before = field("ticks").getLong(mod);
            when(client.isPaused()).thenReturn(true);
            tick.invoke(mod, client);
            field("packsLoaded").setBoolean(null, true);
            tick.invoke(mod, client);
            assert field("ticks").getLong(mod) == before;
            when(client.isPaused()).thenReturn(false);
            when(client.level.tickRateManager().runsNormally()).thenReturn(true);
            when(loader.isModLoaded("atmospherics")).thenReturn(false);
            tick.invoke(mod, client);
            assert field("ticks").getLong(mod) == before + 1;

            when(atlas.getSprite(any())).thenReturn(missing);
            Water.tick(client);
            assert Water.pops(null) == null;
            Water.tick(client);
            assert Water.pops(null) == null;
            compat.when(() -> Compat.collide(any(), any(), eq(client.level), anyDouble()))
                .thenAnswer(call -> call.getArgument(0));
            calmBush(client.level, sprite);
            acceptResults(mod, client);
            AtmosphericsClient.failReads(true);
            assert !AtmosphericsCompat.cloudsEnabled() && !AtmosphericsCompat.lensFlareOn();
            AtmosphericsClient.failReads(false);
            AtmosphericsClient.clouds(true);
            assert !AtmosphericsCompat.cloudsEnabled() : "broken accessor should stay disabled";
        }
    }

    /** The halo follows Atmospherics' lens flare from one tick to the next, and the mod's own switch. */
    private static void lensFlare(AtmosphereTweaks mod, java.lang.reflect.Method tick, Minecraft client) throws Exception {
        var settings = AtmosphereTweaks.settings();
        for (boolean own : new boolean[]{true, false, true}) {
            settings.sunMoonHalo = own;
            for (boolean flare : new boolean[]{false, true, false}) {
                AtmosphericsClient.lensFlare(flare);
                tick.invoke(mod, client);
                assert SkyHalo.wanted() == (own && !flare) : own + " " + flare;
            }
        }
    }

    /** A calm spell fades a rolling bush and frees its place for the next storm. */
    private static void calmBush(ClientLevel level, TextureAtlasSprite sprite) {
        when(level.getBrightness(eq(net.minecraft.world.level.LightLayer.SKY), any())).thenReturn(15);
        when(level.getFluidState(any(net.minecraft.core.BlockPos.class)).isEmpty()).thenReturn(true);
        var bush = new Tumbleweed(level, 0, 70, 0, sprite);
        try {
            for (int tick = 0; tick < 19; tick++) bush.tick();
            assert Tumbleweed.near(0, 70, 0, level.getGameTime());
            bush.tick();
            assert !Tumbleweed.near(0, 70, 0, level.getGameTime());
        } finally {
            Tumbleweed.worldChanged();
        }
    }

    private static void acceptResults(AtmosphereTweaks mod, Minecraft client) throws Exception {
        var work = mock(SpawnWork.class);
        field("work").set(mod, work);
        var store = (SpawnStore) field("store").get(mod);
        var advance = AtmosphereTweaks.class.getDeclaredMethod("advance", Minecraft.class, ClientLevel.class,
            Air.class, boolean.class, SpawnWork.HazeKinds.class, boolean.class);
        advance.setAccessible(true);
        for (boolean dust : new boolean[]{false, true}) {
            for (boolean active : new boolean[]{false, true}) {
                var result = new SpawnWork.Result();
                result.near = active;
                result.heightBase = 48;
                result.rings.next();
                result.open.next();
                result.haze.next();
                when(work.take()).thenReturn(result);
                advance.invoke(mod, client, client.level, Air.CALM_AIR, dust,
                    new SpawnWork.HazeKinds(false, false, active), active);
                assert store.heightBase == (dust && active ? 48 : 0);
            }
        }
        assert store.open.count() == 2 && store.rings.count() == 2 && store.haze.count() == 2;
    }
}
