package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.account.PlayerAccount.Status;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/** 只用于密码验证与事务复核，不进入 HTTP SecurityContext 或响应。 */
public final class CredentialUser implements UserDetails, CredentialsContainer {

    private final String playerId;
    private final String username;
    private final String nickname;
    private String password;
    private final Status status;
    private final long authVersion;
    private final LocalDateTime createdAt;

    public CredentialUser(String playerId, String username, String nickname, String password,
            Status status, long authVersion, LocalDateTime createdAt) {
        this.playerId = playerId;
        this.username = username;
        this.nickname = nickname;
        this.password = password;
        this.status = status;
        this.authVersion = authVersion;
        this.createdAt = createdAt;
    }

    public String playerId() { return playerId; }
    public String nickname() { return nickname; }
    public long authVersion() { return authVersion; }
    public LocalDateTime createdAt() { return createdAt; }

    @Override
    public String getUsername() { return username; }

    @Override
    public String getPassword() { return password; }

    @Override
    public boolean isEnabled() { return status == Status.ACTIVE && password != null; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() { return List.of(); }

    @Override
    public void eraseCredentials() { password = null; }

    @Override
    public String toString() { return "CredentialUser[凭据已隐藏]"; }
}
