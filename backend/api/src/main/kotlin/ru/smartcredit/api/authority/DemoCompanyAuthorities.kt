package ru.smartcredit.api.authority

import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.core.annotation.Order
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.runtime.RuntimeRole

/** Имитирует уже проверенных банком клиентов только для встроенных демонстрационных учётных записей. */
@Component
@Order(10)
class DemoCompanyAuthorities(
    private val jdbc: JdbcClient, private val properties: AppProperties, private val runtime: RuntimeRole,
) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        if (!properties.demoMode || runtime.role !in setOf("all", "migration")) return
        jdbc.sql("""update company_authorities a set status='CONFIRMED', version=1, fixture_confirmation=true,
            reviewer_id=coalesce(a.reviewer_id,authority_reviewer(a.representative_id))
            from users u where u.id=a.representative_id and u.company_id=a.company_id and u.role='CLIENT'
            and u.demo_order is not null and u.demo_scenario is not null and a.version=0 and a.status='PENDING'""").update()
    }
}
