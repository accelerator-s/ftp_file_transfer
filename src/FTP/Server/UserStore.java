package FTP.Server;

/**
 * 统一读取 TXT 文件或 SQLite 中的用户信息。
 * 服务端处理 USER 和 PASS 命令时无须区分数据来源。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public interface UserStore {

    /**
     * 按用户名查询。账号已停用时，可以返回 null，
     * 也可以返回 enabled 为 false 的 UserInfo。两种情况都应拒绝登录。
     *
     * @param username 用户名
     * @return 包含哈希值、角色和启用状态的 UserInfo，用户不存在时返回 null
     */
    UserInfo findByUsername(String username);
}
