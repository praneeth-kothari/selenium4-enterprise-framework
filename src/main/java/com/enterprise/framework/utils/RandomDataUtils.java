package com.enterprise.framework.utils;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import net.datafaker.Faker;

/**
 * Test-data factory built on Datafaker: unique emails, names, phone numbers,
 * companies and random dates. Deterministic when the {@code data.seed} system
 * property is set - useful for reproducing failures in CI.
 */
public final class RandomDataUtils {

    private static final Faker FAKER = newFaker();

    private RandomDataUtils() {
    }

    private static Faker newFaker() {
        long seed = com.enterprise.framework.config.ConfigManager.getLong("data.seed", System.nanoTime());
        return new Faker(new Locale("en"), new Random(seed));
    }

    public static String firstName() {
        return FAKER.name().firstName();
    }

    public static String lastName() {
        return FAKER.name().lastName();
    }

    public static String fullName() {
        return FAKER.name().fullName();
    }

    /** Unique but realistic email, e.g. john.doe_a1b2@example.com */
    public static String email() {
        String base = FAKER.name().firstName().toLowerCase(Locale.ROOT) + "."
                + FAKER.name().lastName().toLowerCase(Locale.ROOT);
        return base + "_" + uniqueSuffix() + "@example.com";
    }

    public static String phoneNumber() {
        return FAKER.phoneNumber().cellPhone();
    }

    public static String companyName() {
        return FAKER.company().name();
    }

    public static String streetAddress() {
        return FAKER.address().streetAddress();
    }

    /** Twelve-plus character password mixing classes - passes most sign-up validators. */
    public static String strongPassword() {
        return FAKER.regexify("[A-Za-z][A-Za-z0-9!@#$%^&*_\\-]{11,15}");
    }

    /** Short unique token for deduplicating records across parallel threads. */
    public static String uniqueSuffix() {
        return FAKER.regexify("[a-z0-9]{6}");
    }

    /** Random date in the past N days formatted with the given pattern. */
    public static String pastDate(int maxDaysBack, String pattern) {
        LocalDate date = LocalDate.now().minusDays(FAKER.number().numberBetween(1, Math.max(2, maxDaysBack)));
        return date.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH));
    }

    /** Picks a random element - handy for negative paths. */
    public static <T> T pickOne(List<T> options) {
        return options.get(FAKER.number().numberBetween(0, options.size()));
    }
}
