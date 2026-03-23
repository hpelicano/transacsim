package com.transacsim.network;

import com.transacsim.model.ConnectionProfile;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Decodes incoming byte stream into complete message strings.
 * Handles [LENGTH_HEADER][PAYLOAD] framing protocol.
 */
public class MessageFrameDecoder extends ByteToMessageDecoder {

    private final ConnectionProfile profile;

    public MessageFrameDecoder(ConnectionProfile profile) {
        this.profile = profile;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) throws Exception {
        int headerLen = getHeaderLength();

        if (profile.getLengthFormat() == ConnectionProfile.LengthFormat.NONE) {
            // No length header - read until newline or buffer available
            if (in.readableBytes() > 0) {
                byte[] bytes = new byte[in.readableBytes()];
                in.readBytes(bytes);
                out.add(new String(bytes, StandardCharsets.UTF_8));
            }
            return;
        }

        // Wait for header
        if (in.readableBytes() < headerLen) return;

        in.markReaderIndex();
        int payloadLen = readLength(in, headerLen);

        if (payloadLen <= 0 || payloadLen > 1024 * 1024) { // sanity check: max 1MB
            in.resetReaderIndex();
            ctx.close();
            return;
        }

        // Wait for full payload
        if (in.readableBytes() < payloadLen) {
            in.resetReaderIndex();
            return;
        }

        byte[] payload = new byte[payloadLen];
        in.readBytes(payload);
        out.add(new String(payload, StandardCharsets.UTF_8));
    }

    private int getHeaderLength() {
        return switch (profile.getLengthFormat()) {
            case ASCII_4 -> 4;
            case ASCII_2 -> 2;
            case BINARY_2 -> 2;
            case BINARY_4 -> 4;
            default -> 0;
        };
    }

    private int readLength(ByteBuf buf, int headerLen) {
        byte[] headerBytes = new byte[headerLen];
        buf.readBytes(headerBytes);

        return switch (profile.getLengthFormat()) {
            case ASCII_4, ASCII_2 -> {
                String s = new String(headerBytes, StandardCharsets.UTF_8).trim();
                try { yield Integer.parseInt(s); } catch (NumberFormatException e) { yield -1; }
            }
            case BINARY_2 -> ((headerBytes[0] & 0xFF) << 8) | (headerBytes[1] & 0xFF);
            case BINARY_4 -> ((headerBytes[0] & 0xFF) << 24) | ((headerBytes[1] & 0xFF) << 16)
                           | ((headerBytes[2] & 0xFF) << 8)  |  (headerBytes[3] & 0xFF);
            default -> 0;
        };
    }
}
