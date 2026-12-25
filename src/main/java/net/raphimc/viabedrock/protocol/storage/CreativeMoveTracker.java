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
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.item.Item;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.model.BedrockItem;

import java.util.ArrayList;
import java.util.List;

/**
 * Java's creative screen moves an item by clearing one slot and creating the item in another. Bedrock's creative
 * catalog only offers plain items, so doing the same there would strip enchantments, names and container contents.
 * This keeps the real item in place after Java picks it up, until Java shows where it went or discards it.
 */
public final class CreativeMoveTracker {

    private final List<Change> changes = new ArrayList<>();
    private final List<Held> held = new ArrayList<>(); // Newest first

    public void queue(final Change change) {
        this.changes.add(change);
    }

    /** One Java click can change several slots, in slot order. They are only meaningful together. */
    public List<Change> takeChanges() {
        final List<Change> taken = new ArrayList<>(this.changes);
        this.changes.clear();
        return taken;
    }

    /**
     * @param keep the amount which Java still shows in the slot
     */
    public void hold(final Slot slot, final int keep) {
        this.release(slot);
        this.held.add(0, new Held(slot, slot.item().copy(), keep));
    }

    public void release(final Slot slot) {
        this.held.removeIf(entry -> entry.slot().equals(slot));
    }

    /** Forgets items which have been moved, or which the server has replaced. */
    public void prune() {
        this.held.removeIf(entry -> entry.available() <= 0);
    }

    public void clear() {
        this.held.clear();
    }

    public List<Held> held() {
        return List.copyOf(this.held);
    }

    public boolean isHeld(final Slot slot) {
        return this.held.stream().anyMatch(entry -> entry.slot().equals(slot) && entry.available() > 0);
    }

    public record Slot(Container container, int slot) {

        public BedrockItem item() {
            return this.container.getItem(this.slot);
        }

        public Item javaItem() {
            return this.container.getJavaItem(this.slot);
        }
    }

    /**
     * @param slot the changed slot, or null for an item which Java dropped into the world
     */
    public record Change(Slot slot, Item item) {
    }

    public record Held(Slot slot, BedrockItem item, int keep) {

        public int available() {
            final BedrockItem current = this.slot.item();
            return current.isEmpty() || current.isDifferent(this.item) ? 0 : current.amount() - this.keep;
        }
    }

}
