package com.yunshu.time

import android.app.Application
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.reminder.ReminderScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class YunshuTimeApp : Application() {

    @Inject lateinit var coordinator: ChangeCoordinator
    @Inject lateinit var cloudRepo: CloudRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.ensureChannels(this)
        coordinator.start()
        cloudRepo.startAutoSync(appScope)
    }
}
