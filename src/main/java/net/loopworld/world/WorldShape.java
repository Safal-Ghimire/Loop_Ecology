package net.loopworld.world;

/** Fixed world size and coordinate wrapping. Size is in blocks, multiple of 16. */
public final class WorldShape {
    public final int sizeBlocks;
    public final int sizeChunks;

    public WorldShape(int sizeBlocks) {
        if (sizeBlocks % 16 != 0) throw new IllegalArgumentException("size must be a multiple of 16");
        this.sizeBlocks = sizeBlocks;
        this.sizeChunks = sizeBlocks / 16;
    }

    public int wrapBlock(int v) { return Math.floorMod(v, sizeBlocks); }
    public int wrapChunk(int v) { return Math.floorMod(v, sizeChunks); }
}
