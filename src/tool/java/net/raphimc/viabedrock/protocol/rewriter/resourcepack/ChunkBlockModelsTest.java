/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;

public final class ChunkBlockModelsTest {

    private static BlockState slot(final int note) {
        return BlockState.fromString("minecraft:note_block[instrument=harp,note=" + note + ",powered=false]");
    }

    public static void main(final String[] args) {
        checkFlipbooks();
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

    private static void checkFlipbooks() {
        final var pack = new InMemoryContent();
        pack.putString("manifest.json", """
            {"format_version":2,"header":{"uuid":"00000000-0000-4000-8000-000000000002","version":[1,0,0],"name":"Test"}}
            """);
        pack.putString("textures/terrain_texture.json", """
            {"texture_data":{"gate":{"textures":"textures/gate"},"trim":{"textures":"textures/trim"},
                "trim_animated":{"textures":"textures/trim_animated"},"static":{"textures":"textures/gate"},
                "single":{"textures":"textures/gate"},"invalid":{"textures":"textures/invalid"},"square":{"textures":"textures/square"}}}
            """);
        pack.putString("textures/flipbook_textures.json", """
            [{},{"atlas_tile":"gate","flipbook_texture":"textures/gate","ticks_per_frame":10},
             {"atlas_tile":"trim_animated","flipbook_texture":"textures/trim_animated","frames":[1,0],"blend_frames":true},
             {"atlas_tile":"single","flipbook_texture":"textures/gate","frames":[2]},
             {"atlas_tile":"invalid","flipbook_texture":"textures/invalid","frames":[8]},
             {"atlas_tile":"square","flipbook_texture":"textures/square"}]
            """);
        final var definitions = new JsonObject();
        for (final String tile : List.of("gate", "trim", "trim_animated", "static", "single", "invalid", "square")) {
            final JsonObject block = new JsonObject();
            block.addProperty("textures", tile);
            definitions.add("test:" + tile, block);
            final var image = new BufferedImage(16, tile.equals("square") ? 16 : 128, BufferedImage.TYPE_INT_ARGB);
            if (tile.equals("gate")) {
                image.setRGB(0, 32, 0xFF1299CA);
            }
            pack.putPngImage("textures/" + tile + ".png", image);
        }
        pack.putJson("blocks.json", definitions);
        final var packs = new ResourcePackStorage(List.of(new ResourcePack(pack)));
        final var output = new InMemoryContent();
        new CustomBlockResourceRewriter().submitTasks(packs, task -> output.putAll(task.get()));
        final String prefix = "assets/viabedrock/textures/item/custom_blocks/";
        final String suffix = ".png.mcmeta";
        check(output.getJson(prefix + "gate/gate" + suffix).getAsJsonObject("animation").get("frametime").getAsInt() == 10);
        final var trim = output.getJson(prefix + "trim_animated/trim_animated" + suffix).getAsJsonObject("animation");
        check(trim.get("frames").toString().equals("[1,0]") && trim.get("interpolate").getAsBoolean());
        check(!output.contains(prefix + "trim/trim" + suffix));
        check(output.getImage(prefix + "trim/trim.png").getImage().getHeight() == 16);
        final var single = output.getImage(prefix + "gate/single.png").getImage();
        check(single.getHeight() == 16 && single.getRGB(0, 0) == 0xFF1299CA);
        check(output.getImage(prefix + "gate/gate.png").getImage().getHeight() == 128);
        check(output.contains(prefix + "gate.png") && output.getFilesDeep(prefix, suffix).size() == 2);

        final var palette = new ChunkBlockModels(Map.of(slot(2), 3), List.of());
        final var cube = output.getJson("assets/viabedrock/models/custom_blocks/test/gate/world.json");
        check(palette.add(output, cube, 0) == 3);
        check(output.getString(prefix + "gate/gate" + suffix).equals(output.getString(prefix.replace("/item/", "/block/") + "gate/gate" + suffix)));
    }

    private static void check(final boolean valid) {
        if (!valid) {
            throw new AssertionError("Invalid terrain palette");
        }
    }

    private ChunkBlockModelsTest() {
    }

}
