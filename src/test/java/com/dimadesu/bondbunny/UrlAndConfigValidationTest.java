package com.dimadesu.bondbunny;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UrlAndConfigValidationTest {

    @Test
    public void buildSrtUrlFormatsPlainAndStreamIdUrls() {
        assertEquals(
                "srt://localhost:6000",
                UrlBuilderActivity.buildSrtUrl("localhost", "6000", "")
        );
        assertEquals(
                "srt://192.168.1.42:6000",
                UrlBuilderActivity.buildSrtUrl("192.168.1.42", "  6000 ", "   ")
        );
        assertEquals(
                "srt://localhost:6000?streamid=live/test",
                UrlBuilderActivity.buildSrtUrl("localhost", "6000", " live/test ")
        );
    }

    @Test
    public void isCellularInterfaceExcludesKnownModemPrefixesCaseInsensitively() {
        // Known Qualcomm / MediaTek / generic WWAN / CLAT cellular interfaces
        assertTrue(UrlBuilderActivity.isCellularInterface("rmnet_data0"));
        assertTrue(UrlBuilderActivity.isCellularInterface("RMNET0"));
        assertTrue(UrlBuilderActivity.isCellularInterface("ccmni1"));
        assertTrue(UrlBuilderActivity.isCellularInterface("wwan0"));
        assertTrue(UrlBuilderActivity.isCellularInterface("clat4"));
        assertTrue(UrlBuilderActivity.isCellularInterface("v4-rmnet_data2"));

        // Wi-Fi, Ethernet, and USB tethering interfaces should remain visible
        assertFalse(UrlBuilderActivity.isCellularInterface("wlan0"));
        assertFalse(UrlBuilderActivity.isCellularInterface("eth0"));
        assertFalse(UrlBuilderActivity.isCellularInterface("rndis0"));
        assertFalse(UrlBuilderActivity.isCellularInterface("ncm0"));
    }

    @Test
    public void isValidPortAccepts1To65535AndRejectsOutOfRangeOrMalformed() {
        assertTrue(MainActivity.isValidPort("1"));
        assertTrue(MainActivity.isValidPort("5000"));
        assertTrue(MainActivity.isValidPort("6000"));
        assertTrue(MainActivity.isValidPort("65535"));

        assertFalse(MainActivity.isValidPort("0"));
        assertFalse(MainActivity.isValidPort("-1"));
        assertFalse(MainActivity.isValidPort("65536"));

        assertThrows(NumberFormatException.class, () -> MainActivity.isValidPort(""));
        assertThrows(NumberFormatException.class, () -> MainActivity.isValidPort("abc"));
    }

    @Test
    public void isLanHostIdentifiesPrivateLinkLocalAndMdnsHostsWhileExcludingPublicAndLoopback() {
        // LAN / private IPv4, link-local, IPv6 ULA/link-local, and mDNS (.local)
        assertTrue(LocalNetworkPermissionHelper.isLanHost("10.0.0.1"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("172.16.0.1"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("172.31.255.254"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("192.168.1.10"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("169.254.1.2"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("receiver.local"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("[fe80::1]"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("fe80::1%wlan0"));
        assertTrue(LocalNetworkPermissionHelper.isLanHost("fd12:3456::1"));

        // Public hosts/IPs and on-device loopback do not require LAN receiver permission
        assertFalse(LocalNetworkPermissionHelper.isLanHost(null));
        assertFalse(LocalNetworkPermissionHelper.isLanHost(""));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("au.srt.belabox.net"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("8.8.8.8"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("172.15.0.1"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("172.32.0.1"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("192.167.1.1"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("localhost"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("127.0.0.1"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("::1"));
        assertFalse(LocalNetworkPermissionHelper.isLanHost("[::1]"));
    }
}
