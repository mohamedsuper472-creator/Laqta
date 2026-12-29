package dev.laqta.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Log {
    private static final Logger LOGGER = LoggerFactory.getLogger("Laqta");

    private Log() {}

    public static void info(String message, Object... args) { LOGGER.info(message, args); }
    public static void warn(String message, Throwable t) { LOGGER.warn(message, t); }
    public static void warn(String message, Object... args) { LOGGER.warn(message, args); }
}
