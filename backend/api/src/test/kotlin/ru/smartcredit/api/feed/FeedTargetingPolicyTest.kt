package ru.smartcredit.api.feed

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import ru.smartcredit.fns.EntityKind

class FeedTargetingPolicyTest {
    private val context = FeedContext(EntityKind.IP, 'G', "MICRO", true, null,
        linkedSetOf("DRAFT", "INFO_REQUESTED"), emptyList(), "47.11")
    private val targeting: Map<String, Any?> = mapOf(
        "kinds" to listOf("IP"), "sections" to listOf("G"),
        "stages" to listOf("INFO_REQUESTED", "DRAFT"), "smb" to listOf("MICRO"), "bankClient" to true,
    )

    @Test
    fun `все условия совпадают а причины сохраняют порядок и первый подходящий этап клиента`() {
        val reasons = FeedTargetingPolicy.match(targeting, context)!!
        assertThat(reasons).hasSize(5)
        assertThat(reasons[0]).isEqualTo("Для индивидуальных предпринимателей")
        assertThat(reasons[1]).contains("Для вашей отрасли:", "ОКВЭД 47.11")
        assertThat(reasons[2]).isEqualTo("По статусу вашей заявки: есть черновик")
        assertThat(reasons[3]).isEqualTo("Для категории: микропредприятие")
        assertThat(reasons[4]).isEqualTo("Вы клиент банка")
    }

    @ParameterizedTest
    @ValueSource(strings = ["kinds", "sections", "stages", "smb", "bankClient"])
    fun `несовпадения одного условия достаточно чтобы скрыть материал`(key: String) {
        val mismatch = when (key) {
            "kinds" -> listOf("UL")
            "sections" -> listOf("J")
            "stages" -> listOf("ISSUED")
            "smb" -> listOf("MEDIUM")
            else -> false
        }
        assertThat(FeedTargetingPolicy.match(targeting + (key to mismatch), context)).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["sections", "smb", "bankClient"])
    fun `неизвестные сведения не считаются совпадением`(key: String) {
        val unknown = when (key) {
            "sections" -> context.copy(section = null)
            "smb" -> context.copy(smb = null)
            else -> context.copy(bankClient = null)
        }
        assertThat(FeedTargetingPolicy.match(mapOf(key to targeting[key]), unknown)).isNull()
        assertThat(FeedTargetingPolicy.match(emptyMap(), unknown)).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["kinds", "sections", "stages", "smb"])
    fun `пустой список разрешённых значений не подходит никому`(key: String) {
        assertThat(FeedTargetingPolicy.match(mapOf(key to emptyList<String>()), context)).isNull()
    }

    @Test
    fun `материал без ограничений подходит без персональных причин`() {
        assertThat(FeedTargetingPolicy.match(emptyMap(), context)).isEmpty()
        assertThat(FeedTargetingPolicy.match(mapOf("stages" to listOf("CUSTOM")), context.copy(stages = setOf("CUSTOM"))))
            .containsExactly("По статусу вашей заявки: CUSTOM")
    }
}
