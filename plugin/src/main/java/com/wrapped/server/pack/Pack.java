package com.wrapped.server.pack;

import java.util.UUID;

public record Pack(byte[] zip, String sha1Hex, UUID id) {
}
