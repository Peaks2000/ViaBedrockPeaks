/*
 * This file is part of ViaBedrock - https://github.com/ViaVersion/ViaBedrock
 * Copyright (C) 2023-2026 ViaVersion and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package net.raphimc.viabedrock.netty.nethernet;

import io.netty.buffer.ByteBuf;

import java.nio.charset.StandardCharsets;

/** The extended LAN answer sent by Bedrock 26.70 hosts to legacy discovery clients. */
public record LanConnectResponse(long senderId, long connectionId, int messageLength) {

    private static final int MESSAGE = 2;
    private static final int EXTENDED_MESSAGE = 3;
    private static final int SENDER_OFFSET = 2;
    private static final int FLAGS_OFFSET = 10;
    private static final int RECIPIENT_OFFSET = 18;
    private static final int INNER_RECIPIENT_OFFSET = 62;
    private static final int MESSAGE_LENGTH_OFFSET = 70;
    private static final int MESSAGE_OFFSET = 74;
    private static final int LEGACY_MESSAGE_LIMIT = 1_140;
    private static final String CONNECT_RESPONSE = "CONNECTRESPONSE ";

    public static LanConnectResponse read(final ByteBuf packet, final long localId) {
        final int start = packet.readerIndex();
        final int length = packet.readableBytes() - MESSAGE_OFFSET;
        if (length <= CONNECT_RESPONSE.length() || packet.getUnsignedShortLE(start) != EXTENDED_MESSAGE
                || packet.getLongLE(start + FLAGS_OFFSET) != 1
                || packet.getLongLE(start + RECIPIENT_OFFSET) != localId
                || packet.getLongLE(start + INNER_RECIPIENT_OFFSET) != localId) {
            return null;
        }

        // 26.70 can cap the nested length at the legacy limit even when the full answer follows.
        final int declaredLength = packet.getIntLE(start + MESSAGE_LENGTH_OFFSET);
        if (declaredLength != length && (declaredLength != LEGACY_MESSAGE_LIMIT || length <= LEGACY_MESSAGE_LIMIT)) {
            return null;
        }

        final String message = packet.toString(start + MESSAGE_OFFSET, length, StandardCharsets.UTF_8);
        if (!message.startsWith(CONNECT_RESPONSE)) {
            return null;
        }
        final int idEnd = message.indexOf(' ', CONNECT_RESPONSE.length());
        if (idEnd <= CONNECT_RESPONSE.length() || idEnd - CONNECT_RESPONSE.length() > 20
                || !message.startsWith("v=0", idEnd + 1)) {
            return null;
        }
        if (declaredLength != length && (!message.contains("\na=ice-ufrag:") || !message.contains("\na=ice-pwd:")
                || !message.contains("\na=fingerprint:") || !message.contains("\na=setup:"))) {
            return null;
        }
        try {
            final long connectionId = Long.parseUnsignedLong(message, CONNECT_RESPONSE.length(), idEnd, 10);
            return new LanConnectResponse(packet.getLongLE(start + SENDER_OFFSET), connectionId, length);
        } catch (final NumberFormatException e) {
            return null;
        }
    }

    /** Converts the already-validated answer into the frame the existing discovery dispatcher expects. */
    public ByteBuf toDiscoveryMessage(final ByteBuf packet, final long localId) {
        return packet.alloc().buffer(30 + this.messageLength)
                .writeShortLE(MESSAGE).writeLongLE(this.senderId).writeLongLE(0)
                .writeLongLE(localId).writeIntLE(this.messageLength)
                .writeBytes(packet, packet.readerIndex() + MESSAGE_OFFSET, this.messageLength);
    }

}
