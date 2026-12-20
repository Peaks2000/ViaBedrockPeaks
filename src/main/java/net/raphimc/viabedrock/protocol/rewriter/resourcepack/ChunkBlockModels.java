/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.resourcepack.content.Content;

import java.util.*;

/** Bake full cubes into the terrain mesh. Bedrock note blocks use only the default Java state. */
final class ChunkBlockModels {

    private final Iterator<Map.Entry<BlockState, Integer>> available;
    private final Map<Variant, Integer> assigned = new HashMap<>();
    private final JsonObject variants = new JsonObject();

    ChunkBlockModels(final Map<BlockState, Integer> states, final Collection<BlockState> mapped) {
        final Set<BlockState> reserved = new HashSet<>(mapped);
        final var slots = states.entrySet().stream()
                .filter(entry -> entry.getKey().namespacedIdentifier().equals("minecraft:note_block"))
                .sorted(Map.Entry.comparingByValue()).toList();
        for (final var slot : slots) {
            this.variants.add(key(slot.getKey()), model("minecraft:block/note_block", 0));
        }
        this.available = slots.stream().filter(slot -> !reserved.contains(slot.getKey())
                && !("harp".equals(slot.getKey().properties().get("instrument")) && "0".equals(slot.getKey().properties().get("note")))).iterator();
    }

    void include(final ChunkBlockModels base) {
        for (int i = 0; i < base.assigned.size(); i++) {
            this.available.next();
        }
        this.assigned.putAll(base.assigned);
        base.variants.entrySet().forEach(entry -> this.variants.add(entry.getKey(), entry.getValue()));
    }

    private static String key(final BlockState state) {
        return String.join(",", new TreeMap<>(state.properties()).entrySet().stream().map(Object::toString).toList());
    }

    private static JsonObject model(final String path, final int rotation) {
        final JsonObject model = new JsonObject();
        model.addProperty("model", path);
        if (rotation != 0) {
            model.addProperty("y", rotation);
        }
        return model;
    }

    int add(final Content output, final JsonObject cube, final int rotation) {
        if (rotation % 90 != 0 || !cube.has("parent") || !"minecraft:block/cube".equals(cube.get("parent").getAsString())) {
            return -1;
        }
        final JsonObject textures = cube.getAsJsonObject("textures");
        final Variant variant = new Variant(textures, Math.floorMod(rotation, 360));
        final Integer existing = this.assigned.get(variant);
        if (existing != null) {
            return existing;
        }
        if (!this.available.hasNext()) {
            return -1;
        }

        // Java stitches the block and item atlases separately. Keep inventory models on the item atlas.
        final JsonObject terrain = cube.deepCopy();
        for (final var face : textures.entrySet()) {
            final String texture = face.getValue().getAsString();
            if (!texture.startsWith("viabedrock:item/")) {
                return -1;
            }
            final String path = texture.substring("viabedrock:item/".length());
            final byte[] image = output.get("assets/viabedrock/textures/item/" + path + ".png");
            if (image == null) {
                return -1;
            }
            final String blockPath = "assets/viabedrock/textures/block/" + path + ".png";
            output.put(blockPath, image);
            final byte[] metadata = output.get("assets/viabedrock/textures/item/" + path + ".png.mcmeta");
            if (metadata != null) {
                output.put(blockPath + ".mcmeta", metadata);
            }
            terrain.getAsJsonObject("textures").addProperty(face.getKey(), "viabedrock:block/" + path);
        }

        final var slot = this.available.next();
        final String path = "block/bedrock_cube_" + slot.getValue();
        output.putJson("assets/viabedrock/models/" + path + ".json", terrain);
        this.variants.add(key(slot.getKey()), model("viabedrock:" + path, variant.rotation()));
        this.assigned.put(variant, slot.getValue());
        return slot.getValue();
    }

    int write(final Content output) {
        if (!this.assigned.isEmpty()) {
            final JsonObject definition = new JsonObject();
            definition.add("variants", this.variants);
            output.putJson("assets/minecraft/blockstates/note_block.json", definition);
        }
        return this.assigned.size();
    }

    private record Variant(JsonObject textures, int rotation) { }

}
