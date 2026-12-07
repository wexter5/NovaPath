package dev.novapath.mc;

import dev.novapath.core.BlockFlags;
import dev.novapath.core.WorldView;

/**
 * Immutable block snapshot around a player. Built on the render thread and
 * then read freely by background A* workers.
 */
public final class WorldSnapshot implements WorldView {
    private final int originX;
    private final int originZ;
    private final int radius;
    private final int minY;
    private final int maxY;
    private final int sizeY;
    private final int sizeZ;
    private final int sizeX;
    private final int[] flags;
    private final int[] ids;
    private final float[] hardness;
    private final boolean[] loaded;
    private boolean containsCobweb;

    public WorldSnapshot(int originX, int originZ, int radius, int minY, int maxY) {
        this.originX = originX;
        this.originZ = originZ;
        this.radius = radius;
        this.minY = minY;
        this.maxY = maxY;
        this.sizeY = maxY - minY + 1;
        this.sizeZ = radius * 2 + 1;
        this.sizeX = radius * 2 + 1;
        int cells = sizeX * sizeZ * sizeY;
        this.flags = new int[cells];
        this.ids = new int[cells];
        this.hardness = new float[cells];
        this.loaded = new boolean[sizeX * sizeZ];
    }

    public boolean containsCobweb() {
        return containsCobweb;
    }

    public int originX() {
        return originX;
    }

    public int originZ() {
        return originZ;
    }

    public int radius() {
        return radius;
    }

    public int minX() {
        return originX - radius;
    }

    public int maxX() {
        return originX + radius;
    }

    public int minZ() {
        return originZ - radius;
    }

    public int maxZ() {
        return originZ + radius;
    }

    public int cellCount() {
        return flags.length;
    }

    private int cell(int x, int y, int z) {
        int lx = x - minX();
        int lz = z - minZ();
        return (lx * sizeZ + lz) * sizeY + (y - minY);
    }

    public void set(int x, int y, int z, int flag, int id, float hard) {
        if (x < minX() || x > maxX() || z < minZ() || z > maxZ() || y < minY || y > maxY) {
            return;
        }
        int c = cell(x, y, z);
        flags[c] = flag;
        containsCobweb |= BlockFlags.has(flag, BlockFlags.COBWEB);
        ids[c] = id;
        hardness[c] = hard;
    }

    public void orFlags(int x, int y, int z, int extra) {
        if (x < minX() || x > maxX() || z < minZ() || z > maxZ() || y < minY || y > maxY) {
            return;
        }
        flags[cell(x, y, z)] |= extra;
    }

    public void setColumnLoaded(int x, int z, boolean value) {
        if (x < minX() || x > maxX() || z < minZ() || z > maxZ()) {
            return;
        }
        loaded[(x - minX()) * sizeZ + (z - minZ())] = value;
    }

    public boolean columnLoaded(int x, int z) {
        if (x < minX() || x > maxX() || z < minZ() || z > maxZ()) {
            return false;
        }
        return loaded[(x - minX()) * sizeZ + (z - minZ())];
    }

    @Override
    public int minY() {
        return minY;
    }

    @Override
    public int maxY() {
        return maxY;
    }

    @Override
    public boolean isLoaded(int x, int z) {
        return columnLoaded(x, z);
    }

    @Override
    public int flags(int x, int y, int z) {
        if (x < minX() || x > maxX() || z < minZ() || z > maxZ() || y < minY || y > maxY) {
            return BlockFlags.SOLID | BlockFlags.UNBREAKABLE;
        }
        return flags[cell(x, y, z)];
    }

    @Override
    public int blockId(int x, int y, int z) {
        if (x < minX() || x > maxX() || z < minZ() || z > maxZ() || y < minY || y > maxY) {
            return 0;
        }
        return ids[cell(x, y, z)];
    }

    @Override
    public double hardness(int x, int y, int z) {
        if (x < minX() || x > maxX() || z < minZ() || z > maxZ() || y < minY || y > maxY) {
            return -1.0;
        }
        return hardness[cell(x, y, z)];
    }

    public boolean inBounds(int x, int y, int z) {
        return x >= minX() && x <= maxX() && z >= minZ() && z <= maxZ() && y >= minY && y <= maxY;
    }
}
