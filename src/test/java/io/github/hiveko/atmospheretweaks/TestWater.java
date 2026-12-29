package io.github.hiveko.atmospheretweaks;

import net.minecraft.resources.Identifier;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks of "Rain look" and "Water-coloured bubbles" without the game running: the settings, the files, and the
 * places in the game's code that the hooks name.
 */
public final class TestWater {
    public static void main(String[] args) throws Exception {
        if (!TestWater.class.desiredAssertionStatus()) throw new AssertionError("Run TestWater with -ea");
        // The four parts that used to be resource packs are settings, on at first.
        testSettingsFile();
        Settings fresh = new Settings();
        assert fresh.skyAndFog && fresh.endVeil && fresh.rainLook && fresh.bubbles;

        // The rain picture: exchanged only for the game's rain, only while the setting is on, never where the
        // Atmosphere resource pack draws through Polytone.
        Identifier rain = Identifier.withDefaultNamespace("textures/environment/rain.png");
        Identifier snow = Identifier.withDefaultNamespace("textures/environment/snow.png");
        Settings settings = AtmosphereTweaks.settings();
        settings.rainLook = true;
        Water.refresh(false);
        assert Water.streaks(rain).equals(Identifier.parse("atmosphere-tweaks:textures/environment/rain.png"));
        assert Water.streaks(snow) == snow;
        Water.refresh(true);
        assert Water.streaks(rain) == rain;
        settings.rainLook = false;
        Water.refresh(false);
        assert Water.streaks(rain) == rain && Water.streaks(snow) == snow;
        settings.rainLook = true;
        System.out.println("The rain picture is exchanged for the game's rain only, with the setting on and no Polytone pack");

        // Without the grey pictures (no atlas here) the game's own pop pictures stay, with the setting on or off.
        for (boolean on : new boolean[]{true, false}) {
            settings.bubbles = on;
            Water.refresh(false);
            assert Water.pops(null) == null;
        }
        settings.bubbles = true;

        // A popping bubble runs through the five pictures as the game's own list does, and never past the last.
        for (int lifetime = 1; lifetime <= 8; lifetime++) {
            for (int age = 0; age <= lifetime; age++) {
                int index = Water.Frames.index(age, lifetime, Water.POPS);
                assert index == age * (Water.POPS - 1) / lifetime && index >= 0 && index < Water.POPS;
            }
            assert Water.Frames.index(0, lifetime, Water.POPS) == 0;
            assert Water.Frames.index(lifetime, lifetime, Water.POPS) == Water.POPS - 1;
        }

        // Bubble colour: six tenths water colour, the rest white.
        float[] plain = Water.bubble(0x3F76E4);
        assert Math.abs(plain[0] - (0x3F / 255f * 0.6f + 0.4f)) < 1e-6 && Math.abs(plain[1] - (0x76 / 255f * 0.6f + 0.4f)) < 1e-6
            && Math.abs(plain[2] - (0xE4 / 255f * 0.6f + 0.4f)) < 1e-6;
        assert Water.bubble(0xFFFFFF)[0] == 1f && Math.abs(Water.bubble(0)[2] - 0.4f) < 1e-6;

        // The files: under the mod's own name, in the folders the game reads without a resource pack being chosen.
        Path assets = Path.of("src/main/resources/assets");
        assert Files.isRegularFile(assets.resolve("atmosphere-tweaks/textures/environment/rain.png"));
        assert Files.readString(assets.resolve("atmosphere-tweaks/textures/environment/rain.png.mcmeta")).replaceAll("\\s", "")
            .equals("{\"texture\":{\"blur\":true}}");
        for (int i = 0; i < Water.DROPS; i++) assert Files.isRegularFile(assets.resolve("atmosphere-tweaks/textures/particle/rain_" + i + ".png"));
        for (int i = 0; i < Water.POPS; i++) assert Files.isRegularFile(assets.resolve("atmosphere-tweaks/textures/particle/bubble_pop_" + i + ".png"));
        assert Files.isRegularFile(assets.resolve("atmosphere-tweaks/textures/particle/bubble.png"));
        assert Files.isRegularFile(assets.resolve("atmosphere-tweaks/atmosphere/haze.json"));
        // Nothing of the mod replaces a file of the game, and the only pack inside it is the one for Atmospherics.
        assert !Files.exists(assets.resolve("minecraft"));
        try (var packs = Files.list(Path.of("src/main/resources/resourcepacks"))) {
            assert packs.map(p -> p.getFileName().toString()).toList().equals(List.of("atmospherics_preset"));
        }
        // The game reads texts, and so a pack's description, only once it knows its version and its registries.
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        try (var in = Files.newBufferedReader(Path.of("src/main/resources/resourcepacks/atmospherics_preset/pack.mcmeta"))) {
            assert GameSide.fits(com.google.gson.JsonParser.parseReader(in).getAsJsonObject()) : "the pack for Atmospherics is not for this version";
        }
        System.out.println("Rain and bubble pictures lie under the mod's own name; one resource pack is left, for Atmospherics");

        // The game's code at the places the hooks name.
        List<String> asked = new ArrayList<>();
        calls(GameSide.RAIN_CLASS, GameSide.RAIN[0],
            GameSide.RAIN[1], GameSide.RAIN[2], GameSide.RAIN[3], asked);
        assert asked.equals(List.of("RAIN_LOCATION", "SNOW_LOCATION")) : asked;
        String pops = "(Lnet/minecraft/client/particle/SpriteSet;)V";
        assert calls("net/minecraft/client/particle/BubblePopParticle", "<init>",
            "net/minecraft/client/particle/BubblePopParticle", "setSpriteFromAge", pops, null) == 1;
        assert calls("net/minecraft/client/particle/BubblePopParticle", "tick",
            "net/minecraft/client/particle/BubblePopParticle", "setSpriteFromAge", pops, null) == 1;
        assert declares(GameSide.PARTICLE_WITH_PICTURE, "setSprite",
            "(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V");
        assert Identifier.withDefaultNamespace("textures/environment/rain.png").equals(Water.GAME_STREAKS);
        assert constant(GameSide.RAIN_CLASS, "textures/environment/rain.png");
        System.out.println("The game asks for its rain and snow pictures once each per frame; a popping bubble picks its picture in two places");
    }

    /**
     * Counts the calls of one method inside one method of a class of the game. With fields, also lists the
     * static field read just before each call (the name the game hands over).
     */
    private static int calls(String type, String method, String owner, String name, String descriptor, List<String> fields) throws Exception {
        int[] count = {0};
        try (var in = TestWater.class.getClassLoader().getResourceAsStream(type + ".class")) {
            assert in != null : type;
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String n, String d, String signature, String[] exceptions) {
                    if (!n.equals(method)) return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        private String last;

                        @Override public void visitFieldInsn(int opcode, String o, String field, String fd) {
                            if (opcode == Opcodes.GETSTATIC) last = field;
                        }

                        @Override public void visitMethodInsn(int opcode, String o, String called, String cd, boolean itf) {
                            if (o.equals(owner) && called.equals(name) && cd.equals(descriptor)) {
                                count[0]++;
                                if (fields != null) fields.add(last);
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return count[0];
    }

    private static boolean declares(String type, String method, String descriptor) throws Exception {
        boolean[] found = {false};
        try (var in = TestWater.class.getClassLoader().getResourceAsStream(type + ".class")) {
            assert in != null : type;
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String n, String d, String signature, String[] exceptions) {
                    if (n.equals(method) && d.equals(descriptor)) found[0] = true;
                    return null;
                }
            }, ClassReader.SKIP_CODE);
        }
        return found[0];
    }

    /** True when some method of the class loads this text. */
    private static boolean constant(String type, String text) throws Exception {
        boolean[] found = {false};
        try (var in = TestWater.class.getClassLoader().getResourceAsStream(type + ".class")) {
            assert in != null : type;
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String n, String d, String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitLdcInsn(Object value) {
                            if (text.equals(value)) found[0] = true;
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return found[0];
    }

    /** The settings file from before the mod's new name: taken over when it is the only one, else left alone. */
    private static void testSettingsFile() throws Exception {
        Path folder = Files.createTempDirectory("atmosphere-tweaks-test"), now = folder.resolve("atmosphere-tweaks.properties"), old = folder.resolve("atmosphere.properties");
        assert Settings.inFolder(folder).equals(now) && Files.notExists(now) : "nothing there";
        Files.writeString(old, "sandstorm=false");
        assert Settings.inFolder(folder).equals(now) && Files.readString(now).equals("sandstorm=false") && Files.notExists(old) : "taken over";
        Files.writeString(old, "sandstorm=true");
        assert Settings.inFolder(folder).equals(now) && Files.readString(now).equals("sandstorm=false") && Files.exists(old) : "the new one counts";
        for (Path file : new Path[] {old, now, folder}) Files.delete(file);
    }
}
