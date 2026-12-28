@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, ExperimentalForeignApi::class, kotlin.native.runtime.NativeRuntimeApi::class, kotlin.native.concurrent.ObsoleteWorkersApi::class)

package com.juul.kable.test

import com.juul.kable.CentralManagerDelegate
import com.juul.kable.delegateTrampoline
import com.juul.kable.stress.KableStressSlowInit
import com.juul.kable.stress.stressPass
import com.juul.kable.stress.stressStart
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.getenv
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.runtime.GC
import kotlin.test.Test

private val kotlinDelegate = CentralManagerDelegate()
private val trampoline = delegateTrampoline<platform.CoreBluetooth.CBCentralManagerDelegateProtocol>(kotlinDelegate)

private class Target(val payload: ByteArray = ByteArray(1024)) : platform.darwin.NSObject()

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
class StressTest {
    private fun <T : Any> weak(t: T) = kotlin.native.ref.WeakReference(t)

    // mode 0: Kotlin object merely passed to ObjC (control), 1: trampoline, 2: trampoline that also received messages
    private fun make(mode: Int) = List(1000) {
        val target = Target()
        if (mode == 0) {
            platform.objc.object_getClass(target)
            weak(target) to weak(target)
        } else {
            val t = delegateTrampoline<platform.darwin.NSObjectProtocol>(target)
            if (mode == 2) check(t.respondsToSelector(platform.Foundation.NSSelectorFromString("hash")))
            weak(target) to weak<Any>(t)
        }
    }

    @Test fun leak() {
        for (pool in listOf(false, true)) for (mode in 0..2) {
            val refs = if (pool) kotlinx.cinterop.autoreleasepool { make(mode) } else make(mode)
            repeat(10) { GC.collect(); platform.posix.usleep(100_000u) }
            val (a, b) = kotlinx.cinterop.autoreleasepool { refs.count { it.first.get() != null } to refs.count { it.second.get() != null } }
            println("LEAK-RESULT: pool=$pool mode=$mode alive targets=$a trampolines=$b of 1000")
        }
    }
    @Test fun direct() = run(kotlinDelegate)
    @Test fun trampolined() = run(trampoline)

    private fun run(target: Any?) {
        if (getenv("STRESS") == null) return
        stressStart(target, 4, 60)
        val collector = Worker.start()
        val initializer = Worker.start()
        val done = kotlin.concurrent.AtomicInt(0)
        collector.execute(TransferMode.SAFE, { done }) { d -> while (d.value == 0) GC.collect() }
        val f = initializer.execute(TransferMode.SAFE, { }) { KableStressSlowInit.touch() }
        f.result
        done.value = 1
        stressPass()
    }
}
