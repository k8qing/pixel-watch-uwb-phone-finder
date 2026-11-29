package dev.uwbsearch.uwbtest;

import java.nio.ByteBuffer;
import java.security.SecureRandom;

/**
 * What the watch sends the phone in the start message: per-session UWB parameters, plus the
 * watch's theme color so the phone's finder matches the watch.
 */
final class UwbParams {
    private static final int BASE_SIZE = 4 + 8;      // session ID + key info
    private static final int WIRE_SIZE = BASE_SIZE + 4; // + theme seed (ARGB, 0 = none)

    final int sessionId;
    /** Static-STS session key info: 2-byte vendor ID + 6-byte STS IV. */
    final byte[] sessionKeyInfo;
    /** The watch's theme color (Palette seed); 0 = none. */
    final int themeSeed;

    private UwbParams(int sessionId, byte[] sessionKeyInfo, int themeSeed) {
        this.sessionId = sessionId;
        this.sessionKeyInfo = sessionKeyInfo;
        this.themeSeed = themeSeed;
    }

    static UwbParams random(int themeSeed) {
        SecureRandom r = new SecureRandom();
        int id = 0;
        while (id == 0) id = r.nextInt() & 0x7FFFFFFF;
        byte[] key = new byte[8];
        r.nextBytes(key);
        return new UwbParams(id, key, themeSeed);
    }

    byte[] toBytes() {
        return ByteBuffer.allocate(WIRE_SIZE).putInt(sessionId).put(sessionKeyInfo).putInt(themeSeed).array();
    }

    /** Returns null if the payload is malformed. Accepts the older 12-byte form (no theme). */
    static UwbParams fromBytes(byte[] b) {
        if (b == null || (b.length != WIRE_SIZE && b.length != BASE_SIZE)) return null;
        ByteBuffer buf = ByteBuffer.wrap(b);
        int id = buf.getInt();
        byte[] key = new byte[8];
        buf.get(key);
        int seed = b.length == WIRE_SIZE ? buf.getInt() : 0;
        return id == 0 ? null : new UwbParams(id, key, seed);
    }

    @Override public String toString() {
        return "session 0x" + Integer.toHexString(sessionId);
    }
}
