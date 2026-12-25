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
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.data.Enchantments;
import com.viaversion.viaversion.api.minecraft.item.data.FireworkExplosion;
import com.viaversion.viaversion.api.minecraft.item.data.PotionContents;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.model.BedrockItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    /**
     * Entering creative makes Java send the inventory back. Bedrock has no creative entry for enchanted gear,
     * so treating that echo as a new creative item would replace the gear with a plain copy.
     */
    public static boolean isEnchantedEcho(final Item tracked, final Item requested) {
        return isSameEnchantedItem(tracked, requested) && tracked.amount() == requested.amount();
    }

    /**
     * Whether Java means the tracked item, in any amount. ViaVersion's component container only has identity equality,
     * so compare what Java can see of both items.
     */
    public static boolean isSameItem(final Item tracked, final Item requested) {
        return isSameEnchantedItem(tracked, requested)
            || !tracked.isEmpty() && !requested.isEmpty() && tracked.identifier() == requested.identifier()
            && visibleComponents(tracked.dataContainer()).equals(visibleComponents(requested.dataContainer()));
    }

    private static boolean isSameEnchantedItem(final Item tracked, final Item requested) {
        if (tracked.isEmpty() || requested.isEmpty() || tracked.identifier() != requested.identifier()) {
            return false;
        }
        final var before = tracked.dataContainer();
        final var after = requested.dataContainer();
        final Enchantments enchantments = enchantments(before);
        final Enchantments echoed = enchantments(after);
        return enchantments != null && echoed != null && enchantments.size() > 0
            && enchantments.enchantments().equals(echoed.enchantments())
            && damage(before) == damage(after);
    }

    private static Map<String, Object> visibleComponents(final StructuredDataContainer data) {
        final Map<String, Object> components = new HashMap<>();
        for (StructuredData<?> component : data.data().values()) {
            final Object value = component.isEmpty() ? null : component.value();
            if (component.key() == StructuredDataKey.DAMAGE && damage(data) == 0
                || value instanceof Enchantments enchantments && enchantments.size() == 0) {
                continue;
            }
            components.put(component.key().identifier(), value == null ? "" : comparable(component.key(), value));
        }
        return components;
    }

    @SuppressWarnings("unchecked")
    private static <T> Object comparable(final StructuredDataKey<T> key, final Object value) {
        // Java encodes the same text in its own way
        if (value instanceof Tag text) {
            return text(text);
        }
        if (value instanceof Tag[] lines) {
            return Arrays.stream(lines).map(CreativeContentStorage::text).toList();
        }
        final ByteBuf buffer = Unpooled.buffer();
        try {
            key.type().write(buffer, (T) value);
            return ByteBufUtil.hexDump(buffer);
        } finally {
            buffer.release();
        }
    }

    private static String text(final Tag tag) {
        return ProtocolConstants.JAVA_TEXT_COMPONENT_SERIALIZER.deserializeNbtTree(tag).asUnformattedString();
    }

    // Bedrock items record zero damage, which Java leaves out when it sends an item back
    private static int damage(final StructuredDataContainer data) {
        final Integer damage = data.get(StructuredDataKey.DAMAGE);
        return damage != null ? damage : 0;
    }

    private static Enchantments enchantments(final StructuredDataContainer data) {
        final Enchantments stored = data.get(StructuredDataKey.STORED_ENCHANTMENTS1_21_5);
        return stored != null ? stored : data.get(StructuredDataKey.ENCHANTMENTS1_21_5);
    }

    public CreativeItem find(final Item requestedItem) {
        if (requestedItem.isEmpty()) {
            return null;
        }

        final Item normalizedRequestedItem = requestedItem.copy();
        normalizedRequestedItem.setAmount(1);
        final var requested = requestedItem.dataContainer();
        CreativeItem identifierFallback = null;
        for (CreativeItem creativeItem : this.items) {
            if (creativeItem.javaItem().identifier() != requestedItem.identifier()) {
                continue;
            }
            if (creativeItem.javaItem().equals(normalizedRequestedItem)) {
                return creativeItem.withAmount(requestedItem.amount());
            }
            // A shared Java ID alone cannot identify the Bedrock creative network ID.
            final var offered = creativeItem.javaItem().dataContainer();
            if (!sameEnchantments(requested, offered)
                || !samePotion(requested.get(StructuredDataKey.POTION_CONTENTS1_21_2), offered.get(StructuredDataKey.POTION_CONTENTS1_21_2))
                || !sameExplosion(requested.get(StructuredDataKey.FIREWORK_EXPLOSION), offered.get(StructuredDataKey.FIREWORK_EXPLOSION))
                || !Arrays.equals(requested.get(StructuredDataKey.SUSPICIOUS_STEW_EFFECTS), offered.get(StructuredDataKey.SUSPICIOUS_STEW_EFFECTS))
                || !Objects.equals(requested.get(StructuredDataKey.OMINOUS_BOTTLE_AMPLIFIER), offered.get(StructuredDataKey.OMINOUS_BOTTLE_AMPLIFIER))) {
                continue;
            }
            if (identifierFallback == null) {
                identifierFallback = creativeItem;
            }
        }
        return identifierFallback != null ? identifierFallback.withAmount(requestedItem.amount()) : null;
    }

    // Java's creative menu stores a book's enchantments, while translated Bedrock items apply them.
    // Unenchanted catalog items still stand in for enchanted tools, which Bedrock does not offer.
    private static boolean sameEnchantments(final StructuredDataContainer requested, final StructuredDataContainer offered) {
        final Enchantments stored = requested.get(StructuredDataKey.STORED_ENCHANTMENTS1_21_5);
        final Enchantments offeredStored = offered.get(StructuredDataKey.STORED_ENCHANTMENTS1_21_5);
        final Enchantments available = offeredStored != null ? offeredStored : offered.get(StructuredDataKey.ENCHANTMENTS1_21_5);
        if (stored == null && (available == null || available.size() == 0)) {
            return true;
        }
        final Enchantments wanted = stored != null ? stored : requested.get(StructuredDataKey.ENCHANTMENTS1_21_5);
        return wanted != null && available != null && wanted.enchantments().equals(available.enchantments());
    }

    private static boolean sameExplosion(final FireworkExplosion requested, final FireworkExplosion offered) {
        return requested == offered || requested != null && offered != null
            && requested.shape() == offered.shape() && requested.hasTrail() == offered.hasTrail()
            && requested.hasTwinkle() == offered.hasTwinkle() && Arrays.equals(requested.colors(), offered.colors())
            && Arrays.equals(requested.fadeColors(), offered.fadeColors());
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
