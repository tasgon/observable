package observable.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import observable.id
import kotlin.math.roundToInt

abstract class OverlayBase {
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

    protected fun drawLabels(
        poseStack: PoseStack,
        bufSrc: MultiBufferSource,
        partialTicks: Float,
        camera: Camera,
        center: ChunkPos,
    ) {
        val cameraPosition = camera.position()
        val cameraBlock = camera.blockPosition()
        val font = Minecraft.getInstance().font

        fun drawLabel(
            offset: Vec3,
            text: String,
            color: Int,
            height: Double = 0.0,
        ) {
            poseStack.pushPose()
            poseStack.translate(offset.x, offset.y + height, offset.z)
            poseStack.mulPose(camera.rotation())
            poseStack.scale(0.025F, -0.025F, 0.025F)
            font.drawInBatch(
                text,
                -font.width(text).toFloat() / 2,
                0F,
                color,
                false,
                poseStack.last().pose(),
                bufSrc,
                Font.DisplayMode.SEE_THROUGH,
                0,
                0xF000F0,
            )
            poseStack.popPose()
        }

        fun label(rate: Double) = "${(rate / 1000).roundToInt()} μs/t"

        val dist = (ClientSettings.maxBlockDist / 16).coerceAtLeast(2)
        val maxDistSq = ClientSettings.maxBlockDist * ClientSettings.maxBlockDist
        for (x in (center.x - dist)..(center.x + dist)) {
            for (z in (center.z - dist)..(center.z + dist)) {
                val entries = blockMap[ChunkPos(x, z)] ?: continue
                for (entry in entries) {
                    if (cameraBlock.distSqr(entry.pos) < maxDistSq) {
                        drawLabel(Vec3.atCenterOf(entry.pos).subtract(cameraPosition), label(entry.rate), -1)
                    }
                }
            }
        }

        for ((i, entry) in entities.withIndex()) {
            if (i >= ClientSettings.maxEntityCount) break
            val entity = entry.entity ?: continue
            if (entity.isRemoved) continue
            val pos = entity.getPosition(partialTicks)
            if (cameraPosition.distanceTo(pos) > ClientSettings.maxEntityDist) continue
            var text = label(entry.rate)
            if (!entity.isAlive) text += " [X]"
            drawLabel(pos.subtract(cameraPosition), text, entry.color.hex, entity.bbHeight + 0.33)
        }
    }

    protected fun drawBlockOutlines(
        camera: Camera,
        buf: VertexConsumer,
    ) {
        val stack = PoseStack()
        val cameraPosition = camera.position()
        val cameraBlock = camera.blockPosition()
        for (entry in blocks) {
            if (entry.pos.distSqr(cameraBlock) < 1_440_000) {
                drawBlockOutline(entry, stack, cameraPosition, buf)
            }
        }
    }

    private fun drawBlockOutline(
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
