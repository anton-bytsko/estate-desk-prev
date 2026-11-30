package estate.auth;

import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

@Service
class EmailDelivery {
    record Letter(String address, String path, String token) {}
    private record Message(String from, List<String> to, String subject, String text) {}

    private static final Logger log = LoggerFactory.getLogger(EmailDelivery.class);
    private final RestClient client;
    private final boolean enabled;
    private final String from;
    private final String origin;
    private final ThreadPoolExecutor queue = new ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64));

    EmailDelivery(RestClient.Builder builder, @Value("${EMAIL_API_KEY:}") String key,
            @Value("${EMAIL_FROM:}") String from, @Value("${PUBLIC_BASE_URL:}") String base) {
        this.from = from;
        this.origin = base.replaceFirst("/$", "");
        this.enabled = !key.isBlank();
        if (enabled) {
            URI uri = URI.create(origin);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null ||
                uri.getUserInfo() != null || uri.getQuery() != null ||
                uri.getFragment() != null || !uri.getPath().isEmpty() || from.isBlank()) {
                throw new IllegalArgumentException("Проверьте PUBLIC_BASE_URL и EMAIL_FROM");
            }
        }
        client = builder.baseUrl("https://api.resend.com")
            .defaultHeaders(headers -> headers.setBearerAuth(key)).build();
    }

    void requireEnabled() {
        if (!enabled) throw new ResponseStatusException(
            SERVICE_UNAVAILABLE, "Отправка писем не настроена");
    }

    @TransactionalEventListener
    public void afterCommit(Letter letter) {
        try {
            queue.execute(() -> send(letter));
        } catch (RejectedExecutionException full) {
            log.warn("Очередь отправки писем недоступна");
        }
    }

    private void send(Letter letter) {
        String subject = letter.path().equals("/email/verify")
            ? "Бюро — подтверждение почты" : "Бюро — восстановление пароля";
        String text = subject + "\n\n" + origin + letter.path() + "#" + letter.token()
            + "\n\nСсылка действует 20 минут. Если вы её не запрашивали, пропустите письмо.";
        try {
            client.post().uri("/emails").contentType(MediaType.APPLICATION_JSON)
                .body(new Message(from, List.of(letter.address()), subject, text))
                .retrieve().toBodilessEntity();
        } catch (RestClientException error) {
            log.warn("Почтовый сервис не подтвердил отправку");
        }
    }

    @PreDestroy
    void stop() { queue.shutdown(); }
}
