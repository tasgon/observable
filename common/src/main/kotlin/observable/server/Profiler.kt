package observable.server

import dev.architectury.utils.GameInstance
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.TickingBlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.FluidState
import observable.Observable
import observable.Props
import observable.net.S2CPacket
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlin.random.Random

inline val StackTraceElement.classMethod
    get() = "${this.className} + ${this.methodName}"

class Profiler {
    data class TimingData(
        var time: Long,
        var ticks: Int,
        var traces: TraceMap,
        var name: String = "",
    )

    var timingsMap = HashMap<Entity, TimingData>()
    lateinit var serverTraceMap: TraceMap
    lateinit var serverThread: Thread
    private val samplers = mutableListOf<Thread>()
    private var activeServer: MinecraftServer? = null

    // TODO: consider splitting out block entity timings
    //    var blockEntityTimingsMap = HashMap<BlockEntity, TimingData>()
    var blockTimingsMap = HashMap<ResourceKey<Level>, HashMap<BlockPos, TimingData>>()

    var notProcessing
        get() = Props.notProcessing
        set(v) {
            Props.notProcessing = v
        }

    var player: ServerPlayer? = null
    var startTime: Long = 0
    var startingTicks: Int = 0

    fun process(entity: Entity) = timingsMap.getOrPut(entity) { TimingData(0, 0, TraceMap(entity::class)) }

    fun processBlockEntity(
        blockEntity: TickingBlockEntity,
        level: Level,
    ) = blockTimingsMap
        .getOrPut(level.dimension()) { HashMap() }
        .getOrPut(blockEntity.pos) {
            TimingData(
                0,
                0,
                TraceMap(blockEntity::class),
                blockEntity.type,
            )
        }

    fun processBlock(
        blockState: BlockState,
        pos: BlockPos,
        level: Level,
    ) = blockTimingsMap
        .getOrPut(level.dimension()) { HashMap() }
        .getOrPut(pos) {
            TimingData(
                0,
                0,
                TraceMap(blockState::class),
                blockState.block.descriptionId,
            )
        }

    fun processFluid(
        fluidState: FluidState,
        pos: BlockPos,
        level: Level,
    ) = blockTimingsMap
        .getOrPut(level.dimension()) { HashMap() }
        .getOrPut(pos) {
            TimingData(
                0,
                0,
                TraceMap(fluidState::class),
                BuiltInRegistries.FLUID.getKey(fluidState.type).toString(),
            )
        }

    private fun startSampler(task: Runnable) {
        samplers +=
            thread(isDaemon = true, name = "Observable sampler") {
                try {
                    task.run()
                } catch (_: InterruptedException) {
                    // End a sleeping sampler promptly when collection stops.
                }
            }
    }

    private fun stopSampling() {
        notProcessing = true
        Props.currentTarget.set(null)
        samplers.forEach { it.interrupt() }
        samplers.forEach { it.join() }
        samplers.clear()
    }

    fun onServerStopping(server: MinecraftServer) {
        if (activeServer !== server) return
        stopSampling()
        activeServer = null
        player = null
    }

    fun runWithDuration(
        player: ServerPlayer?,
        duration: Int,
        sample: Boolean,
    ): Boolean {
        val server = GameInstance.getServer() ?: return false
        // Keep this run's recipient and completion events isolated until delivery.
        if (activeServer != null || duration <= 0) return false
        activeServer = server
        this.player = player
        timingsMap.clear()
        blockTimingsMap.clear()
        serverTraceMap = TraceMap()
        startTime = System.currentTimeMillis()
        startingTicks = server.tickCount
        notProcessing = false
        if (sample) {
            startSampler(TaggedSampler(serverThread))
            startSampler {
                while (!Props.notProcessing) {
                    val interval = ServerSettings.traceInterval.toLong()
                    val deviation = ServerSettings.deviation.toLong()
                    serverTraceMap.add(serverThread.stackTrace.reversed().iterator())
                    Thread.sleep(interval + Random.nextLong(-deviation, deviation))
                }
            }
        }

        val durMs = duration.toLong() * 1000L
        Observable.CHANNEL.sendToPlayers(
            server.playerList.players,
            S2CPacket.ProfilingStarted(startTime + durMs),
        )
        CompletableFuture
            .delayedExecutor(durMs, TimeUnit.MILLISECONDS, server)
            .execute {
                if (activeServer === server) stopRunning(server)
            }
        return true
    }

    private fun uploadProfile(
        data: ProfilingData,
        diagnostics: JsonObject,
        uploadURL: String,
    ): String? {
        if (uploadURL.isEmpty()) {
            Observable.LOGGER.info("uploadURL not set, skipping upload")
            return null
        }

        Observable.LOGGER.info("Attempting to upload profile")
        val serialized = Json.encodeToString(DataWithDiagnostics(data, diagnostics))

        return try {
            val conn = URL(uploadURL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.requestMethod = "POST"
            conn.doOutput = true

            Observable.LOGGER.info("Writing ${String.format("%.2f", serialized.length / 1000.0)}kb")
            GZIPOutputStream(conn.outputStream).bufferedWriter(Charsets.UTF_8).use {
                it.write(serialized)
            }

            val profileURL = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            Observable.LOGGER.info("Profile uploaded to $profileURL")

            profileURL
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun stopRunning(server: MinecraftServer) {
        stopSampling()
        val ticks = server.tickCount - startingTicks
        val recipient = player
        try {
            Observable.CHANNEL.sendToPlayers(listOfNotNull(recipient), S2CPacket.ProfilingCompleted)
            // Resolve live entities on the server thread before handing off the snapshot.
            val data = ProfilingData.create(timingsMap, blockTimingsMap, ticks, serverTraceMap)
            val diagnostics = getDiagnostics()
            val uploadURL = ServerSettings.uploadURL
            CompletableFuture
                .supplyAsync { uploadProfile(data, diagnostics, uploadURL) }
                .whenComplete { link, error ->
                    server.execute {
                        if (activeServer !== server) return@execute
                        try {
                            if (error != null) Observable.LOGGER.error("Profile upload failed", error)
                            if (recipient != null && recipient in server.playerList.players) {
                                Observable.CHANNEL.sendToPlayersSplit(listOf(recipient), S2CPacket.ProfilingResult(data, link))
                            }
                        } finally {
                            finish(server)
                        }
                    }
                }
        } catch (e: Exception) {
            Observable.LOGGER.error("Failed to snapshot profile", e)
            finish(server)
        }
    }

    private fun finish(server: MinecraftServer) {
        activeServer = null
        player = null
        val players = server.playerList.players.filter { Observable.hasPermission(it) }
        Observable.CHANNEL.sendToPlayers(players, S2CPacket.ProfilerInactive)
    }
}
