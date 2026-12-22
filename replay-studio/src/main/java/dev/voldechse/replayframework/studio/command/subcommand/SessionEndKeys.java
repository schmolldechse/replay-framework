package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;

/** The translation keys of why a browser session ended. */
final class SessionEndKeys {

    private SessionEndKeys() {
    }

    static String of(RemoteSessionEnd end) {
        return switch (end.reason()) {
            case STOPPED -> "replay-studio.common.session-end-stopped.message";
            case NO_BROWSER -> "replay-studio.common.session-end-no-browser.message";
            case BROWSERS_GONE -> "replay-studio.common.session-end-browser-disconnected.message";
            case IDLE -> "replay-studio.common.session-end-idle.message";
            case RELAY_LOST -> "replay-studio.common.session-end-relay-lost.message";
            case REPLAY_DELETED -> "replay-studio.common.session-end-replay-deleted.message";
            case SHUTDOWN -> "replay-studio.common.session-end-server-shutdown.message";
        };
    }
}
