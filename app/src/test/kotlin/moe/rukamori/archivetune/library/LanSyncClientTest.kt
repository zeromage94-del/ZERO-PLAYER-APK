package moe.rukamori.archivetune.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.ServerSocket
import kotlin.concurrent.thread

class LanSyncClientTest {

    @Test
    fun discoverPcOnLanFindsLoopbackUdpResponder() {
        DatagramSocket(0).use { server ->
            val port = server.localPort
            server.soTimeout = 3000
            val responder = thread(start = true) {
                val buf = ByteArray(256)
                val pkt = DatagramPacket(buf, buf.size)
                server.receive(pkt)
                val reply = """{"app":"ZeroMusicSync","version":1,"url":"http://192.168.0.22:8765/sync?token=777888","token":"777888","deviceName":"DESKTOP-ZERO"}""".toByteArray()
                server.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
            }
            val peer = LanSyncClient.discoverPcOnLan(timeoutMs = 2000, port = port, targetHost = "127.0.0.1").getOrThrow()
            responder.join(2000)
            assertEquals("http://192.168.0.22:8765/sync?token=777888", peer.url)
            assertEquals("777888", peer.token)
            assertEquals("DESKTOP-ZERO", peer.deviceName)
        }
    }

    @Test
    fun normalizeLanSyncUrlAddsSchemePathAndToken() {
        assertEquals(
            "http://192.168.0.15:8765/sync?token=123456",
            LanSyncClient.normalizeLanSyncUrl("192.168.0.15:8765", "123456"),
        )
        assertEquals(
            "http://192.168.0.15:8765/sync?token=999888",
            LanSyncClient.normalizeLanSyncUrl("http://192.168.0.15:8765/sync?token=999888"),
        )
    }

    @Test
    fun pullAndPushRoundtripAgainstLoopbackHttpServer() {
        val sampleJson = LibrarySyncPort.exportJson(
            favorites = listOf(PortableSyncTrack(title = "Instant Crush", artist = "Daft Punk", isrc = "USQX91300108")),
            playlists = listOf(PortableSyncPlaylist("Mix PC", listOf(PortableSyncTrack("Lose Yourself to Dance", "Daft Punk")))),
        )
        var receivedPostBody = ""
        ServerSocket(0).use { server ->
            val port = server.localPort
            val worker = thread(start = true) {
                repeat(2) {
                    server.accept().use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val requestLine = reader.readLine().orEmpty()
                        var contentLength = 0
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (requestLine.startsWith("POST") && contentLength > 0) {
                            val chars = CharArray(contentLength)
                            var offset = 0
                            while (offset < contentLength) {
                                val r = reader.read(chars, offset, contentLength - offset)
                                if (r <= 0) break
                                offset += r
                            }
                            receivedPostBody = String(chars, 0, offset)
                            val okBody = """{"ok":true,"added":1}"""
                            val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${okBody.toByteArray().size}\r\nConnection: close\r\n\r\n$okBody"
                            sock.getOutputStream().write(resp.toByteArray())
                        } else {
                            val bytes = sampleJson.toByteArray(Charsets.UTF_8)
                            val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                            sock.getOutputStream().write(resp.toByteArray())
                            sock.getOutputStream().write(bytes)
                        }
                        sock.getOutputStream().flush()
                    }
                }
            }

            val url = "http://127.0.0.1:$port/sync?token=654321"
            val pulled = LanSyncClient.pullFromPc(url).getOrThrow()
            assertEquals(1, pulled.favorites.size)
            assertEquals("Instant Crush", pulled.favorites.first().title)
            assertEquals(1, pulled.playlists.size)

            val pushed = LanSyncClient.pushToPc(
                rawUrl = url,
                favorites = listOf(PortableSyncTrack(title = "Get Lucky", artist = "Daft Punk")),
            )
            assertTrue(pushed.isSuccess)
            worker.join(3000)
            assertTrue(receivedPostBody.contains("Get Lucky"))
            assertTrue(receivedPostBody.contains("ZeroMusicSync"))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeLanSyncUrlRejectsPublicInternetHost() {
        LanSyncClient.normalizeLanSyncUrl("http://evil.example:8765/sync", "secret")
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeLanSyncUrlRejectsCloudMetadataAddress() {
        LanSyncClient.normalizeLanSyncUrl("http://169.254.169.254/latest/meta-data/")
    }

    @Test
    fun discoverPcOnLanRejectsSpoofedPublicRedirectUrl() {
        DatagramSocket(0).use { server ->
            val port = server.localPort
            server.soTimeout = 3000
            val responder = thread(start = true) {
                val buf = ByteArray(256)
                val pkt = DatagramPacket(buf, buf.size)
                server.receive(pkt)
                val spoofed = """{"app":"ZeroMusicSync","version":1,"url":"http://attacker.example/steal","token":"123","deviceName":"EVIL"}""".toByteArray()
                server.send(DatagramPacket(spoofed, spoofed.size, pkt.address, pkt.port))
            }
            val result = LanSyncClient.discoverPcOnLan(timeoutMs = 2000, port = port, targetHost = "127.0.0.1")
            responder.join(2000)
            assertTrue(result.isFailure)
        }
    }
}
