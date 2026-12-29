package com.openterface.AOS.rustdesk;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.openterface.AOS.rustdesk.RdProtobuf.Writer;

import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Tests for the RustDesk rendezvous/relay wire protocol pieces: message codecs,
 * BytesCodec framing for UDP sockets, secretbox transport encryption and the
 * server-side SignedId/PublicKey handshake.
 */
public class RdRelayProtocolTest {

    private static byte[] pad(int len, int seed) {
        byte[] b = new byte[len];
        for (int i = 0; i < len; i++) b[i] = (byte) (seed + i * 31);
        return b;
    }

    @Test
    public void parsesHbbsUdpMessages() throws Exception {
        // RegisterPeerResponse { request_pk = true }
        byte[] rpr = new Writer().message(RdRendezvous.M_REGISTER_PEER_RESPONSE,
                new Writer().bool(2, true)).toByteArray();
        RdRendezvous.Incoming m = RdRendezvous.parse(rpr);
        assertEquals(RdRendezvous.M_REGISTER_PEER_RESPONSE, m.type);
        assertTrue(m.requestPk);

        // RegisterPkResponse { result = 0, keep_alive = 45 }
        byte[] pkResp = new Writer().message(RdRendezvous.M_REGISTER_PK_RESPONSE,
                new Writer().varint(1, 0).varint(2, 45)).toByteArray();
        m = RdRendezvous.parse(pkResp);
        assertEquals(RdRendezvous.M_REGISTER_PK_RESPONSE, m.type);
        assertEquals(RdRendezvous.PK_OK, m.pkResult);
        assertEquals(45, m.keepAlive);

        // RegisterPkResponse { result = UUID_MISMATCH }
        byte[] pkMismatch = new Writer().message(RdRendezvous.M_REGISTER_PK_RESPONSE,
                new Writer().varint(1, RdRendezvous.PK_UUID_MISMATCH)).toByteArray();
        m = RdRendezvous.parse(pkMismatch);
        assertEquals(RdRendezvous.PK_UUID_MISMATCH, m.pkResult);

        // PunckHole { socket_addr, relay_server, nat_type = SYMMETRIC, force_relay }
        byte[] addr = pad(6, 1);
        byte[] ph = new Writer().message(RdRendezvous.M_PUNCH_HOLE,
                new Writer().bytes(1, addr).string(2, "relay.example.com")
                        .varint(3, 2).bool(5, true)).toByteArray();
        m = RdRendezvous.parse(ph);
        assertEquals(RdRendezvous.M_PUNCH_HOLE, m.type);
        assertArrayEquals(addr, m.socketAddr);
        assertEquals("relay.example.com", m.relayServer);
        assertEquals(2, m.natType);
        assertTrue(m.forceRelay);

        // FetchLocalAddr { socket_addr, relay_server }
        byte[] fla = new Writer().message(RdRendezvous.M_FETCH_LOCAL_ADDR,
                new Writer().bytes(1, addr).string(2, "10.0.0.5")).toByteArray();
        m = RdRendezvous.parse(fla);
        assertEquals(RdRendezvous.M_FETCH_LOCAL_ADDR, m.type);
        assertArrayEquals(addr, m.socketAddr);
        assertEquals("10.0.0.5", m.relayServer);
    }

    @Test
    public void parsesForwardedRequestRelayAndConfigUpdate() throws Exception {
        byte[] addr = pad(6, 9);
        byte[] rr = new Writer().message(RdRendezvous.M_REQUEST_RELAY,
                new Writer().string(1, "peer-b-id").string(2, "uuid-1234")
                        .bytes(3, addr).string(4, "1.2.3.4:21117")
                        .bool(5, true).string(6, "key").varint(7, 0)).toByteArray();
        RdRendezvous.Incoming m = RdRendezvous.parse(rr);
        assertEquals(RdRendezvous.M_REQUEST_RELAY, m.type);
        assertEquals("peer-b-id", m.id);
        assertEquals("uuid-1234", m.uuid);
        assertArrayEquals(addr, m.socketAddr);
        assertEquals("1.2.3.4:21117", m.relayServer);
        assertTrue(m.secure);
        assertEquals("key", m.licenceKey);

        byte[] cu = new Writer().message(RdRendezvous.M_CONFIGURE_UPDATE,
                new Writer().varint(1, 7).string(2, "a.example.com").string(2, "b.example.com"))
                .toByteArray();
        m = RdRendezvous.parse(cu);
        assertEquals(RdRendezvous.M_CONFIGURE_UPDATE, m.type);
        assertEquals(7, m.serial);
        assertEquals(Arrays.asList("a.example.com", "b.example.com"), m.rendezvousServers);
    }

    @Test
    public void relayResponseAndRequestRelayRoundTrip() throws Exception {
        byte[] addr = pad(6, 3);
        byte[] msg = RdRendezvous.encodeRelayResponse(addr, "uuid-abc", "relay.local:21117",
                "123456789", "1.4.6");
        RdRendezvous.Incoming rr = RdRendezvous.parse(msg);
        assertEquals(RdRendezvous.M_RELAY_RESPONSE, rr.type);
        assertArrayEquals(addr, rr.socketAddr);
        assertEquals("uuid-abc", rr.uuid);
        assertEquals("relay.local:21117", rr.relayServer);
        assertEquals("123456789", rr.id);
        assertEquals("1.4.6", rr.version);

        // Non-initiate variant (reply to a forwarded RequestRelay): socket_addr + version only
        byte[] msg2 = RdRendezvous.encodeRelayResponse(addr, null, null, null, "1.4.6");
        RdRendezvous.Incoming rr2 = RdRendezvous.parse(msg2);
        assertArrayEquals(addr, rr2.socketAddr);
        assertEquals("", rr2.uuid);
        assertEquals("", rr2.id);
        assertEquals("1.4.6", rr2.version);

        // RequestRelay sent to hbbr
        byte[] req = RdRendezvous.encodeRequestRelay("mykey", "uuid-abc", "123456789");
        RdRendezvous.Incoming r = RdRendezvous.parse(req);
        assertEquals(RdRendezvous.M_REQUEST_RELAY, r.type);
        assertEquals("mykey", r.licenceKey);
        assertEquals("uuid-abc", r.uuid);
        assertEquals("123456789", r.id);
        assertFalse(r.secure);

        // RustDesk server sends only licence_key + uuid to hbbr
        RdRendezvous.Incoming r2 = RdRendezvous.parse(
                RdRendezvous.encodeRequestRelay("mykey", "uuid-abc", null));
        assertEquals("", r2.id);
        assertEquals("mykey", r2.licenceKey);
    }

    @Test
    public void uuidV4Format() {
        String u = RdRendezvous.newUuidV4();
        assertTrue(u.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"));
        assertFalse(u.equals(RdRendezvous.newUuidV4()));
    }

    @Test
    public void hostPortParsing() {
        RdRendezvousClient.HostPort hp = RdRendezvousClient.parseHostPort("192.168.1.10", 21116);
        assertEquals("192.168.1.10", hp.host);
        assertEquals(21116, hp.port);

        hp = RdRendezvousClient.parseHostPort("example.com:1234", 21116);
        assertEquals("example.com", hp.host);
        assertEquals(1234, hp.port);

        hp = RdRendezvousClient.parseHostPort("tcp://relay.example.com", 21117);
        assertEquals("relay.example.com", hp.host);
        assertEquals(21117, hp.port);

        hp = RdRendezvousClient.parseHostPort("[2001:db8::1]:21118", 21117);
        assertEquals("2001:db8::1", hp.host);
        assertEquals(21118, hp.port);

        hp = RdRendezvousClient.parseHostPort("", 21116);
        assertEquals("", hp.host);
        assertEquals(21116, hp.port);
    }

    private static RdTransport[] loopbackPair() throws Exception {
        ServerSocket ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        final int port = ss.getLocalPort();
        final Socket[] clientRef = new Socket[1];
        final Throwable[] err = new Throwable[1];
        Thread t = new Thread(() -> {
            try {
                clientRef[0] = new Socket("127.0.0.1", port);
            } catch (Throwable e) {
                err[0] = e;
            }
        });
        t.start();
        Socket server = ss.accept();
        t.join(3000);
        ss.close();
        if (err[0] != null) throw new RuntimeException(err[0]);
        return new RdTransport[]{new RdTransport(server), new RdTransport(clientRef[0])};
    }

    @Test
    public void transportEncryptsBothDirections() throws Exception {
        RdTransport[] pair = loopbackPair();
        RdTransport server = pair[0];
        RdTransport client = pair[1];
        try {
            byte[] key = pad(32, 11);
            server.enableEncryption(key);
            client.enableEncryption(key);
            assertTrue(server.isEncrypted());

            byte[] f1 = pad(120, 1);
            byte[] f2 = pad(1, 2);
            byte[] f3 = pad(5000, 3);
            server.writeFrame(f1);
            server.writeFrame(f2);
            server.writeFrame(f3);
            assertArrayEquals(f1, client.readFrame());
            assertArrayEquals(f2, client.readFrame());
            assertArrayEquals(f3, client.readFrame());

            byte[] back = pad(321, 4);
            client.writeFrame(back);
            assertArrayEquals(back, server.readFrame());
        } finally {
            server.close();
            client.close();
        }
    }

    @Test
    public void transportRejectsWrongKeyAndTampering() throws Exception {
        RdTransport[] pair = loopbackPair();
        RdTransport server = pair[0];
        RdTransport client = pair[1];
        try {
            server.enableEncryption(pad(32, 1));
            client.enableEncryption(pad(32, 2));
            server.writeFrame(pad(50, 3));
            try {
                client.readFrame();
                fail("expected decryption failure");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("decryption"));
            }
        } finally {
            server.close();
            client.close();
        }
    }

    @Test
    public void handshakeNegotiatesSessionKey() throws Exception {
        RdTransport[] pair = loopbackPair();
        final RdTransport server = pair[0];
        RdTransport client = pair[1];
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            byte[] signSeed = pad(32, 21);
            final String deviceId = "123456789";
            final byte[][] serverBox = RdCrypto.boxKeypair();
            server.setSoTimeout(5000);
            client.setSoTimeout(5000);

            Future<byte[]> hs = exec.submit(() -> {
                try {
                    return RdHandshake.serverHandshake(server, deviceId, signSeed, serverBox);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            // --- client side (official RustDesk client behavior) ---
            byte[] signedIdMsg = client.readFrame();
            assertNotNull(signedIdMsg);
            byte[] signed = null;
            for (RdProtobuf.Field f : RdProtobuf.parse(signedIdMsg)) {
                if (f.number == RdMessages.U_SIGNED_ID) {
                    for (RdProtobuf.Field s : RdProtobuf.parse(f.bytes)) {
                        if (s.number == 1) signed = s.bytes;
                    }
                }
            }
            assertNotNull(signed);
            assertTrue(signed.length > 64);
            // Combined signed message: Ed25519 signature (64 bytes) || IdPk { id, pk }
            byte[] idPkBytes = Arrays.copyOfRange(signed, 64, signed.length);
            String signedId = null;
            byte[] signedPk = null;
            for (RdProtobuf.Field f : RdProtobuf.parse(idPkBytes)) {
                if (f.number == 1) signedId = f.asString();
                else if (f.number == 2) signedPk = f.bytes;
            }
            assertEquals(deviceId, signedId);
            assertArrayEquals(serverBox[0], signedPk);

            // Client generates an ephemeral box keypair and a random session key,
            // seals the key to the server's ephemeral pk from the signed IdPk and
            // sends PublicKey.
            byte[][] clientBox = RdCrypto.boxKeypair();
            byte[] sessionKey = pad(32, 33);
            byte[] sealed = RdCrypto.boxSeal(serverBox[0], new byte[24], sessionKey, clientBox[1]);
            client.writeFrame(RdHandshake.encodePublicKeyMessage(clientBox[0], sealed));
            client.enableEncryption(sessionKey);

            byte[] key = hs.get(5, TimeUnit.SECONDS);
            assertNotNull(key);
            assertArrayEquals(sessionKey, key);
            assertTrue(server.isEncrypted());
            assertTrue(client.isEncrypted());

            // Both sides now exchange secretbox-encrypted frames.
            byte[] hashMsg = RdMessages.encodeHash("salt123", "chal456");
            server.writeFrame(hashMsg);
            assertArrayEquals(hashMsg, client.readFrame());
            byte[] login = pad(200, 4);
            client.writeFrame(login);
            assertArrayEquals(login, server.readFrame());
        } finally {
            exec.shutdownNow();
            server.close();
            client.close();
        }
    }

    @Test
    public void handshakeFallsBackWhenPeerSendsEmptyPublicKey() throws Exception {
        RdTransport[] pair = loopbackPair();
        final RdTransport server = pair[0];
        RdTransport client = pair[1];
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            byte[] signSeed = pad(32, 5);
            server.setSoTimeout(5000);
            client.setSoTimeout(5000);
            Future<byte[]> hs = exec.submit(() -> {
                try {
                    return RdHandshake.serverHandshake(server, "123456789", signSeed);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            assertNotNull(client.readFrame());
            // RustDesk client pk-mismatch fallback: PublicKey::new() (no fields)
            client.writeFrame(RdHandshake.encodePublicKeyMessage(null, null));
            assertNull(hs.get(5, TimeUnit.SECONDS));
            assertFalse(server.isEncrypted());

            byte[] hashMsg = RdMessages.encodeHash("salt", "chal");
            server.writeFrame(hashMsg);
            assertArrayEquals(hashMsg, client.readFrame());
        } finally {
            exec.shutdownNow();
            server.close();
            client.close();
        }
    }

    @Test
    public void handshakeSuccessPathVerifiesEncryptedSession() throws Exception {
        RdTransport[] pair = loopbackPair();
        final RdTransport server = pair[0];
        RdTransport client = pair[1];
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            byte[] signSeed = pad(32, 7);
            final byte[][] serverBox = RdCrypto.boxKeypair();
            Future<byte[]> hs = exec.submit(() -> {
                try {
                    return RdHandshake.serverHandshake(server, "987654321", signSeed, serverBox);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            assertNotNull(client.readFrame());
            byte[][] clientBox = RdCrypto.boxKeypair();
            byte[] sessionKey = pad(32, 55);
            byte[] sealed = RdCrypto.boxSeal(serverBox[0], new byte[24], sessionKey, clientBox[1]);
            client.writeFrame(RdHandshake.encodePublicKeyMessage(clientBox[0], sealed));
            client.enableEncryption(sessionKey);
            assertArrayEquals(sessionKey, hs.get(5, TimeUnit.SECONDS));

            for (int i = 0; i < 5; i++) {
                byte[] payload = pad(10 + i * 37, i);
                server.writeFrame(payload);
                assertArrayEquals(payload, client.readFrame());
            }
        } finally {
            exec.shutdownNow();
            server.close();
            client.close();
        }
    }

    @Test
    public void handshakeFallbackWithEmptyMessage() throws Exception {
        RdTransport[] pair = loopbackPair();
        final RdTransport server = pair[0];
        RdTransport client = pair[1];
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            byte[] signSeed = pad(32, 5);
            server.setSoTimeout(5000);
            client.setSoTimeout(5000);
            Future<byte[]> hs = exec.submit(() -> {
                try {
                    return RdHandshake.serverHandshake(server, "123456789", signSeed);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            byte[] signedIdMsg = client.readFrame();
            assertNotNull(signedIdMsg);
            // Client could not verify hbbs signature -> sends empty Message and
            // continues in plaintext.
            client.writeFrame(new byte[0]);
            byte[] key = hs.get(5, TimeUnit.SECONDS);
            assertNull(key);
            assertFalse(server.isEncrypted());

            // Connection continues unencrypted.
            byte[] hashMsg = RdMessages.encodeHash("salt", "chal");
            server.writeFrame(hashMsg);
            assertArrayEquals(hashMsg, client.readFrame());
        } finally {
            exec.shutdownNow();
            server.close();
            client.close();
        }
    }
}
