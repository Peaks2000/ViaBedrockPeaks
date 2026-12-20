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
package net.raphimc.viabedrock.api.resourcepack.definition;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.util.GsonUtil;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.*;
import java.util.logging.Level;

public class TextureDefinitions {

    private final Map<String, List<ItemTextureDefinition>> itemTextures = new HashMap<>();
    private final Map<String, List<ItemTextureDefinition>> terrainTextures = new HashMap<>();
    private final Map<String, Flipbook> flipbooks = new HashMap<>();
    private final Set<String> animatedTextures = new HashSet<>();

    public TextureDefinitions(final ResourcePackStorage resourcePackStorage) {
        for (ResourcePack pack : resourcePackStorage.getPackStackBottomToTop()) {
            this.readAtlas(pack, "textures/item_texture.json", "atlas.items", this.itemTextures);
            this.readAtlas(pack, "textures/terrain_texture.json", "atlas.terrain", this.terrainTextures);
            this.readFlipbooks(pack);
        }
        this.flipbooks.values().forEach(book -> this.animatedTextures.add(book.texture()));
    }

    private void readFlipbooks(final ResourcePack pack) {
        final String path = "textures/flipbook_textures.json";
        final String data = pack.content().getString(path);
        if (data == null) {
            return;
        }
        final JsonArray entries;
        try {
            entries = GsonUtil.getGson().fromJson(data, JsonArray.class);
        } catch (final RuntimeException e) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse " + path + " in pack " + pack.key(), e);
            return;
        }
        if (entries == null) {
            return;
        }
        for (final JsonElement entry : entries) {
            try {
                final JsonObject json = entry.getAsJsonObject();
                final String tile = json.get("atlas_tile").getAsString();
                final String texture = json.get("flipbook_texture").getAsString();
                final int ticks = json.has("ticks_per_frame") ? json.get("ticks_per_frame").getAsInt() : 1;
                final boolean blend = json.has("blend_frames") && json.get("blend_frames").getAsBoolean();
                final List<Integer> frames = new ArrayList<>();
                if (json.has("frames")) {
                    for (final JsonElement frame : json.getAsJsonArray("frames")) {
                        frames.add(frame.getAsInt());
                    }
                }
                if (ticks > 0 && !texture.isEmpty()) {
                    this.flipbooks.put(tile, new Flipbook(texture, ticks, blend, List.copyOf(frames)));
                }
            } catch (final RuntimeException ignored) {
                // A malformed optional animation must not discard the rest of the atlas.
            }
        }
    }

    public Flipbook flipbook(final String tile) {
        return this.flipbooks.get(tile);
    }

    public boolean isAnimatedTexture(final String path) {
        return this.animatedTextures.contains(path);
    }

    private void readAtlas(final ResourcePack pack, final String path, final String atlas,
                           final Map<String, List<ItemTextureDefinition>> target) {
        if (!pack.content().contains(path)) {
            return;
        }
        try {
            final JsonObject definition = pack.content().getJson(path);
            if (definition.has("texture_name") && !atlas.equals(definition.get("texture_name").getAsString())) {
                return;
            }
            final JsonObject textureData = definition.getAsJsonObject("texture_data");
            if (textureData == null) {
                return;
            }
            for (Map.Entry<String, JsonElement> entry : textureData.entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    continue;
                }
                final String name = entry.getKey();
                final JsonElement textures = entry.getValue().getAsJsonObject().get("textures");
                final List<ItemTextureDefinition> resolved = new ArrayList<>();
                if (textures != null && textures.isJsonArray()) {
                    for (JsonElement texture : textures.getAsJsonArray()) {
                        final String texturePath = texturePath(texture);
                        if (texturePath != null) {
                            resolved.add(new ItemTextureDefinition(name, texturePath));
                        }
                    }
                } else {
                    final String texturePath = texturePath(textures);
                    if (texturePath != null) {
                        resolved.add(new ItemTextureDefinition(name, texturePath));
                    }
                }
                if (!resolved.isEmpty()) {
                    target.put(name, List.copyOf(resolved));
                }
            }
        } catch (final RuntimeException e) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to parse " + path + " in pack " + pack.key(), e);
        }
    }

    private static String texturePath(final JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return element.getAsString();
        }
        if (element.isJsonObject()) {
            return texturePath(element.getAsJsonObject().get("path"));
        }
        return null;
    }

    public Map<String, List<ItemTextureDefinition>> itemTextures() {
        return Collections.unmodifiableMap(this.itemTextures);
    }

    public Map<String, List<ItemTextureDefinition>> terrainTextures() {
        return Collections.unmodifiableMap(this.terrainTextures);
    }

    public record Flipbook(String texture, int ticks, boolean blend, List<Integer> frames) { }

    public record ItemTextureDefinition(String name, String texturePath) {
    }

}
