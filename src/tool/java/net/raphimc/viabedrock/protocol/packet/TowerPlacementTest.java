/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.BlockPlacementPredictionTracker;

public final class TowerPlacementTest {

    private TowerPlacementTest() {
    }

    public static void main(final String[] args) {
        final BlockPosition target = new BlockPosition(-2, 247, 8);
        for (float height : new float[]{0F, 0.0244F, 0.7532F, 0.98F}) {
            check(occupied(target, -1.3F, height, 8.7F, 90F));
        }
        for (float height : new float[]{-0.2F, 1F, 1.0013F, 1.1661F, 1.2522F}) {
            check(!occupied(target, -1.3F, height, 8.7F, 90F));
        }
        check(!occupied(target, -2.2F, 0.4F, 8.7F, 90F));
        check(!occupied(target, -1.3F, 0.4F, 9.1F, 90F));
        check(!occupied(target, -1.3F, 0.4F, 8.7F, 70F));
        for (String name : new String[]{"stone", "dirt", "netherrack", "cobblestone"}) {
            check(InteractionPackets.plainTowerBlock(BlockState.fromString(name)));
        }
        for (String name : new String[]{"chest", "crafting_table", "stone_slab", "torch", "custom:stone", "water"}) {
            check(!InteractionPackets.plainTowerBlock(BlockState.fromString(name)));
        }
        check(!InteractionPackets.plainTowerBlock(null));

        // A failed click can be acknowledged immediately, but never past an earlier pending floor.
        final var tracker = new BlockPlacementPredictionTracker();
        final var floor = new BlockPosition(-2, 246, 8);
        check(tracker.requestAcknowledgement(1) == 1);
        tracker.trackPlacement(2, floor, target, 712, 10);
        check(tracker.requestAcknowledgement(3) == -1);
        check(tracker.resolveBlockUpdate(target, false));
        check(tracker.pollAcknowledgement() == 3);
        tracker.trackPlacement(4, target, new BlockPosition(-2, 248, 8), 712, 20);
        check(tracker.requestAcknowledgement(4) == -1);
        check(tracker.resolveBlockUpdate(new BlockPosition(-2, 248, 8), true));
        check(tracker.pollAcknowledgement() == 4);

        // A new Java level reuses sequence 1, even with an old floor in flight.
        tracker.trackPlacement(5, floor, target, 712, 30);
        check(tracker.requestAcknowledgement(6) == -1);
        tracker.clearPredictionsForDimensionChange();
        check(tracker.pollAcknowledgement() == -1);
        check(!tracker.consumeLocalPlacementSound(target, 31));
        tracker.trackPlacement(1, floor, target, 712, 32);
        check(tracker.requestAcknowledgement(1) == -1);
        check(tracker.resolveBlockUpdate(target, false));
        check(tracker.pollAcknowledgement() == 1);
    }

    private static boolean occupied(final BlockPosition target, final float x, final float height, final float z, final float pitch) {
        return InteractionPackets.occupiesTowerTarget(target, new Position3f(x, target.y() + height + 1.62F, z), 1.62F, pitch);
    }

    private static void check(final boolean result) {
        if (!result) {
            throw new AssertionError();
        }
    }

}
