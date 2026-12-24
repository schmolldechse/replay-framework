package dev.voldechse.replayframework.runtime.config;

/** The configuration cannot be used. The message is written for the operator and complete on its own. */
public final class ConfigurationException extends IllegalArgumentException {

    /**
     * @param message what is wrong and where
     * @param cause what found it
     */
    public ConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}
