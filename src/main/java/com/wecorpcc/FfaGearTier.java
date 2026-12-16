package com.wecorpcc;

public enum FfaGearTier {
    BASIC("Karil / Masori / D'hide"), BANDOS("+ Bandos / Blood Moon"),
    OATHPLATE("+ Oathplate"), TORVA("+ Torva"), ANYTHING("Anything");
    private final String label;
    FfaGearTier(String label) { this.label = label; }
    @Override public String toString() { return label; }
}
