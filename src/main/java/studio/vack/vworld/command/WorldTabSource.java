package studio.vack.vworld.command;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import studio.vack.vworld.VWorldPlugin;
import studio.vack.vworld.command.sub.GameRuleCommand;
import studio.vack.vworld.world.TrashEntry;
import studio.vack.vworld.world.WorldManager;
import studio.vack.vworld.world.WorldRecord;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.stream.IntStream;

/**
 * Builds the name snapshots a tab-completion request may offer.
 *
 * <p>Completion runs on the sender's thread (a region thread on Folia) for every
 * keystroke, so it must never read the world map, the trash directory or any
 * other live server state. Everything expensive is computed into immutable
 * snapshots: once when the command is created (server thread) and afterwards by
 * a short-lived background refresh on the global region thread. Completion
 * always returns the last snapshot immediately.</p>
 */
public final class WorldTabSource implements TabSuggestions.Source {

    /** How long a snapshot is reused before a background refresh is scheduled. */
    private static final long SNAPSHOT_TTL_MILLIS = 5_000L;

    private final VWorldPlugin plugin;
    private final WorldManager worlds;
    private final AtomicBoolean refreshScheduled = new AtomicBoolean();

    private volatile List<String> loadableSnapshot = List.of();
    private volatile List<String> trashSnapshot = List.of();
    private volatile List<String> importableFolderSnapshot = List.of();
    private volatile List<String> onlinePlayersSnapshot = List.of();
    private volatile long snapshotAt;

    public WorldTabSource(VWorldPlugin plugin, WorldManager worlds) {
        this.plugin = plugin;
        this.worlds = worlds;
        // The command is created during onEnable, on the server/global thread,
        // so the first snapshot can be built safely and immediately.
        this.loadableSnapshot = buildLoadableManagedWorldNames();
        this.trashSnapshot = buildTrashSelectors();
        this.importableFolderSnapshot = worlds.findImportableFolders();
        this.onlinePlayersSnapshot = buildOnlinePlayerNames();
        this.snapshotAt = System.currentTimeMillis();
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
        refreshIfStale();
        return loadableSnapshot;
    }

    @Override
    public List<String> importableWorldNames() {
        refreshIfStale();
        Set<String> managed = worlds.getManagedWorldNames();
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String folder : importableFolderSnapshot) {
            if (!managed.contains(folder)) {
                names.add(folder);
            }
        }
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
        // suggestion, even when the protection config is off). The primary name
        // is cached by WorldManager; never read the live world map here.
        String primary = worlds.getPrimaryWorldName();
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
        refreshIfStale();
        return trashSnapshot;
    }

    @Override
    public List<String> onlinePlayerNames() {
        refreshIfStale();
        return onlinePlayersSnapshot;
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

    /**
     * Rebuilds the expensive snapshots on the global region thread when they are
     * older than the TTL. At most one refresh is queued; completion keeps using
     * the previous snapshot until the new one is published.
     */
    private void refreshIfStale() {
        if (System.currentTimeMillis() - snapshotAt < SNAPSHOT_TTL_MILLIS) {
            return;
        }
        if (!refreshScheduled.compareAndSet(false, true)) {
            return;
        }
        try {
            Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
                try {
                    loadableSnapshot = buildLoadableManagedWorldNames();
                    trashSnapshot = buildTrashSelectors();
                    importableFolderSnapshot = worlds.findImportableFolders();
                    onlinePlayersSnapshot = buildOnlinePlayerNames();
                    snapshotAt = System.currentTimeMillis();
                } finally {
                    refreshScheduled.set(false);
                }
            });
        } catch (RuntimeException schedulingFailure) {
            // Never let a disabled plugin or a scheduler rejection break tab completion.
            refreshScheduled.set(false);
        }
    }

    private List<String> buildLoadableManagedWorldNames() {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (WorldRecord record : worlds.getRecords()) {
            if (worlds.isLoadCandidate(record.name())) {
                names.add(record.name());
            }
        }
        return List.copyOf(names);
    }

    private List<String> buildTrashSelectors() {
        List<String> selectors = new ArrayList<>();
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        try {
            List<TrashEntry> entries = worlds.listTrashEntries();
            for (int index = 0; index < entries.size(); index++) {
                selectors.add(String.valueOf(index + 1));
                if (entries.get(index).worldName() != null) {
                    names.add(entries.get(index).worldName());
                }
            }
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not list the VWorld trash directory for completion.", exception);
        }
        selectors.addAll(names);
        return List.copyOf(selectors);
    }

    private List<String> buildOnlinePlayerNames() {
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            names.add(player.getName());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(names);
    }
}
