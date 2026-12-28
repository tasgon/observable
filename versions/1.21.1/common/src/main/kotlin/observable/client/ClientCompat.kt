package observable.client

import net.minecraft.client.Camera
import net.minecraft.client.gui.components.ChatComponent
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

typealias ScreenGraphics = net.minecraft.client.gui.GuiGraphics
typealias Util = net.minecraft.Util

val keyCategory = "category.observable.keybinds"

fun Camera.position() = position

fun Camera.blockPosition() = blockPosition

fun ChatComponent.addClientSystemMessage(message: Component) = addMessage(message)

abstract class ObservableScreen(
    title: Component,
) : Screen(title) {
    override fun render(
        graphics: ScreenGraphics,
        x: Int,
        y: Int,
        delta: Float,
    ) {
        super.render(graphics, x, y, delta)
        drawLabels(graphics)
    }

    abstract fun drawLabels(graphics: ScreenGraphics)

    fun ScreenGraphics.label(
        text: Component,
        x: Int,
        y: Int,
    ) = drawString(font, text, x, y, -1)

    fun ScreenGraphics.centeredLabel(
        text: String,
        x: Int,
        y: Int,
    ) = drawCenteredString(font, text, x, y, -1)
}
