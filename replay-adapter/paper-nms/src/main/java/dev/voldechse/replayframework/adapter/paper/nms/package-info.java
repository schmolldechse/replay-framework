/**
 * The part of an adapter that uses Minecraft server classes.
 *
 * <p>The sources in {@code replay-adapter/paper-nms} are the same for every
 * Minecraft version. Each version module compiles them against its own Paper.
 * The packets ({@code packet.clientbound.definition}) and what the server
 * names or shapes differently ({@code version}) lie in the version modules,
 * under the same names in each.</p>
 */
package dev.voldechse.replayframework.adapter.paper.nms;
