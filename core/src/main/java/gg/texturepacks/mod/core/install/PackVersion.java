package gg.texturepacks.mod.core.install;

/**
 * A resource pack format version. Before 1.21.9 it was one integer; since then formats are
 * {@code [major, minor]}. A plain integer is {@code [n, 0]}. Comparable in that order.
 */
public final class PackVersion implements Comparable<PackVersion> {
    public final int major;
    public final int minor;

    public PackVersion(int major, int minor) {
        this.major = major;
        this.minor = Math.max(0, minor);
    }

    public static PackVersion of(int major) {
        return new PackVersion(major, 0);
    }

    @Override
    public int compareTo(PackVersion o) {
        if (major != o.major) return major < o.major ? -1 : 1;
        return minor < o.minor ? -1 : (minor == o.minor ? 0 : 1);
    }

    public boolean atLeast(PackVersion o) {
        return compareTo(o) >= 0;
    }

    public boolean atMost(PackVersion o) {
        return compareTo(o) <= 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PackVersion && ((PackVersion) o).major == major && ((PackVersion) o).minor == minor;
    }

    @Override
    public int hashCode() {
        return major * 31 + minor;
    }

    @Override
    public String toString() {
        return minor == 0 ? String.valueOf(major) : major + "." + minor;
    }
}
