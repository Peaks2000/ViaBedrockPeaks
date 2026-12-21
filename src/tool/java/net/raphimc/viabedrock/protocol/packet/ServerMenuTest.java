/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

public final class ServerMenuTest {

    private ServerMenuTest() {
    }

    public static void main(final String[] args) {
        chestMinecart();
        for (final String tag : new String[]{CustomBlockTags.CHEST, CustomBlockTags.TRAPPED_CHEST, CustomBlockTags.ENDER_CHEST,
            CustomBlockTags.BARREL, CustomBlockTags.SHULKER_BOX}) {
            final ChestContainer chest = create(tag, 27);
            if (chest.awaitingContents() || chest.resolveContentSize(36, false) != chest
                || chest.resolveContentSize(27, true) != chest || chest.resolveContentSize(54, true) != chest || chest.position() == null) {
                throw new AssertionError("Physical container changed: " + tag);
            }
        }
        final ChestContainer paired = create(CustomBlockTags.CHEST, 54);
        if (paired.awaitingContents() || paired.resolveContentSize(36, false) != paired
            || paired.resolveContentSize(54, true) != paired || paired.size() != 54) {
            throw new AssertionError("Paired chest changed");
        }
        checkServerMenu(36, false);
        checkServerMenu(45, false);
        checkServerMenu(27, true);
        checkServerMenu(54, true);
        for (final int size : new int[]{27, 54}) {
            final ChestContainer solid = create(null, 27);
            if (solid.resolveContentSize(size, false) != solid || solid.position() == null) {
                throw new AssertionError("Chest-sized menu lost its backing position over a solid block");
            }
        }
        for (final int size : new int[]{0, 26, 28, 35, 37, 44, 46, 53, 55, Integer.MAX_VALUE}) {
            final ChestContainer other = create(null, 27);
            if (other.resolveContentSize(size, true) != other || other.awaitingContents() || other.position() == null) {
                throw new AssertionError("Unexpected virtual menu for " + size);
            }
        }
        final ChestContainer timeout = create(null, 27);
        for (int tick = 1; tick <= 20; tick++) {
            if (timeout.tickContentTimeout() != (tick == 20)) {
                throw new AssertionError("Unexpected timeout at " + tick);
            }
        }
        if (timeout.resolveContentSize(36, false) != timeout || timeout.resolveContentSize(27, true) != timeout) {
            throw new AssertionError("Late contents reopened the menu");
        }
    }

    private static void checkServerMenu(final int slots, final boolean airAtPosition) {
        final InventoryTracker tracker = new InventoryTracker(null);
        final ChestContainer pending = create(null, 27);
        tracker.setCurrentContainer(pending);
        if (tracker.getContainerClientbound((byte) 6, null, BedrockItem.empty()) != null || !pending.awaitingContents()) {
            throw new AssertionError("Unrelated contents changed the pending menu");
        }
        final ChestContainer menu = tracker.resolveChestContents(pending, slots, airAtPosition);
        if (menu.size() != slots || menu.position() != null || menu.awaitingContents() || menu.containerId() != 5
            || menu.resolveContentSize(27, true) != menu || pending.awaitingContents()) {
            throw new AssertionError("Wrong virtual menu for " + slots + " slots");
        }

        final BedrockItem[] contents = BedrockItem.emptyArray(slots);
        final int last = slots - 1;
        contents[last] = new BedrockItem(1);
        if (!menu.setItems(contents) || menu.getItem(last).identifier() != 1) {
            throw new AssertionError("Missing last row on open");
        }
        contents[last] = new BedrockItem(2);
        if (!menu.setItems(contents) || menu.getItem(last).identifier() != 2) {
            throw new AssertionError("Lost last row on menu refresh");
        }
        tracker.tick();
        if (tracker.getContainerServerbound((byte) 5) != menu || menu.stackRequestSlot(last) != last
            || tracker.getContainerFromName(menu.getFullContainerName(last), last) != menu) {
            throw new AssertionError("Menu no longer routes last-row clicks");
        }
    }

    private static void chestMinecart() {
        final InventoryTracker tracker = new InventoryTracker(null);
        final ChestContainer cart = ChestContainer.minecart(null, (byte) 7, null);
        tracker.setCurrentContainer(cart);
        if (cart.type() != ContainerType.MINECART_CHEST || cart.size() != 27 || cart.position() != null || cart.awaitingContents()) {
            throw new AssertionError("Chest minecart needs an immediate three-row entity menu");
        }
        final BedrockItem[] contents = BedrockItem.emptyArray(27);
        contents[26] = new BedrockItem(1);
        if (!cart.setItems(contents) || cart.getItem(26).identifier() != 1) {
            throw new AssertionError("Lost last slot of chest minecart");
        }
        for (int tick = 0; tick < 25; tick++) {
            tracker.tick();
        }
        if (tracker.getContainerServerbound((byte) 7) != cart || cart.stackRequestSlot(26) != 26
            || tracker.getContainerFromName(cart.getFullContainerName(26), 26) != cart) {
            throw new AssertionError("Lost chest minecart routing while moving");
        }
    }

    private static ChestContainer create(final String tag, final int size) {
        return new ChestContainer(null, (byte) 5, null, new BlockPosition(0, 0, 0), size, tag);
    }

}
