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
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.GameProfile;
import com.viaversion.viaversion.api.minecraft.Vector3d;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_4;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundPackets26_4;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.api.util.BitSets;
import net.raphimc.viabedrock.api.util.MathUtil;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.util.StringUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PositionMode;
import net.raphimc.viabedrock.protocol.data.enums.java.Relative;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.EquipmentSlot;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.PlayerInfoUpdateAction;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.SkinData;
import net.raphimc.viabedrock.protocol.provider.SkinProvider;
import net.raphimc.viabedrock.protocol.rewriter.GameTypeRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.UUID;
import java.util.logging.Level;

public final class OtherPlayerPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.ADD_PLAYER, ClientboundPackets26_4.ADD_ENTITY, wrapper -> {
            final GameSessionStorage gameSession = wrapper.user().get(GameSessionStorage.class);
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final UUID uuid = wrapper.read(BedrockTypes.UUID); // uuid
            final String username = wrapper.read(BedrockTypes.STRING); // username
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final String platformOnlineId = wrapper.read(BedrockTypes.STRING); // platform online id
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final Position3f motion = wrapper.read(BedrockTypes.POSITION_3F); // motion
            final Position3f rotation = wrapper.read(BedrockTypes.POSITION_3F); // rotation
            // 1.26.40 converted AddPlayer to the cereal NetworkItemStackDescriptor.
            final BedrockItem item = wrapper.read(itemRewriter.newItemType()); // held item
            final GameType gameType = GameType.getByValue(wrapper.read(BedrockTypes.VAR_INT), GameType.Undefined); // game type
            final EntityData[] entityData = wrapper.read(BedrockTypes.ENTITY_DATA_ARRAY); // entity data
            wrapper.read(BedrockTypes.ENTITY_PROPERTIES); // entity properties
            final ByteBuf inputBuffer = ((PacketWrapperImpl) wrapper).getInputBuffer();
            final int abilitiesStartIndex = inputBuffer.readerIndex();
            PlayerAbilities abilities;
            String deviceId;
            int deviceOs;
            try {
                abilities = wrapper.read(BedrockTypes.PLAYER_ABILITIES); // abilities
                wrapper.read(BedrockTypes.ENTITY_LINK_ARRAY); // entity links
                wrapper.read(BedrockTypes.OPTIONAL_PASSENGER_OF_BLOCKS); // passenger of blocks
                deviceId = wrapper.read(BedrockTypes.STRING); // device id
                deviceOs = wrapper.read(BedrockTypes.INT_LE); // device os
            } catch (final Exception e) {
                if (protocol.wireProtocolVersion(wrapper.user().get(net.raphimc.viabedrock.protocol.storage.HandshakeStorage.class).protocolVersion()) != 2168 || !hasBufferUnderflowCause(e)) {
                    throw e;
                }

                // Some third-party 2168 servers emit synthetic players with the cereal payload
                // cut at different points. Rewind only this section after a proven underflow and
                // retain its identity/permissions while discarding the unusable partial layer.
                inputBuffer.readerIndex(abilitiesStartIndex);
                if (!inputBuffer.isReadable(Long.BYTES + 2)) {
                    throw e;
                }
                final long entityUniqueId = inputBuffer.readLongLE();
                final byte playerPermission = inputBuffer.readByte();
                final byte commandPermission = inputBuffer.readByte();
                final int truncatedBytes = inputBuffer.readableBytes();
                inputBuffer.skipBytes(truncatedBytes);
                abilities = new PlayerAbilities(entityUniqueId, playerPermission, commandPermission);
                deviceId = "";
                deviceOs = 0;
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received truncated synthetic ADD_PLAYER payload (" + truncatedBytes + " bytes after permissions); using compatibility defaults");
            }

            final PlayerEntity entity = entityTracker.addEntity(new PlayerEntity(wrapper.user(), entityRuntimeId, entityTracker.getNextJavaEntityId(), uuid, abilities));
            entity.setPosition(position);
            entity.setRotation(rotation);
            entity.updateName(username);

            final PacketWrapper playerInfoUpdate = PacketWrapper.create(ClientboundPackets26_4.PLAYER_INFO_UPDATE, wrapper.user());
            playerInfoUpdate.write(Types.PROFILE_ACTIONS_ENUM1_21_4, BitSets.create(8, PlayerInfoUpdateAction.ADD_PLAYER, PlayerInfoUpdateAction.UPDATE_GAME_MODE)); // actions
            playerInfoUpdate.write(Types.VAR_INT, 1); // length
            playerInfoUpdate.write(Types.UUID, uuid); // uuid
            playerInfoUpdate.write(Types.STRING, StringUtil.encodeUuid(uuid)); // username
            playerInfoUpdate.write(Types.PROFILE_PROPERTY_ARRAY, new GameProfile.Property[]{
                new GameProfile.Property("platform_online_id", platformOnlineId),
                new GameProfile.Property("device_id", deviceId),
                new GameProfile.Property("device_os", Integer.toString(deviceOs))
            }); // properties
            playerInfoUpdate.write(Types.VAR_INT, GameTypeRewriter.getEffectiveGameMode(gameType, gameSession.getLevelGameType()).ordinal()); // game mode
            playerInfoUpdate.send(BedrockProtocol.class);

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.UUID, uuid); // uuid
            wrapper.write(Types.VAR_INT, EntityTypes26_4.PLAYER.getId()); // type id
            wrapper.write(Types.DOUBLE, (double) position.x()); // x
            wrapper.write(Types.DOUBLE, (double) position.y()); // y
            wrapper.write(Types.DOUBLE, (double) position.z()); // z
            wrapper.write(Types.LOW_PRECISION_VECTOR, new Vector3d(motion.x(), motion.y(), motion.z())); // velocity
            wrapper.write(Types.BYTE, MathUtil.float2Byte(rotation.x())); // pitch
            wrapper.write(Types.BYTE, MathUtil.float2Byte(rotation.y())); // yaw
            wrapper.write(Types.BYTE, MathUtil.float2Byte(rotation.z())); // head yaw
            wrapper.write(Types.VAR_INT, 0); // data
            wrapper.send(BedrockProtocol.class);
            wrapper.cancel();

            final PacketWrapper setEquipment = PacketWrapper.create(ClientboundPackets26_4.SET_EQUIPMENT, wrapper.user());
            setEquipment.write(Types.VAR_INT, entity.javaId()); // entity id
            setEquipment.write(Types.BYTE, (byte) EquipmentSlot.MAINHAND.ordinal()); // slot
            setEquipment.write(VersionedTypes.V26_4.item, itemRewriter.javaItem(item)); // item
            setEquipment.send(BedrockProtocol.class);

            entity.sendInitialEntityData();
            entity.updateEntityData(entityData);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.MOVE_PLAYER, ClientboundPackets26_4.ENTITY_POSITION_SYNC, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final Position3f rotation = wrapper.read(BedrockTypes.POSITION_3F); // rotation
            final PositionMode mode = PositionMode.getByValue(wrapper.read(Types.BYTE), PositionMode.OnlyHeadRot); // mode
            final boolean onGround = wrapper.read(Types.BOOLEAN); // on ground
            wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // riding entity runtime id
            if (wrapper.read(Types.BOOLEAN) && mode == PositionMode.Teleport) {
                wrapper.read(BedrockTypes.INT_LE); // teleportation cause
                wrapper.read(BedrockTypes.INT_LE); // entity type
            }
            wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // tick

            final Entity entity = entityTracker.getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }
            if (!entity.javaType().isOrHasParent(EntityTypes26_4.PLAYER)) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received move player packet for non-player entity: " + entity.javaType());
                wrapper.cancel();
                return;
            }
            if (mode == PositionMode.OnlyHeadRot) {
                entity.setRotation(new Position3f(rotation.x(), entity.rotation().y(), entity.rotation().z()));
                wrapper.setPacketType(ClientboundPackets26_4.MOVE_ENTITY_ROT);
                wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
                wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground
                wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.rotation().y())); // yaw
                wrapper.write(Types.BYTE, MathUtil.float2Byte(rotation.x())); // pitch
                return;
            }

            entity.setPosition(position);
            entity.setRotation(rotation);
            entity.setOnGround(onGround);

            if ((mode == PositionMode.Teleport || mode == PositionMode.Respawn) && entity instanceof ClientPlayerEntity clientPlayer) {
                wrapper.setPacketType(ClientboundPackets26_4.PLAYER_POSITION);
                clientPlayer.writePlayerPositionPacketToClient(wrapper, Relative.NONE, mode == PositionMode.Respawn);
                return;
            }

            // A Bedrock death event sets the translated Java health metadata to zero. Remote
            // players respawn through MovePlayer rather than the local Respawn packet handler,
            // so restore their health here to clear Java's death pose before moving them. Send
            // the replacement attribute before mutating the stored value: creative players are
            // invulnerable, and the normal duplicate/decrease guard would otherwise discard it.
            if (mode == PositionMode.Respawn && entity instanceof PlayerEntity player) {
                player.restoreHealthAfterRespawn();
            }

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.VAR_INT, 1); // Stepped
            wrapper.write(Types.VAR_INT, 1); // 1 step
            wrapper.write(Types.DOUBLE, (double) position.x()); // x
            wrapper.write(Types.DOUBLE, (double) position.y() - entity.eyeOffset()); // y
            wrapper.write(Types.DOUBLE, (double) position.z()); // z
            wrapper.write(Types.VAR_INT, 3); // INTERPOLATION_STEP_TICKS
            wrapper.write(Types.BOOLEAN, false); // Start immediately
            wrapper.write(Types.FLOAT, rotation.y()); // yaw
            wrapper.write(Types.FLOAT, rotation.x()); // pitch
            wrapper.write(Types.FLOAT, entity.rotation().z()); // head yaw
            wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground

            PacketFactory.sendJavaRotateHead(wrapper.user(), entity);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_SKIN, null, wrapper -> {
            wrapper.cancel();
            final UUID uuid;
            final SkinData skin;
            try {
                uuid = wrapper.read(BedrockTypes.UUID);
                skin = wrapper.read(BedrockTypes.SKIN);
                wrapper.read(BedrockTypes.STRING); // new skin name
                wrapper.read(BedrockTypes.STRING); // old skin name
            } catch (final Exception e) {
                // A malformed cosmetic update must not disconnect the player or replace their skin.
                ViaBedrock.getPlatform().getLogger().log(java.util.logging.Level.FINE,
                    "Could not decode Bedrock live skin update: " + e.getClass().getSimpleName());
                wrapper.clearPacket();
                return;
            }

            Via.getManager().getProviders().get(SkinProvider.class).setSkin(wrapper.user(), uuid, skin);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.UPDATE_ABILITIES, ClientboundPackets26_4.PLAYER_ABILITIES, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final PlayerAbilities abilities = wrapper.read(BedrockTypes.PLAYER_ABILITIES); // abilities
            final Entity entity = entityTracker.getEntityByUid(abilities.entityUniqueId());
            if (entity instanceof ClientPlayerEntity clientPlayer) {
                clientPlayer.setAbilities(abilities, wrapper);
            } else if (entity instanceof PlayerEntity player) {
                player.setAbilities(abilities);
                wrapper.cancel();
            } else {
                wrapper.cancel();
            }
        });
    }

    private static boolean hasBufferUnderflowCause(final Throwable throwable) {
        Throwable cause = throwable;
        while (cause != null) {
            if (cause instanceof IndexOutOfBoundsException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private OtherPlayerPackets() {
    }

}
