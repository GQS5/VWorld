package studio.vack.vworld.util;

/** Parses finite world coordinates and rejects NaN and infinities. */
public final class FiniteCoordinateParser {

    private FiniteCoordinateParser() {
    }

    public static double parse(String input) {
        double value = Double.parseDouble(input);
        if (!Double.isFinite(value)) {
            throw new NumberFormatException("Coordinate must be a finite number.");
        }
        return value;
    }
}
