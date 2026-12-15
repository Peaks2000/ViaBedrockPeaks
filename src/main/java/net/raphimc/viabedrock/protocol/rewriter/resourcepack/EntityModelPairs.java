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

import org.cube.converter.data.bedrock.controller.BedrockRenderController;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

/** Narrow the Cartesian product only when every controller selects aligned arrays. */
final class EntityModelPairs {

    private static final Pattern INDEXED = Pattern.compile(
            "(array\\.[a-z0-9_]+)\\[((?:q|query)\\.(?:variant|mark_variant|skin_id|property\\('[a-z0-9_:.-]+'\\))(?:\\s*[-+]\\s*[0-9]+)?)\\]",
            Pattern.CASE_INSENSITIVE);
    private static final BiPredicate<String, String> ALL = (geometry, texture) -> true;

    private EntityModelPairs() {
    }

    static BiPredicate<String, String> selector(final Map<String, String> geometries, final Map<String, String> textures,
                                               final List<BedrockRenderController> controllers) {
        if (controllers.isEmpty() || geometries.size() < 2 || textures.size() < 2) {
            return ALL;
        }
        final Map<String, String> geometryKeys = keys("geometry.", geometries);
        final Map<String, String> textureKeys = keys("texture.", textures);
        final Map<String, Set<String>> pairs = new HashMap<>();
        for (final BedrockRenderController controller : controllers) {
            if (controller == null || controller.textureExpressions().isEmpty()) {
                return ALL;
            }
            final var geometry = INDEXED.matcher(controller.geometryExpression().trim());
            if (!geometry.matches()) {
                return ALL;
            }
            final List<String> shapes = array(controller.geometries(), geometry.group(1));
            if (shapes.isEmpty()) {
                return ALL;
            }
            for (final String expression : controller.textureExpressions()) {
                final var texture = INDEXED.matcher(expression.trim());
                if (!texture.matches() || !geometry.group(2).equals(texture.group(2))) {
                    return ALL;
                }
                final List<String> skins = array(controller.textures(), texture.group(1));
                if (skins.size() != shapes.size()) {
                    return ALL;
                }
                for (int i = 0; i < shapes.size(); i++) {
                    final String shape = geometryKeys.get(shapes.get(i).trim().toLowerCase(Locale.ROOT));
                    final String skin = textureKeys.get(skins.get(i).trim().toLowerCase(Locale.ROOT));
                    if (shape == null || skin == null) {
                        return ALL;
                    }
                    pairs.computeIfAbsent(shape, ignored -> new HashSet<>()).add(skin);
                }
            }
        }
        return (shape, skin) -> pairs.getOrDefault(shape, Set.of()).contains(skin);
    }

    private static List<String> array(final List<BedrockRenderController.Array> arrays, final String name) {
        List<String> values = null;
        for (final var array : arrays) {
            if (array.name().equalsIgnoreCase(name)) {
                if (values != null) {
                    return List.of();
                }
                values = array.values();
            }
        }
        return values != null ? values : List.of();
    }

    private static Map<String, String> keys(final String prefix, final Map<String, String> entries) {
        // CustomEntity maps the evaluated path back to the first key, including aliases.
        final Map<String, String> canonical = new HashMap<>();
        final Map<String, String> result = new HashMap<>();
        for (final var entry : entries.entrySet()) {
            final String name = prefix + entry.getKey().toLowerCase(Locale.ROOT);
            if (result.put(name, canonical.computeIfAbsent(entry.getValue(), ignored -> entry.getKey())) != null) {
                return Map.of();
            }
        }
        return result;
    }

}
