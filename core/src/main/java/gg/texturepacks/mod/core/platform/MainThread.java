package gg.texturepacks.mod.core.platform;

/** Hands work to the game's client thread (the render thread on modern versions). */
public interface MainThread {
    /** Runs the task on the client thread soon. Safe to call from any thread. */
    void execute(Runnable task);

    /** A direct executor, for tests and headless tools. */
    MainThread DIRECT = new MainThread() {
        @Override
        public void execute(Runnable task) {
            task.run();
        }
    };
}
