package io.github.yassir.freemcserver.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight Source RCON protocol client (TCP little-endian framed packets:
 * length, requestId, type [3=AUTH, 2=COMMAND, 0=RESPONSE], payload, 0x00, 0x00).
 */
class RconClient(
    private val host: String = "127.0.0.1",
    private val port: Int,
    private val password: String
) {
    private val mutex = Mutex()
    private val reqIdGen = AtomicInteger(1)

    suspend fun sendCommand(command: String): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 3000)
                    socket.soTimeout = 5000
                    val out = DataOutputStream(socket.getOutputStream())
                    val inp = DataInputStream(socket.getInputStream())

                    val authId = reqIdGen.getAndIncrement()
                    writePacket(out, authId, TYPE_AUTH, password)
                    val authResp = readPacket(inp)
                    if (authResp.requestId == -1 || authResp.requestId != authId) {
                        throw IllegalStateException("RCON authentication failed (bad password)")
                    }

                    val cmdId = reqIdGen.getAndIncrement()
                    writePacket(out, cmdId, TYPE_COMMAND, command)
                    val cmdResp = readPacket(inp)
                    cmdResp.payload
                }
            }
        }
    }

    private fun writePacket(out: DataOutputStream, requestId: Int, type: Int, payload: String) {
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val bodyLength = 4 + 4 + payloadBytes.size + 2
        val buf = ByteBuffer.allocate(4 + bodyLength).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(bodyLength)
        buf.putInt(requestId)
        buf.putInt(type)
        buf.put(payloadBytes)
        buf.put(0.toByte())
        buf.put(0.toByte())
        out.write(buf.array())
        out.flush()
    }

    private data class RconPacket(val requestId: Int, val type: Int, val payload: String)

    private fun readPacket(inp: DataInputStream): RconPacket {
        val lenBytes = ByteArray(4)
        inp.readFully(lenBytes)
        val length = ByteBuffer.wrap(lenBytes).order(ByteOrder.LITTLE_ENDIAN).int
        if (length < 10 || length > 65536) {
            throw IllegalStateException("Invalid RCON packet length: $length")
        }
        val body = ByteArray(length)
        inp.readFully(body)
        val buf = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
        val requestId = buf.int
        val type = buf.int
        val payloadSize = (length - 10).coerceAtLeast(0)
        val payloadBytes = ByteArray(payloadSize)
        buf.get(payloadBytes)
        return RconPacket(requestId, type, String(payloadBytes, Charsets.UTF_8))
    }

    companion object {
        private const val TYPE_COMMAND = 2
        private const val TYPE_AUTH = 3
    }
}
