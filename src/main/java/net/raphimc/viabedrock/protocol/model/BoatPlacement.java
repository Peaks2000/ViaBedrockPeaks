/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import io.netty.util.AttributeKey;
import net.raphimc.viabedrock.protocol.data.enums.Direction;

public record BoatPlacement(BlockPosition position, Direction direction, Position3f click) {

    // JDK types allow both translator classloaders to consume the packet's hit data.
    public static final AttributeKey<double[]> HIT = AttributeKey.valueOf("viafabricplus:boat_placement");
    public static final AttributeKey<Integer> SKIP_USE_ON = AttributeKey.valueOf("viafabricplus:boat_skip_use_on");

    public static BoatPlacement forSequence(final double[] hit, final int sequence) {
        if (hit == null || (int) hit[0] != sequence) {
            return null;
        }
        final Direction direction = Direction.getFromVerticalId((int) hit[4]);
        return direction != null ? new BoatPlacement(new BlockPosition((int) hit[1], (int) hit[2], (int) hit[3]),
            direction, new Position3f((float) hit[5], (float) hit[6], (float) hit[7])) : null;
    }

}
