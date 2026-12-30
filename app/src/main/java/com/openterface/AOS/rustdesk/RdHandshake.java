package com.openterface.AOS.rustdesk;

import com.openterface.AOS.rustdesk.RdProtobuf.Field;
import com.openterface.AOS.rustdesk.RdProtobuf.Writer;

import java.io.IOException;
import java.util.List;

/**
 * RustDesk secure-connection handshake (server / controlled side).
 *
 * Mirrors rustdesk src/server.rs create_tcp_connection(secure=true):
 *   B -> A : Message.signed_id = SignedId { Ed25519_sign(IdPk { id, ephemeral box pk }) }
 *   A -> B : Message.public_key = PublicKey { asymmetric = A ephemeral box pk,
 *                                             symmetric  = box(sealed 32-byte session key) }
 *   B opens the box with its ephemeral secret key and enables secretbox
 *   encryption on the transport.
 *
 * A client that cannot verify hbbs' signed IdPk sends an empty Message (or a
 * PublicKey with an empty asymmetric_value); in that case the session stays
 * unencrypted, matching RustDesk's non-secure fallback.
 */
public final class RdHandshake {
    private RdHandshake() {}

    private static final byte[] ZERO_NONCE = new byte[24];

    /** Message { signed_id = SignedId { id = signature(64) || IdPk bytes } } */
    public static byte[] encodeSignedIdMessage(String id, byte[] boxPk, byte[] signSeed) {
        byte[] idPk = new Writer().string(1, id).bytes(2, boxPk).toByteArray();
        byte[] sig = RdCrypto.ed25519Sign(signSeed, idPk);
        // sodiumoxide sign::sign returns the combined signed message: signature || message,
        // which RustDesk's decode_id_pk(signed, rs_pk) passes to sign::verify().
        byte[] signed = RdCrypto.concat(sig, idPk);
        Writer signedId = new Writer().bytes(1, signed);
        return new Writer().message(RdMessages.U_SIGNED_ID, signedId).toByteArray();
    }

    /** Message { public_key = PublicKey { asymmetric_value, symmetric_value } } */
    public static byte[] encodePublicKeyMessage(byte[] asymmetricValue, byte[] symmetricValue) {
        Writer pk = new Writer();
        if (asymmetricValue != null && asymmetricValue.length > 0) pk.bytes(1, asymmetricValue);
        if (symmetricValue != null && symmetricValue.length > 0) pk.bytes(2, symmetricValue);
        return new Writer().message(RdMessages.U_PUBLIC_KEY, pk).toByteArray();
    }

    /**
     * Perform the server side of the secure handshake on an already-framed
     * connection. Returns the negotiated 32-byte session key, or null when the
     * peer declined/ fell back to an unencrypted connection (in which case the
     * transport remains plaintext).
     */
    public static byte[] serverHandshake(RdTransport transport, String deviceId, byte[] signSeed)
            throws IOException {
        return serverHandshake(transport, deviceId, signSeed, null);
    }

    /** Package-visible overload allowing tests to inject the ephemeral box keypair. */
    static byte[] serverHandshake(RdTransport transport, String deviceId, byte[] signSeed,
                                  byte[][] boxKeyPairOverride) throws IOException {
        byte[][] box = boxKeyPairOverride != null ? boxKeyPairOverride : RdCrypto.boxKeypair();
        byte[] ourPk = box[0];
        byte[] ourSk = box[1];

        transport.writeFrame(encodeSignedIdMessage(deviceId, ourPk, signSeed));

        byte[] resp = transport.readFrame();
        if (resp == null) {
            throw new IOException("peer closed connection during handshake");
        }
        if (resp.length == 0) {
            // Peer sent an empty Message: it could not verify the server signature
            // and continues without encryption.
            return null;
        }
        int type = 0;
        byte[] asymmetric = null;
        byte[] symmetric = null;
        List<Field> top = RdProtobuf.parse(resp);
        for (Field f : top) {
            if (f.number == RdMessages.U_PUBLIC_KEY && f.wireType == RdProtobuf.WT_LEN && f.bytes != null) {
                type = RdMessages.U_PUBLIC_KEY;
                for (Field p : RdProtobuf.parse(f.bytes)) {
                    if (p.number == 1) asymmetric = p.bytes;
                    else if (p.number == 2) symmetric = p.bytes;
                }
            }
        }
        if (type != RdMessages.U_PUBLIC_KEY) {
            throw new IOException("unexpected handshake message (type " + type + ")");
        }
        if (asymmetric == null || asymmetric.length == 0) {
            // Peer could not validate our signed pk and asked to fall back.
            return null;
        }
        if (asymmetric.length != 32) {
            throw new IOException("invalid handshake public key length " + asymmetric.length);
        }
        if (symmetric == null || symmetric.length == 0) {
            throw new IOException("missing encrypted session key");
        }
        byte[] key = RdCrypto.boxOpen(asymmetric, ZERO_NONCE, symmetric, ourSk);
        if (key == null) {
            throw new IOException("handshake session key decryption failed");
        }
        if (key.length != 32) {
            throw new IOException("invalid session key length " + key.length);
        }
        transport.enableEncryption(key);
        return key;
    }
}
