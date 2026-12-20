/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;

public final class ServerMenuTest {

    private ServerMenuTest() {
    }

    public static void main(final String[] args) {
        for (final String tag : new String[]{CustomBlockTags.CHEST, CustomBlockTags.TRAPPED_CHEST, CustomBlockTags.ENDER_CHEST,
            CustomBlockTags.BARREL, CustomBlockTags.SHULKER_BOX}) {
            final ChestContainer chest = create(tag, 27);
            if (chest.awaitingContents() || chest.resolveContentSize(36) != chest || chest.position() == null) {
                throw new AssertionError("Physical container changed: " + tag);
            }
        }
        final ChestContainer paired = create(CustomBlockTags.CHEST, 54);
        if (paired.awaitingContents() || paired.resolveContentSize(36) != paired || paired.size() != 54) {
            throw new AssertionError("Paired chest changed");
        }
        final ChestContainer pending = create(null, 27);
        final ChestContainer shop = pending.resolveContentSize(36);
        if (shop.size() != 36 || shop.position() != null || shop.awaitingContents() || shop.containerId() != 5
            || shop.resolveContentSize(27) != shop || pending.awaitingContents()) {
            throw new AssertionError("Wrong virtual menu");
        }
        for (final int size : new int[]{0, 27, 35, 37, 54, Integer.MAX_VALUE}) {
            final ChestContainer other = create(null, 27);
            if (other.resolveContentSize(size) != other || other.awaitingContents() || other.position() == null) {
                throw new AssertionError("Unexpected virtual menu for " + size);
            }
        }
        final ChestContainer timeout = create(null, 27);
        for (int tick = 1; tick <= 20; tick++) {
            if (timeout.tickContentTimeout() != (tick == 20)) {
                throw new AssertionError("Unexpected timeout at " + tick);
            }
        }
        if (timeout.resolveContentSize(36) != timeout) {
            throw new AssertionError("Late contents reopened the menu");
        }
    }

    private static ChestContainer create(final String tag, final int size) {
        return new ChestContainer(null, (byte) 5, null, new BlockPosition(0, 0, 0), size, tag);
    }

}
