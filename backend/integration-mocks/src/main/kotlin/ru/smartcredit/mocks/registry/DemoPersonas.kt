package ru.smartcredit.mocks.registry

/** Синтетические клиенты, по одному на каждую ветку кредитного процесса. */
object DemoPersonas {
    val all: List<CompanyProfile> = DemoCatalog.read()
    private val byInn = all.associateBy { it.extract.inn }
    fun find(inn: String): CompanyProfile? = byInn[inn]
}
