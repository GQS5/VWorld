package studio.vack.vworld.command.sub;

import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.util.GameRuleResolver;
import studio.vack.vworld.util.RuleAccessor;
import studio.vack.vworld.world.WorldManager;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** {@code /vworld world <world> gamerule <list|get|set|reset> [rule] [value]} */
public final class GameRuleCommand extends BaseCommand {

    public static final int RULES_PER_PAGE = 12;

    public GameRuleCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "gamerule";
    }

    @Override
    public List<String> aliases() {
        return List.of("rule");
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 3) {
            usage(sender, "/vworld world <world> gamerule <list|get|set|reset> [rule] [value]");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if ((action.equals("set") || action.equals("reset")) && !require(sender, "vworld.manage")) {
            return;
        }
        String worldName = args[2];

        if (action.equals("list")) {
            int page = 1;
            if (args.length >= 4) {
                try {
                    page = Math.max(1, Integer.parseInt(args[3]));
                } catch (NumberFormatException exception) {
                    usage(sender, "/vworld world <world> gamerule list [page]");
                    return;
                }
            }
            int requestedPage = page;
            scheduleWorld(sender, worldName, world -> listGameRules(sender, world, requestedPage));
            return;
        }
        if (action.equals("get") && args.length == 4) {
            scheduleWorld(sender, worldName, world -> getGameRule(sender, world, args[3]));
            return;
        }
        if (action.equals("set") && args.length == 5) {
            scheduleWorld(sender, worldName, world -> setGameRule(sender, world, args[3], args[4]));
            return;
        }
        if (action.equals("reset") && args.length == 4) {
            scheduleWorld(sender, worldName, world -> resetGameRule(sender, world, args[3]));
            return;
        }
        usage(sender, "/vworld world <world> gamerule <list|get|set|reset> [rule] [value]");
    }

    private void listGameRules(CommandSender sender, World world, int requestedPage) {
        List<GameRuleResolver.RuleEntry> rules = GameRuleResolver.all();
        int totalPages = Math.max(1, (int) Math.ceil(rules.size() / (double) RULES_PER_PAGE));
        int page = Math.min(requestedPage, totalPages);
        int start = (page - 1) * RULES_PER_PAGE;
        int end = Math.min(start + RULES_PER_PAGE, rules.size());
        send(sender, "gamerule-list-header", Map.of(
                "world", world.getName(), "page", page, "pages", totalPages));
        for (int index = start; index < end; index++) {
            GameRuleResolver.RuleEntry entry = rules.get(index);
            send(sender, "gamerule-entry", Map.of(
                    "rule", entry.key(),
                    "value", String.valueOf(RuleAccessor.read(world, entry.rule())),
                    "type", entry.rule().getType().getSimpleName()));
        }
    }

    private void getGameRule(CommandSender sender, World world, String inputRule) {
        GameRule<?> rule = RuleAccessor.find(inputRule);
        if (rule == null) {
            send(sender, "gamerule-invalid", Map.of("rule", inputRule));
            return;
        }
        send(sender, "gamerule-entry", Map.of(
                "rule", RuleAccessor.key(rule),
                "value", String.valueOf(RuleAccessor.read(world, rule)),
                "type", rule.getType().getSimpleName()));
    }

    private void setGameRule(CommandSender sender, World world, String inputRule, String inputValue) {
        GameRule<?> rule = RuleAccessor.find(inputRule);
        if (rule == null) {
            send(sender, "gamerule-invalid", Map.of("rule", inputRule));
            return;
        }
        Object parsed = RuleAccessor.parse(rule, inputValue);
        if (parsed == null) {
            send(sender, "gamerule-value-invalid", Map.of(
                    "rule", RuleAccessor.key(rule), "type", rule.getType().getSimpleName()));
            return;
        }
        if (!RuleAccessor.write(world, rule, parsed)) {
            send(sender, "generic-error");
            return;
        }
        send(sender, "gamerule-updated", Map.of(
                "world", world.getName(), "rule", RuleAccessor.key(rule), "value", parsed));
    }

    private void resetGameRule(CommandSender sender, World world, String inputRule) {
        GameRule<?> rule = RuleAccessor.find(inputRule);
        if (rule == null) {
            send(sender, "gamerule-invalid", Map.of("rule", inputRule));
            return;
        }
        Object defaultValue = RuleAccessor.readDefault(world, rule);
        if (defaultValue == null) {
            send(sender, "gamerule-default-unavailable", Map.of("rule", RuleAccessor.key(rule)));
            return;
        }
        if (!RuleAccessor.write(world, rule, defaultValue)) {
            send(sender, "generic-error");
            return;
        }
        send(sender, "gamerule-reset", Map.of(
                "world", world.getName(), "rule", RuleAccessor.key(rule), "value", defaultValue));
    }
}
