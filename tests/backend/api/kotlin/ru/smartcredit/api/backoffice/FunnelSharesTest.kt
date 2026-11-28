package ru.smartcredit.api.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.backoffice.query.FunnelShares

class FunnelSharesTest {
    @Test fun `доли относятся к первому шагу а пустая когорта не превращается в нулевую конверсию`() {
        val source = listOf(FunnelStep("Отправлены", 3), FunnelStep("Одобрены", 1), FunnelStep("Выданы", 0))
        val result = FunnelShares.apply(source)
        assertThat(result[0].share).isEqualByComparingTo("1")
        assertThat(result[1].share).isEqualByComparingTo("0.333333")
        assertThat(result[2].share).isEqualByComparingTo("0")
        assertThat(source.all { it.share == null }).isTrue()
        assertThat(FunnelShares.apply(listOf(FunnelStep("Отправлены", 0))).single().share).isNull()
        assertThat(FunnelShares.apply(emptyList())).isEmpty()
    }
}
