package com.inkframe.feature.canvas

import com.inkframe.core.model.Project

/** The UI owns publication. GL must validate each queued request again before opening its target. */
internal class DocumentSwitch(
    private val model: () -> Project,
    private val activation: () -> Any,
) {
    @Volatile private var owner = activation()
    @Volatile var pending = false
        private set

    fun ownsActivation(): Boolean = activation() === owner

    fun begin(): Boolean {
        if (pending || activation() !== owner) return false
        pending = true
        return true
    }

    fun finish(installed: Boolean) {
        if (installed) {
            check(activation() !== owner) { "Loaded model was not published" }
            owner = activation()
        }
        pending = false
    }

    fun capture(project: Project = model()): Any? =
        owner.takeIf { !pending && activation() === it && project === model() }

    fun <T> execute(ticket: Any?, write: () -> T): T {
        requireCurrent(ticket)
        return write()
    }

    fun requireCurrent(ticket: Any?) {
        check(!pending && ticket === owner && ticket === activation()) {
            "Document changed or is still loading"
        }
    }
}
