/**
 * Sessions that browsers join through a relay, in layers: the
 * {@link dev.voldechse.replayframework.core.remote.RelayConnector transport},
 * the {@link dev.voldechse.replayframework.core.remote.SecureChannel encrypted
 * channel} to each browser, the session with its lifetime, and the
 * {@link dev.voldechse.replayframework.core.remote.SessionProtocol protocol}
 * it speaks.
 */
package dev.voldechse.replayframework.core.remote;
