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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.InventoryStackRequest;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.model.FullContainerName;

public final class AnvilContainer extends Container {

    private String rename;

    public AnvilContainer(final UserConnection user, final byte containerId, final TextComponent title,
                          final BlockPosition position) {
        super(user, containerId, ContainerType.ANVIL, title, position, 3, "anvil");
    }

    public void rename(final String name) {
        this.rename = name;
    }

    /** The result is never stored: Bedrock only creates it when the request is sent. */
    private BedrockItem result() {
        final ItemRewriter items = this.user.get(ItemRewriter.class);
        final BedrockItem input = this.getItem(0);
        final BedrockItem material = this.getItem(1);
        return AnvilCombine.combine(input, items.getItems().inverse().get(input.identifier()),
            material, items.getItems().inverse().get(material.identifier()), this.rename);
    }

    @Override
    public Item getJavaItem(final int slot) {
        return slot == 2 ? this.user.get(ItemRewriter.class).javaItem(this.result()) : super.getJavaItem(slot);
    }

    @Override
    public Item[] getJavaItems() {
        final Item[] items = super.getJavaItems();
        items[2] = this.getJavaItem(2);
        return items;
    }

    @Override
    public boolean handleClick(final int revision, final short slot, final byte button, final ContainerInput action) {
        if (slot != 2 || action == ContainerInput.QUICK_CRAFT) {
            return super.handleClick(revision, slot, button, action);
        }
        if (action != ContainerInput.PICKUP && action != ContainerInput.QUICK_MOVE) {
            return false;
        }
        final BedrockItem result = this.result();
        if (result.isEmpty()) {
            return false;
        }

        final InventoryTracker tracker = this.user.get(InventoryTracker.class);
        final Container inventory = tracker.getInventoryContainer();
        final Container destination = action == ContainerInput.QUICK_MOVE ? inventory : tracker.getHudContainer();
        int destinationSlot = 0;
        if (action == ContainerInput.QUICK_MOVE) {
            while (destinationSlot < inventory.size() && !inventory.getItem(destinationSlot).isEmpty()) {
                destinationSlot++;
            }
            if (destinationSlot == inventory.size()) {
                return false;
            }
        } else if (!destination.getItem(0).isEmpty()) {
            return false;
        }
        final int target = destinationSlot;

        final BedrockItem input = this.getItem(0);
        final BedrockItem material = this.getItem(1);
        final String oldName = displayName(input);
        final String newName = displayName(result);
        final String filterText = newName.equals(oldName) ? null : newName;
        final Map<Container, BedrockItem[]> snapshots = new IdentityHashMap<>();
        return this.user.get(InventoryRequestTracker.class).send(requestId -> {
            snapshots.put(this, this.getItems());
            snapshots.put(destination, destination.getItems());

            final List<InventoryStackRequest.Action> actions = new ArrayList<>();
            actions.add(new InventoryStackRequest.CraftRecipeOptional(0, filterText));
            // The rename and consume actions already fully describe the craft, so the result item doesn't need to be echoed back
            actions.add(new InventoryStackRequest.Consume(input.amount(), this.requestSlot(this, 0, input)));
            if (!material.isEmpty()) {
                actions.add(new InventoryStackRequest.Consume(1, this.requestSlot(this, 1, material)));
            }
            actions.add(new InventoryStackRequest.Take(result.amount(),
                new InventoryStackRequest.Slot(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), 50, requestId),
                this.requestSlot(destination, target, destination.getItem(target))));

            final BedrockItem moved = result.copy();
            moved.setNetId(requestId);
            destination.setPredictedItem(target, moved);
            this.setPredictedItem(0, BedrockItem.empty());
            if (!material.isEmpty()) {
                BedrockItem remaining = BedrockItem.empty();
                if (material.amount() > 1) {
                    remaining = material.copy();
                    remaining.setAmount(material.amount() - 1);
                    remaining.setNetId(requestId);
                }
                this.setPredictedItem(1, remaining);
            }
            return actions;
        }, snapshots);
    }

    /** Bedrock keeps anvil inputs until the client moves them back, so do that before closing. */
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
                // Fill matching stacks first, then empty slots. A full inventory leaves the rest in the anvil.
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

    private static String displayName(final BedrockItem item) {
        return item.tag() != null && item.tag().get("display") instanceof CompoundTag display ? display.getString("Name", "") : "";
    }

    private InventoryStackRequest.Slot requestSlot(final Container container, final int slot, final BedrockItem item) {
        return new InventoryStackRequest.Slot(
            container.getFullContainerName(slot), container.stackRequestSlot(slot), item.netId() != null ? item.netId() : 0
        );
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        final ContainerEnumName name = switch (slot) {
            case 0 -> ContainerEnumName.AnvilInputContainer;
            case 1 -> ContainerEnumName.AnvilMaterialContainer;
            case 2 -> ContainerEnumName.AnvilResultPreviewContainer;
            default -> ContainerEnumName.LevelEntityContainer;
        };
        return new FullContainerName(name, null);
    }

    @Override
    public int stackRequestSlot(final int slot) {
        return switch (slot) {
            case 0 -> 1;
            case 1 -> 2;
            case 2 -> 50;
            default -> slot;
        };
    }

    @Override
    public int stackResponseSlot(final int slot) {
        return switch (slot) {
            case 1 -> 0;
            case 2 -> 1;
            case 50 -> 2;
            default -> slot;
        };
    }

}
