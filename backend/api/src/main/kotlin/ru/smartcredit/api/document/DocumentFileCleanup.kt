package ru.smartcredit.api.document

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/** Файловый ввод-вывод выполняется после commit и повторяется по сохранённой задаче. */
@Component
class DocumentFileCleanup(private val tasks: DocumentFileTasks, private val storage: DocumentStorage, transactions: PlatformTransactionManager,
    private val runtime: ru.smartcredit.api.runtime.RuntimeRole, private val gate: DocumentMutationGate) {
    private val outside = TransactionTemplate(transactions).apply { propagationBehavior = TransactionDefinition.PROPAGATION_NOT_SUPPORTED }
    private val log = LoggerFactory.getLogger(javaClass)

    fun discardUpload(key: String) {
        safely {
            tasks.discardUpload(key)
            if (!runtime.asynchronous) remove(key)
        }
    }

    fun afterCommit(key: String) {
        if (runtime.asynchronous) return
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() { safely { remove(key) } }
            })
        } else safely { remove(key) }
    }

    @Scheduled(fixedDelay = 30_000)
    fun drain() { if (!runtime.runs("document")) return; safely { tasks.due().forEach(::remove) } }

    private fun remove(key: String) { outside.executeWithoutResult { removeFile(key) } }

    private fun removeFile(key: String) = gate.withMutation {
        tasks.cancelReferenced(key)
        if (!tasks.claim(key)) return@withMutation
        try {
            storage.delete(key)
            tasks.complete(key)
        } catch (error: Exception) {
            tasks.retry(key)
            log.warn("Удаление файла {} отложено: {}", key, error.message)
        }
    }

    private fun safely(action: () -> Unit) {
        try { action() } catch (error: Exception) {
            log.warn("Очистка файлов будет повторена: {}", error.message)
        }
    }
}
