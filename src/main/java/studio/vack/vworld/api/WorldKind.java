package studio.vack.vworld.api;

import org.bukkit.World;

import java.util.Locale;

/** The world types VWorld can create. */
public enum WorldKind {
    /** Empty world with an optional starter platform. */
    VOID(World.Environment.NORMAL, false),
    /** Normal Overworld terrain. */
    NORMAL(World.Environment.NORMAL, true),
    /** Classic superflat: bedrock, two dirt, grass. */
    FLAT(World.Environment.NORMAL, false),
    /** Nether terrain. */
    NETHER(World.Environment.NETHER, true),
    /** End terrain. */
    END(World.Environment.THE_END, true);

    private final World.Environment environment;
    private final boolean structures;

    WorldKind(World.Environment environment, boolean structures) {
        this.environment = environment;
        this.structures = structures;
    }

    /** The environment a world of this kind is created with. */
    public World.Environment environment() {
        return environment;
    }

    /** Whether new worlds of this kind generate structures. */
    public boolean generatesStructures() {
        return structures;
    }

    public static WorldKind parse(String input) {
        if (input == null) {
            throw new IllegalArgumentException("World type is required.");
        }
        return WorldKind.valueOf(input.trim().toUpperCase(Locale.ROOT));
    }
}
