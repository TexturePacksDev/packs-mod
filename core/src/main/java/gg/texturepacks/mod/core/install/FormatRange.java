package gg.texturepacks.mod.core.install;

/** An inclusive range of pack formats. */
public final class FormatRange {
    public final PackVersion min;
    public final PackVersion max;

    public FormatRange(PackVersion min, PackVersion max) {
        if (min.compareTo(max) > 0) {
            PackVersion t = min;
            min = max;
            max = t;
        }
        this.min = min;
        this.max = max;
    }

    public static FormatRange exactly(PackVersion v) {
        return new FormatRange(v, v);
    }

    /**
     * True when the given game format falls in the range. A bare major compares against the whole
     * major ({@code [69, 0]} to {@code [69, 9]} all count as 69).
     */
    public boolean contains(int major) {
        return major >= min.major && major <= max.major;
    }

    public boolean contains(PackVersion v) {
        return v.atLeast(min) && v.atMost(max);
    }

    /** Smallest range containing both. */
    public FormatRange union(FormatRange other) {
        PackVersion lo = min.compareTo(other.min) <= 0 ? min : other.min;
        PackVersion hi = max.compareTo(other.max) >= 0 ? max : other.max;
        return new FormatRange(lo, hi);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FormatRange && ((FormatRange) o).min.equals(min) && ((FormatRange) o).max.equals(max);
    }

    @Override
    public int hashCode() {
        return min.hashCode() * 31 + max.hashCode();
    }

    @Override
    public String toString() {
        return min.equals(max) ? min.toString() : min + ".." + max;
    }
}
