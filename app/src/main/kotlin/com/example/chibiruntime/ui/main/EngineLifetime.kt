package com.example.chibiruntime.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

@Composable
internal fun <T : AutoCloseable> rememberEngine(scope: CoroutineScope): AtomicReference<T?> {
    val engine = remember(scope) { AtomicReference<T?>() }
    DisposableEffect(scope) {
        val job = checkNotNull(scope.coroutineContext[Job])
        onDispose {
            // Wait for in-flight inference and model loading to finish before releasing the engine.
            job.invokeOnCompletion { engine.getAndSet(null)?.close() }
            job.cancel()
        }
    }
    return engine
}
