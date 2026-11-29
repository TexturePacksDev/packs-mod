package gg.texturepacks.mod.core.tasks;

/** Wall clock in milliseconds, replaceable in tests. */
public interface Clock {
    long now();

    Clock SYSTEM = new Clock() {
        @Override
        public long now() {
            return System.currentTimeMillis();
        }
    };
}
