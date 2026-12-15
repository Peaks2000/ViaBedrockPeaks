/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.chunk.light;

import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Computes Minecraft style sky and block light for a chunk using the block data of the chunk and
 * its eight neighbors. The propagation algorithm is a breadth first flood fill, based on the light
 * engine of Minestom (https://github.com/Minestom/Minestom, Apache License 2.0).
 * <p>
 * Light behaves like on the Java Edition client: light entering a block loses a level of
 * {@code max(1, opacity)} of that block. Sky light of level 15 travels downwards without losing
 * level as long as it does not enter a light filtering block. Blocks with an opacity of 15 or
 * above fully block light.
 */
public final class LightEngine {

    public static final int LIGHT_LENGTH = 2048;

    private static final LightEngine REGION = new LightEngine(3);
    private static final LightEngine SINGLE = new LightEngine(1);
    private static final int MAX_HEIGHT = 1 << 12;
    private static final int[][] DIRECTIONS = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
    private static final int DOWN = 2; // Index of the {0, -1, 0} direction in DIRECTIONS

    // Share a bounded pool across connections. Each computation owns its buffers until packing finishes.
    private final ArrayBlockingQueue<Buffers> buffers = new ArrayBlockingQueue<>(2);
    private final int chunksAcross;
    private final int width;
    private final int layerSize;

    private LightEngine(final int chunksAcross) {
        this.chunksAcross = chunksAcross;
        this.width = chunksAcross * 16;
        this.layerSize = this.width * this.width;
    }

    /** Encodes per-state Bedrock lighting alongside the nonnegative Java state IDs. */
    public static int lightOverride(final int emission, final int opacity) {
        return -1 - ((emission << 4) | opacity);
    }

    /** Both values are in [0, 15]. Store emission in the high nibble and opacity in the low one. */
    public static byte packLight(final int state, final byte[] emissionTable, final byte[] opacityTable) {
        return state < 0 ? (byte) (-1 - state) : (byte) ((emissionTable[state] << 4) | opacityTable[state]);
    }

    private static byte[][][] packRegion(final int[][][] region, final byte[] emissionTable, final byte[] opacityTable) {
        final byte[][][] packed = new byte[region.length][][];
        for (int chunk = 0; chunk < region.length; chunk++) {
            if (region[chunk] == null) {
                continue;
            }
            packed[chunk] = new byte[region[chunk].length][];
            for (int section = 0; section < region[chunk].length; section++) {
                final int[] states = region[chunk][section];
                if (states == null) {
                    continue;
                }
                final byte[] values = new byte[states.length];
                for (int i = 0; i < states.length; i++) {
                    values[i] = packLight(states[i], emissionTable, opacityTable);
                }
                packed[chunk][section] = values;
            }
        }
        return packed;
    }

    /**
     * Computes the light of all chunks of a 3x3 chunk region. The lighting needs of every chunk in
     * the region are fully covered by the region, as light travels at most 15 blocks.
     *
     * @param regionStates  Java block states or encoded Bedrock light overrides, indexed as
     *                      {@code [chunkIndex][sectionIndex][blockIndex]} where
     *                      {@code chunkIndex = (chunkZOffset + 1) * 3 + (chunkXOffset + 1)} and
     *                      {@code blockIndex = y * 256 | z * 16 | x}. A one-element section repeats the same state for all 4096 blocks.
     *                      Chunks and sections that have
     *                      not been loaded are {@code null} and are treated as fully opaque.
     * @param sectionCount  The amount of chunk sections of a chunk column
     * @param skyLight      Whether the dimension has sky light
     * @param emissionTable Light emission (0-15) per java block state id
     * @param opacityTable  Light opacity (0-15) per java block state id
     * @return The light data of all loaded chunks of the region; {@code null} for unloaded chunks
     */
    public static ChunkLight[] computeRegionLight(final int[][][] regionStates, final int sectionCount, final boolean skyLight, final byte[] emissionTable, final byte[] opacityTable) {
        return REGION.compute(packRegion(regionStates, emissionTable, opacityTable), sectionCount, skyLight, false);
    }

    /** Propagate across all neighbors, but pack only the chunk that will actually be sent. */
    public static ChunkLight computeCenterLight(final int[][][] regionStates, final int sectionCount, final boolean skyLight,
                                                final byte[] emissionTable, final byte[] opacityTable) {
        return computeCenterLight(packRegion(regionStates, emissionTable, opacityTable), sectionCount, skyLight);
    }

    /** Initial chunk packets have no neighbors. The region boundary blocks light just like absent chunks. */
    public static ChunkLight computeIsolatedLight(final int[][] states, final int sectionCount, final boolean skyLight,
                                                  final byte[] emissionTable, final byte[] opacityTable) {
        return SINGLE.compute(packRegion(new int[][][]{states}, emissionTable, opacityTable), sectionCount, skyLight, false)[0];
    }

    public static ChunkLight computeCenterLight(final byte[][][] regionStates, final int sectionCount, final boolean skyLight) {
        return REGION.compute(regionStates, sectionCount, skyLight, true)[4];
    }

    public static ChunkLight computeIsolatedLight(final byte[][] states, final int sectionCount, final boolean skyLight) {
        return SINGLE.compute(new byte[][][]{states}, sectionCount, skyLight, false)[0];
    }

    private ChunkLight[] compute(final byte[][][] regionStates, final int sectionCount, final boolean skyLight, final boolean centerOnly) {
        if (regionStates.length != this.chunksAcross * this.chunksAcross) {
            throw new IllegalArgumentException("Invalid number of chunks in light region");
        }
        if (sectionCount << 4 > MAX_HEIGHT) {
            throw new IllegalArgumentException("World height exceeds light engine limit");
        }

        final int height = sectionCount << 4;
        // Block index scheme: (y * this.width + z) * this.width + x
        final int size = this.layerSize * height;
        final Buffers cached = this.buffers.poll();
        final Buffers work = cached != null && cached.opacity.length == size ? cached : new Buffers(size);
        final byte[] opacity = work.opacity;
        final byte[] blockLightData = work.block;
        final byte[] skyLightData = skyLight ? work.skyLight() : null;
        Arrays.fill(opacity, (byte) 15); // Unloaded chunks are treated as fully opaque
        Arrays.fill(blockLightData, (byte) 0);
        if (skyLight) {
            Arrays.fill(skyLightData, (byte) 0);
        }
        final int[] skyStart = new int[regionStates.length];
        Arrays.fill(skyStart, height);
        this.fillRegion(regionStates, opacity, blockLightData, skyLightData, skyStart);

        final IntQueue queue = work.queue;
        queue.clear();
        if (skyLightData != null) {
            final short[] skyCutoff = new short[this.width * this.width]; // Topmost block of each column that is not fully sky lit
            Arrays.fill(skyCutoff, (short) -1);
            this.seedSkyLight(skyLightData, opacity, skyCutoff, skyStart);
            this.enqueueSkyLightFrontier(skyLightData, opacity, skyCutoff, queue, height);
            this.propagate(skyLightData, opacity, queue, height, true);
            queue.clear();
        }
        this.enqueueBlockLightSources(blockLightData, queue);
        this.propagate(blockLightData, opacity, queue, height, false);

        final ChunkLight[] results = new ChunkLight[regionStates.length];
        for (int chunkIndex = 0; chunkIndex < regionStates.length; chunkIndex++) {
            if (regionStates[chunkIndex] == null || (centerOnly && chunkIndex != 4)) {
                continue;
            }

            final ChunkLight light = results[chunkIndex] = new ChunkLight(sectionCount, skyLight);
            final int baseX = (chunkIndex % this.chunksAcross) * 16;
            final int baseZ = (chunkIndex / this.chunksAcross) * 16;
            for (int sectionIndex = 0; sectionIndex < sectionCount; sectionIndex++) {
                if (skyLightData != null) {
                    light.setSkyLight(sectionIndex + 1, this.extractSection(skyLightData, baseX, baseZ, sectionIndex, work.packed));
                }
                light.setBlockLight(sectionIndex + 1, this.extractSection(blockLightData, baseX, baseZ, sectionIndex, work.packed));
            }
        }
        // Do not retain oversized arrays from custom dimensions or unusually dense light sources.
        if (height <= 384 && queue.array.length <= 65536) {
            this.buffers.offer(work);
        }
        return results;
    }

    /**
     * Fills the opacity and emission arrays of the chunk region from packed light values.
     */
    private void fillRegion(final byte[][][] regionStates, final byte[] opacity, final byte[] emission,
                            final byte[] skyLight, final int[] skyStart) {
        for (int chunkIndex = 0; chunkIndex < regionStates.length; chunkIndex++) {
            final byte[][] chunkStates = regionStates[chunkIndex];
            if (chunkStates == null) {
                continue;
            }

            final int baseX = (chunkIndex % this.chunksAcross) << 4;
            final int baseZ = (chunkIndex / this.chunksAcross) << 4;
            for (int sectionIndex = chunkStates.length - 1; sectionIndex >= 0; sectionIndex--) {
                final byte[] states = chunkStates[sectionIndex];
                if (states == null) {
                    continue;
                }

                final int first = states[0];
                boolean singleState = true;
                for (int i = 1; i < states.length; i++) {
                    if (states[i] != first) {
                        singleState = false;
                        break;
                    }
                }
                if (singleState) { // Fast path for uniform sections, e.g. all air
                    final byte opacityValue = (byte) (first & 15);
                    final byte emissionValue = (byte) ((first & 255) >>> 4);
                    // A contiguous run of clear sections at the top of a loaded chunk
                    // gets full sky light. Never skip across a missing or mixed section.
                    final boolean fullSky = skyLight != null && opacityValue == 0 && skyStart[chunkIndex] == (sectionIndex + 1) * 16;
                    if (fullSky) {
                        skyStart[chunkIndex] -= 16;
                    }
                    for (int y = 0; y < 16; y++) {
                        final int layerBase = ((sectionIndex << 4) + y) * this.layerSize;
                        for (int z = 0; z < 16; z++) {
                            final int rowBase = layerBase + (baseZ + z) * this.width + baseX;
                            Arrays.fill(opacity, rowBase, rowBase + 16, opacityValue);
                            if (fullSky) {
                                Arrays.fill(skyLight, rowBase, rowBase + 16, (byte) 15);
                            }
                            if (emissionValue != 0) {
                                Arrays.fill(emission, rowBase, rowBase + 16, emissionValue);
                            }
                        }
                    }
                    continue;
                }

                for (int y = 0; y < 16; y++) {
                    final int layerBase = ((sectionIndex << 4) + y) * this.layerSize;
                    final int statesBase = y << 8;
                    for (int z = 0; z < 16; z++) {
                        final int regionIndex = layerBase + (baseZ + z) * this.width + baseX;
                        final int statesIndex = statesBase | (z << 4);
                        for (int x = 0; x < 16; x++) {
                            final int value = states[statesIndex + x] & 255;
                            opacity[regionIndex + x] = (byte) (value & 15);
                            emission[regionIndex + x] = (byte) (value >>> 4);
                        }
                    }
                }
            }
        }
    }

    /**
     * Scans every column of the region from the top and assigns sky light to all blocks that are
     * directly lit by the sky.
     */
    private void seedSkyLight(final byte[] skyLight, final byte[] opacity, final short[] skyCutoff, final int[] skyStart) {
        for (int z = 0; z < this.width; z++) {
            for (int x = 0; x < this.width; x++) {
                int level = 15;
                short cutoff = -1; // Topmost block of the column that is not fully sky lit
                for (int y = skyStart[(z >> 4) * this.chunksAcross + (x >> 4)] - 1; y >= 0; y--) {
                    final int index = (y * this.width + z) * this.width + x;
                    if (level == 15 && opacity[index] == 0) { // Sky light travels downwards without losing level
                        skyLight[index] = 15;
                        continue;
                    }
                    level = Math.max(0, level - Math.max(1, opacity[index] & 0xFF));
                    if (cutoff == -1) {
                        skyCutoff[z * this.width + x] = cutoff = (short) y;
                    }
                    if (level == 0) {
                        break;
                    }
                    skyLight[index] = (byte) level;
                }
            }
        }
    }

    /**
     * Enqueues all directly sky lit blocks that are able to brighten one of their neighbors. Cells
     * that cannot brighten any neighbor are skipped, as light values never decrease again during
     * propagation. Fully sky lit cells above the terrain of all neighboring columns are skipped
     * upfront, as all their neighbors are fully sky lit as well.
     */
    private void enqueueSkyLightFrontier(final byte[] skyLight, final byte[] opacity, final short[] skyCutoff, final IntQueue queue, final int height) {
        for (int z = 0; z < this.width; z++) {
            for (int x = 0; x < this.width; x++) {
                final int column = z * this.width + x;
                int top = skyCutoff[column];
                if (x > 0) {
                    top = Math.max(top, skyCutoff[column - 1]);
                }
                if (x + 1 < this.width) {
                    top = Math.max(top, skyCutoff[column + 1]);
                }
                if (z > 0) {
                    top = Math.max(top, skyCutoff[column - this.width]);
                }
                if (z + 1 < this.width) {
                    top = Math.max(top, skyCutoff[column + this.width]);
                }

                // Above top all horizontal neighbors are already fully lit. Below
                // the first dim cell the direct sky seed can only decrease.
                for (int y = top; y >= 0; y--) {
                    final int level = skyLight[y * this.layerSize + column] & 0xFF;
                    if (level <= 1) {
                        break;
                    }
                    if (this.canBrightenNeighbor(skyLight, opacity, x, y, z, level, height, true)) {
                        queue.enqueue(pack(x, y, z));
                    }
                }
            }
        }
    }

    private void enqueueBlockLightSources(final byte[] blockLight, final IntQueue queue) {
        for (int index = 0; index < blockLight.length; index++) {
            final int level = blockLight[index] & 0xFF;
            if (level > 1) {
                final int y = index / this.layerSize;
                final int remainder = index % this.layerSize;
                queue.enqueue(pack(remainder % this.width, y, remainder / this.width));
            }
        }
    }

    private void propagate(final byte[] light, final byte[] opacity, final IntQueue queue, final int height, final boolean skyLight) {
        while (!queue.isEmpty()) {
            final int packed = queue.dequeueInt();
            final int x = packed & 0x3F;
            final int z = (packed >>> 6) & 0x3F;
            final int y = packed >>> 12;
            final int index = (y * this.width + z) * this.width + x;
            final int level = light[index] & 0xFF;
            if (level <= 1) {
                continue;
            }

            for (int[] direction : DIRECTIONS) {
                this.spread(light, opacity, queue, x + direction[0], y + direction[1], z + direction[2], direction[1] == -1, level, height, skyLight);
            }
        }
    }

    private void spread(final byte[] light, final byte[] opacity, final IntQueue queue, final int x, final int y, final int z, final boolean downwards, final int level, final int height, final boolean skyLight) {
        if (x < 0 || x >= this.width || z < 0 || z >= this.width || y < 0 || y >= height) {
            return;
        }

        final int neighborIndex = (y * this.width + z) * this.width + x;
        final int neighborOpacity = opacity[neighborIndex] & 0xFF;
        if (neighborOpacity >= 15) {
            return; // Fully opaque blocks receive no light
        }

        final int targetLevel;
        if (skyLight && downwards && level == 15 && neighborOpacity == 0) {
            targetLevel = 15; // Sky light of level 15 travels downwards without losing level
        } else {
            targetLevel = level - Math.max(1, neighborOpacity);
        }
        if (targetLevel > (light[neighborIndex] & 0xFF)) {
            light[neighborIndex] = (byte) targetLevel;
            if (targetLevel > 1) {
                queue.enqueue(pack(x, y, z));
            }
        }
    }

    private boolean canBrightenNeighbor(final byte[] light, final byte[] opacity, final int x, final int y, final int z, final int level, final int height, final boolean skyLight) {
        for (int direction = 0; direction < DIRECTIONS.length; direction++) {
            final int nx = x + DIRECTIONS[direction][0];
            final int ny = y + DIRECTIONS[direction][1];
            final int nz = z + DIRECTIONS[direction][2];
            if (nx < 0 || nx >= this.width || nz < 0 || nz >= this.width || ny < 0 || ny >= height) {
                continue;
            }

            final int neighborIndex = (ny * this.width + nz) * this.width + nx;
            final int neighborOpacity = opacity[neighborIndex] & 0xFF;
            if (neighborOpacity >= 15) {
                continue;
            }

            final int targetLevel;
            if (skyLight && direction == DOWN && level == 15 && neighborOpacity == 0) {
                targetLevel = 15;
            } else {
                targetLevel = level - Math.max(1, neighborOpacity);
            }
            if (targetLevel > (light[neighborIndex] & 0xFF)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Packs the light of a section of a chunk of the region into a protocol nibble array. A
     * {@code null} return value means the whole section is unlit; the shared full array is
     * returned for fully lit sections.
     */
    private byte[] extractSection(final byte[] light, final int baseX, final int baseZ, final int sectionIndex, final byte[] data) {
        int combined = 0;
        int common = 0xFF;
        int output = 0;
        for (int y = 0; y < 16; y++) {
            final int layerBase = ((sectionIndex << 4) + y) * this.layerSize;
            for (int z = 0; z < 16; z++) {
                final int row = layerBase + (baseZ + z) * this.width + baseX;
                for (int x = 0; x < 16; x += 2) {
                    final int pair = light[row + x] | (light[row + x + 1] << 4);
                    data[output++] = (byte) pair;
                    combined |= pair;
                    common &= pair;
                }
            }
        }

        if (combined == 0) {
            return null;
        }
        return common == 0xFF ? ChunkLight.FULL : data.clone();
    }

    private static int pack(final int x, final int y, final int z) {
        return (y << 12) | (z << 6) | x;
    }

    private static final class Buffers {
        private final byte[] opacity;
        private final byte[] block;
        private byte[] sky;
        private final byte[] packed = new byte[LIGHT_LENGTH];
        private final IntQueue queue = new IntQueue();

        private Buffers(final int size) {
            this.opacity = new byte[size];
            this.block = new byte[size];
        }

        private byte[] skyLight() {
            if (this.sky == null) {
                this.sky = new byte[this.opacity.length];
            }
            return this.sky;
        }
    }

    /**
     * Simple growable int first in first out queue.
     */
    private static final class IntQueue {

        private int[] array = new int[4096];
        private int head;
        private int tail;

        public boolean isEmpty() {
            return this.head == this.tail;
        }

        public void enqueue(final int value) {
            if (this.tail == this.array.length) {
                final int size = this.tail - this.head;
                if (this.head >= this.array.length / 2) {
                    System.arraycopy(this.array, this.head, this.array, 0, size);
                    this.head = 0;
                    this.tail = size;
                } else {
                    this.array = Arrays.copyOf(this.array, this.array.length * 2);
                }
            }
            this.array[this.tail++] = value;
        }

        public int dequeueInt() {
            return this.array[this.head++];
        }

        public void clear() {
            this.head = 0;
            this.tail = 0;
        }

    }

}
