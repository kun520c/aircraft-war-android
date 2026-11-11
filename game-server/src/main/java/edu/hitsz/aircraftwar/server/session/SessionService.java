package edu.hitsz.aircraftwar.server.session;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class SessionService {
    private final InMemorySessionStore store;
    private final SecureRandom random;

    SessionService(InMemorySessionStore store, SecureRandom random) {
        this.store = store;
        this.random = random;
    }

    public IssuedSession create(String nickname) {
        String normalized = Nickname.normalize(nickname);
        return store.create(normalized, () -> UUID.randomUUID().toString(), this::newToken);
    }

    public Optional<PlayerIdentity> validate(String token) {
        return store.validate(token);
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
