package com.ddc.wear.translate

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** What a shortcut (tile, complication) asks the app to do as it opens. */
enum class LaunchRequest {
    /** Start listening straight away. */
    VOICE,
    /** Open the keyboard. */
    KEYBOARD,
    CONVERSATION,
}

object Launch {
    const val EXTRA_REQUEST = "com.ddc.wear.translate.REQUEST"

    fun parse(intent: Intent?): LaunchRequest? =
        intent?.getStringExtra(EXTRA_REQUEST)?.let { name -> LaunchRequest.entries.firstOrNull { it.name == name } }

    fun intent(context: Context, request: LaunchRequest? = null): Intent =
        Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(context, MainActivity::class.java)
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (request != null) putExtra(EXTRA_REQUEST, request.name)
        }
}
