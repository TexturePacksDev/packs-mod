package gg.texturepacks.mod.core.tasks;

/** Something that can be stopped. Cancelling twice is harmless. */
public interface Cancellable {
    void cancel();

    boolean isCancelled();
}
