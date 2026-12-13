package studio.vack.vworld.util;

import java.util.Locale;

/** Parses human-friendly Minecraft time-of-day values into ticks. */
public final class WorldTimeParser {
    private WorldTimeParser() { }

    public static long parse(String input) {
        if (input == null || input.isBlank()) throw new IllegalArgumentException("Time is required.");
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "day", "morning" -> 1000L;
            case "noon" -> 6000L;
            case "sunset", "evening" -> 12000L;
            case "night" -> 13000L;
            case "midnight" -> 18000L;
            default -> {
                final long ticks;
                try { ticks = Long.parseLong(input); }
                catch (NumberFormatException exception) { throw new IllegalArgumentException("Use a preset or a tick value from 0 to 23999.", exception); }
                if (ticks < 0 || ticks >= 24000) throw new IllegalArgumentException("Time ticks must be between 0 and 23999.");
                yield ticks;
            }
        };
    }
}
