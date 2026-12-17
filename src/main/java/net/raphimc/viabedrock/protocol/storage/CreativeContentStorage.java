/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.data.PotionContents;
import net.raphimc.viabedrock.protocol.model.BedrockItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Caches the server-advertised creative items and their network IDs. */
public final class CreativeContentStorage extends StoredObject {

    private final List<CreativeItem> items = new ArrayList<>();

    public CreativeContentStorage(final UserConnection user) {
        super(user);
    }

    public void clear() {
        this.items.clear();
    }

    public void add(final int networkId, final BedrockItem bedrockItem, final Item javaItem) {
        if (networkId <= 0 || bedrockItem.isEmpty() || javaItem.isEmpty()) {
            return;
        }

        final Item normalizedJavaItem = javaItem.copy();
        normalizedJavaItem.setAmount(1);
        this.items.add(new CreativeItem(networkId, bedrockItem.copy(), normalizedJavaItem));
    }

    public CreativeItem find(final Item requestedItem) {
        if (requestedItem.isEmpty()) {
            return null;
        }

        final Item normalizedRequestedItem = requestedItem.copy();
        normalizedRequestedItem.setAmount(1);
        final var potion = requestedItem.dataContainer().get(StructuredDataKey.POTION_CONTENTS1_21_2);
        CreativeItem identifierFallback = null;
        for (CreativeItem creativeItem : this.items) {
            if (creativeItem.javaItem().identifier() != requestedItem.identifier()) {
                continue;
            }
            if (creativeItem.javaItem().equals(normalizedRequestedItem)) {
                return creativeItem.withAmount(requestedItem.amount());
            }
            // Bottle IDs are shared by every effect. A missing variant must not turn into water.
            if (!samePotion(potion, creativeItem.javaItem().dataContainer().get(StructuredDataKey.POTION_CONTENTS1_21_2))) {
                continue;
            }
            if (identifierFallback == null) {
                identifierFallback = creativeItem;
            }
        }
        return identifierFallback != null ? identifierFallback.withAmount(requestedItem.amount()) : null;
    }

    // PotionContents is a record with an array component. The default equality test
    // compares array identities even for two separately decoded empty effect lists.
    private static boolean samePotion(final PotionContents requested, final PotionContents offered) {
        return requested == offered || requested != null && offered != null
            && Objects.equals(requested.potion(), offered.potion())
            && Objects.equals(requested.customColor(), offered.customColor())
            && Objects.equals(requested.customName(), offered.customName())
            && Arrays.equals(requested.customEffects(), offered.customEffects());
    }

    public record CreativeItem(int networkId, BedrockItem bedrockItem, Item javaItem) {

        private CreativeItem withAmount(final int amount) {
            final BedrockItem item = this.bedrockItem.copy();
            item.setAmount(amount);
            return new CreativeItem(this.networkId, item, this.javaItem);
        }
    }

}
