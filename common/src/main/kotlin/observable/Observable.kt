package observable

import com.mojang.blaze3d.platform.InputConstants
import dev.architectury.event.events.client.ClientLifecycleEvent
import dev.architectury.event.events.client.ClientPlayerEvent
import dev.architectury.event.events.client.ClientTickEvent
import dev.architectury.event.events.common.CommandRegistrationEvent
import dev.architectury.event.events.common.LifecycleEvent
import dev.architectury.registry.client.keymappings.KeyMappingRegistry
import dev.architectury.utils.GameInstance
import net.minecraft.ChatFormatting
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import observable.client.Overlay
import observable.client.ProfileExporter
import observable.client.ProfileScreen
import observable.net.BetterChannel
import observable.net.C2SPacket
import observable.net.S2CPacket
import observable.server.OBSERVABLE_COMMAND
import observable.server.Profiler
import observable.server.ProfilingData
import observable.server.ServerSettings
import observable.util.MOD_URL_COMPONENT
import observable.util.Marker
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger
import org.lwjgl.glfw.GLFW

object Observable {
    const val MOD_ID = "observable"

    private val CLIENT_CHAT get() = Minecraft.getInstance().gui.chat

    val CHANNEL = BetterChannel(Identifier.fromNamespaceAndPath("observable", "channel"))
    val LOGGER: Logger = LogManager.getLogger("Observable")
    val PROFILER: Profiler by lazy { Profiler() }

    @Suppress("ktlint:standard:property-naming")
    var RESULTS: ProfilingData? = null

    private object ClientState {
        val profileScreen by lazy { ProfileScreen() }
    }

    private val PROFILE_SCREEN get() = ClientState.profileScreen

    fun hasPermission(player: Player): Boolean {
        if (ServerSettings.allPlayersAllowed) return true
        if (ServerSettings.allowedPlayers.contains(player.gameProfile.id.toString())) return true
        if (GameInstance.getServer()?.playerList?.isOp(
                net.minecraft.server.players
                    .NameAndId(player.gameProfile),
            ) != false
        ) {
            return true
        }
        return GameInstance.getServer()?.isSingleplayer ?: false
    }

    @JvmStatic
    fun init() {
        CHANNEL.register { t: C2SPacket.InitTPSProfile, ctx ->
            val player = ctx.player
            if (!hasPermission(player)) {
                LOGGER.info("${player.name.contents} lacks permissions to start profiling")
                return@register
            }
            if (PROFILER.notProcessing) {
                PROFILER.runWithDuration(player as? ServerPlayer, t.duration, t.sample)
            }
            LOGGER.info("${player.gameProfile.name} started profiler for ${t.duration} s")
        }

        CHANNEL.register { _: C2SPacket.RequestAvailability, ctx ->
            (ctx.player as? ServerPlayer)?.let {
                CHANNEL.sendToPlayer(
                    it,
                    if (hasPermission(it)) {
                        S2CPacket.Availability.Available
                    } else {
                        S2CPacket.Availability.NoPermissions
                    },
                )
            }
        }

        CHANNEL.register { t: S2CPacket.ProfilingStarted, _ ->
            PROFILE_SCREEN.action = ProfileScreen.Action.TPSProfilerRunning(t.endMillis)
            PROFILE_SCREEN.startBtn?.active = false
        }

        CHANNEL.register { _: S2CPacket.ProfilingCompleted, _ ->
            PROFILE_SCREEN.action = ProfileScreen.Action.TPSProfilerCompleted
        }

        CHANNEL.register { _: S2CPacket.ProfilerInactive, _ ->
            PROFILE_SCREEN.action = ProfileScreen.Action.DEFAULT
            PROFILE_SCREEN.startBtn?.active = true
        }

        CHANNEL.register { t: S2CPacket.ProfilingResult, _ ->
            RESULTS = t.data
            PROFILE_SCREEN.apply {
                action = ProfileScreen.Action.DEFAULT
                startBtn?.active = true
            }
            Overlay.loadSync()

            if (t.link != null) {
                val linkText =
                    Component.literal(t.link).withStyle(ChatFormatting.UNDERLINE).withStyle {
                        it.withClickEvent(ClickEvent.OpenUrl(java.net.URI(t.link)))
                    }
                val msg = Component.translatable("text.observable.profile_uploaded", linkText)
                CLIENT_CHAT.addClientSystemMessage(msg)
            } else {
                CLIENT_CHAT.addClientSystemMessage(Component.translatable("text.observable.upload_failed"))
                CLIENT_CHAT.addClientSystemMessage(
                    Component.translatable("text.observable.profile_saved", ProfileExporter.export(t.data)),
                )
                CLIENT_CHAT.addClientSystemMessage(Component.translatable("text.observable.after_save", MOD_URL_COMPONENT))
            }
        }

        CHANNEL.register { t: S2CPacket.Availability, _ ->
            when (t) {
                S2CPacket.Availability.Available -> {
                    PROFILE_SCREEN.action = ProfileScreen.Action.DEFAULT
                    PROFILE_SCREEN.startBtn?.active = true
                }
                S2CPacket.Availability.NoPermissions -> {
                    PROFILE_SCREEN.action = ProfileScreen.Action.NO_PERMISSIONS
                    PROFILE_SCREEN.startBtn?.active = false
                }
            }
        }

        LifecycleEvent.SERVER_STARTED.register {
            val thread = Thread.currentThread()
            PROFILER.serverThread = thread
            LOGGER.info("Registered thread ${thread.name}")
        }

        CommandRegistrationEvent.EVENT.register { dispatcher, _, _ ->
            dispatcher.register(OBSERVABLE_COMMAND)
        }
    }

    @JvmStatic
    fun clientInit() {
        val profileKeybind =
            KeyMapping(
                "key.observable.profile",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "keybinds")),
            )
        KeyMappingRegistry.register(profileKeybind)

        ClientTickEvent.CLIENT_POST.register {
            if (profileKeybind.consumeClick()) {
                it.setScreen(PROFILE_SCREEN)
            }
        }

        ClientLifecycleEvent.CLIENT_LEVEL_LOAD.register { level ->
            Overlay.loadSync(level)
            Marker("observable_announce").mark {
                CLIENT_CHAT.addClientSystemMessage(
                    Component.translatable(
                        "text.observable.announce",
                        MOD_URL_COMPONENT,
                    ),
                )
            }
        }

        ClientPlayerEvent.CLIENT_PLAYER_QUIT.register {
            RESULTS = null
            PROFILE_SCREEN.action = ProfileScreen.Action.UNAVAILABLE
        }
    }
}
