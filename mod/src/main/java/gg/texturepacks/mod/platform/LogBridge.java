package gg.texturepacks.mod.platform;

import gg.texturepacks.mod.core.util.Log;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Sends core log lines to the game's logger. */
public final class LogBridge implements Log.Sink {
    private static final Logger LOGGER = LoggerFactory.getLogger("Packs");

    @Override
    public void log(Log.Level level, String message, Throwable error) {
        switch (level) {
            case DEBUG:
                LOGGER.debug(message);
                break;
            case INFO:
                LOGGER.info(message);
                break;
            case WARN:
                if (error != null) LOGGER.warn(message, error);
                else LOGGER.warn(message);
                break;
            default:
                LOGGER.error(message, error);
        }
    }
}
