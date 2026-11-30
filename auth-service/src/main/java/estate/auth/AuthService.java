package estate.auth;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.context.ApplicationEventPublisher;
import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static estate.auth.AuthController.*;

@Service
class AuthService {
    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final JwtEncoder tokens;
    private final String dummyHash;
    private final SecureRandom random = new SecureRandom();

    private final EmailDelivery mail;
    private final ApplicationEventPublisher events;
    private static final long LINK_SECONDS = 20 * 60;
    private static final String CLEAR_LINKS =
        "pending_email = NULL, verify_hash = NULL, verify_until = NULL, " +
        "reset_hash = NULL, reset_until = NULL";

    AuthService(JdbcClient db, PasswordEncoder passwords, JwtEncoder tokens,
                EmailDelivery mail, ApplicationEventPublisher events) {
        this.mail = mail;
        this.events = events;
        this.db = db;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.encode(java.util.UUID.randomUUID().toString());
    }

    @Transactional
    public RegistrationResult register(Registration r) {
        confirm(r.password(), r.confirmPassword());
        String code = newCode();
        try {
            db.sql("""
                INSERT INTO agents (login, full_name, phone, password_hash, recovery_hash)
                VALUES (?, ?, ?, ?, ?)
                """).params(r.login(), r.fullName(), r.phone(), passwords.encode(r.password()), passwords.encode(code)).update();
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "Этот логин уже занят");
        }
        var agent = db.sql("SELECT id, login, full_name, phone, email FROM agents WHERE login = ?")
            .param(r.login()).query(Profile.class).single();
        if (r.email() != null) issueVerification(agent.id(), r.email());
        return new RegistrationResult(token(agent.id(), 0), agent, code);
    }

    private record Account(long id, String passwordHash, long tokenVersion) {}

    Session login(Credentials r) {
        var account = db.sql("SELECT id, password_hash, token_version FROM agents WHERE login = ?")
            .param(r.login()).query(Account.class).optional();
        boolean matches = passwords.matches(r.password(), account.map(Account::passwordHash).orElse(dummyHash));
        if (!matches || account.isEmpty()) {
            throw new ResponseStatusException(UNAUTHORIZED, "Неверный логин или пароль");
        }
        Account found = account.get();
        return new Session(token(found.id(), found.tokenVersion()), profile(found.id()));
    }

    Profile profile(long id) {
        return db.sql("SELECT id, login, full_name, phone, email FROM agents WHERE id = ?").param(id)
            .query(Profile.class).optional()
            .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Учётная запись недоступна"));
    }

    @Transactional
    public void changePassword(long id, PasswordChange r) {
        confirm(r.newPassword(), r.confirmPassword());
        String hash = db.sql("SELECT password_hash FROM agents WHERE id = ? FOR UPDATE").param(id)
            .query(String.class).optional()
            .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Учётная запись недоступна"));
        if (!passwords.matches(r.oldPassword(), hash)) {
            throw new ResponseStatusException(BAD_REQUEST, "Текущий пароль указан неверно");
        }
        db.sql("UPDATE agents SET password_hash = ?, " + CLEAR_LINKS + " WHERE id = ?")
            .params(passwords.encode(r.newPassword()), id).update();
    }

    private void confirm(String password, String confirmation) {
        if (!password.equals(confirmation)) {
            throw new ResponseStatusException(BAD_REQUEST, "Подтверждение пароля не совпадает");
        }
    }

    private String newCode() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Transactional
    public RecoveryCode replaceCode(long agent, String password) {
        String hash = db.sql("SELECT password_hash FROM agents WHERE id = ? FOR UPDATE")
            .param(agent).query(String.class).single();
        if (!passwords.matches(password, hash)) {
            throw new ResponseStatusException(BAD_REQUEST, "Текущий пароль указан неверно");
        }
        String code = newCode();
        db.sql("UPDATE agents SET recovery_hash = ? WHERE id = ?")
            .params(passwords.encode(code), agent).update();
        return new RecoveryCode(code);
    }

    private record RecoveryAccount(long id, String recoveryHash) {}

    @Transactional
    public RecoveryCode recover(Recovery input) {
        confirm(input.newPassword(), input.confirmPassword());
        var account = db.sql("SELECT id, recovery_hash FROM agents WHERE login = ? FOR UPDATE")
            .param(input.login()).query(RecoveryAccount.class).optional();
        String hash = account.map(RecoveryAccount::recoveryHash).orElse(dummyHash);
        if (!passwords.matches(input.recoveryCode(), hash) || account.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Неверный логин или резервный код");
        }
        return finishRecovery(account.get().id(), input.newPassword());
    }

    private RecoveryCode finishRecovery(long id, String password) {
        String next = newCode();
        db.sql("UPDATE agents SET password_hash = ?, recovery_hash = ?, " +
               "token_version = token_version + 1, " + CLEAR_LINKS + " WHERE id = ?")
            .params(passwords.encode(password), passwords.encode(next), id).update();
        return new RecoveryCode(next);
    }

    private static String digest(String token) {
        try {
            byte[] bytes = token.getBytes(StandardCharsets.US_ASCII);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void issueVerification(long id, String email) {
        mail.requireEnabled();
        String token = newCode();
        long now = Instant.now().getEpochSecond();
        int changed = db.sql("""
            UPDATE agents SET pending_email = ?, verify_hash = ?, verify_until = ?, verify_after = ?
            WHERE id = ? AND (verify_after IS NULL OR verify_after <= ?)
            """).params(email, digest(token), now + LINK_SECONDS, now + 60, id, now).update();
        if (changed == 0) throw new ResponseStatusException(
            TOO_MANY_REQUESTS, "Повторите отправку через минуту");
        events.publishEvent(new EmailDelivery.Letter(email, "/email/verify", token));
    }

    @Transactional
    public void bindEmail(long id, Bind input) {
        String hash = db.sql("SELECT password_hash FROM agents WHERE id = ? FOR UPDATE")
            .param(id).query(String.class).single();
        if (!passwords.matches(input.password(), hash))
            throw new ResponseStatusException(BAD_REQUEST, "Текущий пароль указан неверно");
        issueVerification(id, input.email());
    }

    @Transactional
    public void verifyEmail(long id, String token) {
        try {
            int count = db.sql("UPDATE agents SET email = pending_email, " + CLEAR_LINKS +
                " WHERE id = ? AND verify_hash = ? AND verify_until > ?")
                .params(id, digest(token), Instant.now().getEpochSecond()).update();
            if (count == 0) throw invalidLink();
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(CONFLICT, "Адрес уже привязан к кабинету");
        }
    }

    @Transactional
    public void requestReset(String email) {
        mail.requireEnabled();
        String token = newCode();
        long now = Instant.now().getEpochSecond();
        int count = db.sql("""
            UPDATE agents SET reset_hash = ?, reset_until = ?
            WHERE email = ? AND (reset_until IS NULL OR reset_until <= ?)
            """).params(digest(token), now + LINK_SECONDS, email, now).update();
        if (count == 1)
            events.publishEvent(new EmailDelivery.Letter(email, "/email/reset", token));
    }

    @Transactional
    public RecoveryCode resetByEmail(EmailReset input) {
        confirm(input.newPassword(), input.confirmPassword());
        long id = db.sql("""
            SELECT id FROM agents WHERE reset_hash = ? AND reset_until > ? FOR UPDATE
            """).params(digest(input.token()), Instant.now().getEpochSecond())
            .query(Long.class).optional().orElseThrow(this::invalidLink);
        return finishRecovery(id, input.newPassword());
    }

    private ResponseStatusException invalidLink() {
        return new ResponseStatusException(BAD_REQUEST, "Ссылка недействительна или истекла");
    }

    private String token(long agentId, long version) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(Application.ISSUER)
            .subject(Long.toString(agentId)).claim("ver", version).issuedAt(now).expiresAt(now.plusSeconds(1800)).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return tokens.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
