/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;

import java.util.List;
import java.util.Map;

public final class ChunkBlockModelsTest {

    private static BlockState slot(final int note) {
        return BlockState.fromString("minecraft:note_block[instrument=harp,note=" + note + ",powered=false]");
    }

    public static void main(final String[] args) {
        final var states = Map.of(slot(0), 1, slot(1), 2, slot(2), 3, slot(3), 4);
        final var base = new ChunkBlockModels(states, List.of(slot(1)));
        final var content = new InMemoryContent();
        final var cube = new JsonObject();
        final var faces = new JsonObject();
        faces.addProperty("north", "viabedrock:item/test");
        cube.add("textures", faces);
        cube.addProperty("parent", "minecraft:block/cube");
        check(base.add(content, cube, 0) == -1);
        content.put("assets/viabedrock/textures/item/test.png", new byte[]{1});
        check(base.add(content, cube, 45) == -1);
        check(base.add(content, cube, 0) == 3);
        check(base.add(content, cube, 360) == 3);
        check(base.write(content) == 1);
        check(content.contains("assets/viabedrock/textures/block/test.png"));
        check(faces.get("north").getAsString().equals("viabedrock:item/test"));

        final var overlay = new ChunkBlockModels(states, List.of(slot(1)));
        overlay.include(base);
        check(overlay.add(content, cube, 0) == 3);
        check(overlay.add(content, cube, -90) == 4);
        check(overlay.add(content, cube, 180) == -1);
        check(overlay.write(content) == 2);
        final var variants = content.getJson("assets/minecraft/blockstates/note_block.json").getAsJsonObject("variants");
        for (int i = 0; i < 4; i++) {
            final String name = variants.getAsJsonObject("instrument=harp,note=" + i + ",powered=false").get("model").getAsString();
            check(name.equals(i < 2 ? "minecraft:block/note_block" : "viabedrock:block/bedrock_cube_" + (i + 1)));
        }
    }

    private static void check(final boolean valid) {
        if (!valid) {
            throw new AssertionError("Invalid terrain palette");
        }
    }

    private ChunkBlockModelsTest() {
    }

}
