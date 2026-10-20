package ru.smartcredit.mocks

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Симулятор внешних систем: ЕГРЮЛ/ЕГРИП, «Прозрачный бизнес», ГИР БО, БКИ, АБС, подписание.
 * Форматы ответов повторяют официальные (см. docs/sources.md). Живых запросов наружу нет.
 */
@SpringBootApplication
class MocksApplication

fun main(args: Array<String>) {
    runApplication<MocksApplication>(*args)
}

data class SourceInfo(val code: String, val title: String, val format: String)

@RestController
@Tag(name = "catalog", description = "Список симулируемых источников")
class CatalogController {
    @GetMapping("/sources")
    @Operation(summary = "Какие внешние системы симулируются и по какому официальному формату")
    fun sources(): List<SourceInfo> = listOf(
        SourceInfo("EGRUL", "ЕГРЮЛ: выписка о юридическом лице", "XML, формат сведений ФНС версии 4.07 (приказ ЕД-7-14/382@)"),
        SourceInfo("EGRIP", "ЕГРИП: выписка об индивидуальном предпринимателе", "XML, формат сведений ФНС версии 4.06 (приказ ЕД-7-14/382@)"),
        SourceInfo("PB", "ФНС «Прозрачный бизнес»", "JSON по составу открытых сведений (ст. 102 п. 1.1 НК РФ)"),
        SourceInfo("GIRBO", "ГИР БО: бухгалтерская отчётность", "JSON, коды строк форм 0710001/0710002 (ФСБУ 4/2023)"),
        SourceInfo("BKI", "Бюро кредитных историй: кредитный отчёт", "JSON по составу кредитной истории (218-ФЗ)"),
        SourceInfo("ABS", "АБС банка: обороты по счёту и выдача кредита", "JSON"),
        SourceInfo("ESIGN", "Подписание документов простой электронной подписью", "JSON (63-ФЗ, ст. 9)"),
    )
}
