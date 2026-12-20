/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import io.netty.util.AttributeKey;
import net.raphimc.viabedrock.protocol.data.enums.Direction;

public record FluidItemHit(BlockPosition position, Direction direction, Position3f click, boolean pickup) {

    // JDK types allow both translator classloaders to consume the packet's hit data.
    public static final AttributeKey<double[]> HIT = AttributeKey.valueOf("viafabricplus:fluid_item_hit");
    public static final AttributeKey<Integer> SKIP_USE_ON = AttributeKey.valueOf("viafabricplus:fluid_item_skip_use_on");

    public static FluidItemHit forSequence(final double[] hit, final int sequence) {
        if (hit == null || hit.length != 9 || hit[0] != sequence) {
            return null;
        }
        final Direction direction = Direction.getFromVerticalId((int) hit[4]);
        return direction != null ? new FluidItemHit(new BlockPosition((int) hit[1], (int) hit[2], (int) hit[3]),
            direction, new Position3f((float) hit[5], (float) hit[6], (float) hit[7]), hit[8] == 1D) : null;
    }

}
