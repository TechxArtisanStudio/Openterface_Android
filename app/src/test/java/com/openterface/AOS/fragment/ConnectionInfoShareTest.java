package com.openterface.AOS.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * JVM unit tests for the shareable connection-info text builders.
 */
public class ConnectionInfoShareTest {

    @Test
    public void vncInfo_includesAddressAndPassword() {
        String s = ConnectionInfoShare.buildVncInfo("192.168.100.86", 5900, "123456");
        assertTrue(s.startsWith("Openterface VNC Server\n"));
        assertTrue(s.contains("Address: 192.168.100.86:5900\n"));
        assertTrue(s.endsWith("Password: 123456"));
        assertFalse(s.endsWith("\n"));
    }

    @Test
    public void vncInfo_withoutPasswordMarksNone() {
        String s = ConnectionInfoShare.buildVncInfo("10.0.0.2", 5901, "");
        assertTrue(s.contains("Address: 10.0.0.2:5901"));
        assertTrue(s.endsWith("Password: (none)"));
    }

    @Test
    public void webRtcInfo_withTokenIncludesUrlAndPrivacyHint() {
        String url = "http://192.168.100.86:8080/?token=YAYEM2BG";
        String s = ConnectionInfoShare.buildWebRtcInfo(url, true);
        assertTrue(s.startsWith("Openterface WebRTC Server\n"));
        assertTrue(s.contains("URL: " + url + "\n"));
        assertTrue(s.contains("access token"));
    }

    @Test
    public void webRtcInfo_withoutTokenAsksToStartServer() {
        String s = ConnectionInfoShare.buildWebRtcInfo("http://192.168.100.86:8080", false);
        assertFalse(s.contains("token="));
        assertTrue(s.contains("Start the WebRTC server"));
    }

    @Test
    public void rustDeskDirectInfo_includesAddressAndOneTimePassword() {
        String s = ConnectionInfoShare.buildRustDeskInfo("192.168.100.86", 21118, "816745",
                false, "", "", "", "");
        assertTrue(s.startsWith("Openterface RustDesk Server\n"));
        assertTrue(s.contains("Address: 192.168.100.86:21118\n"));
        assertTrue(s.endsWith("One-time password: 816745"));
        assertFalse(s.contains("RustDesk ID"));
        assertFalse(s.contains("ID server"));
    }

    @Test
    public void rustDeskStoppedInfo_marksOneTimePasswordPlaceholder() {
        String s = ConnectionInfoShare.buildRustDeskInfo("192.168.100.86", 21118, "",
                false, "", "", "", "");
        assertTrue(s.contains("Address: 192.168.100.86:21118"));
        assertTrue(s.contains("One-time password: (shown in the app"));
    }

    @Test
    public void rustDeskRelayInfo_includesIdServerRelayKeyAndId() {
        String s = ConnectionInfoShare.buildRustDeskInfo("192.168.100.86", 21118, "494423",
                true, "123456789", "192.168.1.10", "relay.example.com", "AbCdEfKey");
        assertTrue(s.contains("RustDesk ID: 123456789\n"));
        assertTrue(s.contains("ID server: 192.168.1.10\n"));
        assertTrue(s.contains("Relay server: relay.example.com\n"));
        assertTrue(s.contains("Key: AbCdEfKey\n"));
        assertTrue(s.endsWith("One-time password: 494423"));
    }

    @Test
    public void rustDeskRelayInfo_skipsEmptyOptionalFields() {
        String s = ConnectionInfoShare.buildRustDeskInfo("10.0.0.5", 21118, "",
                true, "", "hbbs.local", "", "");
        assertTrue(s.contains("ID server: hbbs.local\n"));
        assertFalse(s.contains("RustDesk ID:"));
        assertFalse(s.contains("Relay server:"));
        assertFalse(s.contains("Key:"));
    }

    @Test
    public void copyToClipboard_returnsFalseForEmptyText() {
        assertFalse(ConnectionInfoShare.copyToClipboard(null, "label", "text"));
        assertFalse(ConnectionInfoShare.copyToClipboard(null, "label", null));
        assertFalse(ConnectionInfoShare.copyToClipboard(null, "label", ""));
    }
}
