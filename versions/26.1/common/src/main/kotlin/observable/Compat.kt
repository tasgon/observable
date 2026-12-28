package observable

import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.ClickEvent
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.permissions.Permissions
import net.minecraft.server.players.NameAndId
import net.minecraft.server.players.PlayerList
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3

typealias Identifier = net.minecraft.resources.Identifier

fun ResourceKey<*>.id() = identifier()

fun PlayerList.isOperator(player: Player) = isOp(NameAndId(player.gameProfile))

fun CommandSourceStack.canManageObservable() = permissions().hasPermission(Permissions.COMMANDS_OWNER)

fun ServerPlayer.teleportForProfile(
    level: ServerLevel,
    pos: Vec3,
) {
    teleportTo(level, pos.x, pos.y, pos.z, setOf(), 0F, 0F, true)
}

fun openUrlEvent(url: String) = ClickEvent.OpenUrl(java.net.URI(url))

fun openFileEvent(path: String) = ClickEvent.OpenFile(path)
