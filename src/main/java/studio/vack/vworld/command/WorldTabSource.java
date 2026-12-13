package studio.vack.vworld.command;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.sub.GameRuleCommand;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

/** Builds one immutable name snapshot for a tab-completion request. */
public final class WorldTabSource implements TabSuggestions.Source {

    private final VWorldPlugin plugin;
    private final WorldManager worlds;

    public WorldTabSource(VWorldPlugin plugin, WorldManager worlds) {
        this.plugin = plugin;
        this.worlds = worlds;
    }

    @Override
    public List<String> worldNames() {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(worlds.getManagedWorldNames());
        names.addAll(worlds.getLoadedWorldNames());
        return new ArrayList<>(names);
    }

    @Override
    public List<String> loadedWorldNames() {
        TreeSet<String> sorted = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        sorted.addAll(worlds.getLoadedWorldNames());
        return new ArrayList<>(sorted);
    }

    @Override
    public List<String> loadedManagedWorldNames() {
        Set<String> loaded = worlds.getLoadedWorldNames();
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (WorldRecord record : worlds.getRecords()) {
            if (loaded.contains(record.name())) {
                names.add(record.name());
            }
        }
        return new ArrayList<>(names);
    }

    @Override
    public List<String> loadableManagedWorldNames() {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (WorldRecord record : worlds.getRecords()) {
            if (worlds.isLoadCandidate(record.name())) {
                names.add(record.name());
            }
        }
        return new ArrayList<>(names);
    }

    @Override
    public List<String> unmanagedLoadedWorldNames() {
        Set<String> managed = worlds.getManagedWorldNames();
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String name : worlds.getLoadedWorldNames()) {
            if (!managed.contains(name)) {
                names.add(name);
            }
        }
        return new ArrayList<>(names);
    }

    @Override
    public List<String> deletableManagedWorldNames() {
        // Delete evacuates occupants and unloads a loaded world, so every
        // registered world qualifies except the primary one (never deleted by
        // suggestion, even when the protection config is off).
        String primary = org.bukkit.Bukkit.getWorlds().isEmpty()
                ? null : org.bukkit.Bukkit.getWorlds().get(0).getName();
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (WorldRecord record : worlds.getRecords()) {
            if (primary == null || !primary.equalsIgnoreCase(record.name())) {
                names.add(record.name());
            }
        }
        return new ArrayList<>(names);
    }

    @Override
    public List<String> trashSelectors() {
        List<String> selectors = new ArrayList<>();
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        try {
            List<studio.vack.vworld.world.TrashEntry> entries = worlds.listTrashEntries();
            for (int index = 0; index < entries.size(); index++) {
                selectors.add(String.valueOf(index + 1));
                if (entries.get(index).worldName() != null) {
                    names.add(entries.get(index).worldName());
                }
            }
        } catch (java.io.IOException exception) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Could not list the VWorld trash directory for completion.", exception);
        }
        selectors.addAll(names);
        return selectors;
    }

    @Override
    public List<String> onlinePlayerNames() {
        List<String> names = new ArrayList<>();
        for (org.bukkit.entity.Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            names.add(player.getName());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    @Override
    public List<String> gameRuleKeys() {
        return studio.vack.vworld.util.GameRuleResolver.all().stream()
                .map(studio.vack.vworld.util.GameRuleResolver.RuleEntry::key)
                .toList();
    }

    @Override
    public boolean lifecycleSupported() {
        return worlds.isLifecycleSupported();
    }

    @Override
    public boolean presetsSupported() {
        return plugin.arePresetsSupported();
    }

    @Override
    public List<String> gameRulePages() {
        int count = studio.vack.vworld.util.GameRuleResolver.all().size();
        int pages = Math.max(1, (int) Math.ceil(count / (double) GameRuleCommand.RULES_PER_PAGE));
        return IntStream.rangeClosed(1, pages).mapToObj(String::valueOf).toList();
    }

    @Override
    public List<String> gameRuleValueSuggestions(String ruleInput) {
        return studio.vack.vworld.util.GameRuleResolver.find(ruleInput)
                .map(entry -> {
                    Class<?> type = entry.rule().getType();
                    if (type == Boolean.class) {
                        return List.of("true", "false");
                    }
                    if (type == Integer.class) {
                        return List.of("0", "1", "2", "10", "100", "1000");
                    }
                    return List.<String>of();
                })
                .orElseGet(List::of);
    }

    @Override
    public List<String> presetNames() {
        if (!plugin.arePresetsSupported()) {
            return List.of();
        }
        YamlConfiguration presets = plugin.getPresets();
        ConfigurationSection section = presets.getConfigurationSection("presets");
        return section == null ? List.of() : new ArrayList<>(section.getKeys(false));
    }
}
