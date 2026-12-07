package io.elasticore.springboot3.mask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import io.elasticore.springboot.autoconfigure.ElastiCoreMaskAutoConfiguration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Spring Boot 3's ObjectMapper writes a {@code @Mask} field masked and reads a request as it was sent. */
class MaskJacksonTest {

    public static class CustomerDTO {
        private Long customerId;

        @Mask(MaskType.PHONE)
        private String phone;

        @Mask(MaskType.NAME)
        private String name;

        private String email;

        public Long getCustomerId() {
            return customerId;
        }

        public void setCustomerId(Long customerId) {
            this.customerId = customerId;
        }

        public String getPhone() {
            return phone;
        }

        public void setPhone(String phone) {
            this.phone = phone;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(
                    AutoConfigurations.of(JacksonAutoConfiguration.class, ElastiCoreMaskAutoConfiguration.class));

    @Test
    void theApplicationsObjectMapperMasksTheMarkedFieldsOnly() {
        runner.run(context -> {
            ObjectMapper mapper = context.getBean(ObjectMapper.class);
            CustomerDTO dto = new CustomerDTO();
            dto.setCustomerId(7L);
            dto.setPhone("010-1234-5678");
            dto.setName("홍길동");
            dto.setEmail("hong@example.com");
            assertEquals(
                    "{\"customerId\":7,\"phone\":\"010-****-5678\",\"name\":\"홍*동\",\"email\":\"hong@example.com\"}",
                    mapper.writeValueAsString(dto));
            dto.setPhone(null);
            assertEquals(
                    "{\"customerId\":7,\"phone\":null,\"name\":\"홍*동\",\"email\":\"hong@example.com\"}",
                    mapper.writeValueAsString(dto));
            CustomerDTO read = mapper.readValue("{\"phone\":\"010-1234-5678\"}", CustomerDTO.class);
            assertEquals("010-1234-5678", read.getPhone());
        });
    }

    /** Issue 392: a phone masked in lists only, an account by its last four digits everywhere (issue 355). */
    public static class PersonDTO {
        public String name = "홍길동";

        @Mask(value = MaskType.PHONE, scope = MaskScope.LIST)
        public String tel = "010-1234-5678";

        @Mask(value = MaskType.DIGITS, tail = 4)
        public String account = "110-123-456789";

        @Mask(using = MasksTest.BaseAddressMask.class, scope = MaskScope.LIST)
        public String address = "경기도 성남시 분당구 판교역로 166";
    }

    /** A single answer that holds a list: its own fields plain, the rows of the list masked. */
    public static class CompanyDTO {
        public String comNm = "ACME";

        @Mask(value = MaskType.PHONE, scope = MaskScope.LIST)
        public String bizTel = "02-123-4567";

        public List<PersonDTO> chargers = List.of(new PersonDTO());
    }

    private static final String PLAIN = "{\"name\":\"홍길동\",\"tel\":\"010-1234-5678\",\"account\":\"***-***-**6789\","
            + "\"address\":\"경기도 성남시 분당구 판교역로 166\"}";

    private static final String MASKED = "{\"name\":\"홍길동\",\"tel\":\"010-****-5678\",\"account\":\"***-***-**6789\","
            + "\"address\":\"경기도 성남시 분당구 **** ***\"}";

    @Test
    void aListScopedFieldIsMaskedInsideAnArrayAtAnyDepthAndPlainInASingleAnswer() {
        runner.run(context -> {
            ObjectMapper mapper = context.getBean(ObjectMapper.class);
            PersonDTO person = new PersonDTO();
            assertEquals(PLAIN, mapper.writeValueAsString(person));
            assertEquals("{\"data\":" + PLAIN + "}", mapper.writeValueAsString(Map.of("data", person)));
            assertEquals("[" + MASKED + "]", mapper.writeValueAsString(List.of(person)));
            assertEquals("{\"data\":[" + MASKED + "]}", mapper.writeValueAsString(Map.of("data", List.of(person))));
            // A page: its rows are an array.
            Page<PersonDTO> page = new PageImpl<PersonDTO>(List.of(person), PageRequest.of(0, 20), 1);
            String paged = mapper.writeValueAsString(Map.of("data", Map.of("content", page.getContent())));
            assertEquals("{\"data\":{\"content\":[" + MASKED + "]}}", paged);
            assertTrue(mapper.writeValueAsString(page).contains("\"content\":[" + MASKED + "]"));
            // Nested: the company's own phone plain, its contacts' masked.
            assertEquals(
                    "{\"comNm\":\"ACME\",\"bizTel\":\"02-123-4567\",\"chargers\":[" + MASKED + "]}",
                    mapper.writeValueAsString(new CompanyDTO()));
            // The writer that says it writes a list (the export): masked, the row written on its own.
            assertEquals(
                    MASKED,
                    mapper.writer().withAttribute(Masks.LIST, Boolean.TRUE).writeValueAsString(person));
        });
    }

    /**
     * valueToTree and convertValue write through a TokenBuffer, which keeps its own nesting: a single object is
     * plain, a list masked. A tree made of one row and put into a list later stays plain - the decision is made
     * when the row is written.
     */
    @Test
    void aTokenBufferSeesItsOwnArrays() {
        runner.run(context -> {
            ObjectMapper mapper = context.getBean(ObjectMapper.class);
            PersonDTO person = new PersonDTO();
            assertEquals("010-1234-5678", mapper.valueToTree(person).get("tel").asText());
            assertEquals(
                    "010-****-5678",
                    mapper.valueToTree(List.of(person)).get(0).get("tel").asText());
            assertEquals("010-1234-5678", mapper.convertValue(person, Map.class).get("tel"));
            assertEquals(
                    "010-****-5678",
                    ((Map<?, ?>) mapper.convertValue(List.of(person), List.class)
                                    .get(0))
                            .get("tel"));
            ArrayNode later = mapper.createArrayNode();
            later.add(mapper.valueToTree(person));
            assertEquals("010-1234-5678", later.get(0).get("tel").asText());
        });
    }
}
