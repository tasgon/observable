package observable.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import observable.id
import kotlin.math.roundToInt

abstract class OverlayData {
    data class Color(
        val r: Int,
        val g: Int,
        val b: Int,
        val a: Int,
    ) {
        companion object {
            fun fromNanos(rateNanos: Double): Color {
                val micros = rateNanos / 1000.0
                return Color(micros)
            }
        }

        constructor(
            rateMicros: Double,
        ) : this(
            (rateMicros / 100.0 * 255).roundToInt().coerceIn(0, 255),
            ((100.0 - rateMicros) / 100.0 * 255).roundToInt().coerceIn(0, 255),
            0,
            (rateMicros / 100.0 * 255).roundToInt().coerceIn(20, 100),
        )

        val hex: Int =
            with(this) {
                val red = if (r > g) 0xFFu else (255 * r / g).toUInt()
                val green = if (g > r) 0xFFu else (255 * g / r).toUInt()
                (red shl 16) or (green shl 8) or (0xFFu shl 24)
            }.toInt()
    }

    sealed class Entry(
        val color: Color,
    ) {
        data class EntityEntry(
            val entityId: Int,
            val rate: Double,
        ) : Entry(Color.fromNanos(rate)) {
            val entity
                get() = Minecraft.getInstance().level?.getEntity(entityId)
        }

        data class BlockEntry(
            val pos: BlockPos,
            val rate: Double,
        ) : Entry(Color.fromNanos(rate))
    }

    var enabled = true
    var entities: List<Entry.EntityEntry> = ArrayList()
    var blocks: List<Entry.BlockEntry> = ArrayList()
    var blockMap = mapOf<ChunkPos, List<Entry.BlockEntry>>()
    protected var dataAvailable = false

    fun load(lvl: ClientLevel? = null) {
        val data = ObservableClient.results ?: return
        val level = lvl ?: Minecraft.getInstance().level ?: return
        val levelLocation = level.dimension().id()
        val ticks = data.ticks
        val norm = ClientSettings.normalized
        entities =
            data.entities[levelLocation]
                ?.map {
                    Entry.EntityEntry(
                        it.entityId!!,
                        it.rate * (if (norm) it.ticks.toDouble() / ticks else 1.0),
                    )
                }.orEmpty()
                .filter { it.rate >= ClientSettings.minRate }
                .sortedByDescending { it.rate }

        blocks =
            data.blocks[levelLocation]
                ?.map {
                    Entry.BlockEntry(
                        it.position,
                        it.rate * (if (norm) it.ticks.toDouble() / ticks else 1.0),
                    )
                }?.filter { it.rate >= ClientSettings.minRate }
                .orEmpty()
        blockMap = blocks.groupBy { ChunkPos(it.pos.x shr 4, it.pos.z shr 4) }

        dataAvailable = true
    }

    fun loadSync(lvl: ClientLevel? = null) = synchronized(this) { this.load(lvl) }

    protected fun drawBlockOutline(
        entry: Entry.BlockEntry,
        poseStack: PoseStack,
        cameraPosition: Vec3,
        buf: VertexConsumer,
    ) {
        poseStack.pushPose()

        Vec3.atLowerCornerOf(entry.pos).subtract(cameraPosition).apply { poseStack.translate(x, y, z) }
        val mat = poseStack.last().pose()
        entry.color.apply {
            buf.addVertex(mat, 0F, 1F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 1F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 1F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 1F, 0F).setColor(r, g, b, a)

            buf.addVertex(mat, 0F, 1F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 1F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 0F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 0F, 0F).setColor(r, g, b, a)

            buf.addVertex(mat, 1F, 1F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 1F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 0F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 0F, 1F).setColor(r, g, b, a)

            buf.addVertex(mat, 0F, 1F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 1F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 0F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 0F, 1F).setColor(r, g, b, a)

            buf.addVertex(mat, 1F, 0F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 0F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 1F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 1F, 1F).setColor(r, g, b, a)

            buf.addVertex(mat, 1F, 0F, 0F).setColor(r, g, b, a)
            buf.addVertex(mat, 1F, 0F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 0F, 1F).setColor(r, g, b, a)
            buf.addVertex(mat, 0F, 0F, 0F).setColor(r, g, b, a)
        }

        poseStack.popPose()
    }
}
