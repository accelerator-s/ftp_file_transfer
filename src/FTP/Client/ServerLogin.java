package FTP.Client;

import java.io.IOException;
import java.util.prefs.Preferences;

/** 一条连接的登录参数，密码只按该连接的“记住密码”选项保存。 */
final class ServerLogin {
    final String host, user, password;
    final int port;
    final boolean passive, tls, remember;

    ServerLogin(String host, int port, String user, String password, boolean passive, boolean tls, boolean remember) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.password = password;
        this.passive = passive;
        this.tls = tls;
        this.remember = remember;
    }

    String label() {
        return user + " @ " + host + ":" + port + (tls ? "  FTPS" : "");
    }

    boolean sameServer(ServerLogin other) {
        return host.equalsIgnoreCase(other.host) && port == other.port && user.equals(other.user)
                && tls == other.tls && passive == other.passive;
    }

    RemoteFiles open() throws IOException {
        RemoteFiles files = new RemoteFiles(tls);
        try {
            files.connect(host, port, user, password, passive);
            return files;
        } catch (IOException | RuntimeException ex) {
            files.close();
            throw ex;
        }
    }

    void write(Preferences p) {
        p.put("host", host);
        p.putInt("port", port);
        p.put("user", user);
        p.putBoolean("passive", passive);
        p.putBoolean("tls", tls);
        p.putBoolean("remember", remember);
        if (remember) p.put("password.enc", PasswordVault.encrypt(password));
        else p.remove("password.enc");
    }

    static ServerLogin read(Preferences p) {
        boolean remember = p.getBoolean("remember", false);
        return new ServerLogin(p.get("host", ""), p.getInt("port", 0), p.get("user", ""),
                remember ? PasswordVault.decrypt(p.get("password.enc", "")) : "",
                p.getBoolean("passive", true), p.getBoolean("tls", false), remember);
    }
}
