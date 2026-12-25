package studio.vack.vworld.world;

/** Generator settings for flat worlds, shared by the Paper and Folia creation paths. */
public final class FlatWorldSettings {

    /** The vanilla "Classic Flat" layers. The server logs an error when they are left out. */
    public static final String JSON = "{\"layers\":["
            + "{\"block\":\"minecraft:bedrock\",\"height\":1},"
            + "{\"block\":\"minecraft:dirt\",\"height\":2},"
            + "{\"block\":\"minecraft:grass_block\",\"height\":1}],"
            + "\"biome\":\"minecraft:plains\"}";

    private FlatWorldSettings() {
    }
}
