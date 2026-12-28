package com.lumafin.app.vehicle

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import com.lumafin.app.ledger.VehicleTrip
import com.lumafin.app.ledger.FuelExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Explicit pull over secure paired RFCOMM, bounded and timeout-closed.
 * Does not connect to a raw OBD dongle or request location. */
object VehicleBluetooth {
    val serviceId: UUID = UUID.fromString("f6540d4e-12de-4c87-8d70-b6e33a09f741")
    data class Peer(val name: String, val address: String)
    @SuppressLint("MissingPermission")
    fun peers(context: Context): List<Peer> {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return adapter.bondedDevices.map { Peer(it.name ?: "Paired device", it.address) }.sortedBy { it.name }
    }
    @SuppressLint("MissingPermission")
    suspend fun fetch(context: Context, address: String, fuel: FuelExport? = null): List<VehicleTrip> = withContext(Dispatchers.IO) {
        val adapter = requireNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter)
        val device = adapter.bondedDevices.firstOrNull { it.address == address } ?: error("Pair the LumaOS device first.")
        val socket = device.createRfcommSocketToServiceRecord(serviceId)
        val timer = Executors.newSingleThreadScheduledExecutor()
        val timeout = timer.schedule({ runCatching { socket.close() } }, 18, TimeUnit.SECONDS)
        try {
            socket.connect()
            val output = DataOutputStream(socket.outputStream)
            if (fuel == null) output.write("LUMAFIN/1\n".toByteArray(Charsets.US_ASCII))
            else {
                val payload = VehicleCodec.encodeFuel(fuel)
                output.write("LUMAFIN/2\n".toByteArray(Charsets.US_ASCII))
                output.writeInt(payload.size); output.write(payload)
            }
            output.flush()
            val input = DataInputStream(socket.inputStream)
            val length = input.readInt()
            require(length in 1..262144) { "Invalid payload size." }
            val bytes = ByteArray(length); input.readFully(bytes)
            VehicleCodec.parseEnvelope(String(bytes, Charsets.UTF_8), fuel?.trip)
        } finally { timeout.cancel(false); timer.shutdownNow(); runCatching { socket.close() } }
    }
}
