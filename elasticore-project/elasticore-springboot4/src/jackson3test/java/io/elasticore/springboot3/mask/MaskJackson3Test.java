package io.elasticore.springboot3.mask;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.elasticore.springboot.autoconfigure.ElastiCoreMaskAutoConfiguration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/** Spring Boot 4's JsonMapper (Jackson 3) writes a {@code @Mask} field masked and reads a request as it was sent. */
class MaskJackson3Test {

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
    void theApplicationsJsonMapperMasksTheMarkedFieldsOnly() {
        runner.run(context -> {
            JsonMapper mapper = context.getBean(JsonMapper.class);
            CustomerDTO dto = new CustomerDTO();
            dto.setCustomerId(7L);
            dto.setPhone("010-1234-5678");
            dto.setName("홍길동");
            dto.setEmail("hong@example.com");
            String json = mapper.writeValueAsString(dto);
            assertEquals("010-****-5678", mapper.readTree(json).get("phone").asString());
            assertEquals("홍*동", mapper.readTree(json).get("name").asString());
            assertEquals("hong@example.com", mapper.readTree(json).get("email").asString());
            assertEquals(7L, mapper.readTree(json).get("customerId").asLong());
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

    private static void assertPlain(JsonNode row) {
        assertEquals("홍길동", row.get("name").asString());
        assertEquals("010-1234-5678", row.get("tel").asString());
        assertEquals("***-***-**6789", row.get("account").asString());
        assertEquals("경기도 성남시 분당구 판교역로 166", row.get("address").asString());
    }

    private static void assertMasked(JsonNode row) {
        assertEquals("홍길동", row.get("name").asString());
        assertEquals("010-****-5678", row.get("tel").asString());
        assertEquals("***-***-**6789", row.get("account").asString());
        assertEquals("경기도 성남시 분당구 **** ***", row.get("address").asString());
    }

    @Test
    void aListScopedFieldIsMaskedInsideAnArrayAtAnyDepthAndPlainInASingleAnswer() {
        runner.run(context -> {
            JsonMapper mapper = context.getBean(JsonMapper.class);
            PersonDTO person = new PersonDTO();
            assertPlain(mapper.readTree(mapper.writeValueAsString(person)));
            assertPlain(mapper.readTree(mapper.writeValueAsString(Map.of("data", person)))
                    .get("data"));
            assertMasked(
                    mapper.readTree(mapper.writeValueAsString(List.of(person))).get(0));
            assertMasked(mapper.readTree(mapper.writeValueAsString(Map.of("data", List.of(person))))
                    .get("data")
                    .get(0));
            // A page: its rows are an array.
            Page<PersonDTO> page = new PageImpl<PersonDTO>(List.of(person), PageRequest.of(0, 20), 1);
            assertMasked(
                    mapper.readTree(mapper.writeValueAsString(Map.of("data", Map.of("content", page.getContent()))))
                            .get("data")
                            .get("content")
                            .get(0));
            assertMasked(mapper.readTree(mapper.writeValueAsString(page))
                    .get("content")
                    .get(0));
            // Nested: the company's own phone plain, its contacts' masked.
            JsonNode company = mapper.readTree(mapper.writeValueAsString(new CompanyDTO()));
            assertEquals("02-123-4567", company.get("bizTel").asString());
            assertMasked(company.get("chargers").get(0));
            // The writer that says it writes a list (the export): masked, the row written on its own.
            assertMasked(mapper.readTree(
                    mapper.writer().withAttribute(Masks.LIST, Boolean.TRUE).writeValueAsString(person)));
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
            JsonMapper mapper = context.getBean(JsonMapper.class);
            PersonDTO person = new PersonDTO();
            assertPlain(mapper.valueToTree(person));
            assertMasked(mapper.<JsonNode>valueToTree(List.of(person)).get(0));
            assertEquals("010-1234-5678", mapper.convertValue(person, Map.class).get("tel"));
            assertEquals(
                    "010-****-5678",
                    ((Map<?, ?>) mapper.convertValue(List.of(person), List.class)
                                    .get(0))
                            .get("tel"));
            ArrayNode later = mapper.createArrayNode();
            later.add(mapper.<JsonNode>valueToTree(person));
            assertPlain(later.get(0));
        });
    }
}
