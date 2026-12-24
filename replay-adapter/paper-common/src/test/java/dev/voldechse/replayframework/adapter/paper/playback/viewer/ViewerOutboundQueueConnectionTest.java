package dev.voldechse.replayframework.adapter.paper.playback.viewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.paper.channel.ReplayChannelWriter;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The queue on a real connection whose client reads about 1 MB/s: what the
 * client has not received yet stays in the queue, not in the connection's
 * write buffer.
 */
class ViewerOutboundQueueConnectionTest {

    private static final int PACKET_BYTES = 10 * 1024;
    private static final int PACKETS = 120;
    private static final int HIGH_WATER_MARK = 64 * 1024;

    private final List<Throwable> failures = new ArrayList<>();
    private final AtomicLong received = new AtomicLong();
    private EventLoopGroup group;
    private EventLoopGroup clientGroup;
    private Channel server;
    private Channel client;
    private Channel viewer;
    private ReplayChannelWriter writer;
    private ViewerOutboundQueue queue;

    @BeforeEach
    void connect() throws Exception {
        group = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        clientGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        CompletableFuture<Channel> accepted = new CompletableFuture<>();
        server = new ServerBootstrap().group(group).channel(NioServerSocketChannel.class)
                // Data in the buffers of the operating system cannot be discarded. Linux would buffer
                // the whole view.
                .childOption(ChannelOption.SO_SNDBUF, 32 * 1024)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel channel) {
                        channel.pipeline().addLast(PipelineNames.PREPENDER, new ChannelOutboundHandlerAdapter());
                        accepted.complete(channel);
                    }
                })
                .bind("127.0.0.1", 0).sync().channel();
        // A slow client: it takes about a millisecond per KiB it reads, about 1 MB/s.
        client = new Bootstrap().group(clientGroup).channel(NioSocketChannel.class)
                .option(ChannelOption.SO_RCVBUF, 32 * 1024)
                .handler(new ChannelInboundHandlerAdapter() {
                    @Override
                    public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
                        int bytes = ((ByteBuf) message).readableBytes();
                        ((ByteBuf) message).release();
                        Thread.sleep(Math.max(1L, bytes / 1024L));
                        received.addAndGet(bytes);
                    }
                })
                .connect(server.localAddress()).sync().channel();
        viewer = accepted.get(10, TimeUnit.SECONDS);
        writer = new ReplayChannelWriter(viewer, failures::add, new ReplayChannelWriter.ConnectionListener() {
            @Override
            public void writabilityChanged() {
                queue.connectionChanged();
            }

            @Override
            public void closed() {
                queue.connectionClosed();
            }
        });
        queue = new ViewerOutboundQueue(viewer, writer::writable, writer::flush, () -> false, failures::add,
                System::nanoTime);
        writer.install();
    }

    @AfterEach
    void close() throws Exception {
        client.close().sync();
        server.close().sync();
        group.shutdownGracefully(0L, 1L, TimeUnit.SECONDS).sync();
        clientGroup.shutdownGracefully(0L, 1L, TimeUnit.SECONDS).sync();
    }

    @Test
    void aSlowClientKeepsTheWriteBufferBelowTheHighWaterMark() throws Exception {
        queue.enqueue(view());
        CompletableFuture<Void> idle = queue.awaitIdle().toCompletableFuture();
        long peak = 0L;
        while (!idle.isDone()) {
            peak = Math.max(peak, pendingBytes());
            Thread.sleep(10L);
        }
        idle.get(30, TimeUnit.SECONDS);

        assertTrue(peak <= HIGH_WATER_MARK + PACKET_BYTES + 1,
                "write buffer peaked at " + peak + " bytes");
        // What is left is the write buffer and the operating system's socket buffers.
        assertTrue(pendingBytes() <= HIGH_WATER_MARK, "idle leaves at most the write buffer to the client");
        assertEquals(0, queue.backlog().operations());
        assertEquals(List.of(), failures);
    }

    @Test
    void aSupersededViewIsDiscardedInsteadOfDelivered() throws Exception {
        queue.enqueue(view());
        Thread.sleep(200L);
        queue.clear(new IllegalStateException("superseded"));
        queue.enqueue(view());
        queue.awaitIdle().toCompletableFuture().get(30, TimeUnit.SECONDS);
        long view = (long) PACKETS * (PACKET_BYTES + 1);
        awaitReceived(view);

        assertTrue(received.get() >= view, "the second view arrived in full");
        assertTrue(received.get() < view + view / 2,
                "most of the superseded view never reached the client: " + received.get() + " bytes");
        assertEquals(List.of(), failures);
    }

    /** Waits until the client has at least these bytes and nothing more follows. */
    private void awaitReceived(long bytes) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        long before = -1L;
        while ((received.get() < bytes || received.get() != before) && System.nanoTime() < deadline) {
            before = received.get();
            Thread.sleep(300L);
        }
    }

    private List<Runnable> view() {
        List<Runnable> operations = new ArrayList<>(PACKETS);
        for (int index = 0; index < PACKETS; index++) {
            operations.add(() -> writer.write(new PacketCodec.EncodedPacket(PacketPhase.PLAY,
                    PacketDescriptor.Direction.CLIENTBOUND, 0x27, PacketPayload.owning(new byte[PACKET_BYTES]))));
        }
        return operations;
    }

    private long pendingBytes() throws Exception {
        return viewer.eventLoop().submit(() -> viewer.unsafe().outboundBuffer() == null
                ? 0L
                : viewer.unsafe().outboundBuffer().totalPendingWriteBytes()).get();
    }
}
