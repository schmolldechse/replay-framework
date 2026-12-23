package dev.voldechse.replayframework.storage.sftp;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.List;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.common.keyprovider.KeyPairProvider;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;

/**
 * An SFTP server that belongs to the test, with a host key and a user key of
 * its own.
 *
 * @param port where it listens on {@link #HOST}
 * @param knownHosts names its host key
 * @param privateKey lets {@link #USER} in
 */
record TestSftpServer(SshServer server, int port, Path knownHosts, Path privateKey) implements AutoCloseable {

    static final String HOST = "127.0.0.1";
    static final String USER = "replay";

    private static final String KEY_TYPE = "ssh-ed25519";
    private static final int KEY_BITS = 256;

    /** Starts a server that keeps its files and both keys in a directory. */
    static TestSftpServer start(Path directory) throws IOException, GeneralSecurityException {
        KeyPair host = KeyUtils.generateKeyPair(KEY_TYPE, KEY_BITS);
        KeyPair user = KeyUtils.generateKeyPair(KEY_TYPE, KEY_BITS);
        Path privateKey = directory.resolve("id_ed25519");
        try (OutputStream output = Files.newOutputStream(privateKey)) {
            OpenSSHKeyPairResourceWriter.INSTANCE.writePrivateKey(user, USER, null, output);
        }

        SshServer server = SshServer.setUpDefaultServer();
        server.setHost(HOST);
        server.setKeyPairProvider(KeyPairProvider.wrap(host));
        server.setPublickeyAuthenticator((name, key, session) ->
                USER.equals(name) && KeyUtils.compareKeys(key, user.getPublic()));
        server.setSubsystemFactories(List.of(new SftpSubsystemFactory()));
        server.setFileSystemFactory(new VirtualFileSystemFactory(Files.createDirectory(directory.resolve("files"))));
        server.start();

        Path knownHosts = Files.writeString(directory.resolve("known_hosts"),
                "[" + HOST + "]:" + server.getPort() + " " + PublicKeyEntry.toString(host.getPublic()) + "\n");
        return new TestSftpServer(server, server.getPort(), knownHosts, privateKey);
    }

    @Override
    public void close() throws IOException {
        server.close(true);
    }
}
