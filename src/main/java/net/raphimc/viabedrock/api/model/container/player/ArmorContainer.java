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
package net.raphimc.viabedrock.api.model.container.player;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;

import java.util.Set;

public class ArmorContainer extends InventorySubContainer {

    public ArmorContainer(final UserConnection user) {
        super(user, (byte) ContainerID.CONTAINER_ID_ARMOR.getValue(), ContainerType.ARMOR, 4);
    }

    public int emptyEquipmentSlot(final BedrockItem item) {
        final String identifier = this.user.get(ItemRewriter.class).getItems().inverse().get(item.identifier());
        final int slot = equipmentSlot(identifier, BedrockProtocol.MAPPINGS.getBedrockItemTags().get(identifier));
        return slot >= 0 && this.getItem(slot).isEmpty() ? slot : -1;
    }

    public static int equipmentSlot(final String identifier, final Set<String> tags) {
        if (identifier == null || tags == null || !tags.contains("minecraft:is_armor")) {
            return -1;
        }
        if ("minecraft:elytra".equals(identifier)) {
            return 1;
        }
        return switch (identifier.substring(identifier.lastIndexOf('_') + 1)) {
            case "helmet" -> 0;
            case "chestplate" -> 1;
            case "leggings" -> 2;
            case "boots" -> 3;
            default -> -1;
        };
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return new FullContainerName(ContainerEnumName.ArmorContainer, null);
    }

    @Override
    public int javaSlot(final int slot) {
        return 5 + slot;
    }

}
