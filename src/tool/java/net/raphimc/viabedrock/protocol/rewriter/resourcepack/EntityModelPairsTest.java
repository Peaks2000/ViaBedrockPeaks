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
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.data.bedrock.controller.ModelBindings;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Regression checks for aligned arrays and conservative fallback in the pack converter. */
public final class EntityModelPairsTest {

    private EntityModelPairsTest() {
    }

    public static void main(final String[] args) {
        checkInheritedGeometry();
        final String controller = """
                {"format_version":"1.8.0","render_controllers":{"controller.render.test":{
                    "arrays":{"geometries":{"array.g":["Geometry.a","Geometry.b"]},
                              "textures":{"array.t":["Texture.first","Texture.second"]}},
                    "geometry":"array.g[query.variant]","textures":["array.t[query.variant]"]
                }}}
                """;
        final var shapes = Map.of("a", "model.a", "b", "model.b");
        final var textures = new LinkedHashMap<String, String>();
        textures.put("first", "skin.a");
        textures.put("second", "skin.b");
        textures.put("alias", "skin.b");
        final var actor = BedrockEntityData.builder("test:variants").geometries(shapes).textures(textures)
                .controllers(List.of(new BedrockActorData.RenderController("controller.render.test", ""))).build();
        final var pairs = bindings(actor, controller);
        if (!pairs.contains(new ModelBindings.Binding("a", "first")) || !pairs.contains(new ModelBindings.Binding("b", "second")) || pairs.contains(new ModelBindings.Binding("b", "first")) || pairs.contains(new ModelBindings.Binding("a", "second"))) {
            throw new AssertionError("Aligned arrays should produce only reachable pairs");
        }
        final var aliased = bindings(actor, controller.replace("Texture.second", "Texture.alias"));
        if (!aliased.contains(new ModelBindings.Binding("b", "second")) || aliased.contains(new ModelBindings.Binding("b", "alias"))) {
            throw new AssertionError("Aliases must use the same first key as CustomEntity");
        }
        for (final String independent : new String[]{
                controller.replace("array.t[query.variant]", "array.t[query.mark_variant]"),
                controller.replace("query.variant", "math.random_integer(0, 1)"),
                controller.replace("Texture.second", "variable.dynamic"),
                controller.replace(",\"Texture.second\"", ""),
                controller.replace("array.t[query.variant]", "Texture.first")}) {
            if (!bindings(actor, independent).contains(new ModelBindings.Binding("b", "first"))) {
                throw new AssertionError("Ambiguous controllers must retain independent combinations");
            }
        }
    }

    private static void checkInheritedGeometry() {
        final var pack = new InMemoryContent();
        pack.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"00000000-0000-4000-8000-000000000002","version":[1,0,0],"name":"Test"}}
                """);
        pack.putString("models/entity/child.json", """
                {"geometry.child:geometry.base":{}}
                """);
        final String geometry = """
                {"geometry.base":{"bones":[{"name":"body","pivot":[0,0,0],"cubes":[{"origin":[0,0,0],"size":[1,1,1],"uv":[0,0]}]}]}}
                """;
        pack.putString("models/shared.json", geometry);
        pack.putString("models/mobs.json", geometry.replace("geometry.base", "geometry.zombie"));
        pack.putString("models/blocks/test.json", geometry.replace("geometry.base", "geometry.block"));
        final var models = new ResourcePackStorage(List.of(new ResourcePack(pack))).getModels();
        if (!models.entityModels().keySet().equals(Set.of("geometry.child")) || models.getLegacyMobModel("geometry.zombie") == null || models.getBlockModel("geometry.block") == null) {
            throw new AssertionError("Shared parents, legacy mob overrides and block models must stay separate");
        }
        final var child = models.getEntityModel("geometry.child").toJavaItemModel("viabedrock:test", ItemExportOptions.MODERN);
        if (child.toJson().getAsJsonArray("elements").size() != 1) {
            throw new AssertionError("Child model lost the cube inherited from a separate file");
        }
    }

    private static Set<ModelBindings.Binding> bindings(final BedrockEntityData actor, final String json) {
        final var controller = BedrockControllerParser.parse(json).get(0);
        return ModelBindings.collect(actor, id -> controller);
    }

}
