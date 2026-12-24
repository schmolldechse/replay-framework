package dev.voldechse.replayframework.api.document.node;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * A number, kept exactly as a {@link BigDecimal}.
 *
 * <p>Reading never rounds silently: {@link #intValueExact()} and
 * {@link #longValueExact()} fail on a fraction or a value out of range. Two
 * numbers are equal when their values are, so {@code 1} equals {@code 1.0}.</p>
 *
 * @param value the number
 */
public record NumberNode(BigDecimal value) implements ValueNode {

    /** Rejects {@code null}. */
    public NumberNode {
        Objects.requireNonNull(value, "value");
    }

    /**
     * {@return the node}
     *
     * @param value a whole number
     */
    public static NumberNode of(long value) {
        return new NumberNode(BigDecimal.valueOf(value));
    }

    /**
     * {@return the node, written as {@link Double#toString(double)} would}
     *
     * @param value a finite floating point number
     * @throws IllegalArgumentException when the value is NaN or infinite
     */
    public static NumberNode of(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("A document number must be finite: " + value);
        }
        return new NumberNode(new BigDecimal(Double.toString(value)));
    }

    /**
     * {@return the node}
     *
     * @param value the number
     */
    public static NumberNode of(BigDecimal value) {
        return new NumberNode(value);
    }

    /**
     * {@return the node}
     *
     * @param value the number
     */
    public static NumberNode of(BigInteger value) {
        return new NumberNode(new BigDecimal(value));
    }

    @Override
    public Kind kind() {
        return Kind.NUMBER;
    }

    /**
     * {@return the value as an int}
     *
     * @throws ArithmeticException when it has a fraction or does not fit
     */
    public int intValueExact() {
        return value.intValueExact();
    }

    /**
     * {@return the value as a long}
     *
     * @throws ArithmeticException when it has a fraction or does not fit
     */
    public long longValueExact() {
        return value.longValueExact();
    }

    /** {@return the value as a double, rounded to the nearest double} */
    public double doubleValue() {
        return value.doubleValue();
    }

    /** {@return whether the value has no fraction} */
    public boolean isWhole() {
        return value.signum() == 0 || value.stripTrailingZeros().scale() <= 0;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof NumberNode number && value.compareTo(number.value) == 0;
    }

    @Override
    public int hashCode() {
        return value.signum() == 0 ? 0 : value.stripTrailingZeros().hashCode();
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
