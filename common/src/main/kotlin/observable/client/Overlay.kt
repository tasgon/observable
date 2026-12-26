package observable.client

import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.pipeline.*
import com.mojang.blaze3d.shaders.UniformType
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.*
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.Font.DisplayMode
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import observable.Observable
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import java.util.Optional
import java.util.OptionalInt
import kotlin.math.roundToInt

object Overlay {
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
    private var vertexBuf: GpuBuffer? = null
    private var indexCount = 0
    private var vertexBufPosition = Vec3.ZERO
    private var dataAvailable = false
    private val font: Font by lazy { Minecraft.getInstance().font }

    private val heatPipeline by lazy {
        RenderPipeline
            .builder()
            .withLocation(Identifier.fromNamespaceAndPath(Observable.MOD_ID, "pipeline/heat"))
            .withVertexShader("core/position_color")
            .withFragmentShader("core/position_color")
            .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
            .withUniform("Projection", UniformType.UNIFORM_BUFFER)
            .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
            .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(Optional.empty())
            .build()
    }

    fun load(lvl: ClientLevel? = null) {
        val data = ObservableClient.results ?: return
        val level = lvl ?: Minecraft.getInstance().level ?: return
        val levelLocation = level.dimension().identifier()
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
        blockMap = blocks.groupBy { ChunkPos.containing(it.pos) }

        dataAvailable = true
    }

    fun loadSync(lvl: ClientLevel? = null) = synchronized(this) { this.load(lvl) }

    @Synchronized
    fun render(poseStack: PoseStack) {
        if (!enabled || ObservableClient.results == null) return

        val minecraft = Minecraft.getInstance()
        val camera = minecraft.gameRenderer.mainCamera
        val partialTicks = minecraft.deltaTracker.getGameTimeDeltaPartialTick(true)
        val bufSrc = minecraft.renderBuffers().bufferSource()

        if (dataAvailable || vertexBufPosition.distanceToSqr(camera.position()) > 1_000_000) {
            rebuildBuffer(camera)
            dataAvailable = false
        }
        drawHeatmap(camera)

        val cpos = ChunkPos.containing(camera.blockPosition())
        val dist = (ClientSettings.maxBlockDist / 16).coerceAtLeast(2)
        for (x in (cpos.x - dist)..(cpos.x + dist)) {
            for (y in (cpos.z - dist)..(cpos.z + dist)) {
                blockMap[ChunkPos(x, y)]?.forEach { entry ->
                    val maxDist = ClientSettings.maxBlockDist * ClientSettings.maxBlockDist
                    if (camera.blockPosition().distSqr(entry.pos) < maxDist) {
                        drawBlock(entry, poseStack, camera, bufSrc)
                    }
                }
            }
        }

        val maxEntityIndex = ClientSettings.maxEntityCount - 1
        for ((i, entry) in entities.withIndex()) {
            if (i > maxEntityIndex) break
            drawEntity(entry, poseStack, partialTicks, camera, bufSrc)
        }

        bufSrc.endBatch()
    }

    private fun rebuildBuffer(camera: Camera) {
        vertexBuf?.close()
        vertexBuf = null
        vertexBufPosition = camera.position()
        if (blocks.isEmpty()) return

        ByteBufferBuilder(65536).use { storage ->
            val buf = BufferBuilder(storage, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
            val stack = PoseStack()
            for (entry in blocks) {
                if (entry.pos.distSqr(camera.blockPosition()) < 1_440_000) {
                    drawBlockOutline(entry, stack, camera, buf)
                }
            }
            buf.build()?.use { mesh ->
                indexCount = mesh.drawState().indexCount()
                vertexBuf =
                    RenderSystem.getDevice().createBuffer(
                        { "Observable heatmap" },
                        GpuBuffer.USAGE_VERTEX,
                        mesh.vertexBuffer(),
                    )
            }
        }
    }

    private fun drawHeatmap(camera: Camera) {
        val vertices = vertexBuf ?: return
        // Vertices are relative to the camera position at the last upload.
        val offset = vertexBufPosition.subtract(camera.position())
        val view = Matrix4f(RenderSystem.getModelViewMatrix()).translate(offset.x.toFloat(), offset.y.toFloat(), offset.z.toFloat())
        val transform = RenderSystem.getDynamicUniforms().writeTransform(view, Vector4f(1f), Vector3f(), Matrix4f())
        val indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS)
        val indexBuffer = indices.getBuffer(indexCount)
        val target = Minecraft.getInstance().mainRenderTarget
        RenderSystem
            .getDevice()
            .createCommandEncoder()
            .createRenderPass(
                { "Observable heatmap" },
                target.colorTextureView!!,
                OptionalInt.empty(),
            ).use { pass ->
                pass.setPipeline(heatPipeline)
                RenderSystem.bindDefaultUniforms(pass)
                pass.setUniform("DynamicTransforms", transform)
                pass.setVertexBuffer(0, vertices)
                pass.setIndexBuffer(indexBuffer, indices.type())
                pass.drawIndexed(0, 0, indexCount, 1)
            }
    }

    private fun drawEntity(
        entry: Entry.EntityEntry,
        poseStack: PoseStack,
        partialTicks: Float,
        camera: Camera,
        bufSrc: MultiBufferSource,
    ) {
        val rate = entry.rate
        val entity = entry.entity ?: return
        if (entity.isRemoved) return

        var text = "${(rate / 1000).roundToInt()} μs/t"
        val pos = entity.getPosition(partialTicks)
        if (camera.position().distanceTo(pos) > ClientSettings.maxEntityDist) return
        if (!entity.isAlive) {
            text += " [X]"
        }

        poseStack.pushPose()
        pos.subtract(camera.position()).apply {
            poseStack.translate(x, y + entity.bbHeight + 0.33, z)
            poseStack.mulPose(camera.rotation())
            poseStack.scale(0.025F, -0.025F, 0.025F)
            font.drawInBatch(
                text,
                -font.width(text).toFloat() / 2,
                0F,
                entry.color.hex,
                false,
                poseStack.last().pose(),
                bufSrc,
                DisplayMode.SEE_THROUGH,
                0,
                0xF000F0,
            )
        }

        poseStack.popPose()
    }

    private fun drawBlockOutline(
        entry: Entry.BlockEntry,
        poseStack: PoseStack,
        camera: Camera,
        buf: VertexConsumer,
    ) {
        poseStack.pushPose()

        Vec3.atLowerCornerOf(entry.pos).subtract(camera.position()).apply { poseStack.translate(x, y, z) }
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

    private fun drawBlock(
        entry: Entry.BlockEntry,
        poseStack: PoseStack,
        camera: Camera,
        bufSrc: MultiBufferSource,
    ) {
        poseStack.pushPose()

        val (pos, rate) = entry
        val text = "${(rate / 1000).roundToInt()} μs/t"

        val col: Int = -0x1
        Vec3.atCenterOf(pos).subtract(camera.position()).apply {
            poseStack.translate(x, y, z)
            poseStack.mulPose(camera.rotation())
            poseStack.scale(0.025F, -0.025F, 0.025F)
            font.drawInBatch(
                text,
                -font.width(text).toFloat() / 2,
                0F,
                col,
                false,
                poseStack.last().pose(),
                bufSrc,
                DisplayMode.SEE_THROUGH,
                0,
                0xF000F0,
            )
        }

        poseStack.popPose()
    }
}
