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
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

/** Bedrock clock IDs are assigned by the host. Java uses its own overworld clock registry. */
public final class WorldClockStorage implements StorableObject {

    private static final int SYNC_STATE = 0;
    private static final int INITIALIZE_REGISTRY = 1;
    private static final String OVERWORLD = "minecraft:overworld";

    private Long overworldId;

    public ClockState readUpdate(final PacketWrapper wrapper) {
        final int payloadType = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
        if (payloadType != SYNC_STATE && payloadType != INITIALIZE_REGISTRY) {
            // Marker additions and removals have no effect on the current Java clock.
            return null;
        }
        final boolean initialization = payloadType == INITIALIZE_REGISTRY;
        ClockState overworldState = null;
        Long resolvedId = initialization ? null : this.overworldId;
        final int clocks = readCount(wrapper);
        for (int i = 0; i < clocks; i++) {
            final long id = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG);
            final boolean overworld = initialization
                ? OVERWORLD.equals(wrapper.read(BedrockTypes.STRING))
                : resolvedId != null && resolvedId == id;
            final int time = wrapper.read(BedrockTypes.VAR_INT);
            final boolean paused = wrapper.read(Types.BOOLEAN);
            if (initialization) {
                final int markers = readCount(wrapper);
                for (int marker = 0; marker < markers; marker++) {
                    wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // marker id
                    wrapper.read(BedrockTypes.STRING); // marker name
                    wrapper.read(BedrockTypes.VAR_INT); // marker time
                    if (wrapper.read(Types.BOOLEAN)) {
                        wrapper.read(BedrockTypes.INT_LE); // optional period
                    }
                }
            }
            if (overworld) {
                resolvedId = id;
                overworldState = new ClockState(time, paused);
            }
        }
        this.overworldId = resolvedId;
        return overworldState;
    }

    private static int readCount(final PacketWrapper wrapper) {
        final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
        if (count < 0) {
            throw new IllegalArgumentException("Invalid world clock list length");
        }
        return count;
    }

    public record ClockState(int time, boolean paused) {
    }

}
