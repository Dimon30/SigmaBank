package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component

@Component
class EnrichmentStage internal constructor(private val access: EnrichmentAccess, private val sources: EnrichmentSources,
    private val retry: EnrichmentRetry, private val completion: EnrichmentCompletion) {
    fun run(task: ConveyorTask): StageOutcome {
        val app = access.load(task) ?: return StageOutcome.Done
        val stored = sources.collect(app)
        return retry.plan(task, app, stored) ?: completion.complete(task, stored)
    }
}
