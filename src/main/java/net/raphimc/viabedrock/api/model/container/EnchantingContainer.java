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

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundPackets26_4;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.Enchant_Type;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.EnchantOption;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.InventoryStackRequest;
import net.raphimc.viabedrock.protocol.rewriter.ItemDataRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class EnchantingContainer extends WorkstationContainer {

    private static final int INPUT = 0;
    private static final int LAPIS = 1;
    private static final int OFFERS = 3;
    /** The two slots are numbered by their position in Bedrock's player UI. */
    private static final int FIRST_REQUEST_SLOT = 14;

    private EnchantOption[] options = new EnchantOption[0];

    public EnchantingContainer(final UserConnection user, final byte containerId, final TextComponent title, final BlockPosition position) {
        super(user, containerId, ContainerType.ENCHANTMENT, title, position, 2, "enchanting_table");
    }

    public void setOptions(final EnchantOption[] options) {
        this.options = options;
        for (int offer = 0; offer < OFFERS; offer++) {
            final EnchantOption option = this.option(offer);
            // Java shows a single enchantment of the offer as a hint
            final EnchantOption.Enchant hint = option == null || option.enchants().isEmpty() ? null : option.enchants().get(0);
            final Enchant_Type hintType = hint == null ? null : Enchant_Type.getByValue(hint.type());
            final int javaHint = hintType == null ? -1 : ItemDataRewriter.javaEnchantmentId(hintType);
            this.sendJavaData(offer, option == null ? 0 : option.cost());
            this.sendJavaData(OFFERS + 1 + offer, javaHint);
            this.sendJavaData(2 * OFFERS + 1 + offer, javaHint == -1 ? -1 : hint.level());
        }
    }

    public boolean enchant(final int offer) {
        final EnchantOption option = this.option(offer);
        final BedrockItem input = this.getItem(INPUT);
        final BedrockItem lapis = this.getItem(LAPIS);
        // Creative players enchant for free
        final int lapisCost = this.user.get(EntityTracker.class).getClientPlayer().javaGameMode() == GameMode.CREATIVE ? 0 : offer + 1;
        if (option == null || input.isEmpty() || lapis.amount() < lapisCost) {
            return false;
        }

        final ItemRewriter items = this.user.get(ItemRewriter.class);
        final boolean book = "minecraft:book".equals(items.getItems().inverse().get(input.identifier()));
        final BedrockItem result = enchanted(input, book ? items.getItems().get("minecraft:enchanted_book") : input.identifier(), option);
        final Map<Container, BedrockItem[]> snapshots = new IdentityHashMap<>();
        return this.user.get(InventoryRequestTracker.class).send(requestId -> {
            snapshots.put(this, this.getItems());

            final List<InventoryStackRequest.Action> actions = new ArrayList<>();
            actions.add(new InventoryStackRequest.CraftRecipe(option.networkId(), 1));
            actions.add(new InventoryStackRequest.CraftResultsDeprecated(List.of(result.copy()), 1));
            actions.add(new InventoryStackRequest.Consume(1, this.requestSlot(this, INPUT, input)));
            if (lapisCost > 0) {
                actions.add(new InventoryStackRequest.Consume(lapisCost, this.requestSlot(this, LAPIS, lapis)));
            }
            actions.add(new InventoryStackRequest.Place(1,
                new InventoryStackRequest.Slot(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), 50, requestId),
                this.requestSlot(this, INPUT, BedrockItem.empty())));

            final BedrockItem enchanted = result.copy();
            enchanted.setNetId(requestId);
            this.setPredictedItem(INPUT, enchanted);
            if (lapisCost > 0) {
                BedrockItem remaining = BedrockItem.empty();
                if (lapis.amount() > lapisCost) {
                    remaining = lapis.copy();
                    remaining.setAmount(lapis.amount() - lapisCost);
                    remaining.setNetId(requestId);
                }
                this.setPredictedItem(LAPIS, remaining);
            }
            return actions;
        }, snapshots);
    }

    public static BedrockItem enchanted(final BedrockItem input, final int identifier, final EnchantOption option) {
        final BedrockItem result = identifier == input.identifier() ? input.copy() : new BedrockItem(identifier);
        final CompoundTag tag = input.tag() != null ? input.tag().copy() : new CompoundTag();
        final ListTag<CompoundTag> enchantments = new ListTag<>(CompoundTag.class);
        for (EnchantOption.Enchant enchant : option.enchants()) {
            final CompoundTag entry = new CompoundTag();
            entry.putShort("id", (short) enchant.type());
            entry.putShort("lvl", (short) enchant.level());
            enchantments.add(entry);
        }
        tag.put("ench", enchantments);
        result.setTag(tag);
        result.setAmount(1);
        return result;
    }

    private EnchantOption option(final int offer) {
        return offer >= 0 && offer < Math.min(OFFERS, this.options.length) && this.options[offer].cost() > 0 ? this.options[offer] : null;
    }

    private void sendJavaData(final int property, final int value) {
        final PacketWrapper containerSetData = PacketWrapper.create(ClientboundPackets26_4.CONTAINER_SET_DATA, this.user);
        containerSetData.write(Types.VAR_INT, (int) this.javaContainerId()); // container id
        containerSetData.write(Types.SHORT, (short) property); // property
        containerSetData.write(Types.SHORT, (short) value); // value
        containerSetData.send(BedrockProtocol.class);
    }

    /** Java moves lapis next to the item and everything else into the item slot. */
    int quickMoveSlot(final BedrockItem item) {
        return this.mayPlace(LAPIS, item) ? LAPIS : INPUT;
    }

    @Override
    protected int slotLimit(final int slot) {
        return slot == INPUT ? 1 : super.slotLimit(slot);
    }

    @Override
    protected boolean mayPlace(final int slot, final BedrockItem item) {
        return slot != LAPIS || "minecraft:lapis_lazuli".equals(this.user.get(ItemRewriter.class).getItems().inverse().get(item.identifier()));
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return new FullContainerName(slot == INPUT ? ContainerEnumName.EnchantingInputContainer : ContainerEnumName.EnchantingMaterialContainer, null);
    }

    @Override
    public int stackRequestSlot(final int slot) {
        return FIRST_REQUEST_SLOT + slot;
    }

    @Override
    public int stackResponseSlot(final int slot) {
        return slot - FIRST_REQUEST_SLOT;
    }

}
