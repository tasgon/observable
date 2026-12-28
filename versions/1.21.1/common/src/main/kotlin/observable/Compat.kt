package observable

import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.ClickEvent
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.players.PlayerList
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3

typealias Identifier = net.minecraft.resources.ResourceLocation

fun ResourceKey<*>.id() = location()

fun PlayerList.isOperator(player: Player) = isOp(player.gameProfile)

fun CommandSourceStack.canManageObservable() = hasPermission(4)

fun ServerPlayer.teleportForProfile(
    level: ServerLevel,
    pos: Vec3,
) {
    teleportTo(pos.x, pos.y, pos.z)
    if (level == level()) {
        connection.teleport(pos.x, pos.y, pos.z, 0F, 0F, setOf())
    } else {
        teleportTo(level, pos.x, pos.y, pos.z, 0F, 0F)
    }
}

fun openUrlEvent(url: String) = ClickEvent(ClickEvent.Action.OPEN_URL, url)

fun openFileEvent(path: String) = ClickEvent(ClickEvent.Action.OPEN_FILE, path)
