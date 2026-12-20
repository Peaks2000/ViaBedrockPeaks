/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.ByteArrayTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.data.FireworkExplosion;
import com.viaversion.viaversion.api.minecraft.item.data.SuspiciousStewEffect;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;

import java.util.Arrays;

public final class ItemVariants {

    // The Bedrock creative catalog orders dyes from ink sac to bone meal.
    private static final int[] DYES = {
        0x1D1D21, 0xB02E26, 0x5E7C16, 0x835432, 0x3C44AA, 0x8932B8, 0x169C9C, 0x9D9D97,
        0x474F52, 0xF38BAA, 0x80C71F, 0xFED83D, 0x3AB3DA, 0xC74EBD, 0xF9801D, 0xF0F0F0
    };

    // Bedrock flower metadata and effect durations in ticks.
    private static final Stew[] STEWS = {
        new Stew("night_vision", 100), new Stew("jump_boost", 100), new Stew("weakness", 140),
        new Stew("blindness", 140), new Stew("poison", 220), new Stew("saturation", 6),
        new Stew("saturation", 6), new Stew("fire_resistance", 60), new Stew("regeneration", 140),
        new Stew("wither", 140), new Stew("night_vision", 100), new Stew("blindness", 140),
        new Stew("nausea", 140)
    };

    private ItemVariants() {
    }

    public static boolean supports(final String identifier, final int meta) {
        return meta >= 0 && switch (identifier) {
            case "minecraft:firework_star" -> meta < DYES.length;
            case "minecraft:suspicious_stew" -> meta < STEWS.length;
            case "minecraft:ominous_bottle" -> meta <= 4;
            default -> false;
        };
    }

    static void apply(final StructuredDataContainer data, final String identifier, final int meta,
                      final CompoundTag tag, final BedrockMappingData mappings) {
        if (!supports(identifier, meta)) {
            return;
        }
        switch (identifier) {
            case "minecraft:ominous_bottle" -> data.set(StructuredDataKey.OMINOUS_BOTTLE_AMPLIFIER, meta);
            case "minecraft:suspicious_stew" -> {
                final Stew stew = STEWS[meta];
                final int id = mappings.getJavaEffects().get("minecraft:" + stew.effect());
                data.set(StructuredDataKey.SUSPICIOUS_STEW_EFFECTS, new SuspiciousStewEffect[]{new SuspiciousStewEffect(id, stew.ticks())});
            }
            case "minecraft:firework_star" -> data.set(StructuredDataKey.FIREWORK_EXPLOSION, explosion(meta, tag));
        }
    }

    public static FireworkExplosion explosion(final int meta, final CompoundTag tag) {
        final CompoundTag star = tag != null ? tag.getCompoundTag("FireworksItem") : null;
        if (star == null) {
            return new FireworkExplosion(0, new int[]{DYES[meta]}, new int[0], false, false);
        }
        final int[] colors = colors(star.getByteArrayTag("FireworkColor"));
        final int shape = star.getByte("FireworkType");
        return new FireworkExplosion(shape >= 0 && shape <= 4 ? shape : 0,
            colors.length == 0 ? new int[]{DYES[meta]} : colors, colors(star.getByteArrayTag("FireworkFade")),
            star.getBoolean("FireworkTrail"), star.getBoolean("FireworkFlicker"));
    }

    private static int[] colors(final ByteArrayTag dyes) {
        if (dyes == null) {
            return new int[0];
        }
        final byte[] values = dyes.getValue();
        final int[] colors = new int[Math.min(values.length, 256)];
        int size = 0;
        for (int i = 0; i < colors.length; i++) {
            if (values[i] >= 0 && values[i] < DYES.length) {
                colors[size++] = DYES[values[i]];
            }
        }
        return Arrays.copyOf(colors, size);
    }

    private record Stew(String effect, int ticks) {
    }

}
