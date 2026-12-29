package io.github.hiveko.atmospheretweaks;

import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.phys.Vec3;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Part of TestStorm: what goes to the graphics card. For 26.3 and newer, where the card can be stood in for. */
final class Sending {
    private Sending() {}

    /** A buffer that only remembers what was sent to it. */
    private static final class Card implements com.mojang.renderpearl.api.buffers.GpuBuffer {
        final java.nio.ByteBuffer bytes;
        final int usage;
        boolean closed;

        Card(int usage, long size) {
            this.usage = usage;
            bytes = java.nio.ByteBuffer.allocate((int) size).order(java.nio.ByteOrder.nativeOrder());
        }

        @Override public long size() { return bytes.capacity(); }
        @Override public int usage() { return usage; }
        @Override public boolean isClosed() { return closed; }
        @Override public void close() { closed = true; }
        @Override public com.mojang.renderpearl.api.buffers.GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * What goes to the graphics card: after every drawing the buffer holds what the store holds, over 400 ticks of a
     * storm with walking, a flight that changes the reference block, and pictures left out; and how much is sent.
     */
    static void check(TestWorld.Level world) throws Exception {
        var slots = java.util.Arrays.asList("colour", null, "mask");
        assert Attachments.match(slots, new ArrayList<>(slots));
        assert !Attachments.match(slots, List.of("colour", "mask"));
        assert !Attachments.match(slots, java.util.Arrays.asList("colour", "mask", null));
        List<Card> cards = new ArrayList<>();
        long[] sent = {0, 0};
        var device = (com.mojang.renderpearl.api.device.GpuDevice) java.lang.reflect.Proxy.newProxyInstance(Sending.class.getClassLoader(),
            new Class<?>[]{com.mojang.renderpearl.api.device.GpuDevice.class}, (proxy, method, a) -> {
                if (!method.getName().equals("createBuffer")) throw new UnsupportedOperationException(method.getName());
                cards.add(new Card((int) a[1], (long) a[2]));
                return cards.getLast();
            });
        var encoder = (com.mojang.renderpearl.api.commands.CommandEncoder) java.lang.reflect.Proxy.newProxyInstance(Sending.class.getClassLoader(),
            new Class<?>[]{com.mojang.renderpearl.api.commands.CommandEncoder.class}, (proxy, method, a) -> {
                if (!method.getName().equals("writeToBuffer")) throw new UnsupportedOperationException(method.getName());
                var slice = (com.mojang.renderpearl.api.buffers.GpuBufferSlice) a[0];
                var data = (java.nio.ByteBuffer) a[1];
                Card card = (Card) slice.buffer();
                assert data.isDirect() && data.remaining() == slice.length() && slice.offset() % 16 == 0;
                assert (card.usage & com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST) != 0;
                sent[0] += data.remaining();
                sent[1]++;
                card.bytes.put((int) slice.offset(), data, data.position(), data.remaining());
                return null;
            });
        Field field = com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredField("DEVICE");
        field.setAccessible(true);
        Object before = field.get(null);
        field.set(null, device);
        try {
            SpawnStore store = new SpawnStore();
            SpawnWork work = new SpawnWork(Runnable::run);
            Air air = Air.at(5000, 1, 1);
            long steady = 0, writes = 0;
            for (int tick = 0; tick < 400; tick++) {
                double x = tick < 300 ? 3.5 - tick * 0.1 : -26.5 - (tick - 300) * 8;   // walking, then very fast
                Vec3 at = new Vec3(x, 69, -7.5);
                SpawnWork.Result result = work.take();
                if (result != null) {
                    assert result.tick == tick - 1;
                    float born = store.time(result.tick);
                    store.open.add(result.open, born);
                    store.sheltered.add(result.sheltered, born);
                    store.updateHeights(result.heights, result.bands, result.heightBase, result.heightX, result.heightZ);
                }
                fillRings(store, tick);
                store.follow((int) Math.floor(at.x), 70, -8, tick);
                work.start(new SpawnWork.Look(world, air, tick, true, new SpawnWork.HazeKinds(false, false, false), false, 1, 1, 1, at, (int) Math.floor(at.x), 69, -8,
                    Vec3.ZERO, true, at.add(0, 1.6, 0), store.x, store.y, store.z, ParticleStatus.ALL, true, true));
                if (tick % 7 == 3) continue;   // a tick without a picture
                java.util.Arrays.fill(sent, 0);
                DustRenderer.send(encoder, store);
                if (tick > 150 && tick < 300) {
                    steady += sent[0];
                    writes += sent[1];
                }
                HazeRenderer.RENDERER.buffer.send(encoder, store, store.deep, store.haze, store.mist);
                RainRingRenderer.RENDERER.buffer.send(encoder, store, store.rings);
                verifyUploads(store, tick);
                long again = sent[0];
                DustRenderer.send(encoder, store);
                HazeRenderer.RENDERER.buffer.send(encoder, store, store.deep, store.haze, store.mist);
                RainRingRenderer.RENDERER.buffer.send(encoder, store, store.rings);
                assert sent[0] == again : "a second picture of the same tick sends nothing";
            }
            assert store.version > 0 : "the flight changed the reference block";
            assert cards.size() == 3 && DustRenderer.BUFFER.data().size() == DustRenderer.BUFFER.texels * 16L;
            System.out.printf("Sent to the graphics card a tick: %.1f KB in %.1f pieces (everything: %.0f KB)%n",
                steady / 149.0 / 1024, writes / 149.0, DustRenderer.BUFFER.data().size() / 1024.0);
            DustRenderer.BUFFER.close();
            HazeRenderer.RENDERER.buffer.close();
            RainRingRenderer.RENDERER.buffer.close();
            for (Card card : cards) assert card.closed;
        } finally {
            field.set(null, before);
        }
    }

    private static void fillRings(SpawnStore store, int tick) {
        // Puffs and rings, as many as fill their rings within the test.
        for (SpawnStore.Ring ring : new SpawnStore.Ring[]{store.deep, store.haze, store.mist, store.rings}) {
            SpawnStore.Batch batch = new SpawnStore.Batch();
            for (int i = 0; i < 40; i++) {
                int o = batch.next();
                for (int k = 0; k < SpawnStore.RECORD; k++) batch.data[o + k] = tick * 40 + i + k / 16f;
                batch.data[o + ring.life] = 120;
            }
            ring.add(batch, store.time(tick));
        }
    }

    private static void verifyUploads(SpawnStore store, int tick) {
        same(DustRenderer.BUFFER, 0, store.open);
        same(DustRenderer.BUFFER, 1, store.sheltered);
        same(HazeRenderer.RENDERER.buffer, 0, store.deep);
        same(HazeRenderer.RENDERER.buffer, 1, store.haze);
        same(HazeRenderer.RENDERER.buffer, 2, store.mist);
        same(RainRingRenderer.RENDERER.buffer, 0, store.rings);
        for (int i = 0; i < store.heights.length; i++) {
            assert ((Card) DustRenderer.BUFFER.data()).bytes.getInt(DustRenderer.HEIGHTS_BASE * 16 + i * 4) == store.heights[i] : tick + ": height " + i;
        }
    }

    private static void same(SpawnBuffer buffer, int kind, SpawnStore.Ring ring) {
        Card card = (Card) buffer.data();
        int base = buffer.base(kind);
        for (long i = ring.first; i < ring.next; i++) {
            int at = (int) (i % ring.limit) * SpawnStore.RECORD;
            for (int k = 0; k < SpawnStore.RECORD; k++) {
                assert card.bytes.getInt(base * 16 + (at + k) * 4) == Float.floatToRawIntBits(ring.data[at + k]) : i + " " + k;
            }
        }
    }
}
