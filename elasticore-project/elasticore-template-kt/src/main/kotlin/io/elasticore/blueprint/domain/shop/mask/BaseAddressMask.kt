package io.elasticore.blueprint.domain.shop.mask

import java.util.function.UnaryOperator

/**
 * Agent.address shown masked (issue 355): a Korean base (road-name) address keeps its leading parts up to the city,
 * county or district (시, 도, 군, 구) - at most three - and masks the rest, character by character, the spaces kept.
 * Named in env.yml as @Mask(using = ...BaseAddressMask.class); the Kotlin DTO writes it BaseAddressMask::class.
 * The runtime makes one instance and shares it: no state.
 */
class BaseAddressMask : UnaryOperator<String> {

    override fun apply(address: String): String {
        val parts = address.split(" ")
        var region = true
        return parts.mapIndexed { i, part ->
            region = region && i < 3 && REGION.matches(part)
            if (region) part else "*".repeat(part.codePointCount(0, part.length))
        }.joinToString(" ")
    }

    private companion object {
        val REGION = Regex(".+[시도군구]")
    }
}
