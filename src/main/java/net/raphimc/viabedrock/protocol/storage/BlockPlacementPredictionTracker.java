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
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import io.netty.util.AttributeKey;
import net.raphimc.viabedrock.protocol.model.BedrockItem;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class BlockPlacementPredictionTracker implements StorableObject {

    public static final AttributeKey<Boolean> HELD_MINING_SWING = AttributeKey.valueOf("viafabricplus:held_mining_swing");
    public static final AttributeKey<Integer> DEFERRED_BREAK_SEQUENCE = AttributeKey.valueOf("viafabricplus:deferred_break_sequence");
    public static final AttributeKey<Integer> COMPLETED_BREAK_SEQUENCE = AttributeKey.valueOf("viafabricplus:completed_break_sequence");
    public static final AttributeKey<Integer> INSTANT_BREAK_SEQUENCE = AttributeKey.valueOf("viafabricplus:instant_break_sequence");
    public static final AttributeKey<Integer> BUILD_SWING_SEQUENCE = AttributeKey.valueOf("viafabricplus:build_swing_sequence");
    public static final AttributeKey<Integer> UNCHANGED_USE_SEQUENCE = AttributeKey.valueOf("viafabricplus:unchanged_use_sequence");
    // Primitive data crosses the isolated client runtime without sharing translator classes.
    public static final AttributeKey<int[]> PLACED_STATE = AttributeKey.valueOf("viafabricplus:placed_state");
    public static final AttributeKey<int[]> BUCKET_POUR = AttributeKey.valueOf("viafabricplus:bucket_pour");
    public static final long DEFAULT_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(2L);
    // A rejected local removal must not leave an open hole for the full
    // placement timeout. Allow a round trip plus a host tick at 220 ms RTT.
    private static final long COMPLETED_BREAK_TIMEOUT_NANOS = TimeUnit.MILLISECONDS.toNanos(300L);
    private static final int MAX_RECENT_BLOCK_SOUNDS = 64;

    private final long timeoutNanos;
    private final Deque<PendingPlacement> pendingPlacements = new ArrayDeque<>();
    private final Deque<RecentBlockSound> recentPlacementSounds = new ArrayDeque<>();
    private final Deque<RecentBlockSound> recentBreakSounds = new ArrayDeque<>();
    private final Deque<RecentBlockSound> breakSoundEvents = new ArrayDeque<>();
    private final Deque<RecentBlockSound> portalEyes = new ArrayDeque<>();
    private final Deque<RecentBlockSound> doorSounds = new ArrayDeque<>();
    private BlockPosition finishingBreak;
    private long finishingBreakTime;
    private int highestRequestedAcknowledgement;
    private int lastSentAcknowledgement;

    public BlockPlacementPredictionTracker() {
        this(DEFAULT_TIMEOUT_NANOS);
    }

    public BlockPlacementPredictionTracker(final long timeoutNanos) {
        if (timeoutNanos <= 0L) {
            throw new IllegalArgumentException("timeoutNanos must be positive");
        }
        this.timeoutNanos = timeoutNanos;
    }

    public static int placedJavaState(final int[] hint, final int sequence, final BlockPosition target) {
        return hint != null && hint.length == 5 && hint[0] == sequence
            && hint[1] == target.x() && hint[2] == target.y() && hint[3] == target.z() ? hint[4] : -1;
    }

    public static BlockPosition placementTarget(final int[] hint, final int sequence, final BlockPosition clicked,
                                                final BlockPosition adjacent) {
        // Replaceable blocks and merged slabs change the clicked cell itself.
        // Never move the prediction barrier to an unrelated neighbor.
        return placedJavaState(hint, sequence, clicked) > 0 ? clicked : adjacent;
    }

    public void track(final int sequence, final BlockPosition clickedPosition,
                      final BlockPosition expectedUpdatePosition, final long nowNanos) {
        this.trackPlacement(sequence, clickedPosition, expectedUpdatePosition, 0, nowNanos);
    }

    public void trackFluidChange(final int sequence, final BlockPosition position, final long nowNanos) {
        this.track(sequence, position, position, 0, nowNanos, PredictionKind.FLUID);
    }

    public void trackPlacement(final int sequence, final BlockPosition clickedPosition,
                               final BlockPosition expectedUpdatePosition, final int predictedBlockState,
                               final long nowNanos) {
        this.track(sequence, clickedPosition, expectedUpdatePosition, predictedBlockState, nowNanos, PredictionKind.PLACEMENT);
    }

    /**
     * A fast bridge can use an unconfirmed block as support. Each survival transaction
     * must start with the previous placement's remaining count. Keep this prediction
     * off the inventory itself so authoritative slot corrections always take priority.
     */
    public BedrockItem trackBridgePlacement(final int sequence, final BlockPosition clicked, final BlockPosition target,
                                            final int placedState, final long now, final int slot, final BedrockItem held) {
        int amount = held.amount();
        final Iterator<PendingPlacement> iterator = this.pendingPlacements.descendingIterator();
        while (iterator.hasNext()) {
            final PendingPlacement previous = iterator.next();
            if (!previous.matches(clicked)) {
                continue;
            }
            if (previous.hotbarSlot == slot && previous.canSupport(now, this.timeoutNanos)
                && previous.remaining > 0 && previous.remaining < amount && previous.matchesBridgeStack(held)) {
                amount = previous.remaining;
            }
            break;
        }
        final PendingPlacement placement = this.track(sequence, clicked, target, placedState, now, PredictionKind.PLACEMENT);
        if (placement == null) {
            return held;
        }
        placement.hotbarSlot = slot;
        placement.sourceStack = held;
        placement.remaining = amount - 1;
        if (amount == held.amount()) {
            return held;
        }
        final BedrockItem adjusted = held.copy();
        adjusted.setAmount(amount);
        return adjusted;
    }

    private PendingPlacement track(final int sequence, final BlockPosition clickedPosition,
                                   final BlockPosition expectedUpdatePosition, final int predictedBlockState,
                                   final long nowNanos, final PredictionKind kind) {
        if (sequence <= this.lastSentAcknowledgement) {
            return null;
        }
        PendingPlacement support = null;
        for (PendingPlacement pending : this.pendingPlacements) {
            if (pending.sequence == sequence) {
                return null;
            }
            if (predictedBlockState != 0 && !clickedPosition.equals(expectedUpdatePosition) && pending.matches(clickedPosition)) {
                support = pending;
            }
        }
        final PendingPlacement pending = new PendingPlacement(
            sequence, clickedPosition, expectedUpdatePosition, predictedBlockState, nowNanos, kind
        );
        if (support != null && support.canSupport(nowNanos, this.timeoutNanos)) {
            pending.support = support;
        }
        this.pendingPlacements.addLast(pending);
        if (kind == PredictionKind.PLACEMENT) {
            this.rememberSound(this.recentPlacementSounds, clickedPosition, expectedUpdatePosition, nowNanos);
        } else if (kind == PredictionKind.BREAKING) {
            this.rememberInstantBreakSound(clickedPosition, nowNanos);
        }
        return pending;
    }

    /** Creative predicts the break on START and does not send STOP for that block. */
    public void rememberInstantBreakSound(final BlockPosition position, final long nowNanos) {
        // Each packet channel can independently echo the same predicted break.
        this.rememberSound(this.recentBreakSounds, position, position, nowNanos);
        this.rememberSound(this.breakSoundEvents, position, position, nowNanos);
    }

    private void rememberSound(final Deque<RecentBlockSound> sounds, final BlockPosition clickedPosition,
                               final BlockPosition expectedUpdatePosition, final long nowNanos) {
        this.pruneRecentSounds(sounds, nowNanos);
        while (sounds.size() >= MAX_RECENT_BLOCK_SOUNDS) {
            sounds.removeFirst();
        }
        sounds.addLast(new RecentBlockSound(clickedPosition, expectedUpdatePosition, nowNanos));
    }

    /**
     * Block breaking uses the same cumulative Java acknowledgement protocol as placement,
     * but only the broken position can confirm or resynchronize the prediction.
     */
    public void trackBreaking(final int sequence, final BlockPosition position, final long nowNanos) {
        this.track(sequence, position, position, 0, nowNanos, PredictionKind.BREAKING);
    }

    public void trackCompletedBreak(final int sequence, final BlockPosition position, final long nowNanos) {
        final PendingPlacement pending = this.track(sequence, position, position, 0, nowNanos, PredictionKind.BREAKING);
        if (pending != null) {
            pending.completedBreak = true;
        }
    }

    /** Only a client that removed the block locally needs an air prediction and rollback. */
    public boolean trackPredictedBreak(final int sequence, final BlockPosition position, final Integer deferredSequence) {
        if (deferredSequence != null && deferredSequence == sequence) {
            return false;
        }
        if (sequence > 0) {
            this.trackBreaking(sequence, position, System.nanoTime());
        }
        return true;
    }

    /** Supplies the clicked state when Java builds on a placement the server has not confirmed yet. */
    public int predictedBlockState(final BlockPosition position, final int authoritativeState, final int airState,
                                   final long nowNanos) {
        if (authoritativeState == airState) {
            final Iterator<PendingPlacement> iterator = this.pendingPlacements.descendingIterator();
            while (iterator.hasNext()) {
                final PendingPlacement pending = iterator.next();
                if (pending.matches(position)) {
                    return pending.canSupport(nowNanos, this.timeoutNanos) ? pending.predictedBlockState : authoritativeState;
                }
            }
        }
        return authoritativeState;
    }

    /**
     * A direct layer-zero update can also reject a known placement. Deliver that
     * air update before the acknowledgement so Java stops building on the rejected
     * support. A break confirmation or chunk snapshot cannot reject a later placement.
     */
    public boolean resolveBlockUpdate(final BlockPosition position, final boolean authoritativeAir) {
        if (this.confirm(position, authoritativeAir)) {
            return true;
        }
        if (authoritativeAir) {
            for (PendingPlacement pending : this.pendingPlacements) {
                if (!pending.resolved && pending.predictedBlockState != 0 && pending.matches(position)
                    && pending.kind == PredictionKind.PLACEMENT) {
                    pending.rejected = true;
                    pending.resolved = true;
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Confirms only the outcome Java predicted. Bedrock can reassert the original solid
     * block while its server-authoritative break is still in progress; that is not a break
     * confirmation and must not release Java's cumulative acknowledgement.
     */
    public boolean confirm(final BlockPosition position, final boolean authoritativeAir) {
        boolean matched = false;
        for (PendingPlacement pending : this.pendingPlacements) {
            if (!pending.resolved && pending.matches(position) && pending.accepts(authoritativeAir)) {
                pending.support = null;
                pending.resolved = true;
                matched = true;
            }
        }
        return matched;
    }

    public Set<BlockPosition> pendingBreaksInChunk(final int chunkX, final int chunkZ) {
        if (this.pendingPlacements.isEmpty()) {
            return Set.of();
        }
        final Set<BlockPosition> positions = new LinkedHashSet<>();
        for (PendingPlacement pending : this.pendingPlacements) {
            final BlockPosition position = pending.expectedUpdatePosition;
            if (!pending.resolved && pending.kind == PredictionKind.BREAKING
                && position.x() >> 4 == chunkX && position.z() >> 4 == chunkZ) {
                positions.add(position);
            }
        }
        return positions;
    }

    public void awaitBreakEnd(final BlockPosition position, final long now) {
        this.finishingBreak = position;
        this.finishingBreakTime = now;
    }

    public void cancelBreakEnd() {
        this.finishingBreak = null;
    }

    public boolean consumeBreakEnd(final BlockPosition position, final long now) {
        if (this.finishingBreak == null || !this.finishingBreak.equals(position)) {
            return false;
        }
        this.finishingBreak = null;
        return now - this.finishingBreakTime < this.timeoutNanos;
    }

    public boolean isPendingBreaking(final BlockPosition position) {
        for (PendingPlacement pending : this.pendingPlacements) {
            if (!pending.resolved && pending.kind == PredictionKind.BREAKING && pending.matches(position)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether Java has completed a local break which Bedrock has not confirmed yet.
     * Swing packets can continue briefly after Java sends STOP_DESTROY_BLOCK; treating those
     * packets as missed attacks makes client-hosted worlds echo attack.nodamage sounds.
     */
    public boolean hasPendingBreaking() {
        for (PendingPlacement pending : this.pendingPlacements) {
            if (!pending.resolved && pending.kind == PredictionKind.BREAKING) {
                return true;
            }
        }
        return false;
    }

    public boolean shouldSuppressBreakingReassertion(final BlockPosition position, final boolean authoritativeAir) {
        return !authoritativeAir && this.isPendingBreaking(position);
    }

    /**
     * Consumes one recently predicted local placement at the sound event's block position.
     * Some client-hosted Bedrock worlds omit the actor unique id from their placement echo,
     * so this provides a bounded, one-shot identity fallback without muting unrelated sounds.
     */
    public boolean consumeLocalPlacementSound(final BlockPosition position, final long nowNanos) {
        return this.consumeSound(this.recentPlacementSounds, position, nowNanos);
    }

    /** Checks the effect independently of the authoritative block change and its acknowledgement. */
    public boolean consumeLocalBreakSound(final BlockPosition position, final long nowNanos) {
        return this.consumeSound(this.recentBreakSounds, position, nowNanos);
    }

    public boolean consumeBreakSoundEvent(final BlockPosition position, final long nowNanos) {
        return this.consumeSound(this.breakSoundEvents, position, nowNanos);
    }

    public void rememberPortalEye(final BlockPosition position, final long nowNanos) {
        this.rememberSound(this.portalEyes, position, position, nowNanos);
    }

    public boolean consumePortalEye(final BlockPosition position, final long nowNanos) {
        return this.consumeSound(this.portalEyes, position, nowNanos);
    }

    public void rememberDoor(final BlockPosition position, final int offset, final long now) {
        this.rememberSound(this.doorSounds, position, new BlockPosition(position.x(), position.y() + offset, position.z()), now);
    }

    public boolean consumeDoor(final BlockPosition position, final long now) {
        return this.consumeSound(this.doorSounds, position, now);
    }

    public void clearPredictionsForDimensionChange() {
        this.cancelBreakEnd();
        this.doorSounds.clear();
        this.recentPlacementSounds.clear();
        this.recentBreakSounds.clear();
        this.breakSoundEvents.clear();
        this.portalEyes.clear();
        // Java creates a fresh prediction handler for the new level. Old ACKs
        // would discard its first actions and stale rollbacks would hit new terrain.
        this.pendingPlacements.clear();
        this.highestRequestedAcknowledgement = 0;
        this.lastSentAcknowledgement = 0;
    }

    private boolean consumeSound(final Deque<RecentBlockSound> sounds,
                                 final BlockPosition position, final long nowNanos) {
        this.pruneRecentSounds(sounds, nowNanos);
        final Iterator<RecentBlockSound> iterator = sounds.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().matches(position)) {
                iterator.remove();
                return true;
            }
        }
        return false;
    }

    public int requestAcknowledgement(final int sequence) {
        this.highestRequestedAcknowledgement = Math.max(this.highestRequestedAcknowledgement, sequence);
        // Java acknowledgements are cumulative, so never pass an unresolved placement sequence.
        return this.pollAcknowledgement();
    }

    public int pollAcknowledgement() {
        while (!this.pendingPlacements.isEmpty() && this.pendingPlacements.peekFirst().resolved) {
            this.pendingPlacements.removeFirst();
        }

        int deliverable = this.highestRequestedAcknowledgement;
        if (!this.pendingPlacements.isEmpty()) {
            deliverable = Math.min(deliverable, this.pendingPlacements.peekFirst().sequence - 1);
        }
        if (deliverable <= this.lastSentAcknowledgement) {
            return -1;
        }

        this.lastSentAcknowledgement = deliverable;
        return deliverable;
    }

    public Expiration expire(final long nowNanos) {
        this.pruneRecentSounds(this.recentPlacementSounds, nowNanos);
        this.pruneRecentSounds(this.recentBreakSounds, nowNanos);
        this.pruneRecentSounds(this.breakSoundEvents, nowNanos);
        this.pruneRecentSounds(this.portalEyes, nowNanos);
        final Set<BlockPosition> resyncPositions = new LinkedHashSet<>();
        for (PendingPlacement pending : this.pendingPlacements) {
            // Parents precede their children. On rejection, reconcile the whole
            // dependent chain on this tick before releasing Java's cumulative ACK.
            final boolean unsupported = pending.support != null && pending.support.rejected;
            final long timeout = pending.completedBreak ? Math.min(this.timeoutNanos, COMPLETED_BREAK_TIMEOUT_NANOS) : this.timeoutNanos;
            if (!pending.resolved && (unsupported || nowNanos - pending.startedAtNanos >= timeout)) {
                pending.rejected = true;
                pending.resolved = true;
                if (!unsupported) {
                    resyncPositions.add(pending.clickedPosition);
                }
                resyncPositions.add(pending.expectedUpdatePosition);
            }
        }
        return new Expiration(new ArrayList<>(resyncPositions));
    }

    private void pruneRecentSounds(final Deque<RecentBlockSound> sounds, final long nowNanos) {
        while (!sounds.isEmpty() && nowNanos - sounds.peekFirst().startedAtNanos >= this.timeoutNanos) {
            sounds.removeFirst();
        }
    }

    public record Expiration(List<BlockPosition> resyncPositions) {

        public Expiration {
            resyncPositions = List.copyOf(resyncPositions);
        }
    }

    private static final class PendingPlacement {

        private final int sequence;
        private final BlockPosition clickedPosition;
        private final BlockPosition expectedUpdatePosition;
        private final long startedAtNanos;
        private final PredictionKind kind;
        private int predictedBlockState;
        private PendingPlacement support;
        private boolean completedBreak;
        private boolean rejected;
        private boolean resolved;
        private int hotbarSlot;
        private BedrockItem sourceStack;
        private int remaining;

        private PendingPlacement(final int sequence, final BlockPosition clickedPosition,
                                 final BlockPosition expectedUpdatePosition, final int predictedBlockState,
                                 final long startedAtNanos, final PredictionKind kind) {
            this.sequence = sequence;
            this.clickedPosition = clickedPosition;
            this.expectedUpdatePosition = expectedUpdatePosition;
            this.predictedBlockState = predictedBlockState;
            this.startedAtNanos = startedAtNanos;
            this.kind = kind;
        }

        private boolean canSupport(final long now, final long timeout) {
            if (this.resolved || this.predictedBlockState == 0) {
                return false;
            }
            for (PendingPlacement block = this; block != null; block = block.support) {
                if (block.rejected || !block.resolved && now - block.startedAtNanos >= timeout) {
                    return false;
                }
            }
            return true;
        }

        private boolean matchesBridgeStack(final BedrockItem held) {
            if (this.sourceStack == held) {
                return true;
            }
            if (this.sourceStack == null || this.sourceStack.netId() == null || this.sourceStack.netId() <= 0
                || held.netId() == null || held.netId() <= 0) {
                return false;
            }
            if (held.equals(this.sourceStack)) {
                return true;
            }

            // An older placement may be acknowledged while a newer one still supplies
            // the support. Only accept a partial decrement inside that pending chain.
            if (held.amount() >= this.sourceStack.amount() || held.netId().equals(this.sourceStack.netId())) {
                return false;
            }
            final BedrockItem updated = this.sourceStack.copy();
            updated.setNetId(held.netId());
            updated.setAmount(held.amount());
            return held.equals(updated);
        }

        private boolean matches(final BlockPosition position) {
            return this.expectedUpdatePosition.equals(position);
        }

        private boolean accepts(final boolean authoritativeAir) {
            return switch (this.kind) {
                case BREAKING -> authoritativeAir;
                case PLACEMENT -> !authoritativeAir;
                // A source can disappear, refill or solidify on the same host tick.
                case FLUID -> true;
            };
        }
    }

    private enum PredictionKind {
        PLACEMENT,
        FLUID,
        BREAKING
    }

    private record RecentBlockSound(BlockPosition clickedPosition, BlockPosition expectedUpdatePosition,
                                        long startedAtNanos) {

        private boolean matches(final BlockPosition position) {
            return this.clickedPosition.equals(position) || this.expectedUpdatePosition.equals(position);
        }
    }

}
