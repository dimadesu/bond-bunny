package com.dimadesu.bondbunny.moblink

import android.content.Context
import android.content.ContextWrapper
import java.net.URI
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.serialization.encodeToString
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoblinkStreamerTest {

    private var streamer: MoblinkStreamer? = null
    private val clients = mutableListOf<FakeRelayClient>()

    @After
    fun tearDown() {
        clients.forEach { runCatching { it.closeBlocking() } }
        clients.clear()
        streamer?.stop()
        streamer = null
    }

    @Test
    fun `relay authenticates, reports status, activates delayed tunnel, and resets on stream stop`() {
        val stubContext: Context = ContextWrapper(null)
        val startedLatch = CountDownLatch(1)
        var boundPort = 0

        val connectedLatch = CountDownLatch(1)
        var connectedRelay: Pair<String, String>? = null

        val statusLatch = CountDownLatch(1)
        var reportedBattery: Int? = null
        var reportedThermal: ThermalState? = null

        val tunnelReadyLatch = CountDownLatch(1)
        var readyEndpoint: Triple<String, String, Int>? = null

        val tunnelClosedLatch = CountDownLatch(1)
        var closedRelayId: String? = null

        val s = MoblinkStreamer(stubContext, name = "Test Streamer", password = "secret", port = 0)
        streamer = s
        s.start(object : MoblinkStreamerListener {
            override fun onLog(message: String) {
                val prefix = "Moblink streamer listening on port "
                if (message.startsWith(prefix)) {
                    boundPort = message.removePrefix(prefix).trim().toInt()
                    startedLatch.countDown()
                }
            }

            override fun onRelayConnected(relayId: String, name: String) {
                connectedRelay = relayId to name
                connectedLatch.countDown()
            }

            override fun onRelayStatus(
                relayId: String,
                name: String,
                batteryPercentage: Int?,
                thermalState: ThermalState?,
            ) {
                reportedBattery = batteryPercentage
                reportedThermal = thermalState
                statusLatch.countDown()
            }

            override fun onRelayTunnelReady(
                relayId: String,
                name: String,
                relayHost: String,
                relayPort: Int,
            ) {
                readyEndpoint = Triple(relayId, relayHost, relayPort)
                tunnelReadyLatch.countDown()
            }

            override fun onRelayTunnelClosed(relayId: String, relayHost: String, relayPort: Int) {
                closedRelayId = relayId
                tunnelClosedLatch.countDown()
            }
        })

        assertTrue("Server failed to bind", startedLatch.await(5, TimeUnit.SECONDS))
        assertTrue("Expected non-zero bound port", boundPort > 0)

        val relay = FakeRelayClient(URI("ws://127.0.0.1:$boundPort")).also {
            clients.add(it)
            assertTrue("Client failed to connect", it.connectBlocking(5, TimeUnit.SECONDS))
        }

        // 1. Server greets relay with Hello + non-empty challenge/salt
        val helloMsg = relay.nextMessage()
        assertNotNull(helloMsg?.hello)
        val hello = helloMsg!!.hello!!
        assertEquals(MOBLINK_API_VERSION, hello.apiVersion)
        assertTrue(hello.authentication.challenge.isNotEmpty())
        assertTrue(hello.authentication.salt.isNotEmpty())

        // 2. Relay computes auth hash and sends Identify (with newline/extra whitespace in name)
        val auth = moblinkCalculateAuthentication(
            password = "secret",
            salt = hello.authentication.salt,
            challenge = hello.authentication.challenge,
        )
        relay.sendToStreamer(
            MessageToStreamer(
                identify = Identify(
                    id = "relay-abc",
                    name = "  Pixel 8 Pro\nextra-line  ",
                    authentication = auth,
                )
            )
        )

        // 3. Server responds Identified(ok) and immediately requests status (no destination set yet)
        val identifiedMsg = relay.nextMessage()
        assertNotNull(identifiedMsg?.identified?.result?.ok)
        assertNull(identifiedMsg?.identified?.result?.wrongPassword)

        assertTrue(connectedLatch.await(5, TimeUnit.SECONDS))
        // Relay name should be sanitized (first line, trimmed)
        assertEquals("relay-abc" to "Pixel 8 Pro", connectedRelay)

        val statusReq = relay.nextMessage()
        assertNotNull(statusReq?.request?.data?.status)
        relay.sendToStreamer(
            MessageToStreamer(
                response = Response(
                    id = statusReq!!.request!!.id,
                    result = Result(ok = Present()),
                    data = ResponseData(
                        status = StatusResponse(
                            batteryPercentage = 92,
                            thermalState = ThermalState.WHITE,
                        )
                    ),
                )
            )
        )
        assertTrue(statusLatch.await(5, TimeUnit.SECONDS))
        assertEquals(92, reportedBattery)
        assertEquals(ThermalState.WHITE, reportedThermal)

        // 4. Phase 2: Stream starts — setDestination triggers StartTunnel on parked relay
        s.setDestination("au.srt.belabox.net", 5000)
        val tunnelReq = relay.nextMessage()
        assertEquals(
            StartTunnelRequest(address = "au.srt.belabox.net", port = 5000),
            tunnelReq?.request?.data?.startTunnel,
        )

        relay.sendToStreamer(
            MessageToStreamer(
                response = Response(
                    id = tunnelReq!!.request!!.id,
                    result = Result(ok = Present()),
                    data = ResponseData(startTunnel = StartTunnelResponse(port = 54321)),
                )
            )
        )
        assertTrue(tunnelReadyLatch.await(5, TimeUnit.SECONDS))
        assertEquals(Triple("relay-abc", "127.0.0.1", 54321), readyEndpoint)

        // 5. Stream stops — clearing destination parks the relay and emits onRelayTunnelClosed
        s.setDestination("", 0)
        assertTrue(tunnelClosedLatch.await(5, TimeUnit.SECONDS))
        assertEquals("relay-abc", closedRelayId)
    }

    @Test
    fun `relay with wrong password receives wrongPassword and is disconnected`() {
        val stubContext: Context = ContextWrapper(null)
        val startedLatch = CountDownLatch(1)
        var boundPort = 0

        val s = MoblinkStreamer(stubContext, name = "Test Streamer", password = "correct", port = 0)
        streamer = s
        s.start(object : MoblinkStreamerListener {
            override fun onLog(message: String) {
                val prefix = "Moblink streamer listening on port "
                if (message.startsWith(prefix)) {
                    boundPort = message.removePrefix(prefix).trim().toInt()
                    startedLatch.countDown()
                }
            }

            override fun onRelayTunnelReady(relayId: String, name: String, relayHost: String, relayPort: Int) {}
            override fun onRelayTunnelClosed(relayId: String, relayHost: String, relayPort: Int) {}
            override fun onRelayStatus(
                relayId: String,
                name: String,
                batteryPercentage: Int?,
                thermalState: ThermalState?,
            ) {}
        })

        assertTrue(startedLatch.await(5, TimeUnit.SECONDS))

        val relay = FakeRelayClient(URI("ws://127.0.0.1:$boundPort")).also {
            clients.add(it)
            assertTrue(it.connectBlocking(5, TimeUnit.SECONDS))
        }

        val hello = relay.nextMessage()?.hello
        assertNotNull(hello)

        val badAuth = moblinkCalculateAuthentication(
            password = "wrong-password",
            salt = hello!!.authentication.salt,
            challenge = hello.authentication.challenge,
        )
        relay.sendToStreamer(
            MessageToStreamer(
                identify = Identify(id = "relay-bad", name = "Intruder", authentication = badAuth)
            )
        )

        val response = relay.nextMessage()
        assertNotNull(response?.identified?.result?.wrongPassword)
        assertNull(response?.identified?.result?.ok)
        assertTrue("Expected server to close socket", relay.closedLatch.await(5, TimeUnit.SECONDS))
    }

    private class FakeRelayClient(uri: URI) : WebSocketClient(uri) {
        private val incoming: BlockingQueue<MessageToRelay> = LinkedBlockingQueue()
        val closedLatch = CountDownLatch(1)

        override fun onOpen(handshakedata: ServerHandshake?) {}

        override fun onMessage(message: String) {
            incoming.put(moblinkJson.decodeFromString(message))
        }

        override fun onClose(code: Int, reason: String?, remote: Boolean) {
            closedLatch.countDown()
        }

        override fun onError(ex: Exception?) {}

        fun nextMessage(timeoutSeconds: Long = 5): MessageToRelay? =
            incoming.poll(timeoutSeconds, TimeUnit.SECONDS)

        fun sendToStreamer(message: MessageToStreamer) {
            send(moblinkJson.encodeToString(message))
        }
    }
}
