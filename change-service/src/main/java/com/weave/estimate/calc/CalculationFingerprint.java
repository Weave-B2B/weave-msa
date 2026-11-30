package com.weave.estimate.calc;
/** Existing calculation contract; shared canonical JSON implementation lives in global. */
public final class CalculationFingerprint {
 private CalculationFingerprint() {}
 public static String hash(Object value) { return com.weave.global.util.JsonFingerprint.hash(value); }
}
