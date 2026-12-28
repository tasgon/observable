package observable.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import kotlin.reflect.KMutableProperty0

object ClientSettings {
    var minRate: Int = 0
        set(v) {
            field = v
            Overlay.loadSync()
        }

    var maxBlockDist: Int = 128
        @Synchronized set

    var maxEntityDist: Int = 2048
        @Synchronized set

    var normalized = true
        set(v) {
            field = v
            Overlay.loadSync()
        }

    var maxBlockCount: Int = 2000
    var maxEntityCount: Int = 2000
}

class ClientSettingsGui : ObservableScreen(Component.translatable("screen.observable.client_settings")) {
    private fun entry(
        y: Int,
        prop: KMutableProperty0<Int>,
    ) {
        val box =
            EditBox(
                Minecraft.getInstance().font,
                width * 3 / 4,
                y,
                40,
                20,
                Component.literal(""),
            )
        box.value = prop.get().toString()
        box.setResponder { value -> value.toIntOrNull()?.let { prop.set(it) } }
        addRenderableWidget(box)
    }

    val fields =
        listOf("maxBlockDist", "maxEntityDist", "maxEntityCount", "normalize").map {
            Component.translatable("text.observable.$it")
        }

    override fun init() {
        super.init()

        entry(20, ClientSettings::maxBlockDist)
        entry(40, ClientSettings::maxEntityDist)
        entry(60, ClientSettings::maxEntityCount)
        addRenderableWidget(
            betterCheckbox(
                width * 3 / 4,
                90,
                width / 2,
                20,
                Component.literal(""),
                true,
            ) {
                ClientSettings.normalized = it
            },
        )
    }

    override fun drawLabels(graphics: ScreenGraphics) {
        for ((field, entry) in fields.zip(children())) {
            graphics.label(field, width / 4, (entry as AbstractWidget).y)
        }
    }
}
