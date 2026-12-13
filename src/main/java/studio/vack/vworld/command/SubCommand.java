package studio.vack.vworld.command;

import org.bukkit.command.CommandSender;

import java.util.List;

/** One {@code /vworld} subcommand. Implementations receive the raw argument array. */
public interface SubCommand {

    /** Canonical name, for example {@code gamerule}. */
    String name();

    /** Extra names that dispatch to the same implementation. */
    default List<String> aliases() {
        return List.of();
    }

    /**
     * Permission node required to run this subcommand. {@code null} means the
     * command is public (help). Subcommand-level checks are still needed for
     * mixed read/write commands such as {@code time} and {@code gamerule}.
     */
    default String permission() {
        return "vworld.read";
    }

    void execute(CommandSender sender, String[] args);
}
