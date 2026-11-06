package com.yunshu.time.data.repo

import android.content.Context
import com.yunshu.time.YunshuTimeApp
import com.yunshu.time.data.model.AppConfig

val Context.appConfigRepository: AppConfigRepository
    get() = (applicationContext as YunshuTimeApp).appConfigRepository

val Context.appConfig: AppConfig
    get() = appConfigRepository.config.value
