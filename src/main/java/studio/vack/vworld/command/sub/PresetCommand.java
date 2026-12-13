package studio.vack.vworld.command.sub;

import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.BaseCommand;
import studio.vack.vworld.messages.MessageService;
import studio.vack.vworld.preset.PresetApplier;
import studio.vack.vworld.util.RuleAccessor;
import studio.vack.vworld.world.WorldManager;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/** {@code /vworld world <world> preset <list|apply> [preset]} */
public final class PresetCommand extends BaseCommand {

    public PresetCommand(VWorldPlugin plugin, WorldManager worlds, MessageService messages) {
        super(plugin, worlds, messages);
    }

    @Override
    public String name() {
        return "preset";
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/vworld world <world> preset <list|apply> [preset]");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (!plugin.arePresetsSupported()) {
            send(sender, "preset-config-unsupported");
            return;
        }
        if (action.equals("list") && args.length == 2) {
            listPresets(sender);
            return;
        }
        if (action.equals("apply") && args.length == 4) {
            if (!require(sender, "vworld.manage")) {
                return;
            }
            scheduleWorld(sender, args[2], world -> applyPreset(sender, world, args[3]));
            return;
        }
        usage(sender, "/vworld world <world> preset <list|apply> [preset]");
    }

    private void listPresets(CommandSender sender) {
        YamlConfiguration yaml = plugin.getPresets();
        ConfigurationSection section = yaml.getConfigurationSection("presets");
        if (section == null || section.getKeys(false).isEmpty()) {
            send(sender, "preset-list-empty");
            return;
        }
        send(sender, "preset-list-header");
        for (String name : section.getKeys(false)) {
            String description = yaml.getString("presets." + name + ".description", "No description");
            send(sender, "preset-entry", Map.of("name", name, "description", description));
        }
    }

    private void applyPreset(CommandSender sender, World world, String presetName) {
        YamlConfiguration yaml = plugin.getPresets();
        String base = "presets." + presetName;
        ConfigurationSection preset = yaml.getConfigurationSection(base);
        if (preset == null) {
            send(sender, "preset-not-found", Map.of("preset", presetName));
            return;
        }

        Difficulty difficulty;
        try {
            difficulty = Difficulty.valueOf(yaml.getString(base + ".difficulty", "NORMAL").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            send(sender, "preset-invalid", Map.of("preset", presetName));
            return;
        }

        ConfigurationSection rulesSection = yaml.getConfigurationSection(base + ".gamerules");
        Map<GameRule<?>, Object> updates = new LinkedHashMap<>();
        if (rulesSection != null) {
            for (String name : rulesSection.getKeys(false)) {
                GameRule<?> rule = RuleAccessor.find(name);
                if (rule == null) {
                    send(sender, "preset-invalid", Map.of("preset", presetName));
                    return;
                }
                Object value = RuleAccessor.parseConfigValue(rule, rulesSection.get(name));
                if (value == null) {
                    send(sender, "preset-invalid", Map.of("preset", presetName));
                    return;
                }
                updates.put(rule, value);
            }
        }

        try {
            int applied = PresetApplier.apply(updates, difficulty, new WorldAccess(world));
            send(sender, "preset-applied", Map.of(
                    "preset", presetName, "world", world.getName(), "count", applied));
        } catch (PresetApplier.ApplyException failure) {
            Level level = failure.isRollbackComplete() ? Level.WARNING : Level.SEVERE;
            plugin.getLogger().log(level,
                    "Preset '" + presetName + "' could not be fully applied to world '"
                            + world.getName() + "'. "
                            + (failure.isRollbackComplete()
                            ? "Previous values were restored."
                            : "The rollback was INCOMPLETE; inspect this world immediately."),
                    failure.getCause());
            send(sender, failure.isRollbackComplete() ? "preset-invalid" : "preset-rollback-failed",
                    Map.of("preset", presetName));
        }
    }

    /** World-backed view used by the transactional preset applier. */
    private static final class WorldAccess implements PresetApplier.Access {

        private final World world;

        private WorldAccess(World world) {
            this.world = world;
        }

        @Override
        public Object read(GameRule<?> rule) {
            return RuleAccessor.read(world, rule);
        }

        @Override
        public boolean write(GameRule<?> rule, Object value) {
            return RuleAccessor.write(world, rule, value);
        }

        @Override
        public Difficulty getDifficulty() {
            return world.getDifficulty();
        }

        @Override
        public void setDifficulty(Difficulty difficulty) {
            world.setDifficulty(difficulty);
        }
    }
}
