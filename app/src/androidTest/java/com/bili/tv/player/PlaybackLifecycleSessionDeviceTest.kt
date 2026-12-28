package com.bili.tv.player

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class PlaybackLifecycleSessionDeviceTest {
    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    @Test fun legacyApiReleasesOnPauseAndRecreatesOnResume() = onMain {
        val owner = Owner()
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        val actions = mutableListOf<String>()
        val session = PlaybackLifecycleSession(owner.lifecycle, { actions += "start" },
            { actions += "release:$it" }, { actions += "restart" }, releaseOnPause = true)
        assertTrue(actions.isEmpty())
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        session.close()
        assertEquals(listOf("start", "release:true", "restart"), actions)
    }

    @Test fun stoppedSessionReleasesOnceBeforeSurfaceDestructionAndRequestsOneFreshEngine() = onMain {
        val owner = Owner()
        val actions = mutableListOf<String>()
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        val session = PlaybackLifecycleSession(owner.lifecycle, { actions += "start" },
            { actions += "release:$it" }, { actions += "restart" })
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        actions += "surfaceDestroyed"
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        session.close(); session.close()
        assertEquals(listOf("start", "release:true", "surfaceDestroyed", "restart"), actions)
    }

    @Test fun backgroundSourceReplacementDoesNotPrepareUntilWindowStarts() = onMain {
        val owner = Owner()
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        val actions = mutableListOf<String>()
        val session = PlaybackLifecycleSession(owner.lifecycle, { actions += "start" },
            { actions += "release:$it" }, { actions += "restart" })
        assertTrue(actions.isEmpty())
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        session.close()
        assertEquals(listOf("start", "release:false"), actions)
    }

    @Test fun surfaceLossReleasesOnceAndRestoresOneEngine() = onMain {
        val owner = Owner()
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        val actions = mutableListOf<String>()
        val session = PlaybackLifecycleSession(owner.lifecycle, { actions += "start" },
            { actions += "release:$it" }, { actions += "restart" })
        session.releaseForSurfaceLoss()
        session.releaseForSurfaceLoss()
        session.restoreAfterSurfaceLoss()
        session.restoreAfterSurfaceLoss()
        session.close()
        assertEquals(listOf("start", "release:true", "restart"), actions)
    }

    @Test fun disposedSessionDoesNotRestartWhenOldWindowReturns() = onMain {
        val owner = Owner()
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        val actions = mutableListOf<String>()
        val session = PlaybackLifecycleSession(owner.lifecycle, { actions += "start" },
            { actions += "release:$it" }, { actions += "restart" })
        session.close()
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        assertEquals(listOf("start", "release:false"), actions)
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
}
