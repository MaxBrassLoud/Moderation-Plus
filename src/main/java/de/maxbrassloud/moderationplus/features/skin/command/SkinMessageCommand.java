package de.maxbrassloud.moderationplus.features.skin.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import de.maxbrassloud.moderationplus.features.skin.listener.SkinAliasPrivateMessageListener;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.entity.Player;

import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Owns /msg so aliases are the command's actual targets and suggestions, not a post-processing workaround. */
public final class SkinMessageCommand {
    private SkinMessageCommand() { }

    public static void register(Commands commands, SkinAliasPrivateMessageListener messages) {
        commands.register(Commands.literal("msg")
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((context, builder) -> suggest(context.getSource(), builder, messages))
                        .then(Commands.argument("message", StringArgumentType.greedyString())
                                .executes(context -> execute(context.getSource(),
                                        StringArgumentType.getString(context, "player"),
                                        StringArgumentType.getString(context, "message"), messages))))
                .build(), "Send a private message using a visible player identity");

    }

    private static CompletableFuture<Suggestions> suggest(CommandSourceStack source, SuggestionsBuilder builder,
                                                           SkinAliasPrivateMessageListener messages) {
        if (!(source.getSender() instanceof Player viewer)) return builder.buildFuture();

        String query = builder.getRemainingLowerCase();
        messages.visibleTargetNames(viewer)
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(query))
                .distinct()
                .sorted(Comparator.comparing(name -> name.toLowerCase(Locale.ROOT)))
                .forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static int execute(CommandSourceStack source, String targetName, String message,
                               SkinAliasPrivateMessageListener messages) {
        if (!(source.getSender() instanceof Player sender)) {
            source.getSender().sendMessage(net.kyori.adventure.text.Component.text(
                    "This command can only be used by a player."));
            return 0;
        }

        Player target = messages.resolveTarget(sender, targetName);
        if (target == null) {
            sender.sendMessage(net.kyori.adventure.text.Component.text("Player not found."));
            return 0;
        }
        messages.sendPrivateMessage(sender, target, message);
        return Command.SINGLE_SUCCESS;
    }
}
