/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_4;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;

public final class InteractionMarkerTest {

    private InteractionMarkerTest() {
    }

    public static void main(final String[] args) {
        final long marker = bit(ActorFlags.INVISIBLE) | bit(ActorFlags.SILENT) | bit(ActorFlags.NOAI);
        final EntityData[] merchant = actor(marker | bit(ActorFlags.HAS_GRAVITY), 2F, 2F);
        expect(EntityTypes26_4.INTERACTION, EntityTypes26_4.SHEEP, merchant);
        expect(EntityTypes26_4.INTERACTION, EntityTypes26_4.SHEEP, actor(marker, 1.5F, 2F));
        expect(EntityTypes26_4.PIG, EntityTypes26_4.PIG, merchant);
        expect(null, null, merchant);
        for (final long flags : new long[]{0, marker ^ bit(ActorFlags.SILENT), marker ^ bit(ActorFlags.INVISIBLE),
            marker ^ bit(ActorFlags.NOAI), marker | bit(ActorFlags.HAS_COLLISION)}) {
            expect(EntityTypes26_4.SHEEP, EntityTypes26_4.SHEEP, actor(flags, 2F, 2F));
        }
        for (final float size : new float[]{0F, -1F, Float.NaN, Float.POSITIVE_INFINITY}) {
            expect(EntityTypes26_4.SHEEP, EntityTypes26_4.SHEEP, actor(marker, size, 2F));
            expect(EntityTypes26_4.SHEEP, EntityTypes26_4.SHEEP, actor(marker, 2F, size));
        }
        expect(EntityTypes26_4.SHEEP, EntityTypes26_4.SHEEP, new EntityData[]{merchant[1]});
    }

    private static long bit(final ActorFlags flag) {
        return 1L << flag.getValue();
    }

    private static EntityData[] actor(final long flags, final float width, final float height) {
        return new EntityData[]{
            new EntityData(54, EntityDataTypesBedrock.FLOAT, height),
            new EntityData(0, EntityDataTypesBedrock.LONG, flags),
            new EntityData(53, EntityDataTypesBedrock.FLOAT, width)
        };
    }

    private static void expect(final EntityTypes26_4 expected, final EntityTypes26_4 type, final EntityData[] data) {
        final EntityTypes26_4 actual = EntityPackets.spawnType(type, data);
        if (actual != expected) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

}
