package observable.client

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.*
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import observable.Observable
import org.joml.Matrix4f

object Overlay : OverlayBase() {
    var vertexBuf: VertexBuffer? = null
    var vertexBufPosition: Vec3 = Vec3.ZERO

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
            drawLabels(
                poseStack,
                bufSrc,
                partialTicks,
                camera,
                ChunkPos(Minecraft.getInstance().player!!.blockPosition()),
            )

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

        drawBlockOutlines(camera, buf)

        val rendered = buf.build() ?: return
        val vbuf = VertexBuffer(VertexBuffer.Usage.DYNAMIC)
        vbuf.bind()
        vbuf.upload(rendered)
        VertexBuffer.unbind()
        vertexBuf = vbuf
        vertexBufPosition = camera.position
        dataAvailable = false
    }
}
