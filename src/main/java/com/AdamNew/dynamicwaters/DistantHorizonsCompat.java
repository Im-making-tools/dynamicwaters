package com.AdamNew.dynamicwaters;

import java.lang.reflect.Field;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

public final class DistantHorizonsCompat {
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    private static final int NO_WATER = Integer.MIN_VALUE;
    private static final Object[] NONE = new Object[0];
    private static volatile boolean announced, broken;

    private static final class Last {
        int x = Integer.MIN_VALUE, z, cell;
        int[] water;
    }

    private static final ThreadLocal<Last> LAST = ThreadLocal.withInitial(Last::new);

    private DistantHorizonsCompat() {
    }

    public static Object[] params(Object roughGenerator) {
        try {
            final Field paramsField = roughGenerator.getClass().getDeclaredField("genParams");
            paramsField.setAccessible(true);
            final Object params = paramsField.get(roughGenerator);
            final Object level = read(params, "serverLevel");
            final Object generator = read(params, "chunkGenerator");
            final Object randomState = read(params, "randomState");
            if (level instanceof Level l && generator instanceof ChunkGenerator g && randomState instanceof RandomState r) {
                return new Object[] { l, g, r };
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!broken) {
                broken = true;
                LOG.warn("Dynamic Waters: Distant Horizons' far land not as expected, it is left without rivers: {}", e.toString());
            }
        }
        return NONE;
    }

    private static Object read(Object owner, String name) throws ReflectiveOperationException {
        final Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static int[] water(Object[] params, int x, int z, byte detail, int ground) {
        final Last last = LAST.get();
        final int cell = 1 << Math.max(0, Math.min(detail, 12));
        if (last.x == x && last.z == z && last.cell == cell) return last.water;
        last.x = x;
        last.z = z;
        last.cell = cell;
        last.water = HydrologyManager.roughWater((Level) params[0], (ChunkGenerator) params[1], (RandomState) params[2],
                x, z, cell, ground);
        return last.water;
    }

    /**
     * Whether Turbo can sample this level's initialized hydrology. Check once per tile.
     * A client-side seed preview does not have the world's Dynamic Waters settings or plan.
     */
    public static boolean turboEnabled(Level level) {
        return level instanceof ServerLevel server && riversEnabled(level) && HydrologyManager.turboWorldReady(server);
    }

    /**
     * Samples Turbo's noise-only column at world block coordinates after {@link #turboEnabled(Level)}.
     * {@code highestSolidY} is inclusive. The high 32 bits give the adjusted inclusive ground Y and the low 32 bits
     * give the inclusive water Y, or {@link Integer#MIN_VALUE} for a dry bank. {@link Long#MIN_VALUE} leaves the
     * column as-is. Coarser cells extend from ({@code x}, {@code z}) toward increasing coordinates.
     */
    public static long turboTerrainColumn(Level level, ChunkGenerator generator, RandomState randomState,
            int x, int z, int spacing, int highestSolidY) {
        if (generator != HydrologyManager.getGlobalGenerator() || randomState != HydrologyManager.getGlobalRandomState()) {
            return Long.MIN_VALUE;
        }
        return HydrologyManager.turboTerrain(level, generator, randomState, x, z, spacing, highestSolidY);
    }

    private static boolean riversEnabled(Level level) {
        try {
            return Config.DISTANT_HORIZONS_RIVERS.get() && HydrologyManager.riversIn(level);
        } catch (IllegalStateException notLoadedYet) {
            return false;
        }
    }

    private static boolean on(Object[] params) {
        if (params.length == 0 || !riversEnabled((Level) params[0])) return false;
        if (!announced) {
            announced = true;
            LOG.info("Dynamic Waters: Distant Horizons found, its far land gets the rivers and lakes too.");
        }
        return true;
    }

    public static int waterHeight(Object[] params, int waterHeight, int surface, int x, int z, byte detail) {
        if (!on(params)) return waterHeight;
        final int floor = ((Level) params[0]).getMinBuildHeight();
        final int[] w = water(params, x, z, detail, surface + floor - 1);
        if (w == null) return waterHeight;
        final int top = w[1] + 1 - floor;
        return waterHeight == NO_WATER ? top : Math.max(waterHeight, top);
    }

    public static int surfaceHeight(Object[] params, int surface, int x, int z, byte detail) {
        if (!on(params)) return surface;
        final int floor = ((Level) params[0]).getMinBuildHeight();
        final int[] w = water(params, x, z, detail, surface + floor - 1);
        if (w == null) return surface;
        return Math.max(1, Math.min(surface, w[0] + 1 - floor));
    }
}
