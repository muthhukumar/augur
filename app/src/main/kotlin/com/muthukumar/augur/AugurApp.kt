package com.muthukumar.augur

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.muthukumar.augur.core.context.IngestWorker
import com.muthukumar.augur.core.context.MotionTracker
import com.muthukumar.augur.core.context.ReplayWorker
import com.muthukumar.augur.core.context.WifiTracker
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class AugurApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var wifi: WifiTracker
    @Inject lateinit var motion: MotionTracker

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        wifi.start()
        motion.register()
        IngestWorker.schedule(this)
        ReplayWorker.schedule(this)
    }
}
