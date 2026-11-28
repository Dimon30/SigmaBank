package ru.smartcredit.api.demo

import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.User
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.company.CompanyService
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.fns.EntityKind
import java.util.UUID

/**
 * Засев демо-данных (только в демо-режиме, идемпотентно): шесть клиентов — по одному на каждую ветку
 * кредитного процесса — и сотрудники банка. Сведения о компаниях подтягиваются из реестра (симулятора).
 */
@Component
@org.springframework.core.annotation.Order(0)
class DemoSeeder(
    private val props: AppProperties,
    private val runtime: ru.smartcredit.api.runtime.RuntimeRole,
    private val users: UserRepository,
    private val companies: CompanyRepository,
    private val companyService: CompanyService,
    private val passwords: PasswordEncoder,
    private val jdbc: JdbcClient,
    private val sales: SalesDemo,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Persona(
        val login: String, val inn: String, val kind: EntityKind, val brand: String,
        val person: String, val position: String, val scenario: String,
    )

    private val personas = listOf(
        Persona("demo-coffee", "019910010109", EntityKind.IP, "Кофейня «Зерно»", "Кофейникова Анна Сергеевна",
            "Индивидуальный предприниматель", "Кофейня, 3 года, чистая кредитная история → автоматическое одобрение"),
        Persona("demo-metal", "0199100220", EntityKind.UL, "ООО «Профиль-М»", "Металлов Игорь Викторович",
            "Генеральный директор", "Металлообработка, крупная сумма → ручное рассмотрение аналитиком"),
        Persona("demo-trans", "0199100333", EntityKind.UL, "ООО «Трасса»", "Перевозчиков Сергей Андреевич",
            "Генеральный директор", "Грузоперевозки, высокая долговая нагрузка → контрпредложение"),
        Persona("demo-market", "019910040431", EntityKind.IP, "Магазин «Лён»", "Торговцев Максим Олегович",
            "Индивидуальный предприниматель", "Магазин одежды, год работы, без отчётности → запрос документов"),
        Persona("demo-stroy", "0199100559", EntityKind.UL, "ООО «Опора Строй»", "Строителев Павел Николаевич",
            "Генеральный директор", "Строительство, просрочки 90+ дней → отказ с альтернативами"),
        Persona("demo-soft", "0199100661", EntityKind.UL, "ООО «Логос Софт»", "Программистова Елена Игоревна",
            "Генеральный директор", "IT-компания, бюро кредитных историй недоступно → ручное рассмотрение"),
    )

    override fun run(args: ApplicationArguments) {
        if (!props.demoMode || runtime.role !in setOf("all","migration")) return
        val hash = passwords.encode(DEMO_PASSWORD)
        personas.forEachIndexed { i, p ->
            val companyId = companies.insertIfAbsent(UUID.randomUUID(), p.inn, p.kind, p.brand)
            users.insert(User(UUID.randomUUID(), p.login, hash!!, Role.CLIENT, p.person, p.position, companyId, p.scenario, i + 1))
        }
        users.insert(User(UUID.randomUUID(), "analyst", hash!!, Role.UNDERWRITER, "Аналитикова Мария Викторовна",
            "Кредитный аналитик", null, "Очередь заявок, досье, решения по нестандартным заявкам, дашборд", 101))
        users.insert(User(UUID.randomUUID(), "head", hash, Role.HEAD, "Руководов Олег Павлович",
            "Руководитель кредитования МСБ", null, "Дашборд конвейера, решения сверх лимита аналитика (30 млн ₽)", 102))

        // Демо-руководитель получает портфель компаний, а право на оригиналы хранится отдельно.
        jdbc.sql("""insert into head_company_portfolio(company_id,head_id,granted_by)
            select c.id,h.id,h.id from companies c cross join users h where h.login='head'
            on conflict(company_id,head_id) do nothing""").update()
        jdbc.sql("""insert into company_document_grants(company_id,user_id,granted_by)
            select c.id,h.id,h.id from companies c cross join users h where h.login='head'
            on conflict(company_id,user_id) do nothing""").update()

        personas.forEach { p ->
            companies.findByInn(p.inn)?.takeIf { it.registrySyncedAt == null }?.let {
                runCatching { companyService.refresh(it.id) }
                    .onFailure { e -> log.warn("Не удалось получить выписку для {}: {}", p.login, e.message) }
            }
        }
        sales.seed(hash)
        log.info("Демо-данные готовы: {} клиентов, 2 агента по продажам и 2 сотрудника кредитования", personas.size)
    }

    companion object {
        const val DEMO_PASSWORD = "demo1234"
    }
}
