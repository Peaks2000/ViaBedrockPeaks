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

import com.viaversion.nbt.tag.*;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.Enchant_Type;
import net.raphimc.viabedrock.protocol.model.BedrockItem;

import java.util.List;
import java.util.Set;

/**
 * Predicts Bedrock anvil renaming and enchanting. Durability repair is not predicted.
 */
public final class AnvilCombine {

    private static final List<Set<Enchant_Type>> EXCLUSIVE = List.of(
        Set.of(Enchant_Type.Protection, Enchant_Type.FireProtection, Enchant_Type.BlastProtection, Enchant_Type.ProjectileProtection),
        Set.of(Enchant_Type.Sharpness, Enchant_Type.Smite, Enchant_Type.BaneOfArthropods, Enchant_Type.Density, Enchant_Type.Breach),
        Set.of(Enchant_Type.SilkTouch, Enchant_Type.Fortune),
        Set.of(Enchant_Type.Infinity, Enchant_Type.Mending),
        Set.of(Enchant_Type.Multishot, Enchant_Type.Piercing),
        Set.of(Enchant_Type.DepthStrider, Enchant_Type.FrostWalker),
        Set.of(Enchant_Type.Riptide, Enchant_Type.Loyalty),
        Set.of(Enchant_Type.Riptide, Enchant_Type.Channeling)
    );

    private AnvilCombine() {
    }

    /**
     * @param rename the text in the Java rename box, or null if it was never edited. Blank removes a custom name.
     * @return the result, or an empty item if the anvil has nothing to do
     */
    public static BedrockItem combine(final BedrockItem input, final String inputName, final BedrockItem material,
                                      final String materialName, final String rename) {
        if (input.isEmpty()) {
            return BedrockItem.empty();
        }
        final CompoundTag tag = input.tag() != null ? input.tag().copy() : new CompoundTag();
        boolean changed = false;

        if (!material.isEmpty()) {
            final boolean book = "minecraft:enchanted_book".equals(materialName);
            if (input.amount() != 1 || !(book || material.identifier() == input.identifier())
                || material.tag() == null || !(material.tag().get("ench") instanceof ListTag<?> added)) {
                return BedrockItem.empty();
            }
            final ListTag<CompoundTag> enchantments = enchantments(tag);
            boolean applied = false;
            for (Object entry : added) {
                applied |= add(enchantments, (CompoundTag) entry, inputName);
            }
            if (!applied) {
                return BedrockItem.empty();
            }
            tag.put("ench", enchantments);
            tag.putInt("RepairCost", Math.max(repairCost(input), repairCost(material)) * 2 + 1);
            changed = true;
        }

        if (rename != null) {
            final CompoundTag display = tag.get("display") instanceof CompoundTag existing ? existing : new CompoundTag();
            final String current = display.getString("Name", "");
            if (rename.isBlank() && display.contains("Name")) {
                display.remove("Name");
                changed = true;
            } else if (!rename.isBlank() && !rename.equals(current)) {
                display.putString("Name", rename);
                changed = true;
            }
            if (display.isEmpty()) {
                tag.remove("display");
            } else {
                tag.put("display", display);
            }
        }

        if (!changed) {
            return BedrockItem.empty();
        }
        final BedrockItem result = input.copy();
        result.setTag(tag.isEmpty() ? null : tag);
        return result;
    }

    private static int repairCost(final BedrockItem item) {
        return item.tag() != null && item.tag().get("RepairCost") instanceof NumberTag cost ? cost.asInt() : 0;
    }

    private static ListTag<CompoundTag> enchantments(final CompoundTag tag) {
        final ListTag<CompoundTag> list = new ListTag<>(CompoundTag.class);
        if (tag.get("ench") instanceof ListTag<?> existing) {
            for (Object entry : existing) {
                list.add(((CompoundTag) entry).copy());
            }
        }
        return list;
    }

    private static boolean add(final ListTag<CompoundTag> enchantments, final CompoundTag added, final String itemName) {
        if (!(added.get("id") instanceof NumberTag id) || !(added.get("lvl") instanceof NumberTag level)) {
            return false;
        }
        final Enchant_Type type = Enchant_Type.getByValue(id.asInt());
        if (type == null || !applies(type, itemName)) {
            return false;
        }
        for (CompoundTag existing : enchantments) {
            final int existingId = ((NumberTag) existing.get("id")).asInt();
            if (existingId == id.asInt()) {
                final int old = ((NumberTag) existing.get("lvl")).asInt();
                final int combined = old == level.asInt() ? Math.max(old, Math.min(maxLevel(type), old + 1)) : Math.max(old, level.asInt());
                existing.putShort("lvl", (short) combined);
                return combined != old;
            }
            final Enchant_Type existingType = Enchant_Type.getByValue(existingId);
            if (EXCLUSIVE.stream().anyMatch(group -> group.contains(type) && group.contains(existingType))) {
                return false;
            }
        }
        final CompoundTag entry = new CompoundTag();
        entry.putShort("id", (short) id.asInt());
        entry.putShort("lvl", (short) level.asInt());
        enchantments.add(entry);
        return true;
    }

    private static int maxLevel(final Enchant_Type type) {
        return switch (type) {
            case Efficiency, Sharpness, Smite, BaneOfArthropods, Power, Impaling, Density -> 5;
            case Protection, FireProtection, FeatherFalling, BlastProtection, ProjectileProtection, Piercing, Breach -> 4;
            case Thorns, Respiration, DepthStrider, Looting, Unbreaking, Fortune, LuckOfTheSea, Lure, Loyalty,
                 Riptide, QuickCharge, SoulSpeed, SwiftSneak, WindBurst, Lunge -> 3;
            case Knockback, FireAspect, Punch, FrostWalker -> 2;
            default -> 1;
        };
    }

    private static boolean applies(final Enchant_Type type, final String itemName) {
        if (itemName == null) {
            return false;
        }
        final String item = itemName.substring(itemName.indexOf(':') + 1);
        if (item.equals("enchanted_book")) {
            return true;
        }
        final boolean helmet = item.endsWith("_helmet");
        final boolean boots = item.endsWith("_boots");
        final boolean leggings = item.endsWith("_leggings");
        final boolean armor = helmet || boots || leggings || item.endsWith("_chestplate");
        final boolean sword = item.endsWith("_sword");
        final boolean axe = item.endsWith("_axe");
        final boolean spear = item.endsWith("_spear");
        final boolean tool = axe || item.endsWith("_pickaxe") || item.endsWith("_shovel") || item.endsWith("_hoe");
        final boolean mace = item.equals("mace");
        final boolean durable = armor || tool || sword || spear || mace || Set.of("bow", "crossbow", "trident", "fishing_rod",
            "shears", "elytra", "shield", "brush", "flint_and_steel", "carrot_on_a_stick", "warped_fungus_on_a_stick").contains(item);
        final boolean wearable = armor || item.equals("elytra") || item.equals("carved_pumpkin") || item.endsWith("_head") || item.endsWith("_skull");
        return switch (type) {
            case Unbreaking, Mending -> durable;
            case CurseOfVanishing -> durable || wearable || item.equals("compass");
            case CurseOfBinding -> wearable;
            case Protection, FireProtection, BlastProtection, ProjectileProtection, Thorns -> armor;
            case Respiration, AquaAffinity -> helmet;
            case FeatherFalling, DepthStrider, FrostWalker, SoulSpeed -> boots;
            case SwiftSneak -> leggings;
            case Sharpness -> sword || axe || spear;
            case Smite, BaneOfArthropods -> sword || axe || spear || mace;
            case Knockback, Looting -> sword || spear;
            case FireAspect -> sword || spear || mace;
            case Efficiency -> tool || item.equals("shears");
            case SilkTouch, Fortune -> tool;
            case Power, Punch, Flame, Infinity -> item.equals("bow");
            case Multishot, Piercing, QuickCharge -> item.equals("crossbow");
            case Impaling, Riptide, Loyalty, Channeling -> item.equals("trident");
            case LuckOfTheSea, Lure -> item.equals("fishing_rod");
            case Density, Breach, WindBurst -> mace;
            case Lunge -> spear;
            default -> false;
        };
    }

}
