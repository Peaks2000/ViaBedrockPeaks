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

import com.viaversion.viaversion.api.minecraft.HolderSet;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.libs.fastutil.ints.IntArrayList;
import com.viaversion.viaversion.libs.fastutil.ints.IntList;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundPackets26_4;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.container.FurnaceContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.RecipeUnlockingContext;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.UnlockedRecipesPacketPayload_PacketType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.CraftingRecipeStorage.Ingredient;
import net.raphimc.viabedrock.protocol.storage.CraftingRecipeStorage.IngredientType;
import net.raphimc.viabedrock.protocol.storage.CraftingRecipeStorage.Recipe;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BedrockRecipeBook {

    private final CraftingRecipeStorage storage;
    private final Set<String> unlocked = new HashSet<>();
    private final Map<Integer, Display> visible = new HashMap<>();
    private Map<Integer, Display> byNetworkId = Map.of();
    private final Map<Result, Integer> groups = new HashMap<>();
    private final Map<Integer, List<Recipe>> alternatives = new HashMap<>();
    private final Map<Ingredient, int[]> choices = new HashMap<>();
    private int nextGroup;
    private int nextId;
    private boolean receivedUnlocks;

    BedrockRecipeBook(final CraftingRecipeStorage storage) {
        this.storage = storage;
    }

    public void update(final UnlockedRecipesPacketPayload_PacketType type, final String[] names) {
        if (type == UnlockedRecipesPacketPayload_PacketType.Empty) {
            return;
        }
        this.receivedUnlocks = true;
        switch (type) {
            case InitiallyUnlockedRecipes -> {
                this.unlocked.clear();
                this.unlocked.addAll(Arrays.asList(names));
            }
            case NewlyUnlockedRecipes -> this.unlocked.addAll(Arrays.asList(names));
            case RemoveUnlockedRecipes -> Arrays.asList(names).forEach(this.unlocked::remove);
            case RemoveAllUnlockedRecipes -> this.unlocked.clear();
        }
    }

    boolean unlocked(final Recipe recipe, final boolean discovery) {
        return !discovery || recipe.unlock() == RecipeUnlockingContext.AlwaysUnlocked.getValue()
            || (!this.receivedUnlocks && recipe.unlock() == -1) || this.unlocked.contains(recipe.name());
    }

    void resetChoices() {
        this.choices.clear();
        this.groups.clear();
        this.nextGroup = 0;
    }

    public boolean contains(final int id) {
        return this.visible.containsKey(id);
    }

    public void sync() {
        final GameRulesStorage rules = this.storage.user().get(GameRulesStorage.class);
        final boolean discovery = !Boolean.FALSE.equals(rules.getGameRule("recipesUnlock"));
        final List<Display> add = new ArrayList<>();
        final Set<Integer> retained = new HashSet<>();
        final Map<Integer, Display> current = new HashMap<>();
        final Set<Integer> activeGroups = new HashSet<>();
        final Map<Layout, Display> layouts = new HashMap<>();
        this.alternatives.clear();
        for (Recipe recipe : this.storage.recipes()) {
            if (!this.unlocked(recipe, discovery)) {
                continue;
            }
            Display display = this.byNetworkId.get(recipe.networkId());
            if (display == null || display.recipe() != recipe) {
                display = this.translate(recipe);
                if (display == null) {
                    continue;
                }
            }
            current.put(recipe.networkId(), display);
            final Display first = layouts.putIfAbsent(display.layout(), display);
            if (first != null) {
                // Distinct Bedrock ingredients can map to the same Java slots. Keep every
                // unlocked way to fill those slots, but only send the layout once.
                this.alternatives.computeIfAbsent(first.id(), ignored -> new ArrayList<>()).add(recipe);
                continue;
            }
            if (!this.visible.containsKey(display.id())) {
                add.add(display);
            }
            activeGroups.add(display.layout().group());
            retained.add(display.id());
        }
        this.groups.values().retainAll(activeGroups);
        this.byNetworkId = current;
        final List<Integer> remove = new ArrayList<>();
        for (Iterator<Display> it = this.visible.values().iterator(); it.hasNext(); ) {
            final Display display = it.next();
            if (!retained.contains(display.id())) {
                remove.add(display.id());
                it.remove();
            }
        }
        if (!remove.isEmpty()) {
            final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_4.RECIPE_BOOK_REMOVE, this.storage.user());
            packet.write(Types.VAR_INT_ARRAY_PRIMITIVE, remove.stream().mapToInt(Integer::intValue).toArray());
            packet.send(BedrockProtocol.class);
        }
        for (int i = 0; i < add.size(); i += 64) {
            final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_4.RECIPE_BOOK_ADD, this.storage.user());
            final List<Display> batch = add.subList(i, Math.min(i + 64, add.size()));
            packet.write(Types.VAR_INT, batch.size());
            for (Display display : batch) {
                this.visible.put(display.id(), display);
                display.writeEntry(packet);
            }
            packet.write(Types.BOOLEAN, false); // incremental
            packet.send(BedrockProtocol.class);
        }
    }

    public void place(final Container menu, final int id, final boolean max) {
        final Display display = this.visible.get(id);
        final InventoryTracker tracker = this.storage.user().get(InventoryTracker.class);
        if (display == null || menu != tracker.getCurrentContainer() || tracker.getPendingCloseContainer() != null) {
            return;
        }
        final Recipe recipe = display.recipe();
        final int width;
        final int start;
        final Container inputs;
        if (menu instanceof FurnaceContainer && menu.type().name().equalsIgnoreCase(recipe.station())) {
            width = 1;
            start = 0;
            inputs = menu;
        } else if (recipe.station().equals("crafting_table") && (menu instanceof InventoryContainer || menu instanceof CraftingTableContainer)) {
            width = menu instanceof InventoryContainer ? 2 : 3;
            start = width == 2 ? 28 : 32;
            inputs = tracker.getHudContainer();
        } else {
            return;
        }
        if (recipe.width() > width || recipe.height() > width || recipe.ingredients().size() > width * width) {
            return;
        }
        final BedrockItem[] grid = Arrays.copyOfRange(inputs.getItems(), start, start + width * width);
        final boolean empty = Arrays.stream(grid).allMatch(BedrockItem::isEmpty);
        final RecipePlacement planner = new RecipePlacement(this.storage, this.storage.user().get(ItemRewriter.class)::maxStackSize);
        List<RecipePlacement.Move> moves = planner.plan(recipe, tracker.getInventoryContainer().getItems(), grid, width, max);
        for (Recipe alternative : this.alternatives.getOrDefault(id, List.of())) {
            if (!moves.isEmpty()) {
                break;
            }
            // A failed plan may have rearranged its copies of the grid and inventory.
            moves = planner.plan(alternative, tracker.getInventoryContainer().getItems(),
                Arrays.copyOfRange(inputs.getItems(), start, start + width * width), width, max);
        }
        if (!moves.isEmpty()) {
            menu.placeRecipe(moves, start);
        } else if (empty) {
            final PacketWrapper ghost = PacketWrapper.create(ClientboundPackets26_4.PLACE_GHOST_RECIPE, this.storage.user());
            ghost.write(Types.VAR_INT, (int) menu.javaContainerId());
            display.writeDisplay(ghost);
            ghost.send(BedrockProtocol.class);
        }
    }

    private Display translate(final Recipe recipe) {
        final ItemRewriter items = this.storage.user().get(ItemRewriter.class);
        final int category = category(recipe.station(), items.getItems().inverse().get(recipe.output().identifier()));
        if (category < 0 || recipe.output().isEmpty() || recipe.ingredients().isEmpty() || recipe.ingredients().size() > 9
            || recipe.shaped() && (recipe.width() < 1 || recipe.width() > 3 || recipe.height() < 1 || recipe.height() > 3)
            || category >= 4 && recipe.ingredients().size() != 1) {
            return null;
        }
        final List<int[]> ingredients = new ArrayList<>();
        for (Ingredient ingredient : recipe.ingredients()) {
            if (ingredient.type() == IngredientType.EMPTY) {
                ingredients.add(new int[0]);
                continue;
            }
            if (ingredient.count() != 1) {
                return null;
            }
            final int[] ids = this.choices.computeIfAbsent(ingredient, key -> choices(items, key));
            if (ids.length == 0 || ids.length > 128) {
                return null;
            }
            ingredients.add(ids);
        }
        if (ingredients.stream().allMatch(ids -> ids.length == 0)) {
            return null;
        }
        final Item result = items.javaItem(recipe.output().copy());
        if (result.isEmpty()) {
            return null;
        }
        final int station = BedrockProtocol.MAPPINGS.getJavaItems().get("minecraft:" + recipe.station());
        final int group = this.group(station, category, result);
        return new Display(this.nextId++, recipe, ingredients, result, station, category, new Layout(group, recipe, ingredients));
    }

    // Java 26.4 recipe_book_category registry order. Bedrock supplies a station, not a Java tab.
    private static int category(final String station, final String result) {
        if (result == null) {
            return -1;
        }
        final boolean block = BedrockProtocol.MAPPINGS.getBedrockToJavaBlockItems().containsKey(result);
        final Set<String> tags = BedrockProtocol.MAPPINGS.getBedrockItemTags().getOrDefault(result, Set.of());
        return switch (station) {
            case "crafting_table" -> {
                if (tags.contains("minecraft:is_tool") || tags.contains("minecraft:is_armor") || tags.contains("minecraft:is_sword")) {
                    yield 2;
                }
                if (result.contains("redstone") || result.endsWith("_button") || result.endsWith("_pressure_plate")
                    || result.endsWith("_piston") || result.equals("minecraft:piston") || result.equals("minecraft:lever")
                    || result.equals("minecraft:repeater") || result.equals("minecraft:comparator")) {
                    yield 1;
                }
                yield block ? 0 : 3;
            }
            case "furnace" -> tags.contains("minecraft:is_food") ? 4 : block ? 5 : 6;
            case "blast_furnace" -> block ? 7 : 8;
            case "smoker" -> 9;
            default -> -1;
        };
    }

    private static int[] choices(final ItemRewriter items, final Ingredient ingredient) {
        if (ingredient.type() == IngredientType.TAG) {
            return BedrockProtocol.MAPPINGS.getBedrockItemTags().entrySet().stream()
                .filter(entry -> entry.getValue().contains(ingredient.value()))
                .mapToInt(entry -> javaId(items, entry.getKey(), 0)).filter(id -> id > 0).distinct().sorted().toArray();
        }
        if (ingredient.type() == IngredientType.ITEM) {
            final int id = javaId(items, ingredient.value(), ingredient.aux());
            if (id > 0) {
                return new int[]{id};
            }
        }
        return new int[0];
    }

    private static int javaId(final ItemRewriter items, final String name, final int aux) {
        final Integer id = items.getItems().get(name);
        return id == null ? 0 : items.javaItem(new BedrockItem(id, (short) aux, (byte) 1)).identifier();
    }

    // Java puts variants in one selectable collection when category and group match.
    int group(final int station, final int category, final Item result) {
        final Result key = new Result(station, category, result.identifier(), result.amount(), components(result));
        return this.groups.computeIfAbsent(key, ignored -> this.nextGroup++);
    }

    // Lore and model components contain arrays. Compare their encoded values, independent
    // of object identity and the order in which components were added to the stack.
    private static Map<StructuredDataKey<?>, ByteBuffer> components(final Item result) {
        if (result.dataContainer().isEmpty()) {
            return Map.of();
        }
        final Map<StructuredDataKey<?>, ByteBuffer> values = new HashMap<>();
        final ByteBuf buffer = Unpooled.buffer();
        try {
            result.dataContainer().data().forEach((key, data) -> {
                buffer.clear();
                buffer.writeBoolean(data.isPresent());
                data.write(buffer);
                values.put(key, ByteBuffer.wrap(ByteBufUtil.getBytes(buffer)).asReadOnlyBuffer());
            });
            return values;
        } finally {
            buffer.release();
        }
    }

    private record Result(int station, int category, int item, int count, Map<StructuredDataKey<?>, ByteBuffer> components) {
    }

    record Layout(int group, boolean shaped, int width, int height, List<IntList> slots) {
        Layout(final int group, final Recipe recipe, final List<int[]> choices) {
            this(group, recipe.shaped(), recipe.width(), recipe.height(), choices.stream().<IntList>map(IntArrayList::wrap).toList());
        }
    }

    private record Display(int id, Recipe recipe, List<int[]> choices, Item result, int station, int category, Layout layout) {

        void writeEntry(final PacketWrapper packet) {
            packet.write(Types.VAR_INT, this.id);
            this.writeDisplay(packet);
            packet.write(Types.OPTIONAL_VAR_INT, this.layout.group());
            packet.write(Types.VAR_INT, this.category);
            packet.write(Types.BOOLEAN, true);
            packet.write(Types.VAR_INT, (int) this.choices.stream().filter(ids -> ids.length != 0).count());
            for (int[] ids : this.choices) {
                if (ids.length != 0) {
                    packet.write(Types.HOLDER_SET, HolderSet.of(ids));
                }
            }
            packet.write(Types.BYTE, (byte) 0); // no toast on initial sync
        }

        void writeDisplay(final PacketWrapper packet) {
            final boolean furnace = this.category >= 4;
            packet.write(Types.VAR_INT, furnace ? 2 : this.recipe.shaped() ? 1 : 0);
            if (!furnace) {
                if (this.recipe.shaped()) {
                    packet.write(Types.VAR_INT, this.recipe.width());
                    packet.write(Types.VAR_INT, this.recipe.height());
                }
                packet.write(Types.VAR_INT, this.choices.size());
            }
            for (int[] ids : this.choices) {
                if (ids.length == 0) {
                    packet.write(Types.VAR_INT, 0); // empty
                } else {
                    if (ids.length > 1) {
                        packet.write(Types.VAR_INT, 10); // composite
                        packet.write(Types.VAR_INT, ids.length);
                    }
                    for (int id : ids) {
                        writeItem(packet, id);
                    }
                }
            }
            if (furnace) {
                packet.write(Types.VAR_INT, 1); // any fuel
            }
            packet.write(Types.VAR_INT, 5); // item stack template
            packet.write(VersionedTypes.V26_4.itemTemplate(), this.result);
            writeItem(packet, this.station);
            if (furnace) {
                packet.write(Types.VAR_INT, this.category <= 6 ? 200 : 100);
                packet.write(Types.FLOAT, 0F);
            }
        }

        private static void writeItem(final PacketWrapper packet, final int id) {
            packet.write(Types.VAR_INT, 4);
            packet.write(Types.VAR_INT, id);
        }

    }

}
