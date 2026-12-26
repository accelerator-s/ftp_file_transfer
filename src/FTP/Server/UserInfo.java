package FTP.Server;

/**
 * 登录验证所需的用户信息，包括密码哈希值、角色和账号状态。
 * UserStore 用它传递数据，避免存储层直接依赖业务对象 User。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class UserInfo {
    private final String username;
    private final String passwordHash;
    private final UserProfile profile;
    private final boolean enabled;

    public UserInfo(String username, String passwordHash, UserProfile profile, boolean enabled) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.profile = profile;
        this.enabled = enabled;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public UserProfile getProfile() {
        return profile;
    }

    public boolean isEnabled() {
        return enabled;
    }
}
