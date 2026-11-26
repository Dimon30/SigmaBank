package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.DocumentEvidence
import ru.smartcredit.api.document.DocumentEvidencePolicy
import ru.smartcredit.api.document.DocumentRepository

import ru.smartcredit.api.document.*
@Service
class DocumentEvidenceQuery(private val documents: DocumentRepository, private val companies: CompanyRepository, private val evidencePolicy: DocumentEvidencePolicy) {
    fun evidence(app: Application): DocumentEvidence {
        val docs = documents.listByApplication(app.id)
        val company = companies.findById(app.companyId)!!
        return evidencePolicy.evidence(docs, company.inn, company.registeredAt, DocumentEvidencePolicy.latestYear())
    }

}
