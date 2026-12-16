package com.inkframe.feature.canvas

/** Main-thread reservation before asynchronous archive preparation starts. */
internal class OpenSequence {
    private var latest: Any? = null
    fun begin(): Any = Any().also { latest = it }
    fun isCurrent(request: Any): Boolean = latest === request
}
