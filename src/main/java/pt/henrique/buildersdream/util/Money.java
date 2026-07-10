package pt.henrique.buildersdream.util;

import java.util.Locale;

/**
 * Money formatting helpers.
 */
public final class Money {

    private Money() {
    }

    /**
     * Formats an amount with a fixed locale, so "50000.00" never turns into
     * "50000,00" depending on the JVM's default locale.
     *
     * @param amount the amount to format
     * @return the amount with two decimal places, dot-separated
     */
    public static String format(double amount) {
        return String.format(Locale.US, "%.2f", amount);
    }
}
