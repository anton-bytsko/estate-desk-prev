package estate.core;

import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import jakarta.validation.Valid;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import jakarta.validation.constraints.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@RequestMapping("/api")
class CoreController {
    static String clean(String text) {
        return text == null ? null : text.strip();
    }

    record PropertyInput(@NotBlank @Size(max = 255) String address,
                         @NotBlank @Size(max = 200) String clientFullName,
                         @NotBlank @Size(max = 30) String clientPhone,
                         @Size(min = 1, max = 2000) String comment) {
        PropertyInput {
            address = clean(address);
            clientFullName = clean(clientFullName);
            clientPhone = clean(clientPhone);
            comment = clean(comment);
        }
    }

    record DealInput(@NotNull @Positive Long propertyId,
                     @NotNull @Pattern(regexp = "[0-9]{4}-[0-9]{2}-[0-9]{2}") String dealDate,
                     @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal commissionAmount,
                     @NotBlank @Size(max = 200) String clientFullName,
                     @NotBlank @Size(max = 30) String clientPhone,
                     @Size(min = 1, max = 2000) String comment) {
        DealInput {
            clientFullName = clean(clientFullName);
            clientPhone = clean(clientPhone);
            comment = clean(comment);
        }

        LocalDate date() {
            try {
                LocalDate date = LocalDate.parse(dealDate);
                if (date.getYear() > 0) return date;
            } catch (DateTimeParseException ignored) {
                // Единый ответ для невозможной даты и нулевого года.
            }
            throw new ResponseStatusException(BAD_REQUEST, "Укажите существующую дату в формате ГГГГ-ММ-ДД");
        }
    }

    record Property(long id, String address, String clientFullName, String clientPhone, String comment) {}
    record Deal(long id, long propertyId, LocalDate dealDate, BigDecimal commissionAmount,
                String clientFullName, String clientPhone, String comment) {}
    record Metrics(long properties, long deals, BigDecimal commission, long monthDeals) {}

    private final EstateRepository data;

    CoreController(EstateRepository data) {
        this.data = data;
    }

    private long agent(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }

    @GetMapping("/properties")
    List<Property> properties(@AuthenticationPrincipal Jwt jwt) {
        return data.listProperties(agent(jwt));
    }

    @PostMapping("/properties")
    @ResponseStatus(HttpStatus.CREATED)
    void createProperty(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PropertyInput p) {
        data.createProperty(agent(jwt), p);
    }

    @PutMapping("/properties/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateProperty(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody PropertyInput p) {
        data.updateProperty(agent(jwt), id, p);
    }

    @DeleteMapping("/properties/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteProperty(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        data.deleteProperty(agent(jwt), id);
    }

    @GetMapping("/deals")
    List<Deal> deals(@AuthenticationPrincipal Jwt jwt) {
        return data.listDeals(agent(jwt));
    }

    @PostMapping("/deals")
    @ResponseStatus(HttpStatus.CREATED)
    void createDeal(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DealInput d) {
        data.createDeal(agent(jwt), d);
    }

    @PutMapping("/deals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateDeal(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody DealInput d) {
        data.updateDeal(agent(jwt), id, d);
    }

    @DeleteMapping("/deals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDeal(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        data.deleteDeal(agent(jwt), id);
    }

    @GetMapping("/metrics")
    Metrics metrics(@AuthenticationPrincipal Jwt jwt) {
        return data.metrics(agent(jwt));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalid(MethodArgumentNotValidException ex) {
        var first = ex.getBindingResult().getFieldErrors().getFirst();
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
            first.getField() + " — " + first.getDefaultMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
            "Запись связана с другими данными. Проверьте объект и его сделки.");
    }
}
