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

import com.viaversion.viaversion.api.connection.StorableObject;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.ZipContent;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PackType;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public class ResourcePackDownloadTracker implements StorableObject {

    // Both isolated and regular runtimes share the Netty channel. Publish only
    // immutable counts, never the pack keys, buffers or the event-loop map.
    private static final AttributeKey<long[]> PROGRESS = AttributeKey.valueOf("viabedrock:resource-pack-progress");
    private final Map<String, Download> downloads = new HashMap<>();
    private long totalChunks;
    private long receivedChunks;

    public static Progress progress(final Channel channel) {
        if (!channel.hasAttr(PROGRESS)) {
            return null;
        }
        final long[] snapshot = channel.attr(PROGRESS).get();
        return snapshot == null ? null : new Progress(snapshot[0], snapshot[1]);
    }

    public static void clearProgress(final Channel channel) {
        if (channel.hasAttr(PROGRESS)) {
            channel.attr(PROGRESS).set(null);
        }
    }

    public void publishProgress(final Channel channel) {
        if (this.totalChunks > 0) {
            channel.attr(PROGRESS).set(new long[]{this.receivedChunks, this.totalChunks});
        } else {
            clearProgress(channel);
        }
    }

    public Download add(final String key, final long size, final long chunkSize, final byte[] hash, final boolean premium, final PackType type) {
        final Download download = new Download(hash, premium, type, chunkSize, new boolean[Math.toIntExact((long) Math.ceil((double) size / chunkSize))], new byte[Math.toIntExact(size)]);
        final Download previous = this.downloads.put(key, download);
        if (previous != null) {
            this.totalChunks -= previous.receivedChunks().length;
            for (boolean received : previous.receivedChunks()) {
                if (received) {
                    this.receivedChunks--;
                }
            }
        }
        this.totalChunks += download.receivedChunks().length;
        return download;
    }

    public Download get(final String key) {
        return this.downloads.get(key);
    }

    public ResourcePack processChunk(final Download download, final long chunk, final byte[] data) {
        final ResourcePack result = download.processDataChunk(chunk, data);
        this.receivedChunks++;
        return result;
    }

    public void remove(final String key) {
        this.downloads.remove(key);
    }

    public record Progress(long received, long total) {
    }

    public record Download(byte[] hash, boolean premium, PackType type, long chunkSize, boolean[] receivedChunks, byte[] data) {

        public ResourcePack processDataChunk(final long chunk, final byte[] data) {
            if (chunk < 0 || chunk >= this.receivedChunks.length) {
                throw new IllegalStateException("Received out of bounds chunk");
            }
            if (this.receivedChunks[Math.toIntExact(chunk)]) {
                throw new IllegalStateException("Received duplicate chunk");
            }

            System.arraycopy(data, 0, this.data, Math.toIntExact(chunk * this.chunkSize), data.length);
            this.receivedChunks[Math.toIntExact(chunk)] = true;
            if (this.hasReceivedAllChunks()) {
                try {
                    final MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
                    final byte[] hash = sha256.digest(this.data);
                    if (!Arrays.equals(hash, this.hash)) {
                        throw new IllegalStateException("Hash mismatch");
                    }
                } catch (final Throwable e) {
                    throw new RuntimeException("Failed to verify data hash", e);
                }
                try {
                    return new ResourcePack(new ZipContent(this.data));
                } catch (final Throwable e) {
                    throw new RuntimeException("Failed to parse resource pack data", e);
                }
            } else {
                return null;
            }
        }

        private boolean hasReceivedAllChunks() {
            for (boolean receivedChunk : this.receivedChunks) {
                if (!receivedChunk) {
                    return false;
                }
            }
            return true;
        }

    }

}
