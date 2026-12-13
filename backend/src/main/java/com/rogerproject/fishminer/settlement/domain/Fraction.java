package com.rogerproject.fishminer.settlement.domain;

import java.math.BigInteger;
import java.math.BigDecimal;
import java.math.RoundingMode;

public record Fraction(BigInteger num, BigInteger den) implements Comparable<Fraction> {
    public static final Fraction ZERO = new Fraction(0);
    public static final Fraction ONE = new Fraction(1);

    public Fraction {
        if (den.signum() <= 0) throw new ArithmeticException("Non-positive denominator");
        var gcd = num.gcd(den);
        num = num.divide(gcd);
        den = den.divide(gcd);
    }

    public Fraction(long n) { this(BigInteger.valueOf(n), BigInteger.ONE); }
    public Fraction(long n, long d) { this(BigInteger.valueOf(n), BigInteger.valueOf(d)); }
    public Fraction add(Fraction b) {
        return new Fraction(num.multiply(b.den).add(b.num.multiply(den)), den.multiply(b.den));
    }
    public Fraction sub(Fraction b) {
        return new Fraction(num.multiply(b.den).subtract(b.num.multiply(den)), den.multiply(b.den));
    }
    public Fraction mul(long b) { return new Fraction(num.multiply(BigInteger.valueOf(b)), den); }
    public Fraction mul(Fraction b) { return new Fraction(num.multiply(b.num), den.multiply(b.den)); }
    public Fraction div(long b) { return new Fraction(num, den.multiply(BigInteger.valueOf(b))); }
    public Fraction div(Fraction b) { return new Fraction(num.multiply(b.den), den.multiply(b.num)); }
    public long floor() { return num.divide(den).longValueExact(); }
    public long ceil() { return num.add(den).subtract(BigInteger.ONE).divide(den).longValueExact(); }
    public int compareTo(Fraction b) { return num.multiply(b.den).compareTo(den.multiply(b.num)); }
    public String decimal() {
        return new BigDecimal(num).divide(new BigDecimal(den), 6, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
    }
}
