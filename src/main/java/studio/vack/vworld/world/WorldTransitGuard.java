package studio.vack.vworld.world;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Keeps teleports and unloads of the same world apart.
 *
 * <p>A Folia unload saves for several ticks before the world is closed, and a
 * teleport loads its destination chunk before the player shows up in the world.
 * Either one can therefore start while the other is running without the world's
 * player list showing it. A player who arrives in a world that has already been
 * closed is frozen until the server restarts, so an unload refuses to start
 * while someone is on the way in, and nobody may set off for a world that is
 * being unloaded.</p>
 */
final class WorldTransitGuard {

    /** A teleport that never reports back must not block unloading forever. */
    static final long ARRIVAL_TIMEOUT_MILLIS = 30_000L;

    /** One player on the way into a world. */
    record Arrival(String world, long id) {
    }

    private final LongSupplier clock;
    private final Map<String, Map<Arrival, Long>> arrivals = new HashMap<>();
    private final Set<String> unloading = new HashSet<>();
    private long nextId;

    WorldTransitGuard() {
        this(System::currentTimeMillis);
    }

    WorldTransitGuard(LongSupplier clock) {
        this.clock = clock;
    }

    /** Announces a teleport, or returns {@code null} when the world is being unloaded. */
    Arrival beginArrival(String world) {
        return beginArrival(world, ARRIVAL_TIMEOUT_MILLIS);
    }

    synchronized Arrival beginArrival(String world, long timeoutMillis) {
        String key = key(world);
        if (unloading.contains(key)) {
            return null;
        }
        Arrival arrival = new Arrival(key, nextId++);
        arrivals.computeIfAbsent(key, ignored -> new HashMap<>())
                .put(arrival, clock.getAsLong() + timeoutMillis);
        return arrival;
    }

    synchronized void endArrival(Arrival arrival) {
        Map<Arrival, Long> pending = arrivals.get(arrival.world());
        if (pending != null && pending.remove(arrival) != null && pending.isEmpty()) {
            arrivals.remove(arrival.world());
        }
    }

    /**
     * Claims the world for an unload.
     *
     * @throws WorldOperationException when it is already being unloaded, or a
     *                                 player is on the way into it
     */
    synchronized void beginUnload(String world) {
        String key = key(world);
        if (unloading.contains(key)) {
            throw new WorldOperationException(WorldOperationException.Code.WORLD_BUSY,
                    "World is already being unloaded.");
        }
        Map<Arrival, Long> pending = arrivals.get(key);
        if (pending != null) {
            long now = clock.getAsLong();
            pending.values().removeIf(deadline -> deadline <= now);
            if (!pending.isEmpty()) {
                throw new WorldOperationException(WorldOperationException.Code.WORLD_HAS_PLAYERS,
                        "A player is on the way into the world.");
            }
            arrivals.remove(key);
        }
        unloading.add(key);
    }

    synchronized void endUnload(String world) {
        unloading.remove(key(world));
    }

    synchronized boolean isUnloading(String world) {
        return unloading.contains(key(world));
    }

    private static String key(String world) {
        return world.toLowerCase(Locale.ROOT);
    }
}
