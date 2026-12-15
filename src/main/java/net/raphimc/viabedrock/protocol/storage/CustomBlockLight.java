/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.ChunkPosition;
import com.viaversion.viaversion.libs.fastutil.longs.Long2ObjectMap;
import net.raphimc.viabedrock.api.chunk.light.ChunkLight;

/** Item displays sample the inside of their carrier. A block model is lit on its exposed faces. */
final class CustomBlockLight {

    private static final int[][] SAMPLES = {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}};

    private final Long2ObjectMap<ChunkLight> chunks;
    private final int minY;

    CustomBlockLight(final Long2ObjectMap<ChunkLight> chunks, final int minY) {
        this.chunks = chunks;
        this.minY = minY;
    }

    int brightness(final BlockPosition position) {
        int block = 0;
        int sky = 0;
        for (final int[] offset : SAMPLES) {
            final int x = position.x() + offset[0];
            final int y = position.y() + offset[1] - this.minY;
            final int z = position.z() + offset[2];
            final ChunkLight light = this.chunks.get(ChunkPosition.chunkKey(x >> 4, z >> 4));
            final int section = (y >> 4) + 1;
            // The synthetic section below the dimension is sky-filled even under bedrock.
            if (light == null || section <= 0 || section >= light.skyLightLength()) {
                continue;
            }
            final int index = (y & 15) << 8 | (z & 15) << 4 | (x & 15);
            block = Math.max(block, nibble(light.blockLight(section), index));
            sky = Math.max(sky, nibble(light.skyLight(section), index));
        }
        // Keep the channels separate so the client's sky darkening and lightmap still apply.
        return (block << 4) | (sky << 20);
    }

    private static int nibble(final byte[] data, final int index) {
        return data == null ? 0 : (data[index >> 1] >>> ((index & 1) << 2)) & 15;
    }

}
