package com.inkframe.engine.gl

import com.inkframe.core.model.Project
import com.inkframe.core.model.ProjectPackage
import java.io.InputStream

/** Owns candidates until the complete package (including input close) succeeds. */
internal fun <T : AutoCloseable> readStage(
    input: InputStream,
    create: (Project) -> T,
    decoder: (T) -> ProjectPackage.CelImageIO,
): T {
    var candidate: T? = null
    try {
        input.use { stream ->
            lateinit var sink: ProjectPackage.CelImageIO
            ProjectPackage.read(object : ProjectPackage.CelImageIO {
                override fun encode(surfaceId: Long): ByteArray? = error("Read only")
                override fun decode(surfaceId: Long, bytes: ByteArray) = sink.decode(surfaceId, bytes)
            }, stream) { project ->
                val stage = create(project)
                candidate = stage
                sink = decoder(stage)
            }
        }
        return checkNotNull(candidate)
    } catch (failure: Throwable) {
        candidate?.close()
        throw failure
    }
}
