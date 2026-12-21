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

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.FullContainerName;

public class ChestContainer extends Container {

    private final ContainerEnumName containerName;
    private int pendingContentTicks;

    public static ChestContainer minecart(final UserConnection user, final byte containerId, final TextComponent title) {
        return new ChestContainer(user, containerId, title);
    }

    private ChestContainer(final UserConnection user, final byte containerId, final TextComponent title) {
        // The cart can move. Its open packet has no stationary block to validate.
        super(user, containerId, ContainerType.MINECART_CHEST, title, null, 27);
        this.containerName = ContainerEnumName.LevelEntityContainer;
    }

    public ChestContainer(final UserConnection user, final byte containerId, final TextComponent title,
                          final BlockPosition position, final int size, final String blockTag) {
        super(user, containerId, ContainerType.CONTAINER, title, position, size,
            CustomBlockTags.CHEST, CustomBlockTags.TRAPPED_CHEST, CustomBlockTags.ENDER_CHEST,
            CustomBlockTags.BARREL, CustomBlockTags.SHULKER_BOX);
        if (position != null && !this.isValidBlockTag(blockTag)) {
            this.pendingContentTicks = 20;
        }
        if (CustomBlockTags.BARREL.equals(blockTag)) {
            this.containerName = ContainerEnumName.BarrelContainer;
        } else if (CustomBlockTags.SHULKER_BOX.equals(blockTag)) {
            this.containerName = ContainerEnumName.ShulkerBoxContainer;
        } else {
            this.containerName = ContainerEnumName.LevelEntityContainer;
        }
    }

    public boolean awaitingContents() {
        return this.pendingContentTicks > 0;
    }

    public boolean tickContentTimeout() {
        return this.awaitingContents() && --this.pendingContentTicks == 0;
    }

    public ChestContainer resolveContentSize(final int slots, final boolean airAtPosition) {
        if (!this.awaitingContents()) {
            return this;
        }
        this.pendingContentTicks = 0;
        // The open had no recognized backing container. The contents can confirm a
        // server menu: four and five rows are always virtual, and servers may also
        // open ordinary chest sizes at air. A recognized physical chest never waits here.
        if (slots == 36 || slots == 45 || airAtPosition && (slots == 27 || slots == 54)) {
            return new ChestContainer(this.user, this.containerId, this.title, null, slots, null);
        }
        return this;
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return new FullContainerName(this.containerName, null);
    }

}
