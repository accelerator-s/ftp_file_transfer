package FTP.Server;

/**
 * 基于角色的访问控制（RBAC）所用的用户角色。
 * <p>
 * 权限分为三级。
 * <ul>
 *   <li><b>BASICO</b> 只读，可执行 LIST、RETR、SIZE、MDTM、CWD、CDUP 和 PWD。</li>
 *   <li><b>INTERMEDIO</b> 读写，另可执行 STOR 和 DELE。</li>
 *   <li><b>ADMINISTRADOR</b> 管理员，另可执行 MKD、RMD、RNFR 和 RNTO。</li>
 * </ul>
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public enum UserProfile {
	/** 只读用户 */
	BASICO("只读"),

	/** 读写用户 */
	INTERMEDIO("读写"),

	/** 拥有全部权限的管理员 */
	ADMINISTRADOR("管理员");

	private final String label;

	UserProfile(String label) {
		this.label = label;
	}

	// 界面显示中文名称，写入数据库和用户文件时仍使用 name()。
	@Override
	public String toString() {
		return label;
	}
}
