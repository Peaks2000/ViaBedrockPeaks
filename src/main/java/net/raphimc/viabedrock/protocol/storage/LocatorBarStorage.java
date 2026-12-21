/*
 * Copyright (C) 2026 Peaks2000 and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundPackets26_4;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ServerWaypointGroup_Action;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Only server-issued waypoint handles can create markers. Entity movement alone never creates one. */
public final class LocatorBarStorage extends StoredObject {

    private static final int MAX_WAYPOINTS = 40_000;
    private final Map<UUID, Marker> markers = new HashMap<>();

    public LocatorBarStorage(final UserConnection user) {
        super(user);
    }

    public void read(final PacketWrapper wrapper) {
        final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
        if (count < 0 || count > MAX_WAYPOINTS) {
            throw new IllegalArgumentException("Invalid locator bar waypoint count");
        }
        final EntityTracker entities = this.user().get(EntityTracker.class);
        for (int i = 0; i < count; i++) {
            final Update update = Update.read(wrapper);
            final UUID handle = update.handle();
            if (update.action() == ServerWaypointGroup_Action.Remove) {
                final Marker removed = this.markers.remove(handle);
                if (removed != null) {
                    removed.hide(handle, this.user());
                }
                continue;
            }
            if (update.action() == ServerWaypointGroup_Action.Add) {
                if (this.markers.size() >= MAX_WAYPOINTS && !this.markers.containsKey(handle)) {
                    continue;
                }
                final Marker previous = this.markers.put(handle, new Marker());
                if (previous != null) {
                    previous.hide(handle, this.user());
                }
            } else if (update.action() != ServerWaypointGroup_Action.Update) {
                continue;
            }
            final Marker marker = this.markers.get(handle);
            if (marker != null) {
                if (update.color() != null && !update.color().equals(marker.color)) {
                    // Java position updates retain the old icon.
                    marker.hide(handle, this.user());
                }
                marker.merge(update);
                this.refresh(handle, marker, entities);
            }
        }
    }

    boolean isEmpty() {
        return this.markers.isEmpty();
    }

    void tick(final EntityTracker entities) {
        if (this.isEmpty()) {
            return;
        }
        this.markers.forEach((handle, marker) -> {
            if (marker.followActor && marker.visible && marker.actor != null) {
                final Entity entity = entities.getEntityByUid(marker.actor);
                if (entity != null && entity.position() != null && !entity.position().equals(marker.position)) {
                    this.refresh(handle, marker, entities);
                }
            }
        });
    }

    private void refresh(final UUID handle, final Marker marker, final EntityTracker entities) {
        final UserConnection user = this.user();
        if (!marker.visible || marker.dimension != user.get(ChunkTracker.class).getDimension().ordinal()
            || Boolean.FALSE.equals(user.get(GameRulesStorage.class).getGameRule("locatorBar"))
            || marker.actor != null && marker.actor == entities.getClientPlayer().uniqueId()) {
            marker.hide(handle, user);
            return;
        }
        if (marker.followActor && marker.actor != null) {
            final Entity entity = entities.getEntityByUid(marker.actor);
            if (entity != null && entity.position() != null) {
                marker.position = entity.position();
            }
        }
        final Position3f pos = marker.position;
        if (pos == null || !Float.isFinite(pos.x()) || !Float.isFinite(pos.y()) || !Float.isFinite(pos.z())) {
            marker.hide(handle, user);
            return;
        }
        final int x = (int) Math.floor(pos.x());
        final int y = (int) Math.floor(pos.y());
        final int z = (int) Math.floor(pos.z());
        if (marker.sent == null || marker.sent.x() != x || marker.sent.y() != y || marker.sent.z() != z) {
            final BlockPosition block = new BlockPosition(x, y, z);
            send(user, handle, marker.sent == null ? 0 : 2, block, marker.color);
            marker.sent = block;
        }
    }

    public void removeActor(final long actor) {
        this.markers.entrySet().removeIf(entry -> {
            final Marker marker = entry.getValue();
            if (marker.actor == null || marker.actor != actor) {
                return false;
            }
            marker.hide(entry.getKey(), this.user());
            return true;
        });
    }

    void hideAll() {
        this.markers.forEach((handle, marker) -> marker.hide(handle, this.user()));
    }

    public void refreshAll(final EntityTracker entities) {
        this.markers.forEach((handle, marker) -> this.refresh(handle, marker, entities));
    }

    public void clear() {
        this.hideAll();
        this.markers.clear();
    }

    private static void send(final UserConnection user, final UUID handle, final int operation, final BlockPosition block, final Integer color) {
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_4.TRACKED_WAYPOINT, user);
        write(packet, handle, operation, block, color);
        packet.send(BedrockProtocol.class);
    }

    static void write(final PacketWrapper packet, final UUID handle, final int operation, final BlockPosition block, final Integer color) {
        packet.write(Types.VAR_INT, operation); // track, untrack, update
        packet.write(Types.BOOLEAN, true); // UUID identifier
        packet.write(Types.UUID, handle);
        packet.write(Types.STRING, "minecraft:default");
        packet.write(Types.BOOLEAN, color != null);
        if (color != null) {
            packet.write(Types.BYTE, (byte) (color >> 16));
            packet.write(Types.BYTE, (byte) (color >> 8));
            packet.write(Types.BYTE, color.byteValue());
        }
        packet.write(Types.VAR_INT, block == null ? 0 : 1); // empty or Vec3i
        if (block != null) {
            packet.write(Types.VAR_INT, block.x());
            packet.write(Types.VAR_INT, block.y());
            packet.write(Types.VAR_INT, block.z());
        }
    }

    private static final class Marker {
        private boolean visible;
        private Position3f position;
        private int dimension = -1;
        private Integer color;
        private boolean followActor;
        private Long actor;
        private BlockPosition sent;

        private void merge(final Update update) {
            if (update.visible() != null) {
                this.visible = update.visible();
            }
            if (update.position() != null) {
                this.position = update.position();
                this.dimension = update.dimension();
            }
            if (update.color() != null) {
                this.color = update.color();
            }
            if (update.followActor() != null) {
                this.followActor = update.followActor();
            }
            if (update.actor() != null) {
                this.actor = update.actor();
            }
        }

        private void hide(final UUID handle, final UserConnection user) {
            if (this.sent != null) {
                send(user, handle, 1, null, null);
                this.sent = null;
            }
        }
    }

    public record Update(UUID handle, Boolean visible, Position3f position, int dimension, Integer color,
                         Boolean followActor, Long actor, ServerWaypointGroup_Action action) {

        public static Update read(final PacketWrapper wrapper) {
            final UUID handle = wrapper.read(BedrockTypes.UUID);
            wrapper.read(BedrockTypes.INT_LE); // update flags, each field also has a presence byte
            final Boolean visible = wrapper.read(Types.BOOLEAN) ? wrapper.read(Types.BOOLEAN) : null;
            final Position3f position = wrapper.read(BedrockTypes.OPTIONAL_POSITION_3F);
            final int dimension = position != null ? wrapper.read(BedrockTypes.VAR_INT) : -1;
            if (wrapper.read(Types.BOOLEAN)) {
                wrapper.read(BedrockTypes.STRING); // Bedrock texture
            }
            if (wrapper.read(Types.BOOLEAN)) {
                wrapper.read(BedrockTypes.POSITION_2F); // icon size, determined by Java's waypoint style
            }
            final Integer color = wrapper.read(Types.BOOLEAN) ? wrapper.read(BedrockTypes.INT_LE) & 0xFFFFFF : null;
            final Boolean follow = wrapper.read(Types.BOOLEAN) ? wrapper.read(Types.BOOLEAN) : null;
            final Long actor = wrapper.read(Types.BOOLEAN) ? wrapper.read(BedrockTypes.VAR_LONG) : null;
            final var action = ServerWaypointGroup_Action.getByValue(wrapper.read(Types.UNSIGNED_BYTE));
            return new Update(handle, visible, position, dimension, color, follow, actor, action);
        }
    }

}
