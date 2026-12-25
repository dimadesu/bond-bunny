package com.dimadesu.bondbunny.moblink

import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MoblinkProtocolTest {

    @Test
    fun `hello message serializes to canonical wire JSON without null fields`() {
        val msg = MessageToRelay(
            hello = Hello(
                apiVersion = MOBLINK_API_VERSION,
                authentication = Authentication(challenge = "c123", salt = "s456"),
            )
        )

        assertEquals(
            """{"hello":{"apiVersion":"1.0","authentication":{"challenge":"c123","salt":"s456"}}}""",
            msg.toJson(),
        )
    }

    @Test
    fun `identified ok and wrongPassword serialize Present as empty JSON object`() {
        val ok = MessageToRelay(identified = Identified(result = Result(ok = Present())))
        val wrong = MessageToRelay(identified = Identified(result = Result(wrongPassword = Present())))

        assertEquals("""{"identified":{"result":{"ok":{}}}}""", ok.toJson())
        assertEquals("""{"identified":{"result":{"wrongPassword":{}}}}""", wrong.toJson())
    }

    @Test
    fun `startTunnel and status requests serialize single tagged request variants`() {
        val startTunnel = MessageToRelay(
            request = Request(
                id = 1,
                data = RequestData(startTunnel = StartTunnelRequest(address = "au.srt.belabox.net", port = 5000)),
            )
        )
        val status = MessageToRelay(
            request = Request(
                id = 2,
                data = RequestData(status = Present()),
            )
        )

        assertEquals(
            """{"request":{"id":1,"data":{"startTunnel":{"address":"au.srt.belabox.net","port":5000}}}}""",
            startTunnel.toJson(),
        )
        assertEquals(
            """{"request":{"id":2,"data":{"status":{}}}}""",
            status.toJson(),
        )
    }

    @Test
    fun `fromJson parses identify message`() {
        val parsed = MessageToStreamer.fromJson(
            """{"identify":{"id":"relay-1","name":"Pixel 7","authentication":"abc="}}"""
        )

        assertNotNull(parsed.identify)
        assertNull(parsed.response)
        assertEquals("relay-1", parsed.identify?.id)
        assertEquals("Pixel 7", parsed.identify?.name)
        assertEquals("abc=", parsed.identify?.authentication)
    }

    @Test
    fun `fromJson parses startTunnel and status responses including thermal state`() {
        val tunnelResp = MessageToStreamer.fromJson(
            """{"response":{"id":7,"result":{"ok":{}},"data":{"startTunnel":{"port":49152}}}}"""
        )
        assertEquals(7, tunnelResp.response?.id)
        assertNotNull(tunnelResp.response?.result?.ok)
        assertEquals(49152, tunnelResp.response?.data?.startTunnel?.port)

        for ((wireValue, expectedEnum) in listOf(
            "white" to ThermalState.WHITE,
            "yellow" to ThermalState.YELLOW,
            "red" to ThermalState.RED,
        )) {
            val statusResp = MessageToStreamer.fromJson(
                """{"response":{"id":8,"result":{"ok":{}},"data":{"status":{"batteryPercentage":84,"thermalState":"$wireValue"}}}}"""
            )
            assertEquals(84, statusResp.response?.data?.status?.batteryPercentage)
            assertEquals(expectedEnum, statusResp.response?.data?.status?.thermalState)
        }
    }

    @Test
    fun `fromJson ignores unknown future fields`() {
        val parsed = MessageToStreamer.fromJson(
            """{"identify":{"id":"r1","name":"Phone","authentication":"hash","extraField":123},"futureTopLevel":{}}"""
        )

        assertEquals("r1", parsed.identify?.id)
    }

    @Test
    fun `moblinkCalculateAuthentication matches double SHA-256 Base64 specification`() {
        val password = "1234"
        val salt = "test-salt"
        val challenge = "test-challenge"

        val sha256 = MessageDigest.getInstance("SHA-256")
        val inner = Base64.getEncoder().encodeToString(
            sha256.digest("$password$salt".toByteArray(Charsets.UTF_8))
        )
        val expected = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest("$inner$challenge".toByteArray(Charsets.UTF_8))
        )

        val actual = moblinkCalculateAuthentication(password, salt, challenge)
        assertEquals(expected, actual)
        assertEquals(
            "39cfhx7et2iyoMZvoQ6o3OPLNSKgtMmy48GQ7jnvsdE=",
            moblinkCalculateAuthentication("secret", "salt", "challenge"),
        )
        assertNotEquals(actual, moblinkCalculateAuthentication("wrong", salt, challenge))
        assertNotEquals(actual, moblinkCalculateAuthentication(password, "other-salt", challenge))
        assertNotEquals(actual, moblinkCalculateAuthentication(password, salt, "other-challenge"))
    }
}
