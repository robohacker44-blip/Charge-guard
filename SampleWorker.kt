package com.chargeguard

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Runs about every 15 minutes (Android's minimum). Records history and refreshes widgets even if the service isn't running. */
class SampleWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val r = readBattery(applicationContext)
        History.sample(applicationContext, r)
        BatteryWidget.updateAll(applicationContext, r)
        return Result.success()
    }
}
