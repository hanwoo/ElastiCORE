package ddd

import com.fasterxml.jackson.databind.ObjectMapper
import io.elasticore.blueprint.domain.shop.dto.AgentDTO
import io.elasticore.blueprint.domain.shop.mask.BaseAddressMask
import io.elasticore.springboot3.mask.Mask
import io.elasticore.springboot3.mask.MaskJackson
import io.elasticore.springboot3.mask.Masks
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Issue 355 in Kotlin: Agent.address is @Mask(using = BaseAddressMask.class) in env.yml - the generated Kotlin DTO
 * names the class BaseAddressMask::class - and the JSON, the generated update's comparison (Masks.of(dto.javaClass,
 * "address")) and the contract tests mask it with the project's own class. The four addresses of the issue.
 */
class AgentAddressMaskTest {

    private val addresses = mapOf(
        "서울특별시 강남구 테헤란로 123" to "서울특별시 강남구 **** ***",
        "경기도 성남시 분당구 판교역로 166" to "경기도 성남시 분당구 **** ***",
        "경기도 화성시 동탄대로 1" to "경기도 화성시 **** *",
        "세종특별자치시 한누리대로 2130" to "세종특별자치시 ***** ****",
    )

    @Test
    fun theProjectsClassMasksTheBaseAddressUpToTheCityOrDistrict() {
        val mask = BaseAddressMask()
        addresses.forEach { (address, masked) -> assertThat(mask.apply(address)).isEqualTo(masked) }
    }

    @Test
    fun theGeneratedDtoNamesTheClassAndTheRuntimeUsesIt() {
        val annotation = AgentDTO::class.java.getDeclaredField("address").getAnnotation(Mask::class.java)
        assertThat(annotation.using.java).isEqualTo(BaseAddressMask::class.java)
        val update = Masks.of(AgentDTO::class.java, "address")
        addresses.forEach { (address, masked) -> assertThat(update.apply(address)).isEqualTo(masked) }

        val json = ObjectMapper().registerModule(MaskJackson.module())
        val dto = AgentDTO()
        dto.address = "경기도 성남시 분당구 판교역로 166"
        assertThat(json.readTree(json.writeValueAsString(dto)).path("address").asText())
            .isEqualTo("경기도 성남시 분당구 **** ***")
    }
}
