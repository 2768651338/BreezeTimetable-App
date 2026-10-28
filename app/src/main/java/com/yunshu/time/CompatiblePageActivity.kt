package com.yunshu.time

import android.os.Bundle
import com.yunshu.time.navigation.PredictivePageBackController
import dagger.hilt.android.AndroidEntryPoint

/** 窗口保持透明以露出真实上一页，内容在普通状态仍完整、不透明地覆盖屏幕。 */
@AndroidEntryPoint
class CompatiblePageActivity : NativePageActivity() {
    private var backController: PredictivePageBackController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isFinishing) backController = PredictivePageBackController(this) { clockLocked }
    }

    override fun onPause() {
        backController?.onHostPaused()
        super.onPause()
    }

    override fun onDestroy() {
        backController?.dispose()
        backController = null
        super.onDestroy()
    }
}
