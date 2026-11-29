package gg.texturepacks.mod.ornithe.platform;

import gg.texturepacks.mod.core.util.Log;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Core log lines to the game's log4j logger (inert against log4j lookup expansion). */
public final class Log4jSink implements Log.Sink {
    private static final Logger LOGGER = LogManager.getLogger("Packs");

    @Override
    public void log(Log.Level level, String message, Throwable error) {
        String m = message == null ? "null" : message.replace("${", "$_{");
        switch (level) {
            case DEBUG:
                if (Boolean.getBoolean("packs.debug")) LOGGER.info("[debug] " + m);
                else LOGGER.debug(m);
                break;
            case INFO:
                LOGGER.info(m);
                break;
            case WARN:
                if (error != null) LOGGER.warn(m + " (" + Log.safe(String.valueOf(error)) + ")");
                else LOGGER.warn(m);
                break;
            default:
                LOGGER.error(m, error);
        }
    }
}
