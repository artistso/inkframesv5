package com.inkframe.feature.canvas

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/**
 * The picker may already have created a document. Open its stream only after a complete
 * private encode. A provider copy itself is not atomic and may fail after writing bytes.
 */
internal fun stageExport(
    cacheDir: File,
    openDestination: () -> OutputStream,
    onResult: (Result<Unit>) -> Unit,
    worker: Executor = Dispatchers.IO.asExecutor(),
    encode: (File, (Result<File>) -> Unit) -> Unit,
) {
    val file = runCatching { File.createTempFile("inkframe-export-", ".tmp", cacheDir) }
        .getOrElse { onResult(Result.failure(it)); return }

    fun finish(result: Result<Unit>) {
        file.delete()
        onResult(result)
    }

    try {
        encode(file) { result ->
            val failure = result.exceptionOrNull()
            if (failure != null) {
                finish(Result.failure(failure))
            } else {
                try {
                    worker.execute {
                        val copy = runCatching {
                            check(file.length() > 0) { "Empty export" }
                            file.inputStream().use { source ->
                                try {
                                    openDestination().use { out ->
                                        check(source.copyTo(out) == file.length())
                                    }
                                } catch (error: Exception) {
                                    throw IOException(
                                        "Could not finish copying. The destination may be incomplete. Try another folder.",
                                        error,
                                    )
                                }
                            }
                        }
                        finish(copy)
                    }
                } catch (error: java.util.concurrent.RejectedExecutionException) {
                    finish(Result.failure(error))
                }
            }
        }
    } catch (error: Exception) {
        finish(Result.failure(error))
    }
}
