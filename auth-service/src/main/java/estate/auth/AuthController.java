package estate.auth;

import jakarta.validation.Valid;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final AuthService accounts;

    AuthController(AuthService accounts) {
        this.accounts = accounts;
    }

    static String clean(String text) {
        return text == null ? null : text.strip();
    }

    static String emailKey(String value) {
        if (value == null || value.isBlank()) return null;
        return value.strip().toLowerCase(java.util.Locale.ROOT);
    }

    record Registration(
        @NotNull @Pattern(regexp = "[A-Za-z0-9_]{3,50}", message = "от 3 до 50 латинских букв, цифр или _") String login,
        @NotBlank @Size(max = 200) String fullName,
        @NotBlank @Size(max = 30) String phone,
        @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 8, max = 200) String password,
        @NotBlank @Size(max = 200) String confirmPassword
    ) {
        Registration {
            login = clean(login);
            fullName = clean(fullName);
            phone = clean(phone);
            email = emailKey(email);
        }
    }

    record Credentials(@NotBlank @Size(max = 50) String login, @NotBlank @Size(max = 200) String password) {
        Credentials { login = clean(login); }
    }

    record PasswordChange(@NotBlank @Size(max = 200) String oldPassword,
                          @NotBlank @Size(min = 8, max = 200) String newPassword,
                          @NotBlank @Size(max = 200) String confirmPassword) {}

    record Profile(long id, String login, String fullName, String phone, String email) {}
    record Session(String token, Profile agent) {}
    record RegistrationResult(String token, Profile agent, String recoveryCode) {}
    record RecoveryCode(String recoveryCode) {}
    record CurrentPassword(@NotBlank @Size(max = 200) String password) {}

    record Recovery(@NotNull @Pattern(regexp = "[A-Za-z0-9_]{3,50}") String login,
                    @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String recoveryCode,
                    @NotBlank @Size(min = 8, max = 200) String newPassword,
                    @NotBlank @Size(max = 200) String confirmPassword) {
        Recovery {
            login = clean(login);
            recoveryCode = clean(recoveryCode);
        }
    }

    record Address(@NotBlank @Email @Size(max = 254) String email) {
        Address { email = emailKey(email); }
    }
    record Bind(@NotBlank @Email @Size(max = 254) String email,
                @NotBlank @Size(max = 200) String password) {
        Bind { email = emailKey(email); }
    }
    record LinkToken(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String token) {}
    record EmailReset(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String token,
                      @NotBlank @Size(min = 8, max = 200) String newPassword,
                      @NotBlank @Size(max = 200) String confirmPassword) {}

    @PostMapping("/email/bind")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void bind(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Bind r) {
        accounts.bindEmail(Long.parseLong(jwt.getSubject()), r);
    }

    @PostMapping("/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verifyEmail(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody LinkToken r) {
        accounts.verifyEmail(Long.parseLong(jwt.getSubject()), r.token());
    }

    @PostMapping("/email/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void requestEmailReset(@Valid @RequestBody Address r) {
        accounts.requestReset(r.email());
    }

    @PostMapping("/email/reset")
    RecoveryCode resetByEmail(@Valid @RequestBody EmailReset r) {
        return accounts.resetByEmail(r);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    RegistrationResult register(@Valid @RequestBody Registration input) {
        return accounts.register(input);
    }

    @PostMapping("/login")
    Session login(@Valid @RequestBody Credentials input) {
        return accounts.login(input);
    }

    @PostMapping("/recover")
    RecoveryCode recover(@Valid @RequestBody Recovery input) {
        return accounts.recover(input);
    }

    @PostMapping("/recovery-code")
    RecoveryCode newCode(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CurrentPassword input) {
        return accounts.replaceCode(Long.parseLong(jwt.getSubject()), input.password());
    }

    @GetMapping("/me")
    Profile me(@AuthenticationPrincipal Jwt jwt) {
        return accounts.profile(Long.parseLong(jwt.getSubject()));
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void password(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PasswordChange input) {
        accounts.changePassword(Long.parseLong(jwt.getSubject()), input);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalid(MethodArgumentNotValidException ex) {
        var first = ex.getBindingResult().getFieldErrors().getFirst();
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
            first.getField() + " — " + first.getDefaultMessage());
    }
}
