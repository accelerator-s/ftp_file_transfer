package FTP.Server;

/**
 * FTP 用户的身份和访问角色。
 * <p>
 * 用户对象不保存密码。验证时使用用户文件中
 * 保存的 bcrypt 哈希值。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class User {
	/** 用户名 */
	private String username;

	/** 用户角色（BASICO、INTERMEDIO、ADMINISTRADOR） */
	private UserProfile profile;

	/**
	 * 创建未登录的用户对象。
	 */
	public User() {}

	/**
	 * 只保存用户名和角色，不保存密码。
	 *
	 * @param username 用户名
	 * @param profile 用户角色
	 */
	public User(String username, UserProfile profile) {
		this.username = username;
		this.profile = profile;
	}

	/**
	 * 获取用户名。
	 *
	 * @return 用户名
	 */
	public String getUsername() {
		return username;
	}

	/**
	 * 设置用户名。
	 *
	 * @param username 新用户名
	 */
	public void setUsername(String username) {
		this.username = username;
	}

	/**
	 * 获取用户的访问角色。
	 *
	 * @return 用户角色
	 */
	public UserProfile getProfile() {
		return profile;
	}

	/**
	 * 设置用户的访问角色。
	 *
	 * @param profile 新角色
	 */
	public void setProfile(UserProfile profile) {
		this.profile = profile;
	}
}
