/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.InventoryStackRequest;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** A block with two input slots whose items belong to the player and are handed back when it closes. */
public abstract class WorkstationContainer extends Container {

    protected WorkstationContainer(final UserConnection user, final byte containerId, final ContainerType type, final TextComponent title,
                                   final BlockPosition position, final int size, final String... validBlockTags) {
        super(user, containerId, type, title, position, size, validBlockTags);
    }

    /** Bedrock keeps the inputs until the client moves them back, so do that before closing. */
    public void returnInputs() {
        if (this.getItem(0).isEmpty() && this.getItem(1).isEmpty()) {
            return;
        }
        final Container inventory = this.user.get(InventoryTracker.class).getInventoryContainer();
        final ItemRewriter items = this.user.get(ItemRewriter.class);
        final Map<Container, BedrockItem[]> snapshots = new IdentityHashMap<>();
        this.user.get(InventoryRequestTracker.class).send(requestId -> {
            snapshots.put(this, this.getItems());
            snapshots.put(inventory, inventory.getItems());
            final List<InventoryStackRequest.Action> actions = new ArrayList<>();
            for (int source = 0; source < 2; source++) {
                BedrockItem item = this.getItem(source);
                // Fill matching stacks first, then empty slots. A full inventory leaves the rest in the block.
                for (int pass = 0; pass < 2; pass++) {
                    for (int slot = 0; slot < inventory.size() && !item.isEmpty(); slot++) {
                        final BedrockItem target = inventory.getItem(slot);
                        if (pass == 0 ? target.isEmpty() || target.isDifferent(item) : !target.isEmpty()) {
                            continue;
                        }
                        final int count = Math.min(item.amount(), items.maxStackSize(item) - (target.isEmpty() ? 0 : target.amount()));
                        if (count <= 0) {
                            continue;
                        }
                        actions.add(new InventoryStackRequest.Place(count,
                            this.requestSlot(this, source, item), this.requestSlot(inventory, slot, target)));
                        final BedrockItem moved = target.isEmpty() ? item.copy() : target.copy();
                        moved.setAmount(count + (target.isEmpty() ? 0 : target.amount()));
                        moved.setNetId(requestId);
                        inventory.setPredictedItem(slot, moved);
                        BedrockItem remaining = BedrockItem.empty();
                        if (item.amount() > count) {
                            remaining = item.copy();
                            remaining.setAmount(item.amount() - count);
                            remaining.setNetId(requestId);
                        }
                        item = remaining;
                        this.setPredictedItem(source, item);
                    }
                }
            }
            return actions;
        }, snapshots);
    }

    protected final InventoryStackRequest.Slot requestSlot(final Container container, final int slot, final BedrockItem item) {
        return new InventoryStackRequest.Slot(
            container.getFullContainerName(slot), container.stackRequestSlot(slot), item.netId() != null ? item.netId() : 0
        );
    }

}
