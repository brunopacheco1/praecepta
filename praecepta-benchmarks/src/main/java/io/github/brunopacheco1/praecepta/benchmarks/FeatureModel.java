/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static java.math.MathContext.DECIMAL128;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.TextStyle;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import java.util.stream.Collectors;

/**
 * The models of {@link FeatureBenchmark}: one DMN document each, under {@code /features}, that exercises the decision
 * logic beyond a single decision table. Each model names the decision the benchmark evaluates, generates its input
 * data, computes its answer in plain Java (what every engine is checked against), and names the engines that can
 * evaluate it.
 */
public enum FeatureModel {

    /** Business knowledge models: a boxed invocation of a literal expression, and a FEEL call of a decision table. */
    BKM("MonthlyPayment", List.of("praecepta", "camunda", "drools")) {
        @Override
        Map<String, Object> input(RandomGenerator random) {
            return Map.of("Principal", BigDecimal.valueOf(random.nextInt(1_000, 500_001)),
                    "AnnualRate", new BigDecimal("0.01").add(new BigDecimal("0.0025").multiply(BigDecimal.valueOf(random.nextInt(0, 45)))),
                    "Months", BigDecimal.valueOf(12L * random.nextInt(1, 31)));
        }

        @Override
        Object expected(Map<String, Object> input) {
            var principal = (BigDecimal) input.get("Principal");
            var monthlyRate = ((BigDecimal) input.get("AnnualRate")).divide(BigDecimal.valueOf(12), DECIMAL128);
            var months = (BigDecimal) input.get("Months");
            var discount = ONE.divide(ONE.add(monthlyRate).pow(months.intValueExact(), DECIMAL128), DECIMAL128);
            var base = principal.multiply(monthlyRate, DECIMAL128).divide(ONE.subtract(discount, DECIMAL128), DECIMAL128);
            int fee;
            if (principal.compareTo(BigDecimal.valueOf(50_000)) < 0) {
                fee = 120;
            } else if (principal.compareTo(BigDecimal.valueOf(200_000)) < 0) {
                fee = 240;
            } else {
                fee = 420;
            }
            return base.add(BigDecimal.valueOf(fee).divide(months, DECIMAL128), DECIMAL128);
        }
    },

    /** A boxed context whose entries read one another, with a nested context and a final result. */
    CONTEXT("Quote", List.of("praecepta", "camunda", "drools")) {
        private static final List<String> COUNTRIES = List.of("LU", "DE", "FR");

        @Override
        Map<String, Object> input(RandomGenerator random) {
            return Map.of("Quantity", BigDecimal.valueOf(random.nextInt(1, 201)),
                    "UnitPrice", BigDecimal.valueOf(random.nextInt(50, 15_001), 2),
                    "Country", COUNTRIES.get(random.nextInt(COUNTRIES.size())));
        }

        @Override
        Object expected(Map<String, Object> input) {
            var subtotal = ((BigDecimal) input.get("Quantity")).multiply((BigDecimal) input.get("UnitPrice"));
            BigDecimal discount;
            if (subtotal.compareTo(BigDecimal.valueOf(10_000)) >= 0) {
                discount = new BigDecimal("0.15");
            } else if (subtotal.compareTo(BigDecimal.valueOf(1_000)) >= 0) {
                discount = new BigDecimal("0.05");
            } else {
                discount = ZERO;
            }
            var net = subtotal.multiply(ONE.subtract(discount));
            var shipping = net.compareTo(BigDecimal.valueOf(500)) >= 0 ? ZERO : BigDecimal.valueOf(25);
            var vat = new BigDecimal(switch ((String) input.get("Country")) {
                case "LU" -> "0.17";
                case "DE" -> "0.19";
                default -> "0.2";
            });
            var gross = net.add(shipping);
            return gross.add(gross.multiply(vat));
        }
    },

    /** A boxed relation queried with a FEEL filter, a path and {@code min}. */
    RELATION("ShippingPrice", List.of("praecepta", "camunda", "drools")) {
        private static final List<String> ZONES = List.of("A", "B", "C", "D");
        private static final int[] MAX_WEIGHTS = {1, 2, 5, 10, 20, 30};
        private static final String[][] PRICES = {
            {"4.5", "5.9", "7.9", "11.5", "16.9", "22.9"},
            {"6.5", "8.2", "10.9", "15.5", "23.9", "31.9"},
            {"9.9", "12.9", "17.5", "25.9", "39.9", "54.9"},
            {"14.9", "19.9", "27.9", "41.9", "64.9", "89.9"},
        };

        @Override
        Map<String, Object> input(RandomGenerator random) {
            return Map.of("ParcelZone", ZONES.get(random.nextInt(ZONES.size())),
                    "Weight", BigDecimal.valueOf(random.nextInt(1, 301), 1));
        }

        @Override
        Object expected(Map<String, Object> input) {
            var prices = PRICES[ZONES.indexOf((String) input.get("ParcelZone"))];
            var weight = (BigDecimal) input.get("Weight");
            for (int band = 0; band < MAX_WEIGHTS.length; band++) {
                if (BigDecimal.valueOf(MAX_WEIGHTS[band]).compareTo(weight) >= 0) {
                    return new BigDecimal(prices[band]);
                }
            }
            throw new IllegalArgumentException("No tariff for " + input);
        }
    },

    /** FEEL over a list of structured input: iteration, quantifiers, a filter, a path and aggregations. */
    LISTS("OrderTotal", List.of("praecepta", "camunda", "drools")) {
        private static final List<String> CATEGORIES = List.of("books", "garden", "fragile", "toys");

        @Override
        Map<String, Object> input(RandomGenerator random) {
            int count = random.nextInt(1, 21);
            var lines = new ArrayList<Map<String, Object>>(count);
            for (int i = 0; i < count; i++) {
                lines.add(Map.of("Sku", "SKU-" + random.nextInt(10_000, 100_000),
                        "Quantity", BigDecimal.valueOf(random.nextInt(1, 6)),
                        "Price", BigDecimal.valueOf(random.nextInt(99, 20_000), 2),
                        "Category", CATEGORIES.get(random.nextInt(CATEGORIES.size()))));
            }
            return Map.of("Lines", List.copyOf(lines));
        }

        @Override
        Object expected(Map<String, Object> input) {
            @SuppressWarnings("unchecked") // the lines this model generates
            var lines = (List<Map<String, Object>>) input.get("Lines");
            Function<Map<String, Object>, BigDecimal> quantity = line -> (BigDecimal) line.get("Quantity");
            Function<Map<String, Object>, BigDecimal> price = line -> (BigDecimal) line.get("Price");
            var sum = lines.stream().map(line -> quantity.apply(line).multiply(price.apply(line))).reduce(ZERO, BigDecimal::add);
            var bulk = lines.stream().allMatch(line -> quantity.apply(line).compareTo(BigDecimal.TWO) >= 0);
            var fragile = lines.stream().filter(line -> "fragile".equals(line.get("Category"))).count();
            var cheapest = lines.size() >= 5 ? lines.stream().map(price).min(BigDecimal::compareTo).orElseThrow() : ZERO;
            return sum.multiply(bulk ? new BigDecimal("0.9") : ONE).add(BigDecimal.valueOf(3 * fragile)).subtract(cheapest);
        }
    },

    /** String built-in functions: substring, case, split, string join, matches, replace and string length. */
    STRINGS("Label", List.of("praecepta", "camunda", "drools")) {
        private static final List<String> NAMES = List.of("ada", "Grace", "alan", "Edsger", "barbara", "Donald", "john", "Margaret");
        private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

        @Override
        Map<String, Object> input(RandomGenerator random) {
            var name = random.ints(random.nextInt(2, 4), 0, NAMES.size()).mapToObj(NAMES::get).collect(Collectors.joining(" "));
            var code = new StringBuilder();
            boolean standard = random.nextBoolean();
            for (int i = 0; i < 3; i++) {
                code.append(LETTERS.charAt(random.nextInt(standard ? 26 : LETTERS.length())));
            }
            code.append(random.nextInt(1, 100_000));
            if (!standard && random.nextBoolean()) {
                code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
            }
            return Map.of("FullName", name, "Code", code.toString());
        }

        @Override
        Object expected(Map<String, Object> input) {
            var name = (String) input.get("FullName");
            var code = (String) input.get("Code");
            var initials = Arrays.stream(name.split(" ")).map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT)).collect(Collectors.joining());
            var body = code.matches("^[A-Z]{3}[0-9]+$") ? code.replaceAll("[0-9]", "#") : code.toLowerCase(Locale.ROOT);
            return code.substring(0, 3).toUpperCase(Locale.ROOT) + "-" + initials + "-" + body + "-" + name.codePointCount(0, name.length());
        }
    },

    /**
     * Date built-in functions and arithmetic: an age in years, the weekday and ISO week, a date a month later.
     * Applications fall on days 1 to 28: DMN 1.5 keeps the day when it adds months (Table 57), so 31 January plus
     * {@code P1M} is no date, null, and this model measures the arithmetic, not that case.
     */
    DATES("Schedule", List.of("praecepta", "camunda", "drools")) {
        @Override
        Map<String, Object> input(RandomGenerator random) {
            var application = LocalDate.of(random.nextInt(2024, 2027), random.nextInt(1, 13), random.nextInt(1, 29));
            return Map.of("BirthDate", application.minusDays(random.nextInt(18 * 365, 80 * 365)), "ApplicationDate", application);
        }

        @Override
        Object expected(Map<String, Object> input) {
            var birth = (LocalDate) input.get("BirthDate");
            var application = (LocalDate) input.get("ApplicationDate");
            DayOfWeek day = application.getDayOfWeek();
            return Period.between(birth, application).getYears()
                    + ";" + day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                    + ";" + application.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                    + ";" + application.plusMonths(1);
        }
    },

    /**
     * The boxed expressions DMN 1.4 added: a filter, an iterator, quantifiers and conditionals. Camunda's dmn-scala
     * reads none of them.
     */
    BOXED("Score", List.of("praecepta", "drools")) {
        private static final BigDecimal SCALE = new BigDecimal("1.1");

        @Override
        Map<String, Object> input(RandomGenerator random) {
            var readings = new ArrayList<BigDecimal>();
            int count = random.nextInt(8, 33);
            boolean faulty = random.nextInt(16) == 0;
            for (int i = 0; i < count; i++) {
                readings.add(BigDecimal.valueOf(faulty && i == 0 ? -1 : random.nextInt(0, 101)));
            }
            return Map.of("Readings", List.copyOf(readings), "Threshold", BigDecimal.valueOf(random.nextInt(40, 91)));
        }

        @Override
        Object expected(Map<String, Object> input) {
            @SuppressWarnings("unchecked") // the readings this model generates
            var readings = (List<BigDecimal>) input.get("Readings");
            var threshold = (BigDecimal) input.get("Threshold");
            if (readings.stream().anyMatch(r -> r.signum() < 0)) {
                return BigDecimal.ONE.negate();
            }
            var sum = readings.stream().filter(r -> r.compareTo(threshold) > 0).map(SCALE::multiply).reduce(ZERO, BigDecimal::add);
            boolean peak = readings.stream().anyMatch(r -> r.compareTo(threshold.multiply(BigDecimal.TWO)) > 0);
            return peak ? sum.multiply(BigDecimal.TWO) : sum;
        }
    };

    private final String decision;
    private final List<String> engines;

    FeatureModel(String decision, List<String> engines) {
        this.decision = decision;
        this.engines = engines;
    }

    /** The model of a name as {@code -p model=...} gives it: {@code bkm}, {@code context} and so on. */
    public static FeatureModel of(String name) {
        return valueOf(name.toUpperCase(Locale.ROOT));
    }

    /** The name {@code -p model=...} takes. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The DMN document, on the class path. */
    public String resource() {
        return "/features/" + id() + ".dmn";
    }

    /** The decision the benchmark evaluates. */
    public String decision() {
        return decision;
    }

    /** The engines that evaluate this model; the others cannot read it or cannot evaluate it. */
    public List<String> engines() {
        return engines;
    }

    /** Input data for {@link #decision}. */
    abstract Map<String, Object> input(RandomGenerator random);

    /** The model's answer for the input data, computed in plain Java: what every engine is checked against. */
    abstract Object expected(Map<String, Object> input);

    /** {@code size} inputs, the same for the same seed. */
    public List<Map<String, Object>> workload(int size, long seed) {
        RandomGenerator random = RandomGeneratorFactory.of("L64X128MixRandom").create(seed);
        var inputs = new ArrayList<Map<String, Object>>(size);
        for (int i = 0; i < size; i++) {
            inputs.add(input(random));
        }
        return inputs;
    }

    /**
     * Fails unless the engine gives {@link #expected} for every input of the workload. Engines round a quotient that
     * does not end to different numbers of digits, so numbers are compared to 15 significant digits.
     */
    public void assertAgreement(List<Map<String, Object>> workload, FeatureContender contender) {
        for (var input : workload) {
            var actual = contender.evaluate(input);
            var expected = expected(input);
            if (!agree(expected, actual)) {
                throw new IllegalStateException("%s on %s gives %s for %s, not %s"
                        .formatted(contender.getClass().getSimpleName(), id(), actual, input, expected));
            }
        }
    }

    private static boolean agree(Object expected, Object actual) {
        if (expected instanceof BigDecimal number) {
            var precision = new MathContext(15);
            return actual != null && DmnEngines.number(actual).round(precision).compareTo(number.round(precision)) == 0;
        }
        return expected.equals(actual);
    }

    /** Prints the engines that evaluate the model named by the argument, separated by commas, for run-benchmarks.sh. */
    public static void main(String[] args) {
        System.out.println(String.join(",", of(args[0]).engines()));
    }
}
