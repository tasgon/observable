package observable.client

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.*
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.Font.DisplayMode
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import observable.Observable
import org.joml.Matrix4f
import kotlin.math.pow
import kotlin.math.roundToInt

object Overlay : OverlayData() {
    lateinit var loc: Vec3
    var vertexBuf: VertexBuffer? = null
    var vertexBufPosition: Vec3 = Vec3.ZERO

    val DIST_FAC = 1.0 / (2 * 16.0.pow(2)).pow(.5)

    val font: Font by lazy { Minecraft.getInstance().font }

    fun render(
        poseStack: PoseStack,
        partialTicks: Float,
        projection: Matrix4f,
    ) {
        if (!enabled || ObservableClient.results == null) return

        val camera = Minecraft.getInstance().gameRenderer.mainCamera
        val bufSrc = Minecraft.getInstance().renderBuffers().bufferSource()

        RenderSystem.disableDepthTest()
        RenderSystem.enableBlend()
        RenderSystem.blendFunc(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
        )

        poseStack.pushPose()

        if (dataAvailable || vertexBufPosition.distanceToSqr(camera.position) > 1_000_000) {
            createVBO(camera)
            dataAvailable = false
        }

        synchronized(this) {
            val cpos = ChunkPos(Minecraft.getInstance().player!!.blockPosition())
            val dist = (ClientSettings.maxBlockDist / 16).coerceAtLeast(2)
            for (x in (cpos.x - dist)..(cpos.x + dist)) {
                for (y in (cpos.z - dist)..(cpos.z + dist)) {
                    blockMap[ChunkPos(x, y)]?.forEach { entry ->
                        val maxDist = ClientSettings.maxBlockDist * ClientSettings.maxBlockDist
                        if (camera.blockPosition.distSqr(entry.pos) < maxDist) {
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

            poseStack.mulPose(camera.rotation().invert())
            vertexBufPosition.subtract(camera.position).apply {
                poseStack.translate(x, y, z)
            }

            vertexBuf?.let {
                it.bind()
                it.drawWithShader(
                    poseStack.last().pose(),
                    projection,
                    GameRenderer.getPositionColorShader()!!,
                )
                VertexBuffer.unbind()
            }
        }

        poseStack.popPose()
        bufSrc.endBatch()

        // Cleanup
        RenderSystem.enableDepthTest()
    }

    fun createVBO(camera: Camera) {
        Observable.LOGGER.info("Initializing VBO")
        vertexBuf?.close()
        val format = DefaultVertexFormat.POSITION_COLOR
        val bytesPerBlock =
            6 * // faces per block
                4 * // vertices per face
                format.vertexSize // bytes per vertex

        val buf =
            BufferBuilder(
                ByteBufferBuilder(bytesPerBlock * blocks.size),
                VertexFormat.Mode.QUADS,
                format,
            )

        var stack = PoseStack()

        for (entry in blocks.filter { block -> block.pos.distSqr(camera.blockPosition) < 1_440_000 }) {
            drawBlockOutline(entry, stack, camera.position, buf)
        }

        val rendered = buf.build() ?: return
        val vbuf = VertexBuffer(VertexBuffer.Usage.DYNAMIC)
        vbuf.bind()
        vbuf.upload(rendered)
        VertexBuffer.unbind()
        vertexBuf = vbuf
        vertexBufPosition = camera.position
        dataAvailable = false
    }

    inline fun drawEntity(
        entry: Entry.EntityEntry,
        poseStack: PoseStack,
        partialTicks: Float,
        camera: Camera,
        bufSrc: MultiBufferSource,
    ) {
        val rate = entry.rate
        val entity = entry.entity ?: return
        if (entity.isRemoved) return

        poseStack.pushPose()
        var text = "${(rate / 1000).roundToInt()} μs/t"
        val pos = entity.getPosition(partialTicks)
        if (camera.position.distanceTo(pos) > ClientSettings.maxEntityDist) return
        if (!entity.isAlive) {
            text += " [X]"
        }

        pos.subtract(camera.position).apply {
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

    private inline fun drawBlock(
        entry: Entry.BlockEntry,
        poseStack: PoseStack,
        camera: Camera,
        bufSrc: MultiBufferSource,
    ) {
        poseStack.pushPose()

        val (pos, rate) = entry
        val text = "${(rate / 1000).roundToInt()} μs/t"

        val col: Int = -0x1
        Vec3.atCenterOf(pos).subtract(camera.position).apply {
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
