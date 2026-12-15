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
package net.raphimc.viabedrock.protocol.task;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ChunkTrackerTickTask implements Runnable {

    // One queued pass is enough even when the network thread falls behind.
    private final Set<ChunkTracker> scheduled = ConcurrentHashMap.newKeySet();

    @Override
    public void run() {
        for (UserConnection info : Via.getManager().getConnectionManager().getConnections()) {
            final ChunkTracker chunkTracker = info.get(ChunkTracker.class);
            if (chunkTracker != null && this.scheduled.add(chunkTracker)) {
                info.getChannel().eventLoop().submit(() -> {
                    if (!info.getChannel().isActive()) {
                        return;
                    }

                    try {
                        chunkTracker.tick();
                    } catch (final Throwable e) {
                        BedrockProtocol.kickForIllegalState(info, "Error ticking chunk tracker. See console for details.", e);
                    }
                }).addListener(ignored -> this.scheduled.remove(chunkTracker));
            }
        }
    }

}
