package ru.smartcredit.api.salesagent

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.math.BigDecimal

@Component
class ReferralTariff(
    @Value("\${app.sales.reward-rate-percent}") val ratePercent: BigDecimal,
    @Value("\${app.sales.reward-cap-rub}") val capRub: BigDecimal,
) {
    init {
        require(ratePercent.signum() > 0 && ratePercent <= BigDecimal("100") && ratePercent.stripTrailingZeros().scale() <= 4) {
            "Ставка вознаграждения должна быть больше нуля и не выше 100%, до четырёх знаков после запятой"
        }
        require(capRub.signum() > 0 && capRub < BigDecimal("10000000000000000") && capRub.stripTrailingZeros().scale() <= 2) {
            "Предел вознаграждения должен быть положительной суммой в рублях с точностью до копеек"
        }
    }
}
