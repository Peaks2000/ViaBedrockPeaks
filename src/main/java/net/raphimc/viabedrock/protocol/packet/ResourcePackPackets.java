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
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v1_21_7to1_21_9.packet.ServerboundConfigurationPackets1_21_9;
import com.viaversion.viaversion.protocols.v26_3to26_4.packet.ClientboundConfigurationPackets26_4;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PackType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ResourcePackResponse;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ResourcePackAction;
import net.raphimc.viabedrock.protocol.model.Experiment;
import net.raphimc.viabedrock.protocol.provider.ResourcePackProvider;
import net.raphimc.viabedrock.protocol.storage.ResourcePackDownloadTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackLoadStateTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public final class ResourcePackPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientboundTransition(ClientboundBedrockPackets.RESOURCE_PACKS_INFO,
            ClientboundConfigurationPackets26_4.RESOURCE_PACK_PUSH, (PacketHandler) wrapper -> {
                if (wrapper.user().has(ResourcePackLoadStateTracker.class) || wrapper.user().has(ResourcePackStorage.class)) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received RESOURCE_PACKS_INFO after resource pack negotiation was already started/finished");
                    wrapper.cancel();
                    return;
                }
                wrapper.read(Types.BOOLEAN); // resource pack required
                wrapper.read(Types.BOOLEAN); // has addon packs
                wrapper.read(Types.BOOLEAN); // has scripts
                wrapper.read(Types.BOOLEAN); // force disable vibrant visuals
                wrapper.read(BedrockTypes.UUID); // world template uuid
                wrapper.read(BedrockTypes.STRING); // world template version
                final ResourcePackLoadStateTracker.Info[] infos = new ResourcePackLoadStateTracker.Info[wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)]; // resource packs size
                for (int i = 0; i < infos.length; i++) {
                    final UUID id = wrapper.read(BedrockTypes.UUID); // pack id
                    final String version = wrapper.read(BedrockTypes.STRING); // pack version
                    wrapper.read(BedrockTypes.UNSIGNED_LONG_LE); // pack size
                    final byte[] contentKey = wrapper.read(BedrockTypes.BYTE_ARRAY); // content key
                    wrapper.read(BedrockTypes.STRING); // subpack names
                    final String contentId = wrapper.read(BedrockTypes.STRING); // content identity
                    wrapper.read(Types.BOOLEAN); // has scripts
                    wrapper.read(Types.BOOLEAN); // is addon pack
                    wrapper.read(Types.BOOLEAN); // is ray tracing capable
                    URL cdnUrl = null;
                    try {
                        final String cdnUrlString = wrapper.read(BedrockTypes.STRING); // cdn url
                        if (!cdnUrlString.isEmpty()) {
                            cdnUrl = new URL(cdnUrlString);
                        }
                    } catch (final MalformedURLException ignored) {
                    }
                    infos[i] = new ResourcePackLoadStateTracker.Info(new ResourcePack.Key(id, version), contentKey, contentId, cdnUrl);
                }
                wrapper.user().put(new ResourcePackLoadStateTracker(wrapper.user(), infos));

                if (infos.length > 0 && ViaBedrock.getConfig().shouldTranslateResourcePacks() && wrapper.user().getProtocolInfo().protocolVersion().newerThanOrEqualTo(ProtocolConstants.MINIMUM_PACK_CLIENT)) {
                    final UUID httpToken = UUID.randomUUID();
                    ViaBedrock.getResourcePackServer().addConnection(httpToken, wrapper.user());

                    wrapper.write(Types.UUID, UUID.randomUUID()); // id
                    wrapper.write(Types.STRING, ViaBedrock.getResourcePackServer().getUrl() + "?token=" + httpToken); // url
                    wrapper.write(Types.STRING, ""); // hash
                    wrapper.write(Types.BOOLEAN, false); // required
                    wrapper.write(Types.OPTIONAL_TAG, TextUtil.stringToNbt(
                        "\n§aIf you press 'Yes', the resource packs will be downloaded and converted to the Java Edition format. "
                            + "This may take a while, depending on your internet connection and the size of the packs. "
                            + "If you press 'No', you can join without loading the resource packs but you will have a worse gameplay experience.")
                    ); // prompt
                } else {
                    wrapper.cancel();
                    final PacketWrapper response = wrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE);
                    writePackResponse(response, ResourcePackResponse.DownloadingFinished);
                    response.sendToServer(BedrockProtocol.class);
                }
            }, State.PLAY, (PacketHandler) PacketWrapper::cancel // Bedrock client ignores resource packs after the initial info packet
        );
        protocol.registerClientbound(ClientboundBedrockPackets.RESOURCE_PACK_STACK, null, wrapper -> {
            wrapper.cancel();
            ResourcePackDownloadTracker.clearProgress(wrapper.user().getChannel());
            final ResourcePackLoadStateTracker loadStateTracker = wrapper.user().remove(ResourcePackLoadStateTracker.class);
            if (loadStateTracker != null) {
                wrapper.read(Types.BOOLEAN); // resource pack required
                final ResourcePack.Key[] keys = new ResourcePack.Key[wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)]; // resource packs size
                for (int i = 0; i < keys.length; i++) {
                    final UUID id = UUID.fromString(wrapper.read(BedrockTypes.STRING)); // id
                    final String version = wrapper.read(BedrockTypes.STRING); // version
                    wrapper.read(BedrockTypes.STRING); // subpack name
                    keys[i] = new ResourcePack.Key(id, version);
                }
                wrapper.read(BedrockTypes.STRING); // base game version
                final Experiment[] experiments = wrapper.read(BedrockTypes.EXPERIMENT_ARRAY); // experiments
                wrapper.read(Types.BOOLEAN); // experiments previously toggled
                wrapper.read(Types.BYTE); // editor pack types

                for (Experiment experiment : experiments) {
                    if (experiment.enabled()) {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "This server uses an experimental resource pack: " + experiment.name());
                    }
                }

                loadStateTracker.loadUnrequestedResourcePacks(keys);
                final List<ResourcePack> resourcePacks = new ArrayList<>();
                for (ResourcePack.Key key : keys) {
                    final ResourcePack resourcePack = loadStateTracker.getResourcePack(key);
                    if (resourcePack != null) {
                        final ResourcePackLoadStateTracker.Info info = loadStateTracker.getRequest(key);
                        if (resourcePack.isContentEncrypted()) {
                            if (info == null || info.contentKey().length == 0) {
                                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing key for resource pack: " + key);
                                continue;
                            }
                            try {
                                resourcePack.decryptContent(info.contentKey(), info.contentId());
                            } catch (final RuntimeException e) {
                                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unable to open resource pack: " + key, e);
                                continue;
                            }
                            try {
                                Via.getManager().getProviders().get(ResourcePackProvider.class).save(resourcePack);
                            } catch (final Throwable e) {
                                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to save resource pack: " + resourcePack.key(), e);
                            }
                        }
                        resourcePacks.add(resourcePack);
                    } else {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing resource pack: " + key);
                    }
                }
                wrapper.user().put(new ResourcePackStorage(resourcePacks));
            }

            final ResourcePackStorage resourcePackStorage = wrapper.user().get(ResourcePackStorage.class);
            if ((loadStateTracker == null || !loadStateTracker.hasJavaClientAccepted())
                    && (resourcePackStorage == null || resourcePackStorage.markBedrockStackFinishedSent())) {
                final PacketWrapper response = wrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE);
                writePackResponse(response, ResourcePackResponse.ResourcePackStackFinished);
                response.sendToServer(BedrockProtocol.class);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.RESOURCE_PACK_DATA_INFO, null, wrapper -> {
            wrapper.cancel();
            final String key = wrapper.read(BedrockTypes.STRING); // resource name
            final long chunkSize = wrapper.read(BedrockTypes.UNSIGNED_INT_LE); // chunk size
            wrapper.read(BedrockTypes.UNSIGNED_INT_LE); // number of chunks (Ignored by the Bedrock client)
            final long size = wrapper.read(BedrockTypes.UNSIGNED_LONG_LE); // file size
            final byte[] hash = wrapper.read(BedrockTypes.BYTE_ARRAY); // file hash
            final boolean premium = wrapper.read(Types.BOOLEAN); // is premium pack
            final PackType type = PackType.getByValue(wrapper.read(Types.UNSIGNED_BYTE), PackType.Invalid); // pack type

            final ResourcePackDownloadTracker downloadTracker = wrapper.user().get(ResourcePackDownloadTracker.class);
            final ResourcePackDownloadTracker.Download download = downloadTracker.add(key, size, chunkSize, hash, premium, type);
            downloadTracker.publishProgress(wrapper.user().getChannel());
            for (long chunk = 0; chunk < download.receivedChunks().length; chunk++) {
                final PacketWrapper resourcePackChunkRequest = wrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CHUNK_REQUEST);
                resourcePackChunkRequest.write(BedrockTypes.STRING, key); // resource name
                resourcePackChunkRequest.write(BedrockTypes.UNSIGNED_INT_LE, chunk); // chunk
                resourcePackChunkRequest.sendToServer(BedrockProtocol.class);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.RESOURCE_PACK_CHUNK_DATA, null, wrapper -> {
            wrapper.cancel();
            final String key = wrapper.read(BedrockTypes.STRING); // resource name
            final long chunk = wrapper.read(BedrockTypes.UNSIGNED_INT_LE); // chunk id
            wrapper.read(BedrockTypes.UNSIGNED_LONG_LE); // byte offset
            final byte[] data = wrapper.read(BedrockTypes.BYTE_ARRAY); // chunk data

            final ResourcePackDownloadTracker downloadTracker = wrapper.user().get(ResourcePackDownloadTracker.class);
            final ResourcePackDownloadTracker.Download download = downloadTracker.get(key);
            if (download != null) {
                final ResourcePack resourcePack = downloadTracker.processChunk(download, chunk, data);
                downloadTracker.publishProgress(wrapper.user().getChannel());
                final ResourcePackLoadStateTracker loadStateTracker = wrapper.user().get(ResourcePackLoadStateTracker.class);
                if (loadStateTracker != null && data.length > 0) {
                    loadStateTracker.recordProgress();
                }
                ViaBedrock.getPlatform().getLogger().log(Level.FINE, "Received resource pack chunk {0}", chunk + 1);
                if (resourcePack != null) {
                    downloadTracker.remove(key);
                    if (download.type() == PackType.Resources && loadStateTracker != null) {
                        loadStateTracker.addRemoteResourcePack(resourcePack);
                    }
                }
            } else {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received RESOURCE_PACK_CHUNK_DATA for unknown pack: " + key);
            }
        });

        protocol.registerServerboundTransition(ServerboundConfigurationPackets1_21_9.RESOURCE_PACK, ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE, wrapper -> {
            final UUID id = wrapper.read(Types.UUID); // id
            final ResourcePackAction action = ResourcePackAction.values()[wrapper.read(Types.VAR_INT)]; // action
            final ResourcePackStorage blockPacks = wrapper.user().get(ResourcePackStorage.class);
            if (blockPacks != null && blockPacks.isBlockPack(id)) {
                wrapper.cancel();
                switch (action) {
                    case ACCEPTED, DOWNLOADED -> { }
                    default -> blockPacks.finishBlockPack(action == ResourcePackAction.SUCCESSFULLY_LOADED);
                }
                return;
            }
            switch (action) {
                case SUCCESSFULLY_LOADED, FAILED_DOWNLOAD, FAILED_RELOAD, DISCARDED -> {
                    final ResourcePackStorage storage = wrapper.user().get(ResourcePackStorage.class);
                    if (storage == null) {
                        wrapper.cancel();
                        final ResourcePackLoadStateTracker tracker = wrapper.user().get(ResourcePackLoadStateTracker.class);
                        if (tracker != null) {
                            ResourcePackDownloadTracker.clearProgress(wrapper.user().getChannel());
                            tracker.cancelJavaClientLoad();
                        }
                        break;
                    }
                    if (action == ResourcePackAction.SUCCESSFULLY_LOADED) {
                        storage.setLoadedOnJavaClient();
                    }
                    if (!storage.markBedrockStackFinishedSent()) {
                        wrapper.cancel();
                        break;
                    }
                    writePackResponse(wrapper, ResourcePackResponse.ResourcePackStackFinished);
                }
                case DECLINED, INVALID_URL -> writePackResponse(wrapper, ResourcePackResponse.DownloadingFinished);
                case ACCEPTED -> {
                    final ResourcePackLoadStateTracker tracker = wrapper.user().get(ResourcePackLoadStateTracker.class);
                    wrapper.cancel();
                    if (tracker == null || !tracker.beginJavaClientLoad()) {
                        break;
                    }
                    tracker.loadRequestedResourcePacks().whenComplete((ignored, error) ->
                        wrapper.user().getChannel().eventLoop().execute(() -> {
                            if (!wrapper.user().getChannel().isActive()
                                || wrapper.user().get(ResourcePackLoadStateTracker.class) != tracker) {
                                return;
                            }
                            if (error != null) {
                                ResourcePackDownloadTracker.clearProgress(wrapper.user().getChannel());
                                tracker.cancelJavaClientLoad();
                                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Continuing without the Bedrock resource pack download", error);
                            }
                            final PacketWrapper response = wrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE);
                            writePackResponse(response, ResourcePackResponse.DownloadingFinished);
                            response.scheduleSendToServer(BedrockProtocol.class);
                        }));
                }
                case DOWNLOADED -> wrapper.cancel();
                default -> throw new IllegalStateException("Unhandled ResourcePackAction: " + action);
            }
        });
    }

    private static void writePackResponse(final PacketWrapper wrapper, final ResourcePackResponse status) {
        wrapper.write(BedrockTypes.UNSIGNED_VAR_INT, status.getValue());
        wrapper.write(BedrockTypes.STRING, switch (status) {
            case DownloadingFinished -> "downloadingfinished";
            case ResourcePackStackFinished -> "resourcepackstackfinished";
            default -> throw new IllegalArgumentException("Unexpected pack status: " + status);
        });
    }

    private ResourcePackPackets() {
    }

}
