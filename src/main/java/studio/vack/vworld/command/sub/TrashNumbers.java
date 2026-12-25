package studio.vack.vworld.command.sub;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers which trash entry each number stood for when a sender last saw the list. */
final class TrashNumbers {

    private final Map<String, List<String>> lastSeen = new ConcurrentHashMap<>();

    /** Digits of any script count, exactly as {@code TrashStore} reads them. */
    static boolean isNumber(String selector) {
        return !selector.isEmpty() && selector.chars().allMatch(Character::isDigit);
    }

    void remember(String sender, List<String> ids) {
        lastSeen.put(sender, List.copyOf(ids));
    }

    /**
     * Resolves a number against the sender's last list. A sender who never
     * listed the trash gets the current order, which then stays fixed.
     *
     * @return the entry id, or {@code null} when that entry is gone or the
     *         number was never on the list
     */
    String resolve(String sender, String number, List<String> currentIds) {
        List<String> seen = lastSeen.computeIfAbsent(sender, ignored -> List.copyOf(currentIds));
        int index;
        try {
            index = Integer.parseInt(number);
        } catch (NumberFormatException overflow) {
            return null;
        }
        if (index < 1 || index > seen.size()) {
            return null;
        }
        String id = seen.get(index - 1);
        return currentIds.contains(id) ? id : null;
    }
}
