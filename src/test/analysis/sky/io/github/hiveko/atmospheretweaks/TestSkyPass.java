package io.github.hiveko.atmospheretweaks;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.world.level.biome.Biomes;
import org.joml.Vector3f;
import static org.mockito.Mockito.*;

/** Drive the compiled handlers with the actual per-version signatures and a recording draw operation. */
public final class TestSkyPass {
    private static Method hook(Class<?> type, String suffix) {
        Method method = Arrays.stream(type.getDeclaredMethods())
            .filter(m -> m.getName().equals("atmosphereTweaks$" + suffix)).findFirst().orElseThrow();
        method.setAccessible(true);
        return method;
    }

    private static final class Selection implements LocalBooleanRef {
        boolean value;
        public void set(boolean flag) { value = flag; }
        public boolean get() { return value; }
    }

    private static final class Transform implements LocalRef<Object> {
        Object value;
        public void set(Object slice) { value = slice; }
        public Object get() { return value; }
    }

    public static void main(String[] args) throws Exception {
        TestWorld.create(Biomes.DESERT, TestWorld::desert);
        Class<?> type = Class.forName("io.github.hiveko.atmospheretweaks.mixin.SkyRendererMixin");
        Object mixin = mock(type, CALLS_REAL_METHODS);
        Method prepare = hook(type, "skyBandValues");
        Method select = hook(type, "skyBand");
        Method bind = hook(type, "bindBand");
        var vanilla = GameSide.skyDisc();
        var replacement = SkyBand.pipeline();
        Object game = mock(prepare.getReturnType());
        Object alternate = mock(prepare.getReturnType());
        Object uniforms = mock(prepare.getParameterTypes()[0], call -> {
            if (call.getMethod().getName().equals("writeTransform")) return alternate;
            return RETURNS_DEFAULTS.answer(call);
        });
        boolean compiled = select.getReturnType() != void.class;
        for (int mode = 0; mode < 3; mode++) {
            boolean active = mode != 0, broken = mode == 2;
            var band = new Transform();
            var chosen = new Selection();
            try (var sky = mockStatic(SkyBand.class)) {
                sky.when(SkyBand::offset).thenReturn(active ? new Vector3f(1, 0, 0) : null);
                sky.when(() -> SkyBand.selectOrVanilla(vanilla)).thenCallRealMethod();
                sky.when(() -> SkyBand.select(vanilla)).thenReturn(active ? replacement : vanilla);
                if (broken && !compiled) sky.when(() -> SkyBand.select(vanilla)).thenThrow(new LinkageError("shader"));
                sky.when(() -> SkyBand.transform(anyString(), any(), any(), anyBoolean())).thenCallRealMethod();

                Object[] values = new Object[prepare.getParameterCount()];
                values[0] = uniforms;
                values[values.length - 2] = (Operation<Object>) ignored -> game;
                values[values.length - 1] = band;
                assert prepare.invoke(mixin, values) == game;
                assert band.value == (active ? alternate : null);

                var pipelines = new ArrayList<Object>();
                Operation<Object> draw = params -> {
                    Object pipeline = params[compiled ? 0 : 1];
                    pipelines.add(pipeline);
                    if (broken && pipeline == replacement) throw new IllegalStateException("compile");
                    return null;
                };
                Object[] choice = new Object[select.getParameterCount()];
                choice[compiled ? 0 : 1] = vanilla;
                choice[choice.length - 2] = draw;
                choice[choice.length - 1] = chosen;
                select.invoke(mixin, choice);
                assert chosen.get() == (active && !broken);
                assert pipelines.size() == (compiled && broken ? 2 : 1);
                assert pipelines.getLast() == (chosen.get() ? replacement : vanilla);
                for (String name : new String[]{"DynamicTransforms", "Other"}) {
                    var sent = new ArrayList<Object>();
                    Operation<Void> write = params -> { sent.add(params[2]); return null; };
                    bind.invoke(mixin, null, name, game, write, band, chosen);
                    assert sent.size() == 1;
                    assert sent.getFirst() == (chosen.get() && name.equals("DynamicTransforms") ? alternate : game);
                }
            }
        }
    }
}
