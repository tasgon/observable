package observable.client

import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import observable.Identifier
import observable.Observable

typealias ScreenGraphics = net.minecraft.client.gui.GuiGraphicsExtractor
typealias Util = net.minecraft.util.Util

val keyCategory by lazy {
    KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Observable.MOD_ID, "keybinds"))
}

abstract class ObservableScreen(
    title: Component,
) : Screen(title) {
    override fun extractRenderState(
        graphics: ScreenGraphics,
        x: Int,
        y: Int,
        delta: Float,
    ) {
        super.extractRenderState(graphics, x, y, delta)
        drawLabels(graphics)
    }

    abstract fun drawLabels(graphics: ScreenGraphics)

    fun ScreenGraphics.label(
        text: Component,
        x: Int,
        y: Int,
    ) = text(font, text, x, y, -1)

    fun ScreenGraphics.centeredLabel(
        text: String,
        x: Int,
        y: Int,
    ) = centeredText(font, text, x, y, -1)
}
