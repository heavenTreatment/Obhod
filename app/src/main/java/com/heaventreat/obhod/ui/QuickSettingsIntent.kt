package com.heaventreat.obhod.ui

import android.content.Context
import android.content.Intent
import java.util.UUID

// i don't really give a fuck already.
//
// obviously you can see what it does, why would you need
// comments then?
internal object QuickSettingsIntent {
    const val ACTION_START_FROM_TILE = "com.heaventreat.obhod.action.START_FROM_TILE"
    private const val EXTRA_TILE_TOKEN = "com.heaventreat.obhod.extra.TILE_TOKEN"

    private var issuedToken: String? = null

    fun createIntent(context: Context): Intent {
        val token = UUID.randomUUID().toString()
        issuedToken = token
        return Intent(context, MainActivity::class.java)
            .setAction(ACTION_START_FROM_TILE)
            .putExtra(EXTRA_TILE_TOKEN, token)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    fun consume(intent: Intent?): Boolean {
        if (intent?.action != ACTION_START_FROM_TILE) return false
        val expected = issuedToken ?: return false
        issuedToken = null
        return intent.getStringExtra(EXTRA_TILE_TOKEN) == expected
    }
}
