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

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.storage.CraftingRecipeStorage.Ingredient;
import net.raphimc.viabedrock.protocol.storage.CraftingRecipeStorage.IngredientType;
import net.raphimc.viabedrock.protocol.storage.CraftingRecipeStorage.Recipe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.ToIntFunction;

/** Plans transfers on copies. No predicted slots change until the entire layout fits. */
public final class RecipePlacement {

    private final CraftingRecipeStorage storage;
    private final ToIntFunction<BedrockItem> stackLimit;

    RecipePlacement(final CraftingRecipeStorage storage, final ToIntFunction<BedrockItem> stackLimit) {
        this.storage = storage;
        this.stackLimit = stackLimit;
    }

    List<Move> plan(final Recipe recipe, final BedrockItem[] inventory, final BedrockItem[] grid, final int width, final boolean max) {
        final Ingredient[] layout = layout(recipe, width);
        if (layout == null || grid.length != layout.length) {
            return List.of();
        }

        final List<Move> moves = new ArrayList<>();
        int minimum = Integer.MAX_VALUE;
        boolean matches = true;
        for (int slot = 0; slot < grid.length; slot++) {
            if (layout[slot] == null) {
                matches &= grid[slot].isEmpty();
            } else {
                matches &= this.storage.matches(layout[slot], grid[slot]);
                minimum = Math.min(minimum, grid[slot].amount());
            }
        }
        if (minimum == Integer.MAX_VALUE) {
            return List.of();
        }
        if (!matches) {
            for (int slot = 0; slot < grid.length; slot++) {
                if (!grid[slot].isEmpty() && !this.returnStack(inventory, grid[slot], slot, moves)) {
                    return List.of();
                }
            }
            Arrays.fill(grid, BedrockItem.empty());
            minimum = 0;
        }

        final List<BedrockItem> stacks = new ArrayList<>();
        final int[] counts = new int[inventory.length];
        for (BedrockItem item : inventory) {
            if (item.isEmpty()) {
                continue;
            }
            int index = 0;
            while (index < stacks.size() && item.isDifferent(stacks.get(index))) {
                index++;
            }
            if (index == stacks.size()) {
                stacks.add(item.copy());
            }
            counts[index] += item.amount();
        }

        int low = minimum + 1;
        int high = max ? 64 : low;
        int[] best = null;
        int amount = 0;
        while (low <= high) {
            final int target = (low + high) / 2;
            final int[] selected = this.assign(layout, grid, stacks, counts.clone(), target);
            if (selected == null) {
                high = target - 1;
            } else {
                best = selected;
                amount = target;
                low = target + 1;
            }
        }
        if (best == null) {
            return List.of();
        }
        for (int slot = 0; slot < grid.length; slot++) {
            if (best[slot] < 0) {
                continue;
            }
            int remaining = amount - grid[slot].amount();
            for (int i = 0; i < inventory.length && remaining > 0; i++) {
                final BedrockItem source = inventory[i];
                if (source.isEmpty() || source.isDifferent(stacks.get(best[slot]))) {
                    continue;
                }
                final int count = Math.min(remaining, source.amount());
                moves.add(new Move(i, slot, count, true));
                source.setAmount(source.amount() - count);
                remaining -= count;
            }
            if (remaining > 0) {
                return List.of();
            }
        }
        return moves;
    }

    private boolean returnStack(final BedrockItem[] inventory, final BedrockItem item, final int slot, final List<Move> moves) {
        int left = item.amount();
        for (boolean empty : new boolean[]{false, true}) {
            for (int i = 0; i < inventory.length && left > 0; i++) {
                if (inventory[i].isEmpty() != empty || !empty && item.isDifferent(inventory[i])) {
                    continue;
                }
                final int existing = empty ? 0 : inventory[i].amount();
                final int count = Math.min(left, this.stackLimit.applyAsInt(item) - existing);
                if (count > 0) {
                    inventory[i] = item.copy();
                    inventory[i].setAmount(existing + count);
                    moves.add(new Move(i, slot, count, false));
                    left -= count;
                }
            }
        }
        return left == 0;
    }

    private int[] assign(final Ingredient[] layout, final BedrockItem[] grid, final List<BedrockItem> stacks, final int[] available, final int target) {
        final int[] selected = new int[layout.length];
        Arrays.fill(selected, -1);
        for (int slot = 0; slot < grid.length; slot++) {
            if (grid[slot].isEmpty() || grid[slot].amount() >= target) {
                continue;
            }
            int index = 0;
            while (index < stacks.size() && stacks.get(index).isDifferent(grid[slot])) {
                index++;
            }
            if (index == stacks.size() || target > this.stackLimit.applyAsInt(grid[slot])
                || (available[index] -= target - grid[slot].amount()) < 0) {
                return null;
            }
            selected[slot] = index;
        }
        for (int slot = 0; slot < grid.length; slot++) {
            if (layout[slot] != null && grid[slot].isEmpty()
                && !this.allocate(slot, layout, stacks, available, target, selected, new boolean[stacks.size()])) {
                return null;
            }
        }
        return selected;
    }

    // A tag may also accept the only stack needed by a later exact ingredient.
    private boolean allocate(final int slot, final Ingredient[] layout, final List<BedrockItem> stacks, final int[] available,
                             final int target, final int[] selected, final boolean[] seen) {
        for (int i = 0; i < stacks.size(); i++) {
            final BedrockItem item = stacks.get(i);
            if (seen[i] || target > this.stackLimit.applyAsInt(item) || !this.storage.matches(layout[slot], item)) {
                continue;
            }
            seen[i] = true;
            if (available[i] >= target) {
                available[i] -= target;
                selected[slot] = i;
                return true;
            }
            for (int previous = 0; previous < selected.length; previous++) {
                if (selected[previous] == i && this.allocate(previous, layout, stacks, available, target, selected, seen)) {
                    selected[slot] = i;
                    return true;
                }
            }
        }
        return false;
    }

    static Ingredient[] layout(final Recipe recipe, final int width) {
        if (recipe.width() > width || recipe.height() > width || recipe.ingredients().size() > width * width) {
            return null;
        }
        final Ingredient[] layout = new Ingredient[width * width];
        for (int i = 0; i < recipe.ingredients().size(); i++) {
            final Ingredient ingredient = recipe.ingredients().get(i);
            if (ingredient.type() != IngredientType.EMPTY) {
                final int x = recipe.shaped() ? i % recipe.width() + (width - recipe.width()) / 2 : i % width;
                final int y = recipe.shaped() ? i / recipe.width() + (width - recipe.height()) / 2 : i / width;
                layout[y * width + x] = ingredient;
            }
        }
        return layout;
    }

    public record Move(int inventorySlot, int gridSlot, int count, boolean toGrid) {
    }

}
