package dev.voldechse.replayframework.hook;

/**
 * Marks a server player that only observes: it receives the scene for a
 * recording and is never a person at a client. The agent changes two
 * decisions of the server for it, so that it gets the world as the server has
 * it: anti-xray does not hide blocks from it, and the vertical tracking range
 * does not hide entities from it.
 */
public interface Observer {
}
