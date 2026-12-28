package observable.client

import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.pipeline.*
import com.mojang.blaze3d.shaders.UniformType
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.*
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.resources.Identifier
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import observable.Observable
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import java.util.Optional
import java.util.OptionalInt

object Overlay : OverlayBase() {
    private var vertexBuf: GpuBuffer? = null
    private var indexCount = 0
    private var vertexBufPosition = Vec3.ZERO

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

        drawLabels(
            poseStack,
            bufSrc,
            partialTicks,
            camera,
            ChunkPos.containing(camera.blockPosition()),
        )
        bufSrc.endBatch()
    }

    private fun rebuildBuffer(camera: Camera) {
        vertexBuf?.close()
        vertexBuf = null
        vertexBufPosition = camera.position()
        if (blocks.isEmpty()) return

        ByteBufferBuilder(65536).use { storage ->
            val buf = BufferBuilder(storage, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
            drawBlockOutlines(camera, buf)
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
}
