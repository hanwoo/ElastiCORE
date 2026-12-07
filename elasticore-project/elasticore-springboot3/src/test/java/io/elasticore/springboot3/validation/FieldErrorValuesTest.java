package io.elasticore.springboot3.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Payload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A fieldErrors entry carries the constraint's values, and a message that
 * says {0} names the field by its label in the response's language (issue 398):
 * the label bundle beside the domain's messages (i18n/crm-labels_ko, _en for
 * English), keyed by the type that declares the field - for a nested path,
 * the element's type. Without a label, the property name, as before.
 */
public class FieldErrorValuesTest {

    /** Named as the crm model's type, so its labels are found: Account.annualRevenue. */
    public static class Account {
        @Max(100)
        public Long annualRevenue;

        @Size(max = 5)
        public String name;

        @Size(min = 2, max = 4)
        public String code;

        @NotNull
        public String owner = "x";

        @Pattern(regexp = "[a-z]+")
        public String slug;
    }

    public static class Opportunity {
        @Valid
        public List<Account> accounts = new ArrayList<Account>();

        public List<@Size(max = 2) String> tags = new ArrayList<String>();
    }

    /** A constraint of the application's own: its attributes are not the client's to read. */
    @Constraint(validatedBy = CodeCheck.class)
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.FIELD)
    public @interface Code {
        String table();

        String message() default "unknown code";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};
    }

    public static class CodeCheck implements ConstraintValidator<Code, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return value == null || value.startsWith("C");
        }
    }

    public static class Priced {
        @DecimalMin("0.01")
        public BigDecimal price;

        @Code(table = "t_internal_codes")
        public String code;
    }

    private static LocalValidatorFactoryBean validator;

    private final ErrorMessages messages = new ErrorMessages(null, "i18n/crm-messages");

    @BeforeAll
    static void setUp() {
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    private static FieldError fieldError(Object target, String name, String field) {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(target, name);
        validator.validate(target, result);
        return result.getFieldError(field);
    }

    private static ConstraintViolation<?> violation(Object target) {
        return validator.getValidator().validate(target).iterator().next();
    }

    private static Account revenue(long amount) {
        Account a = new Account();
        a.annualRevenue = amount;
        return a;
    }

    private static Map<String, Object> values(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i + 1]);
        return out;
    }

    @Test
    public void anEntryCarriesTheValuesTheConstraintDeclares() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        Map<String, Object> max = messages.fieldError(fieldError(revenue(101), "account", "annualRevenue"));
        assertEquals("annualRevenue", max.get("field"));
        assertEquals("Max", max.get("code"));
        assertEquals(values("value", 100L), max.get("values"));

        Account named = new Account();
        named.name = "too long";
        // Size's min left at its default (0) is not a value the constraint declares.
        assertEquals(
                values("max", 5),
                messages.fieldError(fieldError(named, "account", "name")).get("values"));

        Account coded = new Account();
        coded.code = "x";
        assertEquals(
                values("max", 4, "min", 2),
                messages.fieldError(fieldError(coded, "account", "code")).get("values"));

        Account slugged = new Account();
        slugged.slug = "NO";
        // A text value is a value too; flags (an array) and Bean Validation's own attributes are not.
        assertEquals(
                values("regexp", "[a-z]+"),
                messages.fieldError(fieldError(slugged, "account", "slug")).get("values"));

        Account unowned = new Account();
        unowned.owner = null;
        assertEquals(
                values(),
                messages.fieldError(fieldError(unowned, "account", "owner")).get("values"));
    }

    @Test
    public void zeroSaysTheFieldByItsLabelInTheResponsesLanguage() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertEquals(
                "Annual revenue can be at most 100",
                messages.fieldError(fieldError(revenue(101), "account", "annualRevenue"))
                        .get("message"));
        LocaleContextHolder.setLocale(Locale.KOREAN);
        assertEquals(
                "연 매출은(는) 100 이하여야 합니다",
                messages.fieldError(fieldError(revenue(101), "account", "annualRevenue"))
                        .get("message"));
        // The detail's prefix, "annualRevenue: ...", is the owned ApiErrors' and stays the path.
        assertEquals(
                "annualRevenue",
                messages.fieldError(fieldError(revenue(101), "account", "annualRevenue"))
                        .get("field"));
    }

    @Test
    public void aFieldWithoutALabelKeepsItsName() {
        Account named = new Account();
        named.name = "too long";
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertEquals("name: up to 5 characters", messages.text(fieldError(named, "account", "name")));
        LocaleContextHolder.setLocale(Locale.KOREAN);
        assertEquals("name은(는) 5자까지", messages.text(fieldError(named, "account", "name")));
        // Japanese is translated (crm-messages_ja) but has no label file: the name.
        LocaleContextHolder.setLocale(Locale.JAPANESE);
        assertEquals(
                "annualRevenue can be at most 100",
                messages.text(fieldError(revenue(101), "account", "annualRevenue")));
    }

    @Test
    public void aNestedPathIsSaidByTheElementsLabel() {
        Opportunity deal = new Opportunity();
        deal.accounts.add(revenue(1));
        deal.accounts.add(revenue(101));
        LocaleContextHolder.setLocale(Locale.KOREAN);
        Map<String, Object> entry = messages.fieldError(fieldError(deal, "opportunity", "accounts[1].annualRevenue"));
        assertEquals("accounts[1].annualRevenue", entry.get("field"));
        assertEquals("연 매출은(는) 100 이하여야 합니다", entry.get("message"));
        assertEquals("Account.annualRevenue", BeanValidation.labelKeyOf(violation(deal)));
    }

    /** A service-side check: the same entry, said by <Constraint>.<field>. */
    @Test
    public void aViolationGetsTheSameEntry() {
        LocaleContextHolder.setLocale(Locale.KOREAN);
        Map<String, Object> entry = messages.fieldError(violation(revenue(101)));
        assertEquals("annualRevenue", entry.get("field"));
        assertEquals("Max", entry.get("code"));
        assertEquals("연 매출은(는) 100 이하여야 합니다", entry.get("message"));
        assertEquals(values("value", 100L), entry.get("values"));
        assertEquals(
                new ArrayList<String>(List.of("field", "code", "message", "values")),
                new ArrayList<String>(entry.keySet()));

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertEquals(
                "Annual revenue can be at most 100",
                messages.violation("Max.annualRevenue", violation(revenue(101)), "must be less than or equal to 100"));
    }

    /** The application named the field in its own messages, Spring's way (annualRevenue=...): its name is kept. */
    @Test
    public void anApplicationsOwnNameForTheFieldIsKept() {
        StaticMessageSource app = new StaticMessageSource();
        app.addMessage("annualRevenue", Locale.KOREAN, "매출액");
        ErrorMessages withApp = new ErrorMessages(app, "i18n/crm-messages");
        LocaleContextHolder.setLocale(Locale.KOREAN);
        assertEquals("매출액은(는) 100 이하여야 합니다", withApp.text(fieldError(revenue(101), "account", "annualRevenue")));
    }

    /** A domain without a label bundle: the property name, as before. */
    @Test
    public void noLabelBundleIsTheNameAsBefore() {
        ErrorMessages plain = new ErrorMessages(null, "i18n/sample-messages");
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        Map<String, Object> entry = plain.fieldError(fieldError(revenue(101), "account", "annualRevenue"));
        assertEquals("must be less than or equal to 100", entry.get("message"));
        assertEquals(values("value", 100L), entry.get("values"));
    }

    /** DecimalMin("0.01") is a number, as the TypeScript checks give it; a constraint of the application's own carries none. */
    @Test
    public void aDecimalBoundIsANumberAndAnOwnConstraintCarriesNoValues() {
        Priced cheap = new Priced();
        cheap.price = new BigDecimal("0.001");
        assertEquals(
                values("value", new BigDecimal("0.01")),
                messages.fieldError(fieldError(cheap, "priced", "price")).get("values"));
        Priced coded = new Priced();
        coded.code = "X1";
        assertEquals(
                values(),
                messages.fieldError(fieldError(coded, "priced", "code")).get("values"));
    }

    /** A list's element (tags[0]) is not a field of a type: no label key, its name stays. */
    @Test
    public void aContainerElementHasNoLabelKey() {
        Opportunity deal = new Opportunity();
        deal.tags.add("too long");
        assertNull(BeanValidation.labelKeyOf(violation(deal)));
        assertEquals(values("max", 2), BeanValidation.valuesOf(violation(deal)));
    }

    /** Spring's longer code for the field (account.annualRevenue) is the application's name too. */
    @Test
    public void anApplicationsQualifiedNameForTheFieldIsKept() {
        StaticMessageSource app = new StaticMessageSource();
        app.addMessage("account.annualRevenue", Locale.KOREAN, "계정 매출");
        ErrorMessages withApp = new ErrorMessages(app, "i18n/crm-messages");
        LocaleContextHolder.setLocale(Locale.KOREAN);
        assertEquals("계정 매출은(는) 100 이하여야 합니다", withApp.text(fieldError(revenue(101), "account", "annualRevenue")));
    }

    @Test
    public void notAViolationHasNoValuesAndNoKey() {
        assertTrue(BeanValidation.valuesOf("not a violation").isEmpty());
        assertTrue(BeanValidation.valuesOf(null).isEmpty());
        assertNull(BeanValidation.labelKeyOf(null));
        FieldError bound = new FieldError(
                "account", "annualRevenue", "x", true, new String[] {"typeMismatch"}, null, "must be a number");
        assertTrue(messages.fieldError(bound).get("values") instanceof Map<?, ?> m && m.isEmpty());
        assertNull(BeanValidation.labelKeyOf(bound));
    }
}
