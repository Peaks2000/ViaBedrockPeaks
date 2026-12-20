/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import io.netty.util.AttributeKey;
import net.raphimc.viabedrock.protocol.data.enums.java.InputFlag;

import java.util.Set;

public record PlayerFluidInput(boolean swimming, boolean inFluid, float velocityX, float velocityY, float velocityZ,
                               boolean climbing, boolean waterContact, float useSpeed) {

    // A JDK array keeps the handoff usable across the isolated ViaBedrock classloader.
    public static final AttributeKey<float[]> KEY = AttributeKey.valueOf("viafabricplus:player_fluid_input");
    public static final AttributeKey<Boolean> GROUNDED_JUMP = AttributeKey.valueOf("viafabricplus:grounded_jump");
    public static final AttributeKey<double[]> RIDER_POSITION = AttributeKey.valueOf("viafabricplus:rider_position");
    public static final AttributeKey<float[]> VEHICLE_VELOCITY = AttributeKey.valueOf("viafabricplus:vehicle_velocity");

    public Position3f velocity() {
        return new Position3f(this.velocityX, this.velocityY, this.velocityZ);
    }

    public boolean surfaceStroke(final Set<InputFlag> keys) {
        return this.swimming && this.inFluid && this.waterContact && !this.climbing
            && keys.contains(InputFlag.FORWARD) && keys.contains(InputFlag.SPRINT) && keys.contains(InputFlag.JUMP)
            && !keys.contains(InputFlag.SHIFT) && !keys.contains(InputFlag.BACKWARD);
    }

    public static PlayerFluidInput decode(final float[] input) {
        return new PlayerFluidInput(input[0] != 0, input[1] != 0, input[2], input[3], input[4],
            input.length > 5 && input[5] != 0, input.length > 6 && input[6] != 0, input.length > 7 ? input[7] : 1F);
    }

}
