package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;

/** The translation keys of why a browser session ended. */
final class SessionEndKeys {

    private SessionEndKeys() {
    }

    static String of(RemoteSessionEnd end) {
        return switch (end.reason()) {
            case STOPPED -> "studio.session.end.stopped";
            case NO_BROWSER -> "studio.session.end.no_browser";
            case BROWSERS_GONE -> "studio.session.end.browsers_gone";
            case IDLE -> "studio.session.end.idle";
            case RELAY_LOST -> "studio.session.end.relay_lost";
            case SHUTDOWN -> "studio.session.end.shutdown";
        };
    }
}
