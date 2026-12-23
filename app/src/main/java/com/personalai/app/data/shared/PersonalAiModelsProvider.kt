package com.personalai.app.data.shared

import com.personalai.app.domain.model.ModelRegistry

/** Shares the models Personal AI has downloaded with the user's other AI apps (e.g. Wander). */
class PersonalAiModelsProvider : SharedModelsProvider() {
    override fun displayName(fileName: String): String? =
        ModelRegistry.all.flatMap { it.downloads }.firstOrNull { it.fileName == fileName }?.displayName
}
