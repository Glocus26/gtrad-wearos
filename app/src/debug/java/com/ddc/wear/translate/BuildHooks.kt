package com.ddc.wear.translate

import android.app.Activity
import com.ddc.wear.translate.cloud.CloudEndpoints
import com.ddc.wear.translate.demo.Demo

/**
 * Switches of debug builds, set from adb:
 *
 *     adb shell am start -n com.ddc.wear.translate/.MainActivity --ez demo true
 *     adb shell am start -n com.ddc.wear.translate/.MainActivity --es base_url http://10.0.2.2:8787 --es api_key test
 *
 * - `demo`: translations come from a small built-in phrase book, and the history is filled in;
 * - `base_url`: the three Google Cloud services are looked for on this server instead;
 * - `api_key`: stores this key as if it had been typed on the watch ("" removes it).
 */
object BuildHooks {
    fun onLaunch(activity: Activity) {
        val intent = activity.intent ?: return
        val container = (activity.application as TranslateApplication).container
        intent.getStringExtra("base_url")?.let { container.endpoints = CloudEndpoints.single(it) }
        if (intent.hasExtra("api_key")) container.apiKeys.setTyped(intent.getStringExtra("api_key"))
        if (intent.hasExtra("demo")) {
            if (intent.getBooleanExtra("demo", false)) Demo.install(container) else container.demoEngine.value = null
        }
    }
}
