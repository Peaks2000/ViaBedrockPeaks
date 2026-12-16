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
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.model.FullContainerName;

import java.util.HashMap;
import java.util.Map;

public final class HorseContainer extends Container {

    private final Map<String, Integer> equipmentSlots = new HashMap<>();

    public HorseContainer(final UserConnection user, final byte containerId, final CompoundTag equipment) {
        // Both editions put the saddle first and body equipment second.
        super(user, containerId, ContainerType.HORSE, null, null, 2);

        // Use the server's slot definitions even when both equipment slots are empty.
        final ListTag<CompoundTag> slots = equipment.getListTag("slots", CompoundTag.class);
        if (slots == null) {
            return;
        }
        for (final CompoundTag slot : slots) {
            final int index = slot.getInt("slotNumber", -1);
            final ListTag<CompoundTag> accepted = slot.getListTag("acceptedItems", CompoundTag.class);
            if (index < 0 || index >= this.size() || accepted == null) {
                continue;
            }
            for (final CompoundTag entry : accepted) {
                final CompoundTag item = entry.getCompoundTag("slotItem");
                if (item != null && item.getString("Name") != null) {
                    // Bedrock still advertises the pre-1.16.100 names in UpdateEquip.
                    final String name = item.getString("Name");
                    this.equipmentSlots.put(switch (name) {
                        case "minecraft:horsearmorleather" -> "minecraft:leather_horse_armor";
                        case "minecraft:horsearmoriron" -> "minecraft:iron_horse_armor";
                        case "minecraft:horsearmorgold" -> "minecraft:golden_horse_armor";
                        case "minecraft:horsearmordiamond" -> "minecraft:diamond_horse_armor";
                        default -> name;
                    }, index);
                }
            }
        }
    }

    public int equipmentSlot(final String identifier) {
        return this.equipmentSlots.getOrDefault(identifier, -1);
    }

    public void writeOpenScreen(final PacketWrapper wrapper, final int javaEntityId) {
        wrapper.write(Types.VAR_INT, (int) this.javaContainerId());
        wrapper.write(Types.VAR_INT, 0); // no extra chest columns
        wrapper.write(Types.INT, javaEntityId);
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return new FullContainerName(ContainerEnumName.HorseEquipContainer, null);
    }

}
