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
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.model.BlockProperties;
import net.raphimc.viabedrock.tool.ToolPlatform;

public final class BlockPaletteTest {

    public static void main(final String[] args) throws Throwable {
        ToolPlatform.init();
        try {
            BedrockProtocol.MAPPINGS.load();
            final BlockStateRewriter minimal = new BlockStateRewriter(new BlockProperties[0], false);
            // 1.26.70 servers can omit vanilla definitions. The five built-in walls still
            // precede air in the sorted registry, contributing 5 * 162 states.
            checkAir(minimal, 18571);
            for (String name : new String[]{"packed_ice_brick_wall", "snow_brick_wall", "calcite_wall",
                "polished_calcite_wall", "polished_calcite_brick_wall", "calcite_pillar"}) {
                final var states = minimal.validBlockStates("minecraft:" + name);
                if (states == null || states.size() != (name.endsWith("_wall") ? 162 : 3)) {
                    throw new AssertionError("Missing built-in states for " + name);
                }
                if (minimal.javaId(states.firstInt()) <= ProtocolConstants.JAVA_AIR_ID) {
                    throw new AssertionError(name + " should still be solid");
                }
            }
            if (minimal.validBlockStates("minecraft:white_concrete_slab") != null) {
                throw new AssertionError("Unregistered data-driven slab was added");
            }

            // A custom identifier sorted before air must move its ID by exactly one.
            final BlockProperties[] custom = {definition("test:lamp")};
            checkAir(new BlockStateRewriter(custom, false), 18572);

            final BlockProperties[] definitions = BedrockProtocol.MAPPINGS.getBedrockDataDrivenBlocks().stream()
                .map(BlockPaletteTest::definition).toArray(BlockProperties[]::new);
            checkAir(new BlockStateRewriter(definitions, false), 19888);
            checkAir(new BlockStateRewriter(definitions, true), -604749536);
            checkAir(new BlockStateRewriter(new BlockProperties[0], true), -604749536);
        } finally {
            ToolPlatform.shutdown();
        }
    }

    private static BlockProperties definition(final String name) {
        final CompoundTag properties = new CompoundTag();
        properties.put("vanilla_block_data", new CompoundTag());
        properties.put("menu_category", new CompoundTag());
        return new BlockProperties(name, properties);
    }

    private static void checkAir(final BlockStateRewriter rewriter, final int expected) {
        final int actual = rewriter.bedrockId(BedrockBlockState.AIR);
        if (actual != expected || rewriter.javaId(expected) != ProtocolConstants.JAVA_AIR_ID) {
            throw new AssertionError("Expected air at " + expected + ", got " + actual);
        }
    }

    private BlockPaletteTest() {
    }

}
