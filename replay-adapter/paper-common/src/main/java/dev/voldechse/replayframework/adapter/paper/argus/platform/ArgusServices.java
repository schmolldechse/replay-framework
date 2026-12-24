package dev.voldechse.replayframework.adapter.paper.argus.platform;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** The server-side facilities every part of Argus shares: platform, clock and failure handling. */
public record ArgusServices(
        ArgusPlatform platform,
        LongSupplier serverTick,
        Consumer<Throwable> failureHandler,
        BooleanSupplier closed) {
}
